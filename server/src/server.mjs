import { createServer } from 'node:http';
import { readFileSync } from 'node:fs';
import { openDb } from './db.mjs';
import { makeMailer, mailMode } from './mail.mjs';
import { createApp, HttpError } from './app.mjs';
import { createAdmin } from './adminApi.mjs';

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
};

const HOME = readFileSync(new URL('./home.html', import.meta.url));
const ADMIN = readFileSync(new URL('./admin.html', import.meta.url));

const db = openDb(env.DB_PATH || '/data/expanda.db');
const app = createApp({ db, cfg, sendCode: makeMailer(cfg, log), log });
const admin = createAdmin({ db, cfg, billing: app.billing, log });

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
      res.writeHead(200, { 'content-type': 'text/html; charset=utf-8', 'cache-control': 'public, max-age=300' });
      return res.end(HOME);
    }
    if (req.method === 'GET' && (path === '/admin' || path === '/admin/')) {
      res.writeHead(200, { 'content-type': 'text/html; charset=utf-8', 'cache-control': 'no-store',
        'x-frame-options': 'DENY', 'referrer-policy': 'no-referrer', 'x-robots-tag': 'noindex',
        'content-security-policy': "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; " +
          "img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'" });
      return res.end(ADMIN);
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
