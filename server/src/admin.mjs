// Quản trị bằng dòng lệnh:
//   node src/admin.mjs users                 danh sách người dùng + mức dùng 24 h
//   node src/admin.mjs block <email>         khóa (app không lấy được key mới)
//   node src/admin.mjs unblock <email>
//   node src/admin.mjs revoke <email>        đăng xuất mọi thiết bị
import { openDb } from './db.mjs';

const db = openDb(process.env.DB_PATH || '/data/expanda.db');
const [cmd, email] = process.argv.slice(2);
const since = Math.floor(Date.now() / 1000) - 86400;

switch (cmd) {
  case 'users':
    console.table(db.prepare(`SELECT u.email, u.status,
        (SELECT COUNT(*) FROM devices d WHERE d.user_id = u.id AND d.revoked = 0) devices,
        (SELECT COUNT(*) FROM key_issues k WHERE k.user_id = u.id AND k.at > ?) keys_24h,
        (SELECT ROUND(COALESCE(SUM(audio_seconds_sent),0)/60.0,1) FROM usage s WHERE s.user_id = u.id AND s.at > ?) audio_min_24h,
        (SELECT COALESCE(SUM(input_audio_tokens),0) FROM usage s WHERE s.user_id = u.id AND s.at > ?) in_tok_24h,
        (SELECT COALESCE(SUM(output_audio_tokens),0) FROM usage s WHERE s.user_id = u.id AND s.at > ?) out_audio_tok_24h
      FROM users u ORDER BY u.id`).all(since, since, since, since));
    break;
  case 'block':
  case 'unblock': {
    const r = db.prepare('UPDATE users SET status = ? WHERE email = ?').run(cmd === 'block' ? 'blocked' : 'active', email);
    console.log(r.changes ? 'đã đổi' : 'không có email này');
    break;
  }
  case 'revoke': {
    const r = db.prepare('UPDATE devices SET revoked = 1 WHERE user_id = (SELECT id FROM users WHERE email = ?)').run(email);
    console.log(`đã thu hồi ${r.changes} thiết bị`);
    break;
  }
  default:
    console.log('lệnh: users | block <email> | unblock <email> | revoke <email>');
}
