// Lưu trữ SQLite (node:sqlite, có sẵn trong Node 22). Một file: $DB_PATH.
import { DatabaseSync } from 'node:sqlite';
import { mkdirSync } from 'node:fs';
import { dirname } from 'node:path';

export function openDb(path) {
  if (path !== ':memory:') mkdirSync(dirname(path), { recursive: true });
  const db = new DatabaseSync(path);
  db.exec(`
    PRAGMA journal_mode = WAL;
    PRAGMA foreign_keys = ON;
    CREATE TABLE IF NOT EXISTS users (
      id INTEGER PRIMARY KEY,
      email TEXT NOT NULL UNIQUE,
      status TEXT NOT NULL DEFAULT 'active',      -- active | blocked
      created_at INTEGER NOT NULL
    );
    CREATE TABLE IF NOT EXISTS login_codes (
      email TEXT PRIMARY KEY,
      code_hash TEXT NOT NULL,
      expires_at INTEGER NOT NULL,
      attempts INTEGER NOT NULL DEFAULT 0,
      sent_at INTEGER NOT NULL
    );
    CREATE TABLE IF NOT EXISTS devices (
      id INTEGER PRIMARY KEY,
      user_id INTEGER NOT NULL REFERENCES users(id),
      token_hash TEXT NOT NULL UNIQUE,
      name TEXT,
      created_at INTEGER NOT NULL,
      last_seen INTEGER NOT NULL,
      revoked INTEGER NOT NULL DEFAULT 0
    );
    CREATE TABLE IF NOT EXISTS key_issues (
      id INTEGER PRIMARY KEY,
      user_id INTEGER NOT NULL,
      device_id INTEGER NOT NULL,
      at INTEGER NOT NULL,
      expires_at INTEGER NOT NULL
    );
    CREATE INDEX IF NOT EXISTS key_issues_user_at ON key_issues(user_id, at);
    CREATE INDEX IF NOT EXISTS key_issues_at ON key_issues(at);
    CREATE TABLE IF NOT EXISTS usage (
      id INTEGER PRIMARY KEY,
      user_id INTEGER NOT NULL,
      device_id INTEGER NOT NULL,
      at INTEGER NOT NULL,
      session_id TEXT,
      direction TEXT,
      seconds_open REAL,
      audio_seconds_sent REAL,
      input_audio_tokens INTEGER,
      output_audio_tokens INTEGER,
      output_text_tokens INTEGER,
      UNIQUE(device_id, session_id)
    );
    CREATE INDEX IF NOT EXISTS usage_user_at ON usage(user_id, at);
  `);
  // Tài khoản có tên đăng nhập + mật khẩu (thêm 08/12/2026). Người dùng cũ (đăng nhập bằng mã) coi như đã xác minh email.
  const cols = new Set(db.prepare('PRAGMA table_info(users)').all().map((c) => c.name));
  const add = (name, def) => { if (!cols.has(name)) db.exec(`ALTER TABLE users ADD COLUMN ${name} ${def}`); };
  add('username', 'TEXT');
  add('password_hash', 'TEXT');
  add('verified', 'INTEGER NOT NULL DEFAULT 1');
  add('failed_logins', 'INTEGER NOT NULL DEFAULT 0');
  add('locked_until', 'INTEGER NOT NULL DEFAULT 0');
  // Quyền (09/12/2026): 'admin' đăng nhập web bằng tài khoản của mình là vào được /admin.
  add('role', "TEXT NOT NULL DEFAULT 'user'");
  db.exec(`CREATE TABLE IF NOT EXISTS web_sessions (
    token_hash TEXT PRIMARY KEY, user_id INTEGER NOT NULL, expires_at INTEGER NOT NULL)`);
  db.exec('CREATE UNIQUE INDEX IF NOT EXISTS users_username ON users(username) WHERE username IS NOT NULL');

  // Tính tiền (thêm 08/12/2026). Đơn vị: GIÂY âm thanh thực gửi. Số dư = tổng ledger.seconds của người dùng.
  db.exec(`
    CREATE TABLE IF NOT EXISTS ledger (
      id INTEGER PRIMARY KEY,
      user_id INTEGER NOT NULL,
      at INTEGER NOT NULL,
      kind TEXT NOT NULL,            -- trial | purchase | grant | usage | refund
      seconds REAL NOT NULL,         -- + cộng phút, - trừ phút
      amount_vnd INTEGER NOT NULL DEFAULT 0,
      ref TEXT,                      -- mã đơn, session_id...
      note TEXT,
      actor TEXT                     -- system | admin | app
    );
    CREATE INDEX IF NOT EXISTS ledger_user ON ledger(user_id, at);
    CREATE INDEX IF NOT EXISTS ledger_kind_at ON ledger(kind, at);
    CREATE TABLE IF NOT EXISTS trial_emails (email_hash TEXT PRIMARY KEY, at INTEGER NOT NULL);
    CREATE TABLE IF NOT EXISTS packs (
      id TEXT PRIMARY KEY,
      minutes INTEGER NOT NULL,
      price_vnd INTEGER NOT NULL,
      active INTEGER NOT NULL DEFAULT 1,
      sort INTEGER NOT NULL DEFAULT 0,
      play_product_id TEXT
    );
    CREATE TABLE IF NOT EXISTS orders (
      id INTEGER PRIMARY KEY,
      code TEXT NOT NULL UNIQUE,
      user_id INTEGER NOT NULL,
      pack_id TEXT NOT NULL,
      minutes INTEGER NOT NULL,
      amount_vnd INTEGER NOT NULL,
      method TEXT NOT NULL DEFAULT 'transfer',   -- transfer | google_play | app_store
      status TEXT NOT NULL DEFAULT 'pending',    -- pending | paid | cancelled
      created_at INTEGER NOT NULL,
      paid_at INTEGER,
      note TEXT
    );
    CREATE INDEX IF NOT EXISTS orders_status ON orders(status, created_at);
    CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT NOT NULL);
    CREATE TABLE IF NOT EXISTS admin_sessions (token_hash TEXT PRIMARY KEY, expires_at INTEGER NOT NULL);
  `);
  // Đơn vị tiền của hệ thống: USD (09/12/2026). Cột *_vnd cũ giữ lại: orders.amount_vnd = số VND phải chuyển khoản
  // (quy từ USD theo tỷ giá lúc tạo đơn); packs.price_vnd, ledger.amount_vnd không dùng nữa.
  const addCol = (table, name, def) => {
    if (!db.prepare(`PRAGMA table_info(${table})`).all().some((c) => c.name === name)) {
      db.exec(`ALTER TABLE ${table} ADD COLUMN ${name} ${def}`);
      return true;
    }
    return false;
  };
  const T = Number(db.prepare("SELECT value FROM settings WHERE key = 'usd_vnd'").get()?.value) || 26000;
  if (addCol('packs', 'price_usd', 'REAL NOT NULL DEFAULT 0')) {
    // Gói mẫu cũ (VND) -> giá USD tròn; gói khác quy theo tỷ giá.
    const nice = { 49000: 1.99, 169000: 6.49, 389000: 14.99, 719000: 27.99 };
    for (const p of db.prepare('SELECT id, price_vnd FROM packs').all()) {
      db.prepare('UPDATE packs SET price_usd = ? WHERE id = ?').run(nice[p.price_vnd] ?? Math.round((p.price_vnd / T) * 100) / 100, p.id);
    }
  }
  if (addCol('orders', 'amount_usd', 'REAL NOT NULL DEFAULT 0')) {
    db.prepare('UPDATE orders SET amount_usd = ROUND(amount_vnd * 1.0 / ?, 2)').run(T);
  }
  if (addCol('ledger', 'amount_usd', 'REAL NOT NULL DEFAULT 0')) {
    db.prepare('UPDATE ledger SET amount_usd = ROUND(amount_vnd * 1.0 / ?, 2) WHERE amount_vnd != 0').run(T);
  }
  // Ví tiền (09/12/2026): số dư = tổng ledger.credit_micro (micro-USD, số nguyên để cộng không lệch). Dịch trừ
  // giây × price_per_min / 60. Gói = nạp có thưởng: trả price_usd, ví nhận credit_usd. Phút cũ quy ra tiền theo đơn giá.
  const rate = Number(db.prepare("SELECT value FROM settings WHERE key = 'price_per_min'").get()?.value) || 0.066;
  addCol('packs', 'credit_usd', 'REAL NOT NULL DEFAULT 0');
  db.prepare('UPDATE packs SET credit_usd = MAX(price_usd, ROUND(minutes * ?, 2)) WHERE credit_usd = 0').run(rate);
  if (addCol('orders', 'credit_usd', 'REAL NOT NULL DEFAULT 0')) {
    db.prepare('UPDATE orders SET credit_usd = ROUND(minutes * ?, 2)').run(rate);
  }
  if (addCol('ledger', 'credit_micro', 'INTEGER NOT NULL DEFAULT 0')) {
    db.prepare('UPDATE ledger SET credit_micro = CAST(ROUND(seconds * ? / 60.0 * 1000000) AS INTEGER)').run(rate);
    const tm = db.prepare("SELECT value FROM settings WHERE key = 'trial_minutes'").get()?.value;
    if (tm != null) {
      db.prepare("INSERT OR IGNORE INTO settings(key, value) VALUES ('trial_usd', ?)").run(String(Math.round(Number(tm) * rate * 100) / 100));
    }
  }
  // Mỗi lần dịch MỘT dòng usage (trước đây mỗi lần app báo 30 s là một dòng): gộp các dòng cùng phiên.
  const dup = db.prepare(`SELECT user_id, ref, MIN(id) keep, MIN(at) at, SUM(seconds) s, SUM(credit_micro) c FROM ledger
    WHERE kind = 'usage' AND ref IS NOT NULL GROUP BY user_id, ref HAVING COUNT(*) > 1`).all();
  for (const d of dup) {
    db.prepare('UPDATE ledger SET at = ?, seconds = ?, credit_micro = ? WHERE id = ?').run(d.at, d.s, d.c, d.keep);
    db.prepare("DELETE FROM ledger WHERE kind = 'usage' AND user_id = ? AND ref = ? AND id != ?").run(d.user_id, d.ref, d.keep);
  }
  db.exec("CREATE INDEX IF NOT EXISTS ledger_usage_ref ON ledger(user_id, ref) WHERE kind = 'usage'");

  // Gói mẫu: nạp có thưởng (đơn giá $0,066/phút: 30/120/300/600 phút).
  if (db.prepare('SELECT COUNT(*) n FROM packs').get().n === 0) {
    const ins = db.prepare('INSERT INTO packs(id, minutes, price_vnd, price_usd, credit_usd, sort) VALUES (?,?,0,?,?,?)');
    [['p30', 30, 1.99, 1.99], ['p120', 120, 6.49, 7.92], ['p300', 300, 14.99, 19.8], ['p600', 600, 27.99, 39.6]]
      .forEach(([id, m, p, c], i) => ins.run(id, m, p, c, i));
  }
  return db;
}
