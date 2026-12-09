// Gửi mã đăng nhập. Ba chế độ:
//  - SMTP_URL đặt sẵn: gửi qua máy chủ SMTP đó.
//  - DKIM_KEY_PATH đặt sẵn: tự gửi thẳng tới MX của người nhận (cổng 25), ký DKIM. Cần SPF/PTR cho IP máy chủ.
//  - Không đặt gì: chỉ ghi mã ra nhật ký (chế độ thử).
import { promises as dns } from 'node:dns';
import { readFileSync } from 'node:fs';

function message(cfg, to, code) {
  return {
    from: cfg.mailFrom,
    to,
    subject: `expanda: mã đăng nhập ${code}`,
    text: `Mã đăng nhập expanda của bạn: ${code}\n\nMã có hiệu lực 10 phút. Nếu bạn không yêu cầu, hãy bỏ qua email này.\n\n` +
          `Your expanda sign-in code: ${code} (valid for 10 minutes).\n你的 expanda 登录验证码：${code}（10 分钟内有效）。`,
  };
}

export function mailMode(cfg) {
  return cfg.smtpUrl ? 'smtp' : cfg.dkimKeyPath ? 'direct' : 'log';
}

export function makeMailer(cfg, log) {
  const mode = mailMode(cfg);
  if (mode === 'log') return async (to, code) => log(`mail chưa cấu hình: mã cho ${to} là ${code}`);

  let nodemailer;
  const load = async () => (nodemailer ??= (await import('nodemailer')).default);

  if (mode === 'smtp') {
    let transport;
    return async (to, code) => {
      transport ??= (await load()).createTransport(cfg.smtpUrl);
      await transport.sendMail(message(cfg, to, code));
    };
  }

  const dkim = {
    domainName: cfg.dkimDomain,
    keySelector: cfg.dkimSelector,
    privateKey: readFileSync(cfg.dkimKeyPath, 'utf8'),
  };
  return async (to, code) => {
    const nm = await load();
    const domain = to.split('@')[1];
    const mxs = (await dns.resolveMx(domain)).sort((a, b) => a.priority - b.priority);
    if (!mxs.length) throw new Error(`không có MX cho ${domain}`);
    let lastErr;
    for (const mx of mxs.slice(0, 3)) {
      try {
        const t = nm.createTransport({ host: mx.exchange, port: 25, secure: false, name: cfg.ehloName,
          connectionTimeout: 15_000, greetingTimeout: 15_000, socketTimeout: 30_000,
          tls: { servername: mx.exchange }, dkim });
        const info = await t.sendMail(message(cfg, to, code));
        log(`mail gửi tới ${domain} qua ${mx.exchange}: ${info.response}`);
        return;
      } catch (e) {
        lastErr = e;
        log(`mail qua ${mx.exchange} lỗi: ${e.message}`);
      }
    }
    throw lastErr;
  };
}
