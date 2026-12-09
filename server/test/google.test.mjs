import { test } from 'node:test';
import assert from 'node:assert/strict';
import { generateKeyPairSync, sign } from 'node:crypto';
import { openDb } from '../src/db.mjs';
import { createApp, HttpError } from '../src/app.mjs';
import { createGoogleVerifier } from '../src/google.mjs';

const AUD = 'web.apps.googleusercontent.com';
const { publicKey, privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
const jwk = { ...publicKey.export({ format: 'jwk' }), kid: 'k1', alg: 'RS256', use: 'sig' };
const t = Math.floor(Date.now() / 1000);

function jwt(claims, kid = 'k1', key = privateKey) {
  const enc = (o) => Buffer.from(JSON.stringify(o)).toString('base64url');
  const head = enc({ alg: 'RS256', kid, typ: 'JWT' }) + '.' + enc(claims);
  return head + '.' + sign('RSA-SHA256', Buffer.from(head), key).toString('base64url');
}
const good = (over = {}) => ({ iss: 'https://accounts.google.com', aud: AUD, sub: '123', email: 'Ann@Gmail.com',
  email_verified: true, iat: t, exp: t + 3600, ...over });
let fetches = 0;
const fetchFn = async () => { fetches++; return { ok: true, json: async () => ({ keys: [jwk] }) }; };
const rejects = (p, code) => assert.rejects(p, (e) => e instanceof HttpError && e.code === code);

test('Google: token hợp lệ; sai aud, hết hạn, sai chữ ký, email chưa xác minh bị từ chối', async () => {
  const v = createGoogleVerifier({ clientIds: [AUD], fetchFn });
  assert.equal((await v(jwt(good()))).email, 'ann@gmail.com');
  await rejects(v(jwt(good({ aud: 'other' }))), 'invalid_google_token');
  await rejects(v(jwt(good({ exp: t - 3600 }))), 'invalid_google_token');
  await rejects(v(jwt(good({ iss: 'evil.com' }))), 'invalid_google_token');
  const other = generateKeyPairSync('rsa', { modulusLength: 2048 }).privateKey;
  await rejects(v(jwt(good(), 'k1', other)), 'invalid_google_token');
  await rejects(v(jwt(good(), 'nope')), 'invalid_google_token');
  await rejects(v(jwt(good({ email_verified: false }))), 'email_not_verified_google');
  await rejects(v('abc'), 'invalid_google_token');
  assert.ok(fetches <= 3); // khóa được giữ, chỉ tải lại khi gặp kid lạ
});

test('Google: tạo tài khoản mới có tên + dùng thử; email đã có thì vào đúng tài khoản đó', async () => {
  const db = openDb(':memory:');
  const cfg = { secret: 's', allowedEmails: ['*'] };
  const app = createApp({ db, cfg, sendCode: async () => {}, log: () => {},
    verifyGoogle: async (tok) => ({ email: tok, sub: 'x', name: null }) });
  const call = (body) => app.handle('POST', '/v1/auth/google', { headers: {} }, body, '1.1.1.1');
  const r1 = (await call({ id_token: 'ann.le@gmail.com', device: 'iPhone' })).body;
  assert.equal(r1.username, 'ann.le');
  assert.ok(r1.access_token.startsWith('xp_'));
  const bal = db.prepare("SELECT SUM(credit_micro) / 1e6 s FROM ledger WHERE user_id = (SELECT id FROM users WHERE email='ann.le@gmail.com')").get().s;
  assert.equal(bal, 0.66);
  const r2 = (await call({ id_token: 'ann.le@gmail.com' })).body;
  assert.equal(r2.username, 'ann.le');
  assert.equal(db.prepare("SELECT COUNT(*) n FROM users").get().n, 1);
  // tên trùng: tự thêm số
  db.prepare("INSERT INTO users(email, username, verified, created_at) VALUES ('b@x.io','bob',1,0)").run();
  const r3 = (await call({ id_token: 'bob@gmail.com' })).body;
  assert.match(r3.username, /^bob\d{4}$/);
});

test('Google: email ngoài danh sách duyệt sẵn thì tạo tài khoản chờ duyệt, chưa có phút', async () => {
  const db = openDb(':memory:');
  const app = createApp({ db, cfg: { secret: 's', allowedEmails: ['a@x.io'] }, sendCode: async () => {}, log: () => {},
    verifyGoogle: async (tok) => ({ email: tok, sub: 'x' }) });
  const r = (await app.handle('POST', '/v1/auth/google', { headers: {} }, { id_token: 'z@gmail.com' }, '1')).body;
  assert.equal(r.status, 'pending');
  assert.equal(app.billing.balance(db.prepare("SELECT id FROM users WHERE email='z@gmail.com'").get().id), 0);
});
