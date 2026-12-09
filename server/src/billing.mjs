// Tính tiền: ví USD, dùng thử, gói nạp, đơn hàng, chỉ số kinh doanh.
// Số dư = tổng ledger.credit_micro (micro-USD). Dịch trừ giây âm thanh thực gửi × price_per_min / 60; ledger.seconds
// vẫn ghi số giây để thống kê. Gói: khách trả price_usd, ví nhận credit_usd (có thưởng).
// Tiền: USD cho toàn hệ thống; chỉ chuyển khoản VietQR quy ra VND theo tỷ giá usd_vnd lúc tạo đơn.
// Mô hình và công thức giá: docs/product/business-model.md, docs/product/pricing-model.md.
import { createHash, randomBytes } from 'node:crypto';

const now = () => Math.floor(Date.now() / 1000);

// Giá Alibaba (Singapore), USD cho 1 triệu token.
export const PRICE_PER_M = { audioIn: 7.5, audioOut: 30, textOut: 20 };

/** Giá trị mặc định của bảng settings (sửa trong /admin > Cài đặt). */
export const DEFAULTS = {
  price_per_min: '0.066',   // USD trừ mỗi phút âm thanh thực gửi
  trial_usd: '0.66',        // tiền dùng thử tặng khi tài khoản được kích hoạt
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

  const M = 1e6;
  const rate = () => num('price_per_min');

  /** Số dư ví (USD). */
  function balance(userId) {
    return db.prepare('SELECT COALESCE(SUM(credit_micro), 0) c FROM ledger WHERE user_id = ?').get(userId).c / M;
  }

  /** Số dư quy ra giây theo đơn giá hiện tại (cho app cũ đọc balance_seconds). */
  const balanceSeconds = (userId) => (rate() > 0 ? (balance(userId) / rate()) * 60 : 0);

  /** Một dòng sổ: [usd] cộng (+) hoặc trừ (-) vào ví; [seconds] chỉ để thống kê; [amount] = tiền khách đã trả. */
  function add(userId, kind, usd, { seconds = 0, amount = 0, ref = null, note = null, actor = 'system' } = {}) {
    db.prepare('INSERT INTO ledger(user_id, at, kind, seconds, credit_micro, amount_usd, ref, note, actor) VALUES (?,?,?,?,?,?,?,?,?)')
      .run(userId, now(), kind, seconds, Math.round(usd * M), amount, ref, note, actor);
  }

  /** Trừ tiền cho [seconds] giây âm thanh của phiên [ref]: mỗi phiên MỘT dòng, cộng dồn vào dòng đó. */
  function charge(userId, ref, seconds) {
    const micro = Math.round((seconds * rate() / 60) * M);
    const r = db.prepare("UPDATE ledger SET seconds = seconds - ?, credit_micro = credit_micro - ? WHERE user_id = ? AND kind = 'usage' AND ref = ?")
      .run(seconds, micro, userId, ref);
    if (!r.changes) {
      db.prepare("INSERT INTO ledger(user_id, at, kind, seconds, credit_micro, ref, actor) VALUES (?,?,'usage',?,?,?,'app')")
        .run(userId, now(), -seconds, -micro, ref);
    }
  }

  /** Dùng thử: mỗi email một lần, kể cả khi xóa tài khoản rồi đăng ký lại (giữ băm email). */
  function grantTrial(user) {
    const h = emailHash(user.email);
    if (db.prepare('SELECT 1 FROM trial_emails WHERE email_hash = ?').get(h)) return false;
    const usd = num('trial_usd');
    db.prepare('INSERT INTO trial_emails(email_hash, at) VALUES (?,?)').run(h, now());
    if (usd > 0) add(user.id, 'trial', usd, { note: 'dùng thử' });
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
    return db.prepare(`SELECT * FROM packs ${all ? '' : 'WHERE active = 1'} ORDER BY sort, price_usd`).all();
  }

  function bank() {
    return { name: get('bank_name'), bin: get('bank_bin'), account: get('bank_account'), holder: get('bank_holder') };
  }

  /** Số VND phải chuyển khoản cho [usd]: theo tỷ giá usd_vnd, làm tròn LÊN tới 1.000 đ. */
  const transferVnd = (usd) => Math.ceil((usd * num('usd_vnd')) / 1000) * 1000;

  /** Đơn mua gói. [method] 'admin' = quản trị nạp hộ (khách trả ngoài hệ thống), được tính vào doanh thu. */
  function createOrder(user, packId, method = 'transfer') {
    const p = db.prepare(`SELECT * FROM packs WHERE id = ? ${method === 'admin' ? '' : 'AND active = 1'}`).get(packId);
    if (!p) return null;
    let code;
    do { code = 'XP' + randomBytes(4).toString('hex').toUpperCase().slice(0, 6); }
    while (db.prepare('SELECT 1 FROM orders WHERE code = ?').get(code));
    db.prepare(`INSERT INTO orders(code, user_id, pack_id, minutes, amount_usd, credit_usd, amount_vnd, method, created_at)
      VALUES (?,?,?,?,?,?,?,?,?)`).run(code, user.id, p.id, p.minutes, p.price_usd, p.credit_usd,
      method === 'transfer' ? transferVnd(p.price_usd) : 0, method, now());
    return db.prepare('SELECT * FROM orders WHERE code = ?').get(code);
  }

  /** Đánh dấu đơn đã trả tiền và nạp tiền vào ví (một lần). */
  function markPaid(orderId, actor = 'admin', note = null) {
    const o = db.prepare('SELECT * FROM orders WHERE id = ?').get(orderId);
    if (!o || o.status !== 'pending') return false;
    db.prepare("UPDATE orders SET status = 'paid', paid_at = ?, note = COALESCE(?, note) WHERE id = ?").run(now(), note, o.id);
    add(o.user_id, 'purchase', o.credit_usd, { amount: o.amount_usd, ref: o.code, note: `gói ${o.pack_id}`, actor });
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

  /** Hệ số K của pricing-model.md: giá mỗi phút (USD) = (x + h) × K. [T] chỉ để quy ra VND khi chuyển khoản. */
  function pricing(x) {
    const [h, l, v, f, r, m, T] = ['price_h', 'price_l', 'price_v', 'price_f', 'price_r', 'price_m', 'usd_vnd'].map(num);
    const k = (fee) => ((1 + l) * (1 + v)) / ((1 - m) * (1 - fee) * (1 - r));
    const perMin = (fee, rr = r) => (x + h) * (((1 + l) * (1 + v)) / ((1 - m) * (1 - fee) * (1 - rr)));
    return { x, h, l, v, f, r, m, T, kStore: k(f), kDirect: ((1 + l) * (1 + v)) / (1 - m),
      perMinStore: perMin(f), perMinDirect: perMin(0, 0) };
  }

  /** Biên thực của một gói ở kênh [fee] (phí chợ) với chi phí mỗi phút x (USD). */
  function packMargin(p, x, fee) {
    const [h, l, v, r] = ['price_h', 'price_l', 'price_v', 'price_r'].map(num);
    const net = (p.price_usd / (1 + v)) * (1 - fee) * (1 - (fee > 0 ? r : 0));
    const cost = (rate() > 0 ? p.credit_usd / rate() : 0) * (x + h) * (1 + l); // số phút ví nhận dùng được
    return net > 0 ? (net - cost) / net : 0;
  }

  /** Chỉ số kinh doanh trong khoảng [since, until). */
  function metrics(since, until = now() + 1) {
    const one = (sql, ...a) => db.prepare(sql).get(...a);
    const usage = one(`SELECT COALESCE(SUM(audio_seconds_sent),0) secs, COALESCE(SUM(input_audio_tokens),0) in_tok,
      COALESCE(SUM(output_audio_tokens),0) out_tok, COALESCE(SUM(output_text_tokens),0) text_tok, COUNT(*) sessions,
      COUNT(DISTINCT user_id) users FROM usage WHERE at >= ? AND at < ?`, since, until);
    const cost = costUsd(usage);
    const rev = one(`SELECT COALESCE(SUM(amount_usd),0) usd, COUNT(*) n,
      COALESCE(SUM(CASE WHEN method IN ('google_play','app_store') THEN amount_usd ELSE 0 END),0) store
      FROM orders WHERE status='paid' AND paid_at >= ? AND paid_at < ?`, since, until);
    const v = num('price_v');
    // Thực nhận: trừ VAT; đơn qua chợ trừ thêm phí chợ f (chuyển khoản, quản trị nạp: không mất phí).
    const net = (rev.usd - rev.store * num('price_f')) / (1 + v);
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
      cost_per_min_usd: billedMin > 0 ? cost / billedMin : null,
      revenue_usd: rev.usd,
      revenue_net_usd: net,
      orders_paid: rev.n,
      gross_profit_usd: net - cost,
      keys_issued: one('SELECT COUNT(*) n FROM key_issues WHERE at >= ? AND at < ?', since, until).n,
      orders_pending: one("SELECT COUNT(*) n FROM orders WHERE status='pending'").n,
      // Tiền đã nạp/tặng mà khách chưa dùng (nghĩa vụ phải phục vụ).
      outstanding_usd: one('SELECT COALESCE(SUM(l.credit_micro),0) c FROM ledger l JOIN users u ON u.id = l.user_id').c / M,
      // Tiền đã trừ khỏi ví vì dịch trong kỳ (theo đơn giá; kể cả tiền dùng thử/tặng).
      charged_usd: -one("SELECT COALESCE(SUM(credit_micro),0) c FROM ledger WHERE kind = 'usage' AND at >= ? AND at < ?", since, until).c / M,
    };
  }

  return { get, set, num, rate, balance, balanceSeconds, add, charge, grantTrial, markTrialUsed, allowedEmails, packs, bank, transferVnd, createOrder, markPaid, cancelOrder,
    costUsd, pricing, packMargin, metrics, chooseX };
}
