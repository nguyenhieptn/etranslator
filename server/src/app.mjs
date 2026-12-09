// Máy chủ tài khoản + cấp key tạm Qwen cho app expanda. Xem docs/architecture/token-server.md.
//
// Tài khoản
//   POST /v1/auth/register {username, email, password}          -> gửi mã 6 số xác minh email
//   POST /v1/auth/verify   {email, code, device?}                -> {access_token, email, username}
//                          (xác minh đăng ký; cũng là đăng nhập bằng mã)
//   POST /v1/auth/login    {login, password, device?}            -> {access_token, ...}; login = tên đăng nhập hoặc email
//   POST /v1/auth/google   {id_token, device?}                   -> {access_token, ...}; đăng nhập/đăng ký bằng Google
//   POST /v1/auth/start    {email}                               -> gửi (lại) mã: quên mật khẩu, gửi lại mã xác minh
//   POST /v1/auth/reset    {email, code, password, device?}      -> đặt mật khẩu mới, đăng xuất mọi máy, {access_token}
//   POST /v1/auth/logout   (Bearer)                              -> thu hồi token của máy này
//   POST /v1/account/delete (Bearer) {password}                  -> xóa tài khoản
//   GET  /v1/me            (Bearer)
// Dịch + tính tiền (đơn vị: giây âm thanh thực gửi)
//   POST /v1/qwen/token    (Bearer)                              -> {token, expires_at, url, model, balance_seconds}; hết phút: 402
//   POST /v1/usage         (Bearer) {session_id, audio_seconds_sent, ...} số CỘNG DỒN của phiên; trừ phần tăng thêm
//   GET  /v1/billing       (Bearer)                              -> số dư, gói (USD), đơn, lịch sử
//   POST /v1/billing/orders (Bearer) {pack_id}                    -> đơn chuyển khoản: amount_usd + amount_vnd (quy theo tỷ giá)
// GET /health
import { createHash, randomBytes, randomInt } from 'node:crypto';
import { hashPassword, verifyPassword } from './password.mjs';
import { createBilling } from './billing.mjs';
import { createPay } from './pay.mjs';
import { createGoogleVerifier } from './google.mjs';

const now = () => Math.floor(Date.now() / 1000);
export const EMAIL_RE = /^[^\s@]{1,64}@[^\s@]{1,255}\.[^\s@]{2,}$/;
export const USERNAME_RE = /^[a-z0-9](?:[a-z0-9_.]{1,18})[a-z0-9]$/;
const MAX_FAILS = 5;
const LOCK_SEC = 15 * 60;

export class HttpError extends Error {
  constructor(status, code, extra) { super(code); this.status = status; this.code = code; this.extra = extra; }
}

export function createApp({ db, cfg, sendCode, fetchFn = fetch, log = console.log, verifyGoogle }) {
  const billing = createBilling(db, cfg);
  const pay = createPay({ db, cfg, billing, log, fetchFn });
  const checkGoogle = verifyGoogle ?? createGoogleVerifier({ clientIds: cfg.googleClientIds ?? [], fetchFn });
  const hash = (s) => createHash('sha256').update(cfg.secret).update('\0').update(s).digest('hex');
  const ipHits = new Map(); // "loại:ip" -> [thời điểm]

  function limitIp(kind, ip, max, windowSec) {
    const t = now();
    const k = `${kind}:${ip}`;
    const arr = (ipHits.get(k) ?? []).filter((x) => x > t - windowSec);
    if (arr.length >= max) throw new HttpError(429, 'too_many_requests');
    arr.push(t);
    ipHits.set(k, arr);
    if (ipHits.size > 10000) ipHits.clear();
  }

  /**
   * Đăng ký mở cho mọi người (09/12/2026); email trong danh sách "được duyệt sẵn" (allowed_emails, có thể là "*" hay
   * "@tenmien") thì dùng được ngay, còn lại tài khoản ở trạng thái 'pending' tới khi quản trị duyệt ở /admin
   * (duyệt mới được phút dùng thử và key dịch).
   */
  function preApproved(email) {
    const list = billing.allowedEmails();
    return list.includes('*') || list.includes(email) || list.some((a) => a.startsWith('@') && email.endsWith(a));
  }
  const newStatus = (email) => (preApproved(email) ? 'active' : 'pending');

  const normEmail = (v) => String(v ?? '').trim().toLowerCase();
  const deviceName = (b) => String(b.device ?? '').slice(0, 80) || null;

  function checkPassword(p) {
    if (typeof p !== 'string' || p.length < 8) throw new HttpError(400, 'password_too_short');
    if (p.length > 128) throw new HttpError(400, 'password_too_long');
  }

  function auth(req) {
    const m = /^Bearer\s+(\S+)$/.exec(req.headers.authorization ?? '');
    if (!m) throw new HttpError(401, 'unauthorized');
    const row = db.prepare(`SELECT d.id device_id, d.revoked, u.id user_id, u.email, u.username, u.status, u.password_hash
      FROM devices d JOIN users u ON u.id = d.user_id WHERE d.token_hash = ?`).get(hash(m[1]));
    if (!row || row.revoked) throw new HttpError(401, 'unauthorized');
    if (row.status === 'blocked') throw new HttpError(403, 'account_blocked');
    db.prepare('UPDATE devices SET last_seen = ? WHERE id = ?').run(now(), row.device_id);
    return row;
  }

  function issueDevice(user, body) {
    if (user.status === 'blocked') throw new HttpError(403, 'account_blocked');
    const token = 'xp_' + randomBytes(32).toString('base64url');
    const name = deviceName(body);
    // Dùng thử: lần đầu đăng nhập được (cả tài khoản có từ trước khi tính tiền); mỗi email một lần.
    // Tài khoản chờ duyệt nhận dùng thử lúc được duyệt (adminApi).
    if (user.status === 'active' && billing.grantTrial(user)) log(`trial ${user.email}`);
    db.prepare('INSERT INTO devices(user_id, token_hash, name, created_at, last_seen) VALUES (?,?,?,?,?)')
      .run(user.id, hash(token), name, now(), now());
    return { access_token: token, email: user.email, username: user.username ?? null, status: user.status };
  }

  // --- mã 6 số qua email ---------------------------------------------------
  async function sendNewCode(email) {
    const prev = db.prepare('SELECT sent_at FROM login_codes WHERE email = ?').get(email);
    if (prev && prev.sent_at > now() - 60) throw new HttpError(429, 'wait_before_resend', { retry_after: prev.sent_at + 60 - now() });
    const code = String(randomInt(0, 1_000_000)).padStart(6, '0');
    db.prepare(`INSERT INTO login_codes(email, code_hash, expires_at, attempts, sent_at) VALUES (?,?,?,0,?)
      ON CONFLICT(email) DO UPDATE SET code_hash=excluded.code_hash, expires_at=excluded.expires_at,
      attempts=0, sent_at=excluded.sent_at`).run(email, hash(email + ':' + code), now() + 600, now());
    try {
      await sendCode(email, code);
    } catch (e) {
      db.prepare('DELETE FROM login_codes WHERE email = ?').run(email);
      log(`mail tới ${email} lỗi: ${e.message}`);
      throw new HttpError(502, 'mail_failed');
    }
  }

  /** Kiểm tra và tiêu mã (dùng một lần). */
  function consumeCode(email, code) {
    const row = db.prepare('SELECT * FROM login_codes WHERE email = ?').get(email);
    if (!row || row.expires_at < now() || row.attempts >= 5) throw new HttpError(400, 'code_expired');
    if (row.code_hash !== hash(email + ':' + String(code ?? '').trim())) {
      db.prepare('UPDATE login_codes SET attempts = attempts + 1 WHERE email = ?').run(email);
      throw new HttpError(400, 'code_invalid');
    }
    db.prepare('DELETE FROM login_codes WHERE email = ?').run(email);
  }

  // --- tài khoản -----------------------------------------------------------
  async function register(b, ip) {
    limitIp('register', ip, 10, 3600);
    const email = normEmail(b.email);
    const username = String(b.username ?? '').trim().toLowerCase();
    if (!USERNAME_RE.test(username) || username.includes('..')) throw new HttpError(400, 'invalid_username');
    if (!EMAIL_RE.test(email)) throw new HttpError(400, 'invalid_email');
    checkPassword(b.password);
    const byEmail = db.prepare('SELECT * FROM users WHERE email = ?').get(email);
    if (byEmail && byEmail.verified && byEmail.password_hash) throw new HttpError(409, 'email_taken');
    const byName = db.prepare('SELECT * FROM users WHERE username = ?').get(username);
    if (byName && byName.id !== byEmail?.id) throw new HttpError(409, 'username_taken');
    const ph = await hashPassword(b.password);
    if (byEmail) {
      // Chưa xác minh, hoặc tài khoản cũ đăng nhập bằng mã chưa có mật khẩu: đặt tên + mật khẩu, xác minh lại email.
      db.prepare('UPDATE users SET username = ?, password_hash = ?, verified = 0 WHERE id = ?').run(username, ph, byEmail.id);
    } else {
      db.prepare('INSERT INTO users(email, username, password_hash, verified, status, created_at) VALUES (?,?,?,0,?,?)')
        .run(email, username, ph, newStatus(email), now());
    }
    await sendNewCode(email);
    log(`auth.register ${username} <${email}>`);
    return { ok: true, email, expires_in: 600 };
  }

  async function authStart(b, ip) {
    limitIp('code', ip, 10, 3600);
    const email = normEmail(b.email);
    if (!EMAIL_RE.test(email)) throw new HttpError(400, 'invalid_email');
    if (!preApproved(email) && !db.prepare('SELECT 1 FROM users WHERE email = ?').get(email)) {
      throw new HttpError(403, 'email_not_allowed');
    }
    await sendNewCode(email);
    log(`auth.start ${email}`);
    return { ok: true, expires_in: 600 };
  }

  function authVerify(b, ip) {
    limitIp('verify', ip, 30, 3600);
    const email = normEmail(b.email);
    consumeCode(email, b.code);
    db.prepare('INSERT INTO users(email, verified, status, created_at) VALUES (?, 1, ?, ?) ON CONFLICT(email) DO UPDATE SET verified = 1')
      .run(email, newStatus(email), now());
    const user = db.prepare('SELECT * FROM users WHERE email = ?').get(email);
    const r = issueDevice(user, b);
    log(`auth.verify ${email} device=${deviceName(b) ?? '-'}`);
    return r;
  }

  /** Kiểm tên/email + mật khẩu (khóa sau 5 lần sai); trả hàng users. Dùng cho app và trang web. */
  async function checkLogin(b, ip) {
    limitIp('login', ip, 30, 3600);
    const id = String(b.login ?? '').trim().toLowerCase();
    const password = String(b.password ?? '');
    const user = id ? db.prepare('SELECT * FROM users WHERE email = ? OR username = ?').get(id, id) : null;
    if (user && user.locked_until > now()) {
      throw new HttpError(429, 'account_locked', { retry_after: user.locked_until - now() });
    }
    const ok = await verifyPassword(password, user?.password_hash);
    if (!user || !ok) {
      if (user) {
        const fails = user.failed_logins + 1;
        if (fails >= MAX_FAILS) {
          db.prepare('UPDATE users SET failed_logins = 0, locked_until = ? WHERE id = ?').run(now() + LOCK_SEC, user.id);
          log(`auth.login khóa ${user.email} ${LOCK_SEC}s`);
        } else {
          db.prepare('UPDATE users SET failed_logins = ? WHERE id = ?').run(fails, user.id);
        }
      }
      throw new HttpError(401, 'invalid_credentials');
    }
    db.prepare('UPDATE users SET failed_logins = 0, locked_until = 0 WHERE id = ?').run(user.id);
    if (!user.verified) throw new HttpError(403, 'email_not_verified', { email: user.email });
    if (user.status === 'blocked') throw new HttpError(403, 'account_blocked');
    return user;
  }

  async function login(b, ip) {
    const user = await checkLogin(b, ip);
    const r = issueDevice(user, b);
    log(`auth.login ${user.email} device=${deviceName(b) ?? '-'}`);
    return r;
  }

  /** Tên đăng nhập chưa ai dùng, lấy từ phần trước @ của email (tài khoản tạo bằng Google). */
  function freeUsername(email) {
    let base = email.split('@')[0].toLowerCase().replace(/[^a-z0-9_.]/g, '').replace(/\.{2,}/g, '.')
      .replace(/^[._]+|[._]+$/g, '').slice(0, 16);
    if (base.length < 3) base = (base + 'user').slice(0, 16);
    const taken = (u) => db.prepare('SELECT 1 FROM users WHERE username = ?').get(u);
    if (!taken(base)) return base;
    for (let i = 0; i < 50; i++) {
      const u = `${base.slice(0, 15)}${randomInt(1000, 10000)}`;
      if (!taken(u)) return u;
    }
    return `u${randomBytes(6).toString('hex')}`;
  }

  /**
   * Đăng nhập bằng Google: email Google đã xác minh. Email đã có tài khoản thì vào tài khoản đó (kể cả tài khoản có
   * mật khẩu: Google đã chứng minh chủ email). Chưa có thì tạo mới (theo danh sách email được dùng như đăng ký) và
   * được dùng thử như mọi tài khoản (mỗi email một lần).
   */
  /** Người dùng của một ID token Google (tạo tài khoản nếu chưa có); dùng cho app và trang web. */
  async function googleUser(b, ip) {
    limitIp('google', ip, 30, 3600);
    const g = await checkGoogle(b.id_token);
    if (!EMAIL_RE.test(g.email)) throw new HttpError(400, 'invalid_email');
    let user = db.prepare('SELECT * FROM users WHERE email = ?').get(g.email);
    if (!user) {
      db.prepare('INSERT INTO users(email, username, verified, status, created_at) VALUES (?,?,1,?,?)')
        .run(g.email, freeUsername(g.email), newStatus(g.email), now());
      log(`auth.google new ${g.email}`);
    } else if (!user.verified) {
      db.prepare('UPDATE users SET verified = 1 WHERE id = ?').run(user.id);
    }
    user = db.prepare('SELECT * FROM users WHERE email = ?').get(g.email);
    if (!user.username) db.prepare('UPDATE users SET username = ? WHERE id = ?').run(freeUsername(g.email), user.id);
    user = db.prepare('SELECT * FROM users WHERE id = ?').get(user.id);
    if (user.status === 'blocked') throw new HttpError(403, 'account_blocked');
    return user;
  }

  async function authGoogle(b, ip) {
    const user = await googleUser(b, ip);
    const r = issueDevice(user, b);
    log(`auth.google ${user.email} device=${deviceName(b) ?? '-'}`);
    return r;
  }

  async function reset(b, ip) {
    limitIp('verify', ip, 30, 3600);
    const email = normEmail(b.email);
    checkPassword(b.password);
    const user = db.prepare('SELECT * FROM users WHERE email = ?').get(email);
    if (!user) throw new HttpError(400, 'code_expired');
    consumeCode(email, b.code);
    db.prepare('UPDATE users SET password_hash = ?, verified = 1, failed_logins = 0, locked_until = 0 WHERE id = ?')
      .run(await hashPassword(b.password), user.id);
    db.prepare('UPDATE devices SET revoked = 1 WHERE user_id = ?').run(user.id);
    log(`auth.reset ${email}`);
    return issueDevice(db.prepare('SELECT * FROM users WHERE id = ?').get(user.id), b);
  }

  function logout(who) {
    db.prepare('UPDATE devices SET revoked = 1 WHERE id = ?').run(who.device_id);
    return { ok: true };
  }

  async function deleteAccount(who, b) {
    if (who.password_hash && !(await verifyPassword(String(b.password ?? ''), who.password_hash))) {
      throw new HttpError(401, 'invalid_credentials');
    }
    // Số liệu dùng (usage, key_issues) chỉ là con số, giữ lại cho đối soát chi phí; không còn gắn được với email.
    // id của users có thể được dùng lại cho tài khoản mới (không AUTOINCREMENT): đổi dấu để số liệu cũ không dính sang.
    for (const t of ['ledger', 'orders', 'usage', 'key_issues']) db.prepare(`UPDATE ${t} SET user_id = -user_id WHERE user_id = ?`).run(who.user_id);
    db.prepare('DELETE FROM devices WHERE user_id = ?').run(who.user_id);
    db.prepare('DELETE FROM login_codes WHERE email = ?').run(who.email);
    db.prepare('DELETE FROM users WHERE id = ?').run(who.user_id);
    log(`account.delete user=${who.user_id}`);
    return { ok: true };
  }

  // --- dịch ----------------------------------------------------------------
  async function qwenToken(who) {
    if (who.status === 'pending') throw new HttpError(403, 'account_pending');
    const t = now();
    const perHour = db.prepare('SELECT COUNT(*) n FROM key_issues WHERE user_id = ? AND at > ?').get(who.user_id, t - 3600).n;
    if (perHour >= cfg.keysPerUserHour) throw new HttpError(429, 'user_key_limit');
    const bal = billing.balance(who.user_id);
    if (bal <= 0) throw new HttpError(402, 'no_balance', { balance_seconds: 0, balance_usd: bal });
    const today = db.prepare('SELECT COUNT(*) n FROM key_issues WHERE at > ?').get(t - 86400).n;
    if (today >= cfg.keysPerDayGlobal) throw new HttpError(503, 'global_key_limit');

    const url = `https://${cfg.dashscopeHost}/api/v1/tokens?expire_in_seconds=${cfg.tokenTtl}`;
    let res, body;
    try {
      res = await fetchFn(url, { method: 'POST', headers: { Authorization: `Bearer ${cfg.dashscopeKey}` },
        signal: AbortSignal.timeout(10_000) });
      body = await res.json();
    } catch (e) {
      log(`qwen.token upstream lỗi: ${e.message}`);
      throw new HttpError(502, 'upstream_unreachable');
    }
    if (!res.ok || !body.token) {
      log(`qwen.token upstream HTTP ${res.status} ${body.code ?? ''} ${body.message ?? ''}`);
      throw new HttpError(502, 'upstream_error');
    }
    db.prepare('INSERT INTO key_issues(user_id, device_id, at, expires_at) VALUES (?,?,?,?)')
      .run(who.user_id, who.device_id, t, body.expires_at);
    log(`qwen.token ${who.email} device=${who.device_id} ttl=${body.expires_at - t}s`);
    return { token: body.token, expires_at: body.expires_at, url: cfg.realtimeUrl, model: cfg.model,
      balance_seconds: billing.balanceSeconds(who.user_id), balance_usd: bal };
  }

  /** Báo cáo CỘNG DỒN của một phiên (gửi nhiều lần): cập nhật số liệu và trừ phần giây âm thanh tăng thêm. */
  function usage(who, b) {
    const num = (v) => (Number.isFinite(Number(v)) && Number(v) >= 0 ? Number(v) : 0);
    const sid = String(b.session_id ?? '').slice(0, 64);
    if (!sid) throw new HttpError(400, 'session_id_required');
    const n = { secs: Math.min(num(b.audio_seconds_sent), 6 * 3600), open: num(b.seconds_open),
      inTok: num(b.input_audio_tokens), outTok: num(b.output_audio_tokens), textTok: num(b.output_text_tokens) };
    const prev = db.prepare('SELECT * FROM usage WHERE device_id = ? AND session_id = ?').get(who.device_id, sid);
    let delta;
    if (!prev) {
      db.prepare(`INSERT INTO usage(user_id, device_id, at, session_id, direction, seconds_open, audio_seconds_sent,
          input_audio_tokens, output_audio_tokens, output_text_tokens) VALUES (?,?,?,?,?,?,?,?,?,?)`).run(
        who.user_id, who.device_id, now(), sid, String(b.direction ?? '').slice(0, 16) || null,
        n.open, n.secs, n.inTok, n.outTok, n.textTok);
      delta = n.secs;
    } else {
      const mx = (a, c) => Math.max(a ?? 0, c);
      db.prepare(`UPDATE usage SET at = ?, seconds_open = ?, audio_seconds_sent = ?, input_audio_tokens = ?,
          output_audio_tokens = ?, output_text_tokens = ? WHERE id = ?`).run(
        now(), mx(prev.seconds_open, n.open), mx(prev.audio_seconds_sent, n.secs), mx(prev.input_audio_tokens, n.inTok),
        mx(prev.output_audio_tokens, n.outTok), mx(prev.output_text_tokens, n.textTok), prev.id);
      delta = Math.max(0, n.secs - (prev.audio_seconds_sent ?? 0));
    }
    if (delta > 0) billing.charge(who.user_id, sid, delta);
    return { ok: true, balance_seconds: billing.balanceSeconds(who.user_id), balance_usd: billing.balance(who.user_id) };
  }

  /**
   * Lịch sử ví theo mục: nạp/tặng/dùng thử từng dòng; dịch gộp theo ngày (giờ Việt Nam), count = số lần dịch.
   * {kind, at, seconds, credit_usd, amount_usd, ref, count}, mới nhất trước.
   */
  function ledgerSummary(userId, limit = 60) {
    const tz = 7 * 3600;
    return db.prepare(`SELECT kind, at, seconds, credit_usd, amount_usd, ref, note, count FROM (
        SELECT kind, at, seconds, credit_micro / 1e6 credit_usd, amount_usd, ref, note, 1 count FROM ledger
          WHERE user_id = ? AND kind != 'usage'
        UNION ALL
        SELECT 'usage', MIN(at), SUM(seconds), SUM(credit_micro) / 1e6, 0, strftime('%Y-%m-%d', at + ${tz}, 'unixepoch') d, NULL, COUNT(*)
          FROM ledger WHERE user_id = ? AND kind = 'usage' GROUP BY d)
      ORDER BY at DESC LIMIT ?`).all(userId, userId, limit);
  }

  function billingInfo(who) {
    const bank = billing.bank();
    return {
      balance_seconds: billing.balanceSeconds(who.user_id),
      balance_usd: billing.balance(who.user_id),
      price_per_min: billing.rate(),
      packs: billing.packs().map((p) => ({ id: p.id, minutes: Math.round(p.credit_usd / (billing.rate() || 1)),
        price_usd: p.price_usd, credit_usd: p.credit_usd, play_product_id: p.play_product_id || p.id })),
      orders: db.prepare(`SELECT code, minutes, amount_usd, credit_usd, amount_vnd, status, created_at, paid_at FROM orders
        WHERE user_id = ? ORDER BY id DESC LIMIT 10`).all(who.user_id),
      ledger: ledgerSummary(who.user_id),
      trial_usd: billing.num('trial_usd'),
      transfer_enabled: !!(bank.account && bank.bin),
      play_enabled: pay.playEnabled(),
      // Chuyển khoản được tự xác nhận (SePay): app chờ và báo ngay khi tiền về.
      transfer_auto: pay.sepayEnabled(),
      account_tag: pay.accountTag(who.user_id),
    };
  }

  function createOrder(who, b) {
    const bank = billing.bank();
    if (!bank.account || !bank.bin) throw new HttpError(503, 'payment_not_configured');
    const pending = db.prepare("SELECT COUNT(*) n FROM orders WHERE user_id = ? AND status = 'pending'").get(who.user_id).n;
    if (pending >= 5) throw new HttpError(429, 'too_many_pending_orders');
    const o = billing.createOrder({ id: who.user_id }, String(b.pack_id ?? ''));
    if (!o) throw new HttpError(400, 'invalid_pack');
    log(`order ${o.code} ${who.email} ${o.pack_id} $${o.amount_usd} -> $${o.credit_usd} = ${o.amount_vnd}đ`);
    const q = new URLSearchParams({ amount: String(o.amount_vnd), addInfo: o.code, accountName: bank.holder });
    return {
      code: o.code, minutes: o.minutes, amount_usd: o.amount_usd, credit_usd: o.credit_usd, amount_vnd: o.amount_vnd, usd_vnd: billing.num('usd_vnd'),
      bank_name: bank.name, bank_account: bank.account, bank_holder: bank.holder,
      // Ảnh VietQR theo chuẩn NAPAS (app quét được bằng mọi app ngân hàng Việt Nam).
      qr_url: `https://img.vietqr.io/image/${encodeURIComponent(bank.bin)}-${encodeURIComponent(bank.account)}-compact2.png?${q}`,
    };
  }

  function me(who) {
    const since = now() - 86400;
    const u = db.prepare(`SELECT COALESCE(SUM(audio_seconds_sent),0) audio_seconds, COUNT(*) sessions
      FROM usage WHERE user_id = ? AND at > ?`).get(who.user_id, since);
    return { email: who.email, username: who.username ?? null, has_password: !!who.password_hash, last_24h: u,
      balance_seconds: billing.balanceSeconds(who.user_id), balance_usd: billing.balance(who.user_id) };
  }

  // Định tuyến. Trả {status, body}.
  const routes = {
    'GET /health': () => ({ ok: true }),
    'POST /v1/auth/register': (req, b, ip) => register(b, ip),
    'POST /v1/auth/start': (req, b, ip) => authStart(b, ip),
    'POST /v1/auth/verify': (req, b, ip) => authVerify(b, ip),
    'POST /v1/auth/login': (req, b, ip) => login(b, ip),
    'POST /v1/auth/google': (req, b, ip) => authGoogle(b, ip),
    'POST /v1/auth/reset': (req, b, ip) => reset(b, ip),
    'POST /v1/auth/logout': (req) => logout(auth(req)),
    'POST /v1/account/delete': (req, b) => deleteAccount(auth(req), b),
    'GET /v1/me': (req) => me(auth(req)),
    'POST /v1/qwen/token': (req) => qwenToken(auth(req)),
    'POST /v1/usage': (req, b) => usage(auth(req), b),
    'GET /v1/billing': (req) => billingInfo(auth(req)),
    'POST /v1/billing/orders': (req, b) => createOrder(auth(req), b),
    'POST /v1/billing/play': (req, b) => pay.play(auth(req), b),
    'POST /v1/pay/sepay': (req, b) => pay.sepay(req, b),
  };

  async function handle(method, path, req, body, ip) {
    const r = routes[`${method} ${path}`];
    if (!r) throw new HttpError(404, 'not_found');
    return { status: 200, body: await r(req, body, ip) };
  }

  return { handle, billing, pay, checkLogin, googleUser, ledgerSummary };
}
