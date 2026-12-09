// API của trang quản trị /admin. Vào bằng (1) tài khoản có role 'admin' đã đăng nhập ở trang chủ (cookie xps, web.mjs),
// hoặc (2) ADMIN_PASSWORD (.env, dự phòng; cookie xpa chỉ gửi tới /admin). Cookie HttpOnly, SameSite=Strict.
// Mọi POST còn phải có header x-admin: 1 (trình duyệt lạ không tự gửi được header này).
import { createHash, randomBytes, timingSafeEqual } from 'node:crypto';
import { HttpError, EMAIL_RE, USERNAME_RE } from './app.mjs';
import { hashPassword } from './password.mjs';

const now = () => Math.floor(Date.now() / 1000);
const DAY = 86400;
const SESSION_TTL = 12 * 3600;

export function createAdmin({ db, cfg, billing, log = console.log, webUser = () => null, ledgerSummary, payStatus = () => ({}) }) {
  const hash = (s) => createHash('sha256').update(cfg.secret).update('\0admin\0').update(s).digest('hex');
  const fails = new Map(); // ip -> [thời điểm sai]

  function checkPassword(pw, ip) {
    const t = now();
    const arr = (fails.get(ip) ?? []).filter((x) => x > t - 900);
    if (arr.length >= 5) throw new HttpError(429, 'too_many_requests', { retry_after: arr[0] + 900 - t });
    const a = createHash('sha256').update(String(pw ?? '')).digest();
    const b = createHash('sha256').update(cfg.adminPassword ?? '').digest();
    if (!cfg.adminPassword || cfg.adminPassword.length < 12 || !timingSafeEqual(a, b)) {
      arr.push(t); fails.set(ip, arr);
      log(`admin.login failed ip=${ip}`);
      throw new HttpError(401, 'invalid_credentials');
    }
    fails.delete(ip);
  }

  /** Ai đang dùng trang quản trị: {via:'account', user} hoặc {via:'password'}; null = chưa vào được. */
  function session(req) {
    const u = webUser(req);
    if (u && u.role === 'admin' && u.status === 'active') return { via: 'account', user: u };
    const m = /(?:^|;\s*)xpa=([A-Za-z0-9_-]+)/.exec(req.headers.cookie ?? '');
    if (!m) return null;
    const row = db.prepare('SELECT expires_at FROM admin_sessions WHERE token_hash = ?').get(hash(m[1]));
    return row && row.expires_at > now() ? { via: 'password' } : null;
  }

  const cookie = (v, age) => `xpa=${v}; Path=/admin; HttpOnly; Secure; SameSite=Strict; Max-Age=${age}`;

  // --- truy vấn ------------------------------------------------------------
  const userRow = `SELECT u.id, u.email, u.username, u.status, u.role, u.verified, u.created_at,
      (SELECT COALESCE(SUM(credit_micro),0)/1e6 FROM ledger l WHERE l.user_id = u.id) balance_usd,
      (SELECT COALESCE(SUM(audio_seconds_sent),0) FROM usage s WHERE s.user_id = u.id) used_s,
      (SELECT COALESCE(SUM(audio_seconds_sent),0) FROM usage s WHERE s.user_id = u.id AND s.at > ?) used_30d_s,
      (SELECT COALESCE(SUM(input_audio_tokens*7.5 + output_audio_tokens*30 + output_text_tokens*20),0)/1e6
         FROM usage s WHERE s.user_id = u.id) cost_usd,
      (SELECT COALESCE(SUM(amount_usd),0) FROM orders o WHERE o.user_id = u.id AND o.status='paid') paid_usd,
      (SELECT MAX(last_seen) FROM devices d WHERE d.user_id = u.id) last_seen,
      (SELECT COUNT(*) FROM devices d WHERE d.user_id = u.id AND d.revoked = 0) devices
    FROM users u`;

  function users(q) {
    const like = `%${String(q ?? '').toLowerCase()}%`;
    return db.prepare(`${userRow} WHERE u.email LIKE ? OR COALESCE(u.username,'') LIKE ? ORDER BY u.id DESC LIMIT 500`)
      .all(now() - 30 * DAY, like, like);
  }

  function user(id) {
    const u = db.prepare(`${userRow} WHERE u.id = ?`).get(now() - 30 * DAY, id);
    if (!u) throw new HttpError(404, 'not_found');
    return {
      user: u,
      devices: db.prepare('SELECT id, name, created_at, last_seen, revoked FROM devices WHERE user_id = ? ORDER BY id DESC').all(id),
      // Sổ ví theo mục: nạp/tặng từng dòng, dịch gộp theo ngày (ref = ngày, count = số lần). Từng lần dịch: usage_rows.
      ledger: ledgerSummary(id, 500),
      usage_rows: db.prepare(`SELECT l.at, l.seconds, l.credit_micro / 1e6 credit_usd, l.ref, s.direction,
          s.input_audio_tokens, s.output_audio_tokens, s.output_text_tokens
        FROM ledger l LEFT JOIN usage s ON s.user_id = l.user_id AND s.session_id = l.ref
        WHERE l.user_id = ? AND l.kind = 'usage' ORDER BY l.at DESC LIMIT 500`).all(id),
      price_per_min: billing.rate(),
      packs: billing.packs(true),
      orders: db.prepare('SELECT * FROM orders WHERE user_id = ? ORDER BY id DESC LIMIT 100').all(id),
    };
  }

  /** Chuỗi theo ngày (giờ Việt Nam) cho biểu đồ. */
  function daily(days) {
    const tz = 7 * 3600;
    const start = Math.floor((now() + tz) / DAY - days + 1) * DAY - tz;
    const rows = new Map();
    for (let i = 0; i < days; i++) {
      const d = new Date((start + i * DAY + tz) * 1000).toISOString().slice(0, 10);
      rows.set(d, { day: d, minutes: 0, cost_usd: 0, revenue_usd: 0, new_users: 0, active_users: 0 });
    }
    const key = (col) => `strftime('%Y-%m-%d', ${col} + ${tz}, 'unixepoch')`;
    for (const r of db.prepare(`SELECT ${key('at')} d, SUM(audio_seconds_sent)/60.0 m,
        SUM(input_audio_tokens*7.5 + output_audio_tokens*30 + output_text_tokens*20)/1e6 c, COUNT(DISTINCT user_id) a
        FROM usage WHERE at >= ? GROUP BY d`).all(start)) {
      const x = rows.get(r.d); if (x) { x.minutes = r.m; x.cost_usd = r.c; x.active_users = r.a; }
    }
    for (const r of db.prepare(`SELECT ${key('paid_at')} d, SUM(amount_usd) v FROM orders WHERE status='paid' AND paid_at >= ? GROUP BY d`).all(start)) {
      const x = rows.get(r.d); if (x) x.revenue_usd = r.v;
    }
    for (const r of db.prepare(`SELECT ${key('created_at')} d, COUNT(*) n FROM users WHERE created_at >= ? GROUP BY d`).all(start)) {
      const x = rows.get(r.d); if (x) x.new_users = r.n;
    }
    return [...rows.values()];
  }

  function overview(days) {
    const since = now() - days * DAY;
    const m = billing.metrics(since);
    const all = billing.metrics(0);
    // x đo được (USD mỗi phút âm thanh tính tiền) chỉ dùng khi đủ dữ liệu; chưa đủ thì dùng x giả định trong Cài đặt.
    const { x, source: x_source } = billing.chooseX(all);
    const pricing = billing.pricing(x);
    const packs = billing.packs(true).map((p) => ({ ...p,
      margin_direct: billing.packMargin(p, x, 0), margin_store: billing.packMargin(p, x, pricing.f) }));
    return { days, period: m, all_time: all, x_measured: all.cost_per_min_usd, x_source, x_min_minutes: billing.num('x_min_minutes'),
      price_per_min: billing.rate(),
      pricing, packs, daily: daily(Math.min(days, 90)) };
  }

  /**
   * Quản trị tạo tài khoản: đã xác minh sẵn, không cần nằm trong danh sách email được đăng ký, cộng [minutes] phút.
   * Không nhận dùng thử nữa (đánh dấu email đã dùng thử). Mật khẩu để trống thì tạo ngẫu nhiên và trả về MỘT lần.
   */
  async function createUser(b) {
    const username = String(b.username ?? '').trim().toLowerCase();
    const email = String(b.email ?? '').trim().toLowerCase();
    if (!USERNAME_RE.test(username) || username.includes('..')) throw new HttpError(400, 'invalid_username');
    if (!EMAIL_RE.test(email)) throw new HttpError(400, 'invalid_email');
    let password = String(b.password ?? '');
    const generated = !password;
    if (generated) password = randomBytes(9).toString('base64url');
    if (password.length < 8) throw new HttpError(400, 'password_too_short');
    const usd = Number(b.usd ?? 0);
    if (!Number.isFinite(usd) || usd < 0 || usd > 100000) throw new HttpError(400, 'invalid_number');
    if (b.pack_id && !db.prepare('SELECT 1 FROM packs WHERE id = ?').get(b.pack_id)) throw new HttpError(400, 'invalid_pack');
    const existing = db.prepare('SELECT * FROM users WHERE email = ?').get(email);
    if (existing && existing.password_hash) throw new HttpError(409, 'email_taken');
    const byName = db.prepare('SELECT id FROM users WHERE username = ?').get(username);
    if (byName && byName.id !== existing?.id) throw new HttpError(409, 'username_taken');
    const ph = await hashPassword(password);
    let id;
    if (existing) {
      db.prepare("UPDATE users SET username = ?, password_hash = ?, verified = 1, status = 'active' WHERE id = ?").run(username, ph, existing.id);
      id = existing.id;
    } else {
      id = Number(db.prepare('INSERT INTO users(email, username, password_hash, verified, created_at) VALUES (?,?,?,1,?)')
        .run(email, username, ph, now()).lastInsertRowid);
    }
    billing.markTrialUsed(email);
    if (b.pack_id) topup(id, b.pack_id, b.note);
    if (usd > 0) billing.add(id, 'grant', usd, { note: String(b.note ?? '').slice(0, 200) || 'tạo bởi quản trị', actor: 'admin' });
    log(`admin.create user=${id} pack=${b.pack_id ?? '-'} $${usd}`);
    return { ...user(id), password: generated ? password : null };
  }

  /** Quản trị nạp một gói cho người dùng (khách trả ngoài hệ thống): đơn 'admin' đã trả, ví nhận credit_usd của gói. */
  function topup(userId, packId, note) {
    const u = db.prepare('SELECT * FROM users WHERE id = ?').get(userId);
    if (!u) throw new HttpError(404, 'not_found');
    const o = billing.createOrder(u, String(packId ?? ''), 'admin');
    if (!o) throw new HttpError(400, 'invalid_pack');
    billing.markPaid(o.id, 'admin', String(note ?? '').slice(0, 200) || null);
    log(`admin.topup user=${userId} ${o.pack_id} $${o.amount_usd} -> $${o.credit_usd}`);
    return o;
  }

  function orders(status) {
    const where = status && status !== 'all' ? 'WHERE o.status = ?' : '';
    return db.prepare(`SELECT o.*, u.email, u.username FROM orders o LEFT JOIN users u ON u.id = o.user_id ${where}
      ORDER BY o.id DESC LIMIT 300`).all(...(where ? [status] : []));
  }

  const int = (v, min, max) => {
    const n = Math.round(Number(v));
    if (!Number.isFinite(n) || n < min || n > max) throw new HttpError(400, 'invalid_number');
    return n;
  };

  function savePack(b) {
    const id = String(b.id ?? '').trim();
    if (!/^[a-z0-9_]{1,24}$/.test(id)) throw new HttpError(400, 'invalid_id');
    const usd2 = (v) => {
      const n = Math.round(Number(v) * 100) / 100;
      if (!Number.isFinite(n) || n < 0 || n > 10000) throw new HttpError(400, 'invalid_number');
      return n;
    };
    const price = usd2(b.price_usd);
    const credit = b.credit_usd == null || b.credit_usd === '' ? price : usd2(b.credit_usd);
    const minutes = Math.max(1, Math.round(credit / (billing.rate() || 1)));
    db.prepare(`INSERT INTO packs(id, minutes, price_vnd, price_usd, credit_usd, active, sort, play_product_id) VALUES (?,?,0,?,?,?,?,?)
      ON CONFLICT(id) DO UPDATE SET minutes=excluded.minutes, price_usd=excluded.price_usd, credit_usd=excluded.credit_usd,
      active=excluded.active, sort=excluded.sort, play_product_id=excluded.play_product_id`).run(
      id, minutes, price, credit, b.active ? 1 : 0, int(b.sort ?? 0, 0, 999),
      b.play_product_id ? String(b.play_product_id).slice(0, 100) : null);
    log(`admin.pack ${id}`);
    return { ok: true };
  }

  const SETTING_KEYS = ['price_per_min', 'trial_usd', 'usd_vnd', 'price_x', 'x_min_minutes', 'price_h', 'price_l', 'price_v', 'price_f', 'price_r', 'price_m',
    'bank_name', 'bank_bin', 'bank_account', 'bank_holder', 'allowed_emails'];

  function getSettings() {
    return { values: Object.fromEntries(SETTING_KEYS.map((k) => [k, billing.get(k)])), env_allowed: cfg.allowedEmails, pay: payStatus() };
  }

  function saveSettings(b) {
    for (const k of SETTING_KEYS) if (b[k] !== undefined) billing.set(k, String(b[k]).slice(0, 2000).trim());
    log('admin.settings');
    return getSettings();
  }

  async function handle(method, path, req, body, ip, query) {
    if (method === 'POST' && req.headers['x-admin'] !== '1') throw new HttpError(403, 'forbidden');
    if (method === 'POST' && path === '/admin/api/login') {
      checkPassword(body.password, ip);
      const token = randomBytes(32).toString('base64url');
      db.prepare('DELETE FROM admin_sessions WHERE expires_at < ?').run(now());
      db.prepare('INSERT INTO admin_sessions(token_hash, expires_at) VALUES (?,?)').run(hash(token), now() + SESSION_TTL);
      log(`admin.login ip=${ip}`);
      return { status: 200, body: { ok: true }, headers: { 'set-cookie': cookie(token, SESSION_TTL) } };
    }
    if (method === 'POST' && path === '/admin/api/logout') {
      const m = /(?:^|;\s*)xpa=([A-Za-z0-9_-]+)/.exec(req.headers.cookie ?? '');
      if (m) db.prepare('DELETE FROM admin_sessions WHERE token_hash = ?').run(hash(m[1]));
      return { status: 200, body: { ok: true }, headers: { 'set-cookie': cookie('', 0) } };
    }
    const who = session(req);
    if (!who) throw new HttpError(webUser(req) ? 403 : 401, webUser(req) ? 'not_admin' : 'unauthorized');
    if (method === 'GET' && path === '/admin/api/whoami') {
      return ok(who.via === 'account' ? { via: 'account', email: who.user.email, username: who.user.username } : { via: 'password' });
    }

    const days = int(query.get('days') ?? 30, 1, 3650);
    let m;
    if (method === 'GET' && path === '/admin/api/overview') return ok(overview(days));
    if (method === 'GET' && path === '/admin/api/users') return ok({ users: users(query.get('q')), packs: billing.packs(true) });
    if (method === 'GET' && (m = /^\/admin\/api\/users\/(\d+)$/.exec(path))) return ok(user(Number(m[1])));
    if (method === 'POST' && path === '/admin/api/users') return ok(await createUser(body));
    if (method === 'POST' && (m = /^\/admin\/api\/users\/(\d+)\/topup$/.exec(path))) {
      topup(Number(m[1]), body.pack_id, body.note);
      return ok(user(Number(m[1])));
    }
    if (method === 'POST' && (m = /^\/admin\/api\/users\/(\d+)\/grant$/.exec(path))) {
      const id = Number(m[1]);
      if (!db.prepare('SELECT 1 FROM users WHERE id = ?').get(id)) throw new HttpError(404, 'not_found');
      const usd = Math.round(Number(body.usd) * 1e6) / 1e6;
      if (!Number.isFinite(usd) || usd === 0 || Math.abs(usd) > 100000) throw new HttpError(400, 'invalid_number');
      billing.add(id, usd > 0 ? 'grant' : 'adjust', usd, { note: String(body.note ?? '').slice(0, 200) || null, actor: 'admin' });
      log(`admin.grant user=${id} $${usd}`);
      return ok(user(id));
    }
    if (method === 'POST' && (m = /^\/admin\/api\/users\/(\d+)\/status$/.exec(path))) {
      const st = body.status === 'blocked' ? 'blocked' : 'active';
      const u = db.prepare('SELECT * FROM users WHERE id = ?').get(Number(m[1]));
      if (!u) throw new HttpError(404, 'not_found');
      db.prepare('UPDATE users SET status = ? WHERE id = ?').run(st, u.id);
      // Duyệt tài khoản chờ: tặng phút dùng thử (mỗi email một lần).
      if (u.status === 'pending' && st === 'active' && billing.grantTrial(u)) log(`trial ${u.email} (approved)`);
      log(`admin.status user=${m[1]} ${u.status} -> ${st}`);
      return ok(user(Number(m[1])));
    }
    if (method === 'POST' && (m = /^\/admin\/api\/users\/(\d+)\/role$/.exec(path))) {
      const role = body.role === 'admin' ? 'admin' : 'user';
      const id = Number(m[1]);
      if (who.via === 'account' && who.user.id === id && role !== 'admin') throw new HttpError(400, 'cannot_demote_self');
      db.prepare('UPDATE users SET role = ? WHERE id = ?').run(role, id);
      log(`admin.role user=${id} ${role}`);
      return ok(user(id));
    }
    if (method === 'POST' && (m = /^\/admin\/api\/users\/(\d+)\/revoke$/.exec(path))) {
      db.prepare('UPDATE devices SET revoked = 1 WHERE user_id = ?').run(Number(m[1]));
      log(`admin.revoke user=${m[1]}`);
      return ok(user(Number(m[1])));
    }
    if (method === 'GET' && path === '/admin/api/orders') return ok({ orders: orders(query.get('status')) });
    if (method === 'POST' && (m = /^\/admin\/api\/orders\/(\d+)\/(paid|cancel)$/.exec(path))) {
      const done = m[2] === 'paid' ? billing.markPaid(Number(m[1]), 'admin', body.note ? String(body.note).slice(0, 200) : null)
        : billing.cancelOrder(Number(m[1]));
      if (!done) throw new HttpError(409, 'order_not_pending');
      log(`admin.order ${m[1]} ${m[2]}`);
      return ok({ ok: true });
    }
    if (method === 'GET' && path === '/admin/api/packs') return ok({ packs: billing.packs(true) });
    if (method === 'POST' && path === '/admin/api/packs') return ok(savePack(body));
    if (method === 'GET' && path === '/admin/api/settings') return ok(getSettings());
    if (method === 'POST' && path === '/admin/api/settings') return ok(saveSettings(body));
    throw new HttpError(404, 'not_found');
  }

  return { handle };
}

const ok = (body) => ({ status: 200, body });
