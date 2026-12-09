import { test } from 'node:test';
import assert from 'node:assert/strict';
import { openDb } from '../src/db.mjs';
import { createApp, HttpError } from '../src/app.mjs';
import { createAdmin } from '../src/adminApi.mjs';
import { createWeb } from '../src/web.mjs';
import { hashPassword } from '../src/password.mjs';

const rejects = (p, code) => assert.rejects(p, (e) => e instanceof HttpError && e.code === code);

async function setup() {
  const db = openDb(':memory:');
  const cfg = { secret: 's', allowedEmails: ['*'], adminPassword: '' };
  const app = createApp({ db, cfg, sendCode: async () => {}, log: () => {},
    verifyGoogle: async (t) => ({ email: t, sub: 'x' }) });
  const web = createWeb({ db, cfg, app, log: () => {} });
  const admin = createAdmin({ db, cfg, billing: app.billing, log: () => {}, webUser: web.user, ledgerSummary: app.ledgerSummary });
  const ph = await hashPassword('matkhau123');
  db.prepare("INSERT INTO users(email, username, password_hash, verified, role, created_at) VALUES ('boss@x.io','boss',?,1,'admin',0)").run(ph);
  db.prepare("INSERT INTO users(email, username, password_hash, verified, created_at) VALUES ('khach@x.io','khach',?,1,0)").run(ph);
  const W = (m, p, body = {}, headers = {}) => web.handle(m, p, { headers }, body, '1.1.1.1');
  const A = (m, p, body = {}, headers = {}) => admin.handle(m, p, { headers }, body, '1.1.1.1', new URLSearchParams());
  const cookieOf = (r) => r.headers['set-cookie'].split(';')[0];
  return { db, W, A, cookieOf };
}

test('web: đăng nhập mật khẩu; quản trị vào được /admin, người thường bị 403 not_admin; chưa đăng nhập 401', async () => {
  const { W, A, cookieOf } = await setup();
  await rejects(W('POST', '/web/api/login', { login: 'boss', password: 'matkhau123' }), 'forbidden'); // thiếu x-web
  await rejects(W('POST', '/web/api/login', { login: 'boss', password: 'sai' }, { 'x-web': '1' }), 'invalid_credentials');
  const boss = await W('POST', '/web/api/login', { login: 'boss', password: 'matkhau123' }, { 'x-web': '1' });
  assert.equal(boss.body.role, 'admin');
  const bc = cookieOf(boss);
  assert.match(boss.headers['set-cookie'], /HttpOnly; Secure; SameSite=Strict/);
  assert.equal((await W('GET', '/web/api/me', {}, { cookie: bc })).body.email, 'boss@x.io');
  assert.equal((await A('GET', '/admin/api/whoami', {}, { cookie: bc })).body.via, 'account');
  assert.ok((await A('GET', '/admin/api/overview', {}, { cookie: bc })).body.period);

  const k = await W('POST', '/web/api/login', { login: 'khach@x.io', password: 'matkhau123' }, { 'x-web': '1' });
  await rejects(A('GET', '/admin/api/overview', {}, { cookie: cookieOf(k) }), 'not_admin');
  await rejects(A('GET', '/admin/api/overview'), 'unauthorized');

  // quản trị cấp quyền cho người khác; không tự bỏ quyền của mình
  const users = (await A('GET', '/admin/api/users', {}, { cookie: bc })).body.users;
  const kid = users.find((u) => u.email === 'khach@x.io').id;
  const bid = users.find((u) => u.email === 'boss@x.io').id;
  await A('POST', `/admin/api/users/${kid}/role`, { role: 'admin' }, { cookie: bc, 'x-admin': '1' });
  assert.ok((await A('GET', '/admin/api/overview', {}, { cookie: cookieOf(k) })).body.period);
  await rejects(A('POST', `/admin/api/users/${bid}/role`, { role: 'user' }, { cookie: bc, 'x-admin': '1' }), 'cannot_demote_self');

  // đăng xuất thì phiên hết hiệu lực; tài khoản bị khóa thì phiên cũ không dùng được
  await W('POST', '/web/api/logout', {}, { cookie: bc, 'x-web': '1' });
  await rejects(W('GET', '/web/api/me', {}, { cookie: bc }), 'unauthorized');
});

test('web: Google tạo tài khoản chờ duyệt (không phải quản trị)', async () => {
  const { db, W, A, cookieOf } = await setup();
  db.prepare("INSERT INTO settings(key, value) VALUES ('allowed_emails', 'boss@x.io')").run();
  const r = await W('POST', '/web/api/google', { credential: 'moi@gmail.com' }, { 'x-web': '1' });
  assert.equal(r.body.status, 'pending');
  assert.equal(r.body.role, 'user');
  await rejects(A('GET', '/admin/api/overview', {}, { cookie: cookieOf(r) }), 'not_admin');
});
