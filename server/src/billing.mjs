// Tính tiền: số dư phút, dùng thử, gói, đơn hàng, chỉ số kinh doanh. Đơn vị nội bộ: GIÂY âm thanh thực gửi.
// Mô hình và công thức giá: docs/product/business-model.md, docs/product/pricing-model.md.
import { createHash, randomBytes } from 'node:crypto';

const now = () => Math.floor(Date.now() / 1000);

// Giá Alibaba (Singapore), USD cho 1 triệu token.
export const PRICE_PER_M = { audioIn: 7.5, audioOut: 30, textOut: 20 };

/** Giá trị mặc định của bảng settings (sửa trong /admin > Cài đặt). */
export const DEFAULTS = {
  trial_minutes: '10',
  usd_vnd: '26000',
  // Tham số mô hình định giá (pricing-model.md mục 1); x đo từ dữ liệu thật khi có.
  // x giả định (USD mỗi phút âm thanh tính tiền, giọng của máy chủ) và số phút tối thiểu để tin x đo được.
  price_x: '0.0257', x_min_minutes: '60',
  price_h: '0.0008', price_l: '0.05', price_v: '0.10', price_f: '0.15', price_r: '0.02', price_m: '0.30',
  bank_name: '', bank_bin: '', bank_account: '', bank_holder: '',
  allowed_emails: '',   // trống = dùng ALLOWED_EMAILS trong .env
};

export function createBilling(db, cfg) {
  const get = (k) => db.prepare('SELECT value FROM settings WHERE key = ?').get(k)?.value ?? DEFAULTS[k] ?? '';
  const set = (k, v) => db.prepare('INSERT INTO settings(key, value) VALUES (?,?) ON CONFLICT(key) DO UPDATE SET value = excluded.value')
    .run(k, String(v));
  const num = (k) => Number(get(k)) || 0;
  const emailHash = (email) => createHash('sha256').update(cfg.secret).update('\0trial\0').update(email).digest('hex');

  function balance(userId) {
    return db.prepare('SELECT COALESCE(SUM(seconds), 0) s FROM ledger WHERE user_id = ?').get(userId).s;
  }

  function add(userId, kind, seconds, { amount = 0, ref = null, note = null, actor = 'system' } = {}) {
    db.prepare('INSERT INTO ledger(user_id, at, kind, seconds, amount_vnd, ref, note, actor) VALUES (?,?,?,?,?,?,?,?)')
      .run(userId, now(), kind, seconds, amount, ref, note, actor);
  }

  /** Dùng thử: mỗi email một lần, kể cả khi xóa tài khoản rồi đăng ký lại (giữ băm email). */
  function grantTrial(user) {
    const h = emailHash(user.email);
    if (db.prepare('SELECT 1 FROM trial_emails WHERE email_hash = ?').get(h)) return false;
    const minutes = num('trial_minutes');
    db.prepare('INSERT INTO trial_emails(email_hash, at) VALUES (?,?)').run(h, now());
    if (minutes > 0) add(user.id, 'trial', minutes * 60, { note: `dùng thử ${minutes} phút` });
    return true;
  }

  /** Email này không nhận dùng thử nữa (tài khoản do quản trị tạo đã có hạn mức riêng). */
  function markTrialUsed(email) {
    db.prepare('INSERT OR IGNORE INTO trial_emails(email_hash, at) VALUES (?,?)').run(emailHash(email), now());
  }

  function allowedEmails() {
    const v = get('allowed_emails').trim();
    return v ? v.split(/[\s,]+/).map((s) => s.trim().toLowerCase()).filter(Boolean) : cfg.allowedEmails;
  }

  function packs(all = false) {
    return db.prepare(`SELECT * FROM packs ${all ? '' : 'WHERE active = 1'} ORDER BY sort, minutes`).all();
  }

  function bank() {
    return { name: get('bank_name'), bin: get('bank_bin'), account: get('bank_account'), holder: get('bank_holder') };
  }

  function createOrder(user, packId) {
    const p = db.prepare('SELECT * FROM packs WHERE id = ? AND active = 1').get(packId);
    if (!p) return null;
    let code;
    do { code = 'XP' + randomBytes(4).toString('hex').toUpperCase().slice(0, 6); }
    while (db.prepare('SELECT 1 FROM orders WHERE code = ?').get(code));
    db.prepare(`INSERT INTO orders(code, user_id, pack_id, minutes, amount_vnd, created_at) VALUES (?,?,?,?,?,?)`)
      .run(code, user.id, p.id, p.minutes, p.price_vnd, now());
    return db.prepare('SELECT * FROM orders WHERE code = ?').get(code);
  }

  /** Đánh dấu đơn đã trả tiền và cộng phút (một lần). */
  function markPaid(orderId, actor = 'admin', note = null) {
    const o = db.prepare('SELECT * FROM orders WHERE id = ?').get(orderId);
    if (!o || o.status !== 'pending') return false;
    db.prepare("UPDATE orders SET status = 'paid', paid_at = ?, note = COALESCE(?, note) WHERE id = ?").run(now(), note, o.id);
    add(o.user_id, 'purchase', o.minutes * 60, { amount: o.amount_vnd, ref: o.code, note: `gói ${o.minutes} phút`, actor });
    return true;
  }

  function cancelOrder(orderId) {
    return db.prepare("UPDATE orders SET status = 'cancelled' WHERE id = ? AND status = 'pending'").run(orderId).changes > 0;
  }

  const costUsd = (r) => ((r.in_tok ?? 0) * PRICE_PER_M.audioIn + (r.out_tok ?? 0) * PRICE_PER_M.audioOut +
    (r.text_tok ?? 0) * PRICE_PER_M.textOut) / 1e6;

  /** x dùng để định giá: số đo thật khi đủ dữ liệu (≥ x_min_minutes phút, có token), không thì số giả định. */
  function chooseX(all) {
    const enough = all.billed_minutes >= num('x_min_minutes') && all.api_cost_usd > 0 && all.cost_per_min_usd != null;
    return enough ? { x: all.cost_per_min_usd, source: 'measured' } : { x: num('price_x'), source: 'assumed' };
  }

  /** Hệ số K của pricing-model.md: giá mỗi phút = (x + h) × T × K. */
  function pricing(x) {
    const [h, l, v, f, r, m, T] = ['price_h', 'price_l', 'price_v', 'price_f', 'price_r', 'price_m', 'usd_vnd'].map(num);
    const k = (fee) => ((1 + l) * (1 + v)) / ((1 - m) * (1 - fee) * (1 - r));
    const perMin = (fee, rr = r) => (x + h) * T * (((1 + l) * (1 + v)) / ((1 - m) * (1 - fee) * (1 - rr)));
    return { x, h, l, v, f, r, m, T, kStore: k(f), kDirect: ((1 + l) * (1 + v)) / (1 - m),
      perMinStore: perMin(f), perMinDirect: perMin(0, 0) };
  }

  /** Biên thực của một gói ở kênh [fee] (phí chợ) với chi phí mỗi phút x (USD). */
  function packMargin(p, x, fee) {
    const [h, l, v, r, T] = ['price_h', 'price_l', 'price_v', 'price_r', 'usd_vnd'].map(num);
    const net = (p.price_vnd / (1 + v)) * (1 - fee) * (1 - (fee > 0 ? r : 0));
    const cost = p.minutes * (x + h) * T * (1 + l);
    return net > 0 ? (net - cost) / net : 0;
  }

  /** Chỉ số kinh doanh trong khoảng [since, until). */
  function metrics(since, until = now() + 1) {
    const one = (sql, ...a) => db.prepare(sql).get(...a);
    const usage = one(`SELECT COALESCE(SUM(audio_seconds_sent),0) secs, COALESCE(SUM(input_audio_tokens),0) in_tok,
      COALESCE(SUM(output_audio_tokens),0) out_tok, COALESCE(SUM(output_text_tokens),0) text_tok, COUNT(*) sessions,
      COUNT(DISTINCT user_id) users FROM usage WHERE at >= ? AND at < ?`, since, until);
    const cost = costUsd(usage);
    const rev = one(`SELECT COALESCE(SUM(amount_vnd),0) vnd, COUNT(*) n FROM orders WHERE status='paid' AND paid_at >= ? AND paid_at < ?`, since, until);
    const v = num('price_v');
    const T = num('usd_vnd');
    const netVnd = rev.vnd / (1 + v); // chuyển khoản: không mất phí chợ
    const billedMin = usage.secs / 60;
    return {
      users_total: one('SELECT COUNT(*) n FROM users').n,
      users_new: one('SELECT COUNT(*) n FROM users WHERE created_at >= ? AND created_at < ?', since, until).n,
      users_active: usage.users,
      users_paying: one("SELECT COUNT(DISTINCT user_id) n FROM orders WHERE status='paid'").n,
      sessions: usage.sessions,
      billed_minutes: billedMin,
      tokens: { in: usage.in_tok, out: usage.out_tok, text: usage.text_tok },
      api_cost_usd: cost,
      api_cost_vnd: cost * T,
      cost_per_min_usd: billedMin > 0 ? cost / billedMin : null,
      revenue_vnd: rev.vnd,
      revenue_net_vnd: netVnd,
      orders_paid: rev.n,
      gross_profit_vnd: netVnd - cost * T,
      keys_issued: one('SELECT COUNT(*) n FROM key_issues WHERE at >= ? AND at < ?', since, until).n,
      orders_pending: one("SELECT COUNT(*) n FROM orders WHERE status='pending'").n,
      // Phút đã bán/tặng mà khách chưa dùng (nghĩa vụ phải phục vụ).
      outstanding_minutes: one('SELECT COALESCE(SUM(l.seconds),0) s FROM ledger l JOIN users u ON u.id = l.user_id').s / 60,
    };
  }

  return { get, set, num, balance, add, grantTrial, markTrialUsed, allowedEmails, packs, bank, createOrder, markPaid, cancelOrder,
    costUsd, pricing, packMargin, metrics, chooseX };
}
