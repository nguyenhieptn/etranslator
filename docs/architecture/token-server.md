# expanda: máy chủ cấp key tạm

Phiên bản 0.1 (08/12/2026). Chủ dự án chọn cách này ngày 08/12/2026, sau khi đã thử key tạm `st-` với WebSocket LiveTranslate 3.8 ([relay](relay.md) mục 9). Đây là kế hoạch, chưa lập trình.

## 1. Cách chạy

```
App ──(1) đăng nhập email + mã──▶ Máy chủ expanda (Singapore)
App ──(2) xin key tạm──────────▶ Máy chủ: kiểm tra tài khoản, số dư, giới hạn
                                  Máy chủ ──POST /api/v1/tokens (key gốc)──▶ Alibaba
App ◀─(3) {token st-, hạn, endpoint, model}
App ══(4) WebSocket 3.8, Authorization: Bearer st-…══▶ Alibaba Singapore (âm thanh đi thẳng)
App ──(5) báo mức dùng khi kết thúc phiên──▶ Máy chủ
```

- Key gốc chỉ nằm trên máy chủ. App không bao giờ thấy key gốc.
- Âm thanh không đi qua máy chủ của mình.

## 2. Máy chủ

| API | Việc |
|---|---|
| `POST /auth/start` | Gửi mã 6 số tới email |
| `POST /auth/verify` | Đổi mã lấy token phiên của thiết bị (dài hạn, thu hồi được) |
| `POST /qwen/token` | Kiểm tra tài khoản còn hoạt động, còn số dư, chưa vượt giới hạn; xin Alibaba key tạm hạn 300 s; trả `{token, expires_at, url, model}` |
| `POST /usage` | App báo mỗi phiên: số giây âm thanh đã gửi, token lấy từ `response.done` (số cộng dồn) |
| Trang quản trị | Khóa người dùng, đặt số dư và trần phút mỗi ngày, xem mức dùng, so với hóa đơn Alibaba |

Giới hạn ở `/qwen/token`: số lần cấp theo người (ví dụ ≤ 30 lần/giờ) và trần chi tiêu ngày của toàn hệ thống. Đây là chỗ kiểm soát duy nhất, vì phiên đã mở thì key hết hạn cũng không cắt được.

## 3. App

- Cài đặt: thay ô nhập key bằng đăng nhập email. Giữ chế độ nhập key thẳng cho bản gỡ lỗi.
- `QwenSession`: trước mỗi lần nối hoặc nối lại thì lấy key tạm từ một `TokenProvider`. Dùng lại key còn hạn trên 20 s, khỏi gọi máy chủ mỗi lần nối lại.
- Máy chủ không với tới được thì vẫn nối lại được bằng key còn hạn; hết hạn thì báo lỗi như mất mạng và thử lại theo `Backoff`.
- Cuối phiên gửi `/usage`. Gửi không được thì lưu lại và gửi sau.

## 4. Khác với relay

- **Mất:** đếm phút chính xác và cắt ngay khi hết số dư (phút dựa vào app báo, đối soát với hóa đơn Alibaba); địa chỉ IP BGP Pro cho đường từ Trung Quốc (app nối thẳng `dashscope-intl.aliyuncs.com`).
- **Được:** máy chủ nhỏ, rẻ, không thêm độ trễ, không phải xếp lượt WebSocket.
- Đăng nhập, số dư và trang quản trị dùng lại được nếu sau này chuyển sang relay.

## 5. Chưa kiểm chứng

- Đường từ trong Trung Quốc tới `dashscope-intl.aliyuncs.com` và tới máy chủ expanda ở Singapore.
- Giới hạn số lần xin key tạm của Alibaba (tài liệu không nêu).

## 6. Bản thử trên máy expsolution (08/12/2026)

- Mã: `server/` (Node 22, SQLite có sẵn trong Node, chỉ phụ thuộc `nodemailer`). Thử: `cd server && npm test`.
- Chạy ở `exp@expsolution:~/expanda-token`, container `expanda-token`, cổng `127.0.0.1:8010`; dữ liệu `~/expanda-token/data/expanda.db`; cấu hình `.env` (chmod 600, không commit).
- Tên miền `expanda.expsolution.io`: Cloudflare lo HTTPS → nginx cổng 80 (`server/deploy/expanda.expsolution.io.conf`) → container.
- Cập nhật mã: `server/deploy/deploy.sh`. Quản trị: `ssh expsolution 'docker exec expanda-token node src/admin.mjs users'` (block/unblock/revoke `<email>`).
- Chỉ email trong `ALLOWED_EMAILS` đăng nhập được.
- Gửi mã: máy chủ tự gửi thẳng tới MX người nhận (cổng 25, EHLO `mail.expsolution.io`, ký DKIM selector `dkim` bằng khóa của Mailu chép vào `data/dkim.key`), không cần Mailu chạy (Mailu đang tắt). Thử 08/12/2026 tới Gmail: vào Hộp thư đến, SPF/DKIM/DMARC đều pass, mất khoảng 6 s.
- Lưu ý Trung Quốc: Gmail bị chặn ở đại lục, người dùng ở đó cần email đọc được tại chỗ (QQ, 163). Chưa thử gửi tới QQ/163.
- Đã thử trọn luồng trên máy chủ: đăng nhập → `/v1/qwen/token` → key `st-` mở được phiên Qwen 3.8 từ Mac.

## 7. Tài khoản: tên đăng nhập + email + mật khẩu (chủ dự án duyệt 08/12/2026)

Thay cho "đăng nhập chỉ bằng mã email" ở mục 2. Đăng nhập Google để sau (không chạy ở Trung Quốc; có Google thì iOS phải có thêm đăng nhập bằng Apple).

| API | Việc |
|---|---|
| `POST /v1/auth/register {username, email, password}` | Tạo tài khoản chưa xác minh, gửi mã 6 số tới email |
| `POST /v1/auth/verify {email, code, device}` | Xác minh email (cũng là đăng nhập bằng mã); trả token thiết bị |
| `POST /v1/auth/login {login, password, device}` | `login` là tên đăng nhập hoặc email. Chưa xác minh: lỗi `email_not_verified` kèm email |
| `POST /v1/auth/google {id_token, device}` | ID token Google (aud ∈ `GOOGLE_CLIENT_IDS`, email đã xác minh). Email có tài khoản thì vào tài khoản đó; chưa có thì tạo (tên lấy từ email) + dùng thử. Lỗi: `invalid_google_token`, `email_not_verified_google`, `email_not_allowed` |
| `POST /v1/auth/start {email}` | Gửi (lại) mã: quên mật khẩu, gửi lại mã xác minh. Cách nhau ≥ 60 s |
| `POST /v1/auth/reset {email, code, password, device}` | Đặt mật khẩu mới, thu hồi token mọi máy, trả token mới |
| `POST /v1/auth/logout` | Thu hồi token của máy này |
| `POST /v1/account/delete {password}` | Xóa tài khoản (bắt buộc với hai chợ); số liệu dùng giữ lại không gắn email |

- Tên đăng nhập 3–20 ký tự `a-z 0-9 _ .`, không phân biệt hoa thường, không đứng đầu/cuối bằng `_` `.`. Mật khẩu ≥ 8 ký tự, băm scrypt (`server/src/password.mjs`).
- Sai mật khẩu 5 lần thì khóa 15 phút; lỗi đăng nhập không cho biết tài khoản có tồn tại hay không.
- Tài khoản cũ đăng nhập bằng mã (chưa có mật khẩu) đăng ký lại được bằng cùng email.
- App Android: chưa đăng nhập thì hiện màn tài khoản (`ui/AuthScreen.kt`); token thiết bị mã hóa bằng Keystore (`account/Account.kt`);
  `QwenSession` hỏi `Account.qwenAuth()` trước mỗi lần nối (dùng lại key còn hạn > 20 s); cuối phiên báo `/v1/usage`
  (hàng đợi, gửi lại khi có mạng). Cài đặt > Tài khoản: Đăng xuất, Xóa tài khoản. Engine Audio Realtime (thử) vẫn dùng key gõ tay.

## 8. Tính tiền và trang quản trị (08/12/2026)

Theo [mô hình kinh doanh](../product/business-model.md) và [mô hình định giá](../product/pricing-model.md).

- **Đơn vị:** giây âm thanh thực gửi lên Alibaba (đề xuất ở business-model mục 7.1). Số dư = tổng bảng `ledger`
  (dùng thử, mua gói, tặng, điều chỉnh: cộng; dùng: trừ).
- **Tiền: USD cho toàn hệ thống** (09/12/2026): giá gói (`packs.price_usd`), đơn (`orders.amount_usd`), sổ phút
  (`ledger.amount_usd`), doanh thu/lãi gộp/giá sàn ở /admin, màn Gói phút trong app. Chỉ chuyển khoản VietQR dùng VND:
  `orders.amount_vnd` = giá USD × tỷ giá `usd_vnd` (Cài đặt của /admin) làm tròn LÊN 1.000 đ, chốt lúc tạo đơn.
  Gói mẫu: 30 phút $1.99, 120 phút $6.49, 300 phút $14.99, 600 phút $27.99. Dữ liệu VND cũ được quy đổi một lần
  khi máy chủ mở cơ sở dữ liệu (`db.mjs`); cột `packs.price_vnd`, `ledger.amount_vnd` không dùng nữa.
- **Dùng thử 10 phút** (sửa được trong /admin): cộng ở lần đầu đăng nhập được của mỗi email; nhớ bằng băm email
  (`trial_emails`) nên xóa tài khoản rồi đăng ký lại không được dùng thử lần nữa.
- **Chặn khi hết phút:** `/v1/qwen/token` trả 402 `no_balance`. App báo `/v1/usage` mỗi 30 s trong lúc dịch (số
  cộng dồn của phiên, máy chủ trừ phần tăng thêm); máy chủ trả số dư, về 0 thì app dừng. Vì app nối thẳng Qwen, phiên
  đang mở chỉ bị dừng ở phía app: dùng lố tối đa ~30 s, hoặc hơn nếu app bị sửa. Muốn chặn cứng thì cần relay.
- **Thanh toán bản đầu:** chuyển khoản ngân hàng. App tạo đơn (`/v1/billing/orders`), hiện mã VietQR (ảnh từ
  img.vietqr.io) và mã đơn làm nội dung chuyển khoản; quản trị đối soát sao kê rồi bấm "Đã nhận tiền" để cộng phút.
  Chưa điền tài khoản ngân hàng trong /admin thì app ẩn nút mua. Google Play Billing / App Store để sau (cột
  "Google Play" của gói đã có chỗ ghi mã sản phẩm). Lưu ý: bán phút dùng trong app qua chợ thì chợ bắt dùng thanh
  toán của chợ; chuyển khoản chỉ hợp lệ cho bản phát hành ngoài chợ hoặc khách doanh nghiệp. Chưa đối chiếu chính sách.
- **Đăng nhập web + quyền quản trị** (09/12/2026): trang chủ có đăng nhập (mật khẩu hoặc Google), phiên cookie `xps`
  30 ngày (`web.mjs`). Tài khoản `role='admin'` vào /admin bằng phiên này; `ADMIN_EMAILS` trong `.env` đặt quyền khi khởi
  động; cấp/bỏ quyền ở tab Người dùng (không tự bỏ quyền của mình được).
- **Trang `/admin`** (tài khoản quản trị, hoặc mật khẩu dự phòng `ADMIN_PASSWORD` trong `.env`, cookie HttpOnly 12 giờ, khóa 15 phút sau 5 lần sai):
  - Tổng quan: doanh thu, chi phí API (tính từ token: 7,5 / 30 / 20 USD mỗi 1 triệu), lãi gộp, phút đã dịch,
    x đo được (USD mỗi phút), người dùng, phút khách còn giữ, biểu đồ theo ngày và bảng số.
  - Người dùng: số dư, đã dùng, chi phí, đã trả; chi tiết: sổ phút, thiết bị, phiên; cộng/trừ phút, khóa, đăng xuất mọi máy.
  - Đơn hàng: xác nhận đã nhận tiền / hủy.
  - Gói & giá: sửa gói; biên thực của từng gói theo x đo được, cho chuyển khoản và qua chợ; giá sàn theo công thức K.
  - Cài đặt: phút dùng thử, tỷ giá, tham số định giá (m, h, ℓ, v, f, r), tài khoản nhận chuyển khoản, danh sách email
    được đăng ký (thay `ALLOWED_EMAILS` khi điền).
- App: Cài đặt > Gói phút (`ui/BillingSection.kt`): số dư, mua gói, đơn gần đây, lịch sử phút.


### Ví tiền thay số phút (09/12/2026)
- Số dư là tiền USD: `ledger.credit_micro` (micro-USD, số nguyên). Dịch trừ giây âm thanh thực gửi × `price_per_min` / 60
  (mặc định $0,066/phút, sửa ở /admin > Cài đặt); `ledger.seconds` vẫn ghi để thống kê. Dùng thử = `trial_usd` ($0,66).
- Gói = nạp có thưởng: khách trả `packs.price_usd`, ví nhận `packs.credit_usd` (vd $6,49 → $7,92). Quản trị nạp hộ theo
  gói (`POST /admin/api/users/:id/topup {pack_id}` = đơn `method='admin'` đã trả, tính doanh thu); tặng/trừ $ tự do ở
  `/grant {usd}` (không tính doanh thu).
- Mỗi lần dịch MỘT dòng sổ (`billing.charge` cộng dồn vào dòng `usage` cùng `ref` = session_id); lịch sử trả về app và
  /admin gộp theo ngày (`ledgerSummary`). Lúc nâng cấp: phút cũ quy ra tiền theo đơn giá, các dòng cũ cùng phiên được gộp.
- API vẫn trả `balance_seconds` (= số dư / đơn giá) cho app cũ, thêm `balance_usd`, `price_per_min`.

### Thanh toán tự động (09/12/2026, `server/src/pay.mjs`)
- **Chuyển khoản tự xác nhận (SePay):** SePay theo dõi tài khoản nhận tiền và gọi `POST /v1/pay/sepay`
  (header `Authorization: Apikey <SEPAY_API_KEY>`). Nội dung có mã đơn `XP……` và đủ số VND thì đơn thành đã trả, ví
  được nạp. Thiếu tiền/không có mã/tiền ra: ghi bảng `payments` (status underpaid/no_order/…) để quản trị xử lý tay.
  App hỏi `/v1/billing` mỗi 4 s khi đang mở màn chuyển khoản và báo ngay khi tiền về (`transfer_auto`).
- **Google Play Billing:** gói = sản phẩm một lần tiêu hao trên Play Console, mã = `packs.play_product_id` (trống = mã
  gói). App (`account/PlayStore.kt`, billing-ktx 8) mua với `obfuscatedAccountId = account_tag` (`u<id>`), gửi
  purchase token tới `POST /v1/billing/play`; máy chủ hỏi Android Publisher API bằng service account (`PLAY_SA_PATH`,
  quyền xem tài chính/quản lý đơn hàng), nạp ví một lần (bảng `payments`), rồi consume. Giao dịch chưa tới máy chủ được
  gửi lại khi mở màn Ví (`recover`). Doanh thu thực nhận của đơn qua chợ trừ phí chợ `price_f`.
- App cài từ Google Play thì ẩn nút chuyển khoản (chính sách Play về hàng số). Chưa cấu hình thì nút tương ứng ẩn.
- Chưa làm: App Store (StoreKit 2; màn Ví trên iPhone đã có, 11/12/2026); nạp tiền trên trang web.
