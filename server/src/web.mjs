// Đăng nhập trên trang web (https://expanda.expsolution.io): cùng tài khoản với app, bằng tên/email + mật khẩu hoặc
// Google (Google Identity Services, client Web). Phiên là cookie HttpOnly 'xps' (Path=/, SameSite=Strict, 30 ngày),
// không tạo token thiết bị. Tài khoản role 'admin' dùng phiên này để vào /admin (adminApi.mjs).
// Mọi POST phải có header x-web: 1.
//   POST /web/api/login  {login, password}   POST /web/api/google {credential}   POST /web/api/logout
//   GET  /web/api/me -> {email, username, status, role, balance_usd, balance_seconds, price_per_min} | 401
import { createHash, randomBytes } from 'node:crypto';
import { HttpError } from './app.mjs';

const now = () => Math.floor(Date.now() / 1000);
const TTL = 30 * 86400;

export function createWeb({ db, cfg, app, log = console.log }) {
  const hash = (s) => createHash('sha256').update(cfg.secret).update('\0web\0').update(s).digest('hex');
  const cookie = (v, age) => `xps=${v}; Path=/; HttpOnly; Secure; SameSite=Strict; Max-Age=${age}`;

  /** Người dùng của phiên web trong request (hoặc null). */
  function user(req) {
    const m = /(?:^|;\s*)xps=([A-Za-z0-9_-]+)/.exec(req.headers.cookie ?? '');
    if (!m) return null;
    const row = db.prepare(`SELECT u.* FROM web_sessions s JOIN users u ON u.id = s.user_id
      WHERE s.token_hash = ? AND s.expires_at > ?`).get(hash(m[1]), now());
    return row && row.status !== 'blocked' ? row : null;
  }

  function start(u, how) {
    const token = randomBytes(32).toString('base64url');
    db.prepare('DELETE FROM web_sessions WHERE expires_at < ?').run(now());
    db.prepare('INSERT INTO web_sessions(token_hash, user_id, expires_at) VALUES (?,?,?)').run(hash(token), u.id, now() + TTL);
    log(`web.login ${u.email} (${how})${u.role === 'admin' ? ' admin' : ''}`);
    return { status: 200, body: me(u), headers: { 'set-cookie': cookie(token, TTL) } };
  }

  const me = (u) => ({ email: u.email, username: u.username ?? null, status: u.status, role: u.role,
    balance_usd: app.billing.balance(u.id), balance_seconds: app.billing.balanceSeconds(u.id),
    price_per_min: app.billing.rate() });

  async function handle(method, path, req, body, ip) {
    if (method === 'POST' && req.headers['x-web'] !== '1') throw new HttpError(403, 'forbidden');
    if (method === 'POST' && path === '/web/api/login') return start(await app.checkLogin(body, ip), 'password');
    if (method === 'POST' && path === '/web/api/google') return start(await app.googleUser({ id_token: body.credential }, ip), 'google');
    if (method === 'POST' && path === '/web/api/logout') {
      const m = /(?:^|;\s*)xps=([A-Za-z0-9_-]+)/.exec(req.headers.cookie ?? '');
      if (m) db.prepare('DELETE FROM web_sessions WHERE token_hash = ?').run(hash(m[1]));
      return { status: 200, body: { ok: true }, headers: { 'set-cookie': cookie('', 0) } };
    }
    if (method === 'GET' && path === '/web/api/me') {
      const u = user(req);
      if (!u) throw new HttpError(401, 'unauthorized');
      return { status: 200, body: me(u) };
    }
    throw new HttpError(404, 'not_found');
  }

  return { handle, user };
}
