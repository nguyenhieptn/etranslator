import { createServer } from 'node:http';
import { readFileSync } from 'node:fs';
import { openDb } from './db.mjs';
import { makeMailer, mailMode } from './mail.mjs';
import { createApp, HttpError } from './app.mjs';
import { createAdmin } from './adminApi.mjs';
import { createWeb } from './web.mjs';

const env = process.env;
const log = (m) => console.log(new Date().toISOString(), m);
const need = (k) => { if (!env[k]) { console.error(`Thiếu biến môi trường ${k}`); process.exit(1); } return env[k]; };

const host = env.DASHSCOPE_HOST || 'dashscope-intl.aliyuncs.com';
const cfg = {
  secret: need('SERVER_SECRET'),
  dashscopeKey: need('DASHSCOPE_API_KEY'),
  dashscopeHost: host,
  realtimeUrl: env.REALTIME_URL || `wss://${host}/api-ws/v1/realtime`,
  model: env.QWEN_MODEL || 'qwen3.8-livetranslate-flash-realtime',
  tokenTtl: Number(env.TOKEN_TTL || 300),
  keysPerUserHour: Number(env.KEYS_PER_USER_HOUR || 60),
  keysPerDayGlobal: Number(env.KEYS_PER_DAY_GLOBAL || 2000),
  allowedEmails: (env.ALLOWED_EMAILS || '').split(',').map((s) => s.trim().toLowerCase()).filter(Boolean),
  smtpUrl: env.SMTP_URL || '',
  mailFrom: env.MAIL_FROM || 'expanda <noreply@expsolution.io>',
  dkimKeyPath: env.DKIM_KEY_PATH || '',
  dkimDomain: env.DKIM_DOMAIN || 'expsolution.io',
  dkimSelector: env.DKIM_SELECTOR || 'dkim',
  ehloName: env.EHLO_NAME || 'mail.expsolution.io',
  adminPassword: env.ADMIN_PASSWORD || '',
  // Email được đặt quyền quản trị khi máy chủ khởi động (thêm/bớt quản trị khác trong /admin > Người dùng).
  adminEmails: (env.ADMIN_EMAILS || '').split(',').map((s) => s.trim().toLowerCase()).filter(Boolean),
  // Thanh toán tự động (pay.mjs). Trống = tắt: chuyển khoản thì quản trị xác nhận tay, app ẩn nút Google Play.
  sepayKey: env.SEPAY_API_KEY || '',
  playSaPath: env.PLAY_SA_PATH || '',          // file JSON service account có quyền "Quản lý đơn hàng" trên Play Console
  playPackage: env.PLAY_PACKAGE || 'app.etranslator',
  // Client ID OAuth của "Đăng nhập bằng Google" (Web: dùng cho Android; iOS). Không phải bí mật; không dùng client secret.
  googleClientIds: (env.GOOGLE_CLIENT_IDS || '462010840994-l253li616o7i828s5p48tq9n9p93geid.apps.googleusercontent.com,' +
    '462010840994-ech5gj3cbponq774f3cisuibtqlsn6bs.apps.googleusercontent.com')
    .split(',').map((s) => s.trim()).filter(Boolean),
};

const HOME = readFileSync(new URL('./home.html', import.meta.url));
const ADMIN = readFileSync(new URL('./admin.html', import.meta.url));
const PRIVACY = readFileSync(new URL('./privacy.html', import.meta.url));

const db = openDb(env.DB_PATH || '/data/expanda.db');
const app = createApp({ db, cfg, sendCode: makeMailer(cfg, log), log });
const web = createWeb({ db, cfg, app, log });
const admin = createAdmin({ db, cfg, billing: app.billing, log, webUser: web.user, ledgerSummary: app.ledgerSummary,
  payStatus: () => ({ sepay: app.pay.sepayEnabled(), play: app.pay.playEnabled() }) });
for (const e of cfg.adminEmails) {
  if (db.prepare("UPDATE users SET role = 'admin' WHERE email = ? AND role != 'admin'").run(e).changes) log(`admin role -> ${e}`);
}

const server = createServer(async (req, res) => {
  const send = (status, body, headers = {}) => {
    res.writeHead(status, { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store', ...headers });
    res.end(JSON.stringify(body));
  };
  try {
    const ip = req.headers['cf-connecting-ip'] || req.headers['x-real-ip'] || req.socket.remoteAddress || '?';
    let body = {};
    if (req.method === 'POST') {
      let raw = '';
      for await (const chunk of req) { raw += chunk; if (raw.length > 16_384) throw new HttpError(413, 'too_large'); }
      if (raw) { try { body = JSON.parse(raw); } catch { throw new HttpError(400, 'invalid_json'); } }
      if (typeof body !== 'object' || body === null) throw new HttpError(400, 'invalid_json');
    }
    const url = new URL(req.url, 'http://x');
    const path = url.pathname;
    if (req.method === 'GET' && path === '/') {
      // Trang chủ có đăng nhập (Google Identity Services cần referrer và khung/kịch bản của accounts.google.com).
      res.writeHead(200, { 'content-type': 'text/html; charset=utf-8', 'cache-control': 'no-cache',
        'x-frame-options': 'DENY', 'referrer-policy': 'strict-origin-when-cross-origin',
        'content-security-policy': "default-src 'self'; script-src 'self' 'unsafe-inline' https://accounts.google.com/gsi/client; " +
          "style-src 'self' 'unsafe-inline' https://accounts.google.com/gsi/style; frame-src https://accounts.google.com/gsi/; " +
          "connect-src 'self' https://accounts.google.com/gsi/; img-src 'self' data:; frame-ancestors 'none'; base-uri 'none'" });
      return res.end(HOME);
    }
    if (req.method === 'GET' && path === '/privacy') {
      res.writeHead(200, { 'content-type': 'text/html; charset=utf-8', 'cache-control': 'public, max-age=3600' });
      return res.end(PRIVACY);
    }
    if (req.method === 'GET' && (path === '/admin' || path === '/admin/')) {
      res.writeHead(200, { 'content-type': 'text/html; charset=utf-8', 'cache-control': 'no-store',
        'x-frame-options': 'DENY', 'referrer-policy': 'no-referrer', 'x-robots-tag': 'noindex',
        'content-security-policy': "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; " +
          "img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'" });
      return res.end(ADMIN);
    }
    if (path.startsWith('/web/api/')) {
      const r = await web.handle(req.method, path, req, body, ip);
      return send(r.status, r.body, r.headers);
    }
    if (path.startsWith('/admin/api/')) {
      const r = await admin.handle(req.method, path, req, body, ip, url.searchParams);
      return send(r.status, r.body, r.headers);
    }
    const r = await app.handle(req.method, path, req, body, ip);
    send(r.status, r.body);
  } catch (e) {
    if (e instanceof HttpError) return send(e.status, { error: e.code, ...e.extra });
    log(`lỗi: ${e.stack}`);
    send(500, { error: 'internal' });
  }
});

const port = Number(env.PORT || 8080);
server.listen(port, () => log(`expanda token server :${port}, model=${cfg.model}, ttl=${cfg.tokenTtl}s, ` +
  `mail=${mailMode(cfg)}, allowed=${cfg.allowedEmails.join(',') || '(không ai)'}`));
