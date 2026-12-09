// Thanh toán tự động (09/12/2026):
//  1. Chuyển khoản VietQR tự xác nhận: SePay (sepay.vn) đọc biến động số dư của tài khoản nhận tiền và gọi webhook
//     POST /v1/pay/sepay (header "Authorization: Apikey <SEPAY_API_KEY>"). Nội dung chuyển khoản có mã đơn XP…;
//     đủ tiền thì đơn thành "đã trả" và ví được nạp ngay, không cần quản trị bấm.
//  2. Google Play Billing: app gửi purchase token tới POST /v1/billing/play; máy chủ hỏi Google Play Developer API
//     (service account, PLAY_SA_PATH) xem giao dịch có thật và đã trả chưa, nạp ví MỘT lần, rồi consume để mua lại được.
// Mỗi giao dịch ngoài (mã giao dịch SePay, purchase token Play) ghi vào bảng payments: gửi lại không nạp hai lần.
import { createSign } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { HttpError } from './app.mjs';

const now = () => Math.floor(Date.now() / 1000);
const b64u = (s) => Buffer.from(s).toString('base64url');

export function createPay({ db, cfg, billing, log = console.log, fetchFn = fetch }) {
  db.exec(`CREATE TABLE IF NOT EXISTS payments (
    provider TEXT NOT NULL, ext_id TEXT NOT NULL, at INTEGER NOT NULL, order_id INTEGER, user_id INTEGER,
    amount TEXT, status TEXT, PRIMARY KEY (provider, ext_id))`);

  const seen = (provider, id) => db.prepare('SELECT * FROM payments WHERE provider = ? AND ext_id = ?').get(provider, id);
  const record = (provider, id, o) => db.prepare(`INSERT OR IGNORE INTO payments(provider, ext_id, at, order_id, user_id, amount, status)
    VALUES (?,?,?,?,?,?,?)`).run(provider, id, now(), o.order_id ?? null, o.user_id ?? null, o.amount ?? null, o.status);

  // --- 1. SePay ----------------------------------------------------------------------------------------------------
  /** Webhook SePay. Trả {success:true} cả khi bỏ qua (SePay chỉ gửi lại khi lỗi HTTP). */
  function sepay(req, b) {
    if (!cfg.sepayKey) throw new HttpError(503, 'not_configured');
    const h = String(req.headers.authorization ?? '');
    if (h !== `Apikey ${cfg.sepayKey}`) throw new HttpError(401, 'unauthorized');
    const id = String(b.id ?? b.referenceCode ?? '');
    if (!id) throw new HttpError(400, 'invalid_body');
    if (seen('sepay', id)) return { success: true };
    const amount = Math.round(Number(b.transferAmount) || 0);
    const text = `${b.code ?? ''} ${b.content ?? ''} ${b.description ?? ''}`;
    const code = /XP[0-9A-F]{6}/i.exec(text)?.[0]?.toUpperCase();
    const o = code && db.prepare('SELECT * FROM orders WHERE code = ?').get(code);
    let status;
    if (b.transferType !== 'in') status = 'ignored_out';
    else if (!o) status = 'no_order';
    else if (o.status !== 'pending') status = 'order_' + o.status;
    else if (amount < o.amount_vnd) status = 'underpaid';
    else { billing.markPaid(o.id, 'sepay', `SePay ${id}`); status = 'paid'; }
    record('sepay', id, { order_id: o?.id, user_id: o?.user_id, amount: `${amount} VND`, status });
    log(`sepay ${id} ${amount}đ ${code ?? '-'} -> ${status}`);
    return { success: true };
  }

  // --- 2. Google Play ----------------------------------------------------------------------------------------------
  let sa = null;
  const serviceAccount = () => {
    if (sa === null) {
      try { sa = cfg.playSaPath ? JSON.parse(readFileSync(cfg.playSaPath, 'utf8')) : false; } catch (e) { log(`play SA: ${e.message}`); sa = false; }
    }
    return sa || null;
  };
  const playEnabled = () => !!serviceAccount();

  let token = null; // { value, exp }
  async function accessToken() {
    if (token && token.exp > now() + 60) return token.value;
    const s = serviceAccount();
    const t = now();
    const head = b64u(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
    const claims = b64u(JSON.stringify({ iss: s.client_email, scope: 'https://www.googleapis.com/auth/androidpublisher',
      aud: s.token_uri || 'https://oauth2.googleapis.com/token', iat: t, exp: t + 3600 }));
    const sig = createSign('RSA-SHA256').update(`${head}.${claims}`).sign(s.private_key).toString('base64url');
    const r = await fetchFn(s.token_uri || 'https://oauth2.googleapis.com/token', { method: 'POST',
      headers: { 'content-type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: `${head}.${claims}.${sig}` }) });
    const j = await r.json().catch(() => ({}));
    if (!r.ok || !j.access_token) { log(`play token ${r.status} ${j.error ?? ''}`); throw new HttpError(502, 'play_unreachable'); }
    token = { value: j.access_token, exp: t + (j.expires_in ?? 3600) };
    return token.value;
  }

  const productUrl = (productId, purchaseToken) => `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/` +
    `${encodeURIComponent(cfg.playPackage)}/purchases/products/${encodeURIComponent(productId)}/tokens/${encodeURIComponent(purchaseToken)}`;

  /** Gói ứng với mã sản phẩm Play (cột play_product_id; trống thì mã gói). */
  const packOf = (productId) => db.prepare('SELECT * FROM packs WHERE COALESCE(play_product_id, id) = ?').get(productId);

  async function play(who, b) {
    if (!playEnabled()) throw new HttpError(503, 'play_not_configured');
    const productId = String(b.product_id ?? '');
    const purchaseToken = String(b.purchase_token ?? '');
    if (!productId || !purchaseToken || purchaseToken.length > 4096) throw new HttpError(400, 'invalid_purchase');
    const old = seen('play', purchaseToken);
    if (old) {
      if (old.user_id !== who.user_id) throw new HttpError(409, 'purchase_used');
      return { ok: true, already: true, balance_usd: billing.balance(who.user_id) };
    }
    const p = packOf(productId);
    if (!p) throw new HttpError(400, 'invalid_pack');
    const auth = { authorization: `Bearer ${await accessToken()}` };
    const r = await fetchFn(productUrl(productId, purchaseToken), { headers: auth });
    const g = await r.json().catch(() => ({}));
    if (r.status === 400 || r.status === 404 || r.status === 410) throw new HttpError(400, 'invalid_purchase');
    if (!r.ok) { log(`play verify ${r.status}`); throw new HttpError(502, 'play_unreachable'); }
    // purchaseState: 0 đã trả, 1 hủy, 2 chờ (vd. trả tiền mặt ở cửa hàng). purchaseType 0 = mua thử (tài khoản test).
    if (g.purchaseState === 2) throw new HttpError(409, 'purchase_pending');
    if (g.purchaseState !== 0) throw new HttpError(400, 'invalid_purchase');
    if (g.obfuscatedExternalAccountId && g.obfuscatedExternalAccountId !== accountTag(who.user_id)) throw new HttpError(409, 'purchase_used');
    const o = billing.createOrder({ id: who.user_id }, p.id, 'google_play');
    db.prepare('UPDATE orders SET amount_vnd = 0, note = ? WHERE id = ?').run(`Play ${g.orderId ?? ''}${g.purchaseType === 0 ? ' (thử)' : ''}`, o.id);
    billing.markPaid(o.id, 'google_play');
    record('play', purchaseToken, { order_id: o.id, user_id: who.user_id, amount: `${p.price_usd} USD`, status: g.purchaseType === 0 ? 'test' : 'paid' });
    log(`play ${who.email} ${productId} ${g.orderId ?? ''}${g.purchaseType === 0 ? ' test' : ''} -> $${o.credit_usd}`);
    // Consume để khách mua lại được gói này; hỏng thì app sẽ gửi lại token (đã ghi nhận nên không nạp thêm).
    if (g.consumptionState !== 1) {
      const c = await fetchFn(productUrl(productId, purchaseToken) + ':consume', { method: 'POST', headers: auth }).catch(() => null);
      if (!c?.ok) log(`play consume failed ${c?.status ?? 'network'}`);
    }
    return { ok: true, balance_usd: billing.balance(who.user_id) };
  }

  /** Mã tài khoản gửi kèm lần mua (obfuscatedAccountId), để giao dịch không bị dùng cho tài khoản khác. */
  const accountTag = (userId) => `u${userId}`;

  return { sepay, play, playEnabled, accountTag, sepayEnabled: () => !!cfg.sepayKey };
}
