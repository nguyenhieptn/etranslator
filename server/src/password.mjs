// Băm mật khẩu bằng scrypt (có sẵn trong Node). Dạng lưu: s1$<muối base64url>$<băm base64url>.
import { randomBytes, scrypt, timingSafeEqual } from 'node:crypto';

const PARAMS = { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 };
const KEYLEN = 32;

const derive = (password, salt) => new Promise((resolve, reject) =>
  scrypt(password.normalize('NFKC'), salt, KEYLEN, PARAMS, (e, k) => (e ? reject(e) : resolve(k))));

export async function hashPassword(password) {
  const salt = randomBytes(16);
  return `s1$${salt.toString('base64url')}$${(await derive(password, salt)).toString('base64url')}`;
}

/** So khớp; stored rỗng thì vẫn tốn thời gian như thật để không lộ tài khoản có tồn tại hay không. */
export async function verifyPassword(password, stored) {
  const [v, salt, want] = String(stored ?? '').split('$');
  if (v !== 's1' || !salt || !want) { await derive(password, Buffer.alloc(16)); return false; }
  const got = await derive(password, Buffer.from(salt, 'base64url'));
  const w = Buffer.from(want, 'base64url');
  return w.length === got.length && timingSafeEqual(got, w);
}
