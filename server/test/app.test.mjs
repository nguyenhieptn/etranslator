import { test } from 'node:test';
import assert from 'node:assert/strict';
import { openDb } from '../src/db.mjs';
import { createApp, HttpError } from '../src/app.mjs';

function setup(over = {}) {
  const db = openDb(':memory:');
  const sent = [];
  const calls = [];
  const cfg = { secret: 's', dashscopeKey: 'sk-root', dashscopeHost: 'h', realtimeUrl: 'wss://h/x', model: 'm',
    tokenTtl: 300, keysPerUserHour: 2, keysPerDayGlobal: 100, allowedEmails: ['a@x.io', '@team.io'], ...over };
  const fetchFn = async (url, init) => { calls.push({ url, init });
    return { ok: true, status: 200, json: async () => ({ token: 'st-abc', expires_at: Math.floor(Date.now()/1000) + 300 }) }; };
  const app = createApp({ db, cfg, sendCode: async (e, c) => sent.push({ e, c }), fetchFn, log: () => {} });
  const req = (token) => ({ headers: token ? { authorization: `Bearer ${token}` } : {} });
  const call = (m, p, body = {}, token, ip = '1.1.1.1') => app.handle(m, p, req(token), body, ip);
  return { db, app, sent, calls, call };
}
const rejects = (p, code) => assert.rejects(p, (e) => e instanceof HttpError && e.code === code);

async function login(s, email = 'A@x.io') {
  await s.call('POST', '/v1/auth/start', { email });
  const code = s.sent.at(-1).c;
  return (await s.call('POST', '/v1/auth/verify', { email, code, device: 'S25' })).body.access_token;
}

test('đăng nhập rồi lấy key tạm; key gốc chỉ gửi cho Alibaba', async () => {
  const s = setup();
  const tok = await login(s);
  assert.match(tok, /^xp_/);
  const r = (await s.call('POST', '/v1/qwen/token', {}, tok)).body;
  assert.equal(r.token, 'st-abc');
  assert.equal(r.url, 'wss://h/x');
  assert.equal(s.calls[0].url, 'https://h/api/v1/tokens?expire_in_seconds=300');
  assert.equal(s.calls[0].init.headers.Authorization, 'Bearer sk-root');
  assert.ok(!JSON.stringify(r).includes('sk-root'));
});

test('email ngoài danh sách bị từ chối; tên miền @team.io được', async () => {
  const s = setup();
  await rejects(s.call('POST', '/v1/auth/start', { email: 'b@x.io' }), 'email_not_allowed');
  await s.call('POST', '/v1/auth/start', { email: 'c@team.io' });
});

test('mã sai 5 lần thì hết hiệu lực; không gửi lại trong 60 s', async () => {
  const s = setup();
  await s.call('POST', '/v1/auth/start', { email: 'a@x.io' });
  const good = s.sent[0].c, bad = good === '000000' ? '111111' : '000000';
  for (let i = 0; i < 5; i++) await rejects(s.call('POST', '/v1/auth/verify', { email: 'a@x.io', code: bad }), 'code_invalid');
  await rejects(s.call('POST', '/v1/auth/verify', { email: 'a@x.io', code: good }), 'code_expired');
  await rejects(s.call('POST', '/v1/auth/start', { email: 'a@x.io' }), 'wait_before_resend');
});

test('không có token, token lạ, tài khoản bị khóa, thiết bị bị thu hồi', async () => {
  const s = setup();
  await rejects(s.call('POST', '/v1/qwen/token', {}), 'unauthorized');
  await rejects(s.call('POST', '/v1/qwen/token', {}, 'xp_bad'), 'unauthorized');
  const tok = await login(s);
  s.db.prepare("UPDATE users SET status='blocked'").run();
  await rejects(s.call('POST', '/v1/qwen/token', {}, tok), 'account_blocked');
  s.db.prepare("UPDATE users SET status='active'").run();
  s.db.prepare('UPDATE devices SET revoked=1').run();
  await rejects(s.call('POST', '/v1/qwen/token', {}, tok), 'unauthorized');
});

test('giới hạn số key mỗi giờ theo người', async () => {
  const s = setup();
  const tok = await login(s);
  await s.call('POST', '/v1/qwen/token', {}, tok);
  await s.call('POST', '/v1/qwen/token', {}, tok);
  await rejects(s.call('POST', '/v1/qwen/token', {}, tok), 'user_key_limit');
});

test('Alibaba lỗi thì trả 502, không ghi lần cấp', async () => {
  const s = setup();
  const tok = await login(s);
  const db = s.db;
  const app = createApp({ db, cfg: { secret: 's', dashscopeKey: 'k', dashscopeHost: 'h', tokenTtl: 300, keysPerUserHour: 9,
    keysPerDayGlobal: 9, allowedEmails: ['*'] }, sendCode: async () => {}, log: () => {},
    fetchFn: async () => ({ ok: false, status: 401, json: async () => ({ code: 'InvalidApiKey' }) }) });
  await rejects(app.handle('POST', '/v1/qwen/token', { headers: { authorization: `Bearer ${tok}` } }, {}, 'ip'), 'upstream_error');
  assert.equal(db.prepare('SELECT COUNT(*) n FROM key_issues').get().n, 0);
});

test('báo mức dùng: gửi trùng session_id chỉ ghi một lần', async () => {
  const s = setup();
  const tok = await login(s);
  const u = { session_id: 'abc', direction: 'them', audio_seconds_sent: 12.5, input_audio_tokens: 88 };
  await s.call('POST', '/v1/usage', u, tok);
  await s.call('POST', '/v1/usage', u, tok);
  assert.equal(s.db.prepare('SELECT COUNT(*) n FROM usage').get().n, 1);
  assert.equal((await s.call('GET', '/v1/me', {}, tok)).body.last_24h.audio_seconds, 12.5);
});

test('gửi mail lỗi thì trả mail_failed và cho gửi lại ngay', async () => {
  const db = openDb(':memory:');
  let fail = true;
  const app = createApp({ db, cfg: { secret: 's', allowedEmails: ['*'] }, log: () => {},
    sendCode: async () => { if (fail) throw new Error('smtp down'); } });
  const start = () => app.handle('POST', '/v1/auth/start', { headers: {} }, { email: 'a@x.io' }, 'ip');
  await rejects(start(), 'mail_failed');
  fail = false;
  await start();
});

// --- tài khoản: tên đăng nhập + mật khẩu ---
async function register(s, over = {}) {
  const b = { username: 'Hiep_01', email: 'a@x.io', password: 'matkhau123', ...over };
  await s.call('POST', '/v1/auth/register', b);
  return s.sent.at(-1).c;
}

test('đăng ký -> chưa xác minh thì không đăng nhập được -> xác minh -> đăng nhập bằng tên hoặc email', async () => {
  const s = setup();
  const code = await register(s);
  await rejects(s.call('POST', '/v1/auth/login', { login: 'hiep_01', password: 'matkhau123' }), 'email_not_verified');
  const v = (await s.call('POST', '/v1/auth/verify', { email: 'a@x.io', code })).body;
  assert.equal(v.username, 'hiep_01');
  const byName = (await s.call('POST', '/v1/auth/login', { login: 'HIEP_01', password: 'matkhau123', device: 'S25' })).body;
  const byMail = (await s.call('POST', '/v1/auth/login', { login: 'A@x.io', password: 'matkhau123' })).body;
  assert.match(byName.access_token, /^xp_/);
  assert.notEqual(byName.access_token, byMail.access_token);
  assert.equal((await s.call('POST', '/v1/qwen/token', {}, byName.access_token)).body.token, 'st-abc');
  const row = s.db.prepare('SELECT password_hash FROM users').get();
  assert.ok(row.password_hash.startsWith('s1$') && !row.password_hash.includes('matkhau123'));
});

test('kiểm tra dữ liệu đăng ký; trùng tên, trùng email', async () => {
  const s = setup();
  await rejects(s.call('POST', '/v1/auth/register', { username: 'ab', email: 'a@x.io', password: 'matkhau123' }), 'invalid_username');
  await rejects(s.call('POST', '/v1/auth/register', { username: 'có dấu', email: 'a@x.io', password: 'matkhau123' }), 'invalid_username');
  await rejects(s.call('POST', '/v1/auth/register', { username: 'hiep', email: 'a@x.io', password: 'ngan' }), 'password_too_short');
  const code = await register(s, { username: 'hiep' });
  await s.call('POST', '/v1/auth/verify', { email: 'a@x.io', code });
  await rejects(s.call('POST', '/v1/auth/register', { username: 'khac', email: 'a@x.io', password: 'matkhau123' }), 'email_taken');
  await rejects(s.call('POST', '/v1/auth/register', { username: 'hiep', email: 'c@team.io', password: 'matkhau123' }), 'username_taken');
});

test('sai mật khẩu 5 lần thì khóa 15 phút; không lộ tài khoản có tồn tại hay không', async () => {
  const s = setup();
  const code = await register(s);
  await s.call('POST', '/v1/auth/verify', { email: 'a@x.io', code });
  await rejects(s.call('POST', '/v1/auth/login', { login: 'khongco', password: 'x' }), 'invalid_credentials');
  for (let i = 0; i < 5; i++) await rejects(s.call('POST', '/v1/auth/login', { login: 'hiep_01', password: 'sai' }), 'invalid_credentials');
  await rejects(s.call('POST', '/v1/auth/login', { login: 'hiep_01', password: 'matkhau123' }), 'account_locked');
});

test('quên mật khẩu: mã qua email, đặt mật khẩu mới, các máy cũ bị đăng xuất', async () => {
  const s = setup();
  let code = await register(s);
  const old = (await s.call('POST', '/v1/auth/verify', { email: 'a@x.io', code })).body.access_token;
  s.db.prepare('UPDATE login_codes SET sent_at = 0').run();
  await s.call('POST', '/v1/auth/start', { email: 'a@x.io' });
  code = s.sent.at(-1).c;
  const fresh = (await s.call('POST', '/v1/auth/reset', { email: 'a@x.io', code, password: 'moi12345678' })).body.access_token;
  await rejects(s.call('GET', '/v1/me', {}, old), 'unauthorized');
  assert.equal((await s.call('GET', '/v1/me', {}, fresh)).body.username, 'hiep_01');
  await rejects(s.call('POST', '/v1/auth/login', { login: 'hiep_01', password: 'matkhau123' }), 'invalid_credentials');
  await s.call('POST', '/v1/auth/login', { login: 'hiep_01', password: 'moi12345678' });
});

test('đăng xuất thu hồi token máy này; xóa tài khoản cần đúng mật khẩu', async () => {
  const s = setup();
  const code = await register(s);
  const t1 = (await s.call('POST', '/v1/auth/verify', { email: 'a@x.io', code })).body.access_token;
  const t2 = (await s.call('POST', '/v1/auth/login', { login: 'hiep_01', password: 'matkhau123' })).body.access_token;
  await s.call('POST', '/v1/auth/logout', {}, t1);
  await rejects(s.call('GET', '/v1/me', {}, t1), 'unauthorized');
  await rejects(s.call('POST', '/v1/account/delete', { password: 'sai' }, t2), 'invalid_credentials');
  await s.call('POST', '/v1/account/delete', { password: 'matkhau123' }, t2);
  await rejects(s.call('GET', '/v1/me', {}, t2), 'unauthorized');
  assert.equal(s.db.prepare('SELECT COUNT(*) n FROM users').get().n, 0);
});

// --- tính tiền & quản trị -----------------------------------------------------
import { createAdmin } from '../src/adminApi.mjs';

test('tài khoản mới có $0,66 dùng thử; mỗi email một lần', async () => {
  const s = setup();
  const tok = await login(s);
  const b0 = (await s.call('GET', '/v1/billing', {}, tok)).body;
  assert.equal(b0.balance_usd, 0.66);
  assert.equal(b0.price_per_min, 0.066);
  assert.ok(Math.abs(b0.balance_seconds - 600) < 1e-6);
  await login(s); // đăng nhập máy thứ hai: không cộng thêm
  assert.equal((await s.call('GET', '/v1/billing', {}, tok)).body.balance_usd, 0.66);
  await s.call('POST', '/v1/account/delete', {}, tok);
  const tok2 = await login(s);
  assert.equal((await s.call('GET', '/v1/billing', {}, tok2)).body.balance_usd, 0);
  await rejects(s.call('POST', '/v1/qwen/token', {}, tok2), 'no_balance');
});

test('báo cáo cộng dồn chỉ trừ phần tăng thêm, mỗi phiên MỘT dòng sổ; hết tiền thì 402', async () => {
  const s = setup({ keysPerUserHour: 100 });
  const tok = await login(s);
  let r = await s.call('POST', '/v1/usage', { session_id: 'a', audio_seconds_sent: 200 }, tok);
  assert.equal(r.body.balance_usd, 0.44); // 0,66 − 200 s × 0,066/60
  r = await s.call('POST', '/v1/usage', { session_id: 'a', audio_seconds_sent: 250, input_audio_tokens: 1750 }, tok);
  assert.equal(r.body.balance_usd, 0.385);
  r = await s.call('POST', '/v1/usage', { session_id: 'a', audio_seconds_sent: 100 }, tok); // số cũ hơn: không hoàn
  assert.equal(r.body.balance_usd, 0.385);
  r = await s.call('POST', '/v1/usage', { session_id: 'a', audio_seconds_sent: 251 }, tok); // 1 giây = $0,0011
  assert.equal(r.body.balance_usd, 0.3839);
  assert.equal(s.db.prepare("SELECT COUNT(*) n FROM ledger WHERE kind = 'usage'").get().n, 1);
  const lg = (await s.call('GET', '/v1/billing', {}, tok)).body.ledger;
  assert.deepEqual(lg.map((l) => [l.kind, l.count]).sort(), [['trial', 1], ['usage', 1]]);
  assert.equal(lg.find((l) => l.kind === 'usage').seconds, -251);
  await s.call('POST', '/v1/usage', { session_id: 'b', audio_seconds_sent: 400 }, tok);
  assert.equal(s.db.prepare("SELECT COUNT(*) n FROM ledger WHERE kind = 'usage'").get().n, 2);
  await rejects(s.call('POST', '/v1/qwen/token', {}, tok), 'no_balance');
});

test('đơn chuyển khoản: tạo, admin xác nhận thì cộng phút một lần', async () => {
  const s = setup({ adminPassword: 'mat-khau-admin-dai' });
  const tok = await login(s);
  await rejects(s.call('POST', '/v1/billing/orders', { pack_id: 'p30' }, tok), 'payment_not_configured');
  s.app.billing.set('bank_bin', '970436'); s.app.billing.set('bank_account', '0123'); s.app.billing.set('bank_holder', 'NGUYEN A');
  const o = (await s.call('POST', '/v1/billing/orders', { pack_id: 'p30' }, tok)).body;
  assert.match(o.code, /^XP[0-9A-F]{6}$/);
  assert.equal(o.amount_usd, 1.99);
  assert.equal(o.amount_vnd, 52000); // 1,99 USD × 26.000 làm tròn lên 1.000 đ
  assert.ok(o.qr_url.includes('addInfo=' + o.code));

  const admin = createAdmin({ db: s.db, cfg: { secret: 's', adminPassword: 'mat-khau-admin-dai' }, billing: s.app.billing, log: () => {}, ledgerSummary: s.app.ledgerSummary });
  const q = new URLSearchParams();
  const A = (m, p, body = {}, headers = {}) => admin.handle(m, p, { headers }, body, '1.1.1.1', q);
  await rejects(A('GET', '/admin/api/orders'), 'unauthorized');
  await rejects(A('POST', '/admin/api/login', { password: 'mat-khau-admin-dai' }), 'forbidden'); // thiếu x-admin
  await rejects(A('POST', '/admin/api/login', { password: 'sai' }, { 'x-admin': '1' }), 'invalid_credentials');
  const lg = await A('POST', '/admin/api/login', { password: 'mat-khau-admin-dai' }, { 'x-admin': '1' });
  const cookie = lg.headers['set-cookie'].split(';')[0];
  const H = { 'x-admin': '1', cookie };
  const id = s.db.prepare('SELECT id FROM orders').get().id;
  await A('POST', `/admin/api/orders/${id}/paid`, {}, H);
  await rejects(A('POST', `/admin/api/orders/${id}/paid`, {}, H), 'order_not_pending');
  assert.equal((await s.call('GET', '/v1/billing', {}, tok)).body.balance_usd, 0.66 + 1.99);
  const ov = (await A('GET', '/admin/api/overview', {}, H)).body;
  assert.equal(ov.period.revenue_usd, 1.99);
  assert.equal(ov.daily.length, 30);
  const u = (await A('GET', '/admin/api/users', {}, H)).body.users[0];
  assert.equal(u.paid_usd, 1.99);
  await A('POST', `/admin/api/users/${u.id}/grant`, { usd: 0.0125, note: 'tặng' }, H);
  assert.equal((await s.call('GET', '/v1/billing', {}, tok)).body.balance_usd, 2.6625);
  // quản trị nạp theo gói: ví nhận tiền của gói (có thưởng), tính vào doanh thu
  await A('POST', `/admin/api/users/${u.id}/topup`, { pack_id: 'p120' }, H);
  assert.equal((await s.call('GET', '/v1/billing', {}, tok)).body.balance_usd, 2.6625 + 7.92);
  assert.equal((await A('GET', '/admin/api/overview', {}, H)).body.period.revenue_usd, 1.99 + 6.49);
  await rejects(A('POST', `/admin/api/users/${u.id}/topup`, { pack_id: 'nope' }, H), 'invalid_pack');
});

test('x đo được chỉ dùng khi đủ dữ liệu; chưa đủ thì giá sàn theo x giả định', () => {
  const s = setup();
  const b = s.app.billing;
  const few = { billed_minutes: 0.05, api_cost_usd: 0, cost_per_min_usd: 0 };
  assert.deepEqual(b.chooseX(few), { x: 0.0257, source: 'assumed' });
  const p = b.pricing(b.chooseX(few).x);
  assert.ok(p.perMinDirect > 0.042 && p.perMinDirect < 0.045, String(p.perMinDirect)); // ~$0,0435/phút, không phải $0,0013
  assert.deepEqual(b.chooseX({ billed_minutes: 120, api_cost_usd: 2.4, cost_per_min_usd: 0.02 }), { x: 0.02, source: 'measured' });
});

test('quản trị tạo tài khoản với hạn mức; người đó đăng nhập được, không nhận thêm dùng thử', async () => {
  const s = setup();
  const admin = createAdmin({ db: s.db, cfg: { secret: 's', adminPassword: 'mat-khau-admin-dai' }, billing: s.app.billing, log: () => {}, ledgerSummary: s.app.ledgerSummary });
  const A = (m, p, body = {}, headers = {}) => admin.handle(m, p, { headers }, body, '1.1.1.1', new URLSearchParams());
  const lg = await A('POST', '/admin/api/login', { password: 'mat-khau-admin-dai' }, { 'x-admin': '1' });
  const H = { 'x-admin': '1', cookie: lg.headers['set-cookie'].split(';')[0] };
  const r = (await A('POST', '/admin/api/users', { username: 'khach1', email: 'Khach@ngoai.vn', pack_id: 'p120' }, H)).body;
  assert.equal(r.user.balance_usd, 7.92);
  assert.ok(r.password.length >= 12);
  await rejects(A('POST', '/admin/api/users', { username: 'khach2', email: 'khach@ngoai.vn', usd: 1 }, H), 'email_taken');
  const tok = (await s.call('POST', '/v1/auth/login', { login: 'khach1', password: r.password, device: 'x' })).body.access_token;
  assert.equal((await s.call('GET', '/v1/billing', {}, tok)).body.balance_usd, 7.92); // không cộng dùng thử
  await s.call('POST', '/v1/auth/start', { email: 'khach@ngoai.vn' }); // quên mật khẩu được dù ngoài danh sách
});

test('email ngoài danh sách duyệt sẵn: đăng ký được nhưng chờ duyệt; không có key, không dùng thử; duyệt thì có', async () => {
  const s = setup();
  await s.call('POST', '/v1/auth/register', { username: 'khach', email: 'b@x.io', password: 'matkhau123' });
  const code = s.sent.at(-1).c;
  const r = (await s.call('POST', '/v1/auth/verify', { email: 'b@x.io', code })).body;
  assert.equal(r.status, 'pending');
  await rejects(s.call('POST', '/v1/qwen/token', {}, r.access_token), 'account_pending');
  assert.equal((await s.call('GET', '/v1/billing', {}, r.access_token)).body.balance_usd, 0);
  // gửi lại mã / quên mật khẩu cho tài khoản đã có vẫn được; email lạ chưa có tài khoản thì không
  await s.call('POST', '/v1/auth/start', { email: 'b@x.io' }, undefined, '2.2.2.2').catch((e) => assert.equal(e.code, 'wait_before_resend'));
  await rejects(s.call('POST', '/v1/auth/start', { email: 'z@x.io' }), 'email_not_allowed');
  // quản trị duyệt -> có 10 phút dùng thử và lấy được key
  const { createAdmin } = await import('../src/adminApi.mjs');
  const admin = createAdmin({ db: s.db, cfg: { secret: 's', adminPassword: 'mat-khau-admin-dai' }, billing: s.app.billing, log: () => {}, ledgerSummary: s.app.ledgerSummary });
  const A = (m, p, body = {}, headers = {}) => admin.handle(m, p, { headers }, body, '1.1.1.1', new URLSearchParams());
  const lg = await A('POST', '/admin/api/login', { password: 'mat-khau-admin-dai' }, { 'x-admin': '1' });
  const H = { 'x-admin': '1', cookie: lg.headers['set-cookie'].split(';')[0] };
  const uid = s.db.prepare("SELECT id FROM users WHERE email='b@x.io'").get().id;
  await A('POST', `/admin/api/users/${uid}/status`, { status: 'active' }, H);
  assert.equal((await s.call('GET', '/v1/billing', {}, r.access_token)).body.balance_usd, 0.66);
  assert.ok((await s.call('POST', '/v1/qwen/token', {}, r.access_token)).body.token);
  // khóa rồi mở lại không tặng thêm
  await A('POST', `/admin/api/users/${uid}/status`, { status: 'blocked' }, H);
  await A('POST', `/admin/api/users/${uid}/status`, { status: 'active' }, H);
  assert.equal(s.app.billing.balance(uid), 0.66);
});
