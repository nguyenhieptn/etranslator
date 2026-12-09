import { test } from 'node:test';
import assert from 'node:assert/strict';
import { generateKeyPairSync } from 'node:crypto';
import { writeFileSync, mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { openDb } from '../src/db.mjs';
import { createApp, HttpError } from '../src/app.mjs';

const rejects = (p, code) => assert.rejects(p, (e) => e instanceof HttpError && e.code === code);

function setup({ play = {}, ...over } = {}) {
  const db = openDb(':memory:');
  const sent = [];
  const calls = [];
  const { privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
  const dir = mkdtempSync(join(tmpdir(), 'xp-'));
  const saPath = join(dir, 'sa.json');
  writeFileSync(saPath, JSON.stringify({ client_email: 'sa@p.iam.gserviceaccount.com', token_uri: 'https://oauth2.googleapis.com/token',
    private_key: privateKey.export({ type: 'pkcs8', format: 'pem' }) }));
  const res = (status, body) => ({ ok: status < 300, status, json: async () => body });
  const fetchFn = async (url, init) => {
    calls.push({ url, init });
    if (url.startsWith('https://oauth2.googleapis.com/token')) return res(200, { access_token: 'ya29', expires_in: 3600 });
    if (url.endsWith(':consume')) return res(200, {});
    if (url.includes('/purchases/products/')) {
      const tok = decodeURIComponent(url.split('/tokens/')[1]);
      return play[tok] ? res(200, play[tok]) : res(404, {});
    }
    return res(200, { token: 'st-x', expires_at: Math.floor(Date.now() / 1000) + 300 });
  };
  const cfg = { secret: 's', dashscopeKey: 'k', dashscopeHost: 'h', realtimeUrl: 'wss://h', model: 'm', tokenTtl: 300,
    keysPerUserHour: 9, keysPerDayGlobal: 99, allowedEmails: ['*'], sepayKey: 'sepay-key', playSaPath: saPath,
    playPackage: 'app.etranslator', ...over };
  const app = createApp({ db, cfg, sendCode: async (e, c) => sent.push({ e, c }), fetchFn, log: () => {} });
  const call = (m, p, body = {}, headers = {}) => app.handle(m, p, { headers }, body, '1.1.1.1');
  return { db, app, sent, calls, call };
}

async function login(s, email = 'a@x.io') {
  await s.call('POST', '/v1/auth/start', { email });
  const code = s.sent.at(-1).c;
  const tok = (await s.call('POST', '/v1/auth/verify', { email, code, device: 'S25' })).body.access_token;
  return { authorization: `Bearer ${tok}` };
}

test('SePay: đúng mã đơn + đủ tiền thì tự nạp ví một lần; sai key, thiếu tiền, tiền ra thì bỏ qua', async () => {
  const s = setup();
  const A = await login(s);
  s.app.billing.set('bank_bin', '970436'); s.app.billing.set('bank_account', '0123'); s.app.billing.set('bank_holder', 'A');
  const info = (await s.call('GET', '/v1/billing', {}, A)).body;
  assert.equal(info.transfer_auto, true);
  const o = (await s.call('POST', '/v1/billing/orders', { pack_id: 'p120' }, A)).body;
  const hook = (body, key = 'sepay-key') => s.call('POST', '/v1/pay/sepay', body, { authorization: `Apikey ${key}` });
  const tx = (id, amount, content, transferType = 'in') => ({ id, gateway: 'VCB', transferType, transferAmount: amount,
    content, accountNumber: '0123', referenceCode: 'FT' + id });
  await rejects(hook(tx(1, o.amount_vnd, o.code), 'sai'), 'unauthorized');
  await hook(tx(2, o.amount_vnd - 1000, `CK ${o.code.toLowerCase()} nap`));        // thiếu tiền
  await hook(tx(3, o.amount_vnd, o.code, 'out'));                                  // tiền ra
  await hook(tx(4, 999000, 'chuyen tien an trua'));                                // không có mã đơn
  assert.equal((await s.call('GET', '/v1/billing', {}, A)).body.balance_usd, 0.66);
  await hook(tx(5, o.amount_vnd, `MBVCB.123.${o.code}.CT tu A`));
  assert.equal((await s.call('GET', '/v1/billing', {}, A)).body.balance_usd, 0.66 + 7.92);
  await hook(tx(5, o.amount_vnd, o.code));                                         // SePay gửi lại
  await hook(tx(6, o.amount_vnd, o.code));                                         // khách chuyển hai lần: đơn đã trả
  assert.equal((await s.call('GET', '/v1/billing', {}, A)).body.balance_usd, 0.66 + 7.92);
  assert.deepEqual(s.db.prepare('SELECT ext_id, status FROM payments ORDER BY at, ext_id').all().map((r) => [r.ext_id, r.status]),
    [['2', 'underpaid'], ['3', 'ignored_out'], ['4', 'no_order'], ['5', 'paid'], ['6', 'order_paid']]);
});

test('Google Play: kiểm với Google, nạp ví một lần, consume; token lạ, chờ trả, tài khoản khác thì từ chối', async () => {
  const s = setup({ play: {
    good: { purchaseState: 0, consumptionState: 0, orderId: 'GPA.1', obfuscatedExternalAccountId: 'u1' },
    pending: { purchaseState: 2 },
    other: { purchaseState: 0, consumptionState: 0, orderId: 'GPA.2', obfuscatedExternalAccountId: 'u99' },
  } });
  const A = await login(s);
  const info = (await s.call('GET', '/v1/billing', {}, A)).body;
  assert.equal(info.play_enabled, true);
  assert.equal(info.account_tag, 'u1');
  assert.equal(info.packs.find((p) => p.id === 'p300').play_product_id, 'p300');
  await rejects(s.call('POST', '/v1/billing/play', { product_id: 'p300', purchase_token: 'nope' }, A), 'invalid_purchase');
  await rejects(s.call('POST', '/v1/billing/play', { product_id: 'p300', purchase_token: 'pending' }, A), 'purchase_pending');
  await rejects(s.call('POST', '/v1/billing/play', { product_id: 'p300', purchase_token: 'other' }, A), 'purchase_used');
  const r = await s.call('POST', '/v1/billing/play', { product_id: 'p300', purchase_token: 'good' }, A);
  assert.equal(r.body.balance_usd, 0.66 + 19.8);
  assert.ok(s.calls.some((c) => c.url.endsWith('/tokens/good:consume') && c.init.method === 'POST'));
  const again = await s.call('POST', '/v1/billing/play', { product_id: 'p300', purchase_token: 'good' }, A);
  assert.equal(again.body.already, true);
  assert.equal(again.body.balance_usd, 0.66 + 19.8);
  const B = await login(s, 'b@x.io');
  await rejects(s.call('POST', '/v1/billing/play', { product_id: 'p300', purchase_token: 'good' }, B), 'purchase_used');
  const o = s.db.prepare("SELECT * FROM orders WHERE method = 'google_play'").get();
  assert.equal(o.status, 'paid');
  assert.equal(o.amount_usd, 14.99);
  // doanh thu thực nhận trừ phí chợ 15% và VAT 10%
  const m = s.app.billing.metrics(0);
  assert.ok(Math.abs(m.revenue_net_usd - 14.99 * 0.85 / 1.1) < 1e-9);
});

test('chưa cấu hình: Play 503, SePay 503, app ẩn nút', async () => {
  const s = setup({ sepayKey: '', playSaPath: '' });
  const A = await login(s);
  const info = (await s.call('GET', '/v1/billing', {}, A)).body;
  assert.equal(info.play_enabled, false);
  assert.equal(info.transfer_auto, false);
  await rejects(s.call('POST', '/v1/billing/play', { product_id: 'p30', purchase_token: 'x' }, A), 'play_not_configured');
  await rejects(s.call('POST', '/v1/pay/sepay', { id: 1 }, { authorization: 'Apikey x' }), 'not_configured');
});
