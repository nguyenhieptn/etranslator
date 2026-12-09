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
  // Gói mẫu theo docs/product/pricing-model.md mục 3 (chưa chốt giá; sửa trong /admin).
  if (db.prepare('SELECT COUNT(*) n FROM packs').get().n === 0) {
    const ins = db.prepare('INSERT INTO packs(id, minutes, price_vnd, sort) VALUES (?,?,?,?)');
    [['p30', 30, 49000], ['p120', 120, 169000], ['p300', 300, 389000], ['p600', 600, 719000]]
      .forEach(([id, m, p], i) => ins.run(id, m, p, i));
  }
  return db;
}
