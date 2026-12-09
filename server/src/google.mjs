// Kiểm tra ID token của "Đăng nhập bằng Google" (Android Credential Manager, iOS), không cần thư viện ngoài:
// chữ ký RS256 với khóa công khai của Google (JWKS, giữ 1 giờ), iss, aud (= một trong các client ID của expanda),
// hạn dùng, email đã xác minh. Không dùng client secret.
import { createPublicKey, verify } from 'node:crypto';
import { HttpError } from './app.mjs';

const CERTS = 'https://www.googleapis.com/oauth2/v3/certs';
const ISSUERS = new Set(['accounts.google.com', 'https://accounts.google.com']);

export function createGoogleVerifier({ clientIds, fetchFn = fetch, now = () => Math.floor(Date.now() / 1000) }) {
  let keys = null;
  let keysAt = 0;

  async function jwks(force) {
    if (!force && keys && now() - keysAt < 3600) return keys;
    const res = await fetchFn(CERTS);
    if (!res.ok) throw new HttpError(502, 'google_unreachable');
    const body = await res.json();
    keys = new Map((body.keys ?? []).map((k) => [k.kid, createPublicKey({ key: k, format: 'jwk' })]));
    keysAt = now();
    return keys;
  }

  const b64json = (s) => JSON.parse(Buffer.from(s, 'base64url').toString('utf8'));

  /** Trả {email, sub, name} nếu token hợp lệ; sai thì ném HttpError 401 invalid_google_token. */
  return async function verifyGoogle(idToken) {
    if (!clientIds?.length) throw new HttpError(503, 'google_not_configured');
    const parts = String(idToken ?? '').split('.');
    if (parts.length !== 3) throw new HttpError(401, 'invalid_google_token');
    let header, claims;
    try { header = b64json(parts[0]); claims = b64json(parts[1]); } catch { throw new HttpError(401, 'invalid_google_token'); }
    if (header.alg !== 'RS256') throw new HttpError(401, 'invalid_google_token');
    let key = (await jwks(false)).get(header.kid);
    if (!key) key = (await jwks(true)).get(header.kid); // Google vừa đổi khóa
    if (!key) throw new HttpError(401, 'invalid_google_token');
    const ok = verify('RSA-SHA256', Buffer.from(`${parts[0]}.${parts[1]}`), key, Buffer.from(parts[2], 'base64url'));
    const t = now();
    if (!ok || !ISSUERS.has(claims.iss) || !clientIds.includes(claims.aud) ||
      !(claims.exp > t - 60) || (claims.iat && claims.iat > t + 300)) {
      throw new HttpError(401, 'invalid_google_token');
    }
    if (claims.email_verified !== true && claims.email_verified !== 'true') throw new HttpError(403, 'email_not_verified_google');
    return { email: String(claims.email).toLowerCase(), sub: String(claims.sub), name: claims.name ?? null };
  };
}
