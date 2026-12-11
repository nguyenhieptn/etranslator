# eTranslator (Android)

App dịch giọng nói → giọng nói thời gian thực cho cá nhân, chạy trên **Samsung Galaxy S25**,
nghe/nói qua **Bose QuietComfort Ultra Earbuds** (Bluetooth), engine **Qwen LiveTranslate** (Alibaba Cloud Model Studio).
Cặp ngôn ngữ: Việt ⇄ Trung, Anh ⇄ Trung, Anh/Trung → Việt. Sẽ dùng chính ở **Trung Quốc**.

## Engine (đã chốt)
- Model: `qwen3.8-livetranslate-flash-realtime` (WebSocket Realtime API). KHÔNG dùng `qwen3-livetranslate` cũ (tiếng Việt chỉ ra text).
  - Tiếng Việt, Trung, Anh đều có speech output ở bản 3.8 / 3.5.
- Endpoint Singapore (International):
  `wss://{WorkspaceId}.ap-southeast-1.maas.aliyuncs.com/api-ws/v1/realtime?model=qwen3.8-livetranslate-flash-realtime`
  (hoặc `wss://dashscope-intl.aliyuncs.com/api-ws/v1/realtime?model=...`)
- Auth: header `Authorization: Bearer <API_KEY>` (OkHttp WebSocket hỗ trợ custom header).
- Audio: input PCM16 mono 16 kHz, output PCM 24 kHz (base64 trong event audio delta). Voice mặc định `Tina`.
- `session.output_modalities`: `["text","audio"]` (mặc định).
- Turn detection mặc định: `speaker_detection`. Có `enable_voice_clone` (frequency `once`).
- Chỉ gửi audio SAU khi nhận `session.updated`. Gửi `session.finish` trước khi đóng socket.
- **Field config/event của 3.8 KHÁC 3.5 — không trộn.** Đọc kỹ trước khi code:
  - https://www.alibabacloud.com/help/en/model-studio/livetranslate-realtime-websocket-access
  - https://www.alibabacloud.com/help/en/document_detail/2983281.html
  - https://www.alibabacloud.com/help/en/model-studio/live-translator-client-events
  - https://www.alibabacloud.com/help/en/model-studio/live-translator-server-events
- Rate limit: 10 RPM (tính theo số lần MỞ kết nối WebSocket), 100k TPM.
- Chi phí (Singapore): audio in 7.5 USD/1M tok (7 tok/s), audio out 30 USD/1M tok (12.5 tok/s), text out 20 USD/1M.
  ≈ 1–1.8 USD/giờ.

### Giao thức 3.8 đã đối chiếu tài liệu (11/2026)
- Luồng: mở socket → `session.created` → gửi `session.update` → `session.updated` → `input_audio_buffer.append`
  → `session.finish` → chờ `session.finished` → đóng. Không dùng `response.create`.
- `session.update` (3.8, cấu trúc lồng): `output_modalities`, `audio.input.format {type:"pcm", sample_rate:16000}`,
  `audio.output.voice`, `enable_voice_clone` + `voice_clone_options.frequency` (`never|once|always`),
  `translation.language` (ngôn ngữ đích; nguồn tự nhận diện).
  Khi clone với `once`/`always`, voice phải là `"default"`.
- Event 3.8: `conversation.item.input_audio_transcription.delta|completed` (câu gốc),
  `response.audio_transcript.delta|done` (text dịch khi có audio), `response.text.delta|done` (chỉ text),
  `response.audio.delta` (base64 PCM 24 kHz), `response.done` (usage CỘNG DỒN), `error`.
  Tên của 3.5 (`...transcription.text`, `response.audio_transcript.text`, `session.modalities`, `session.voice`,
  `input_audio_format`) KHÔNG dùng.
- Ở 3.8, phiên âm câu gốc luôn bật, không tắt được và không tính phí
  (ghi chú "tắt `input_audio_transcription`" chỉ đúng với 3.5).
- Server tự đóng với lỗi "no semantic result after merged audio exceeded 30s" (trước là 60 s) → reconnect và gửi lại
  `session.update`. Bị rate limit: close code 1007 → reconnect với backoff lũy thừa. Nhưng server dùng 1007 cho MỌI lý do
  đóng (xem "Rớt kết nối" bên dưới).

### Engine thứ hai: Audio Realtime của gói Token Plan (thêm 11/2026)
- `qwen-audio-3.0-realtime-plus` (key Token Plan `sk-sp-...`), app ra lệnh cho nó làm phiên dịch; chọn engine trong Cài đặt.
  Giao thức, cách chốt câu và các lỗi đã gặp: `app/src/main/java/app/etranslator/qwen/CLAUDE.md`.

## Kiến trúc
- Giai đoạn 1 (dùng cá nhân): app kết nối THẲNG Qwen, không server trung gian.
  - API key loại **Custom**, chỉ mở quyền model livetranslate; đặt cảnh báo chi tiêu.
  - KHÔNG hardcode key. Nhập key ở màn Settings, lưu mã hóa bằng Android Keystore. Không commit key.
- Giai đoạn 2 (chia sẻ app): temporary API key (`st-...`, TTL 1–1800 s) cấp bởi 1 hàm backend nhỏ;
  app lấy token mới trước mỗi lần (re)connect.
- 08/12/2026 đã chọn cách này cho bước hiện tại thay relay: máy chủ `server/` (bản thử ở `expanda.expsolution.io`)
  cấp key tạm qua `POST /v1/qwen/token`. Đã thử: `st-` mở được WebSocket 3.8; hạn ngắn nhất thực tế 60 s; key hết hạn
  bị từ chối lúc bắt tay nhưng phiên đang mở không bị cắt. Kế hoạch và cách triển khai: `docs/architecture/token-server.md`.
- Tài khoản (08/12/2026): đăng ký tên đăng nhập + email + mật khẩu, email xác minh bằng mã 6 số.
  Đăng nhập bằng Google (09/12/2026): app lấy ID token (Android: Credential Manager với client Web
  `GOOGLE_WEB_CLIENT_ID` trong `account/GoogleSignIn.kt`; client Android = package + SHA-1 khóa ký, chỉ đăng ký trên
  Console), máy chủ kiểm tra chữ ký/aud (`server/src/google.mjs`, `GOOGLE_CLIENT_IDS`) ở `POST /v1/auth/google`; email đã có
  tài khoản thì vào tài khoản đó, chưa có thì tạo mới + dùng thử. KHÔNG dùng client secret. Ở Trung Quốc Google bị chặn
  (cần VPN) nên mật khẩu vẫn là cách chính. iOS có Google thì App Store bắt có thêm Đăng nhập bằng Apple.
  Trang chính sách bảo mật: `/privacy` (`server/src/privacy.html`).
  Đăng ký mở cho mọi người (09/12/2026): email ngoài `allowed_emails` (Cài đặt của /admin) tạo tài khoản `pending`:
  đăng nhập được nhưng `POST /v1/qwen/token` trả 403 `account_pending`, chưa có dùng thử; quản trị bấm Duyệt ở tab
  Người dùng thì thành `active` và được tặng phút dùng thử. `allowed_emails` giờ là danh sách "duyệt sẵn". App chưa đăng nhập thì hiện
  `ui/AuthScreen.kt`; `account/Account.kt` giữ token thiết bị (Keystore), cấp `QwenAuth` cho `QwenSession` trước MỖI lần nối
  và báo mức dùng mỗi 30 s (số cộng dồn). Đã đăng nhập thì LiveTranslate KHÔNG dùng key gõ tay; Audio Realtime vẫn dùng key gõ tay.
- Trang web (09/12/2026): trang chủ `https://expanda.expsolution.io` cho đăng nhập bằng cùng tài khoản app (tên/email +
  mật khẩu, hoặc Google Identity Services với client Web; origin phải nằm trong "Authorized JavaScript origins").
  Phiên web = cookie `xps` (`server/src/web.mjs`, bảng `web_sessions`). Tài khoản `role = 'admin'` thấy nút "Vào trang
  quản trị" và dùng /admin không cần mật khẩu riêng; `ADMIN_EMAILS` (.env) đặt quyền lúc khởi động, cấp/bỏ quyền ở
  /admin > Người dùng. `ADMIN_PASSWORD` vẫn dùng được (dự phòng).
- Tính tiền (08/12/2026): đơn vị tiền là USD cho toàn hệ thống (09/12/2026; chuyển khoản VietQR quy ra VND theo tỷ giá
  `usd_vnd` lúc tạo đơn). Số dư là ví tiền USD (09/12/2026; micro-USD, trừ giây âm thanh thực gửi × đơn giá/phút),
  dùng thử $0,66/email, hết tiền thì máy chủ trả 402 và app dừng; gói = nạp có thưởng, chuyển khoản (VietQR) ở
  Cài đặt > Ví & nạp tiền; quản trị nạp hộ theo gói. Mỗi lần dịch một dòng sổ, lịch sử gộp theo ngày.
  Nạp trong app (09/12/2026): Google Play Billing (`account/PlayStore.kt`, máy chủ kiểm và consume, `PLAY_SA_PATH`)
  và chuyển khoản tự xác nhận qua webhook SePay (`SEPAY_API_KEY`); chưa cấu hình thì nút ẩn; app cài từ Play thì ẩn
  chuyển khoản. Chi tiết: `server/src/pay.mjs`, `docs/architecture/token-server.md`. Trang quản trị `https://expanda.expsolution.io/admin`
  (`server/src/admin.html`, `adminApi.mjs`). Chi tiết: `docs/architecture/token-server.md` mục 8.
- Endpoint/region/key để trong cấu hình để đổi Singapore ⇄ Beijing (`dashscope.aliyuncs.com`) không cần sửa code.

### Mã nguồn (`app/src/main/java/app/etranslator/`)
- Mã dùng chung Android + iOS (Kotlin Multiplatform, chọn 09/12/2026): module `shared/` (`commonMain`, `androidMain`, `iosMain`).
  Đã chuyển: giao thức Qwen (`qwen/QwenSession.kt`, `Reconnect.kt`), API tài khoản (`account/AccountApi.kt`), lọc theo chữ và
  tính đặc trưng âm thanh (`lang/LangFilter.kt`, `LangScorer.kt`, `WhisperFbank.kt`, `EcapaFbank.kt`), logic cổng ngôn ngữ
  (`lang/GateLogic.kt`; luồng riêng: Android `LanguageGate`, iOS `LangGate`), logic Silero VAD (`audio/SileroVad.kt`; chạy
  mô hình qua `SileroNet`) và cắt đoạn nói của micro (`audio/SpeechSegmenter.kt`, 2 s sau / 0,6 s trước tiếng nói). Phần riêng nền tảng
  đi qua interface: WebSocket `WsConnector` (Android `OkHttpWs`, iOS `KtorWs`), HTTP `HttpCall` (`OkHttpCall`/`KtorCall`),
  khóa `platform.Lock`, nhật ký `platform.Log.sink` (Android gắn vào `EventLog` trong `App`). Mã chung KHÔNG dùng API
  Java/Android (`synchronized`, `java.util.*`, `R.string`): chuỗi lỗi qua `QwenSession.Msg`. Kiểm iOS:
  `./gradlew :shared:compileKotlinIosArm64`.
- Giao diện dùng chung (11/12/2026): module `ui/` (Compose Multiplatform) chứa các màn Dịch, Cài đặt, Thuật ngữ, Đăng nhập, Ví,
  theme, pinyin; sửa một lần là cả hai máy đổi. Khác biệt giữa hai máy khai qua `SettingsFeatures` và `ui/.../Platform.kt`.
  `shared/` còn có: chuỗi (`text/S.kt`), cài đặt (`data/Settings.kt`), thuật ngữ (`data/Glossary.kt`), tài khoản + hàng đợi báo
  mức dùng (`account/Account.kt`), cập nhật bản ghi (`Transcript.kt`). Android chỉ còn lớp vỏ (`AndroidStore.kt`,
  `AndroidAccount.kt`, `MainScreen`…). Icon trong `ui/.../Vectors.kt` sinh bởi `tools/gen_icons.py`, không sửa tay.
  Test mã chung: `shared/src/commonTest` (`:shared:testDebugUnitTest`, `:shared:iosSimulatorArm64Test`).
- Chỉ còn MỘT chế độ (08/12/2026 bỏ tab Hội thoại: Nói + Nghe với micro/đầu ra riêng từng chiều đã bao trọn nó).
  Mở sẵn 2 session (THEM→tiếng tôi, ME→tiếng họ) và chỉ đổi luồng mic,
  để đổi chiều tức thì, không tốn quota 10 RPM. Hai nút cạnh nhau: Nói = ME (trái), Nghe = THEM (phải); đang chạy chạm nút kia
  để chuyển, chạm nút đang sáng để dừng. Mỗi chiều có micro riêng (`micSource`/`speakMic`): đổi chiều mà khác
  micro thì đóng/mở lại MicCapture và định tuyến SCO (`TranslatorEngine.setActive`).
- Màn chính: thanh âm lượng micro (`micLevel`) và loa (`outLevel`) trên nút đang hoạt động; cỡ chữ `textSize`.

### Chạy ngầm & thanh thông báo (thêm 12/2026)
- App vẫn thu/dịch khi tắt màn hình hoặc chuyển app (foreground service). Trong lúc chạy luôn có thanh thông báo
  (`TranslatorService`, kênh `running`, mức mặc định, không âm): chiều đang dịch + tình trạng kết nối, đồng hồ đã chạy,
  nút Dừng; nội dung đi theo `engine.state`. Kênh cũ `translating` (mức LOW) bị xóa khi service khởi tạo.
- Quyền `POST_NOTIFICATIONS` (Android 13+): xin mỗi lần bấm chạy nếu còn thiếu, KỂ CẢ khi đã có quyền micro
  (lỗi cũ: chỉ xin kèm quyền micro nên S25 chạy ngầm mà không có thông báo nào). Thông báo bị tắt thì màn chính hiện
  dòng nhắc + nút mở cài đặt thông báo của app.
- Vuốt app khỏi danh sách đa nhiệm (`onTaskRemoved`) = dừng dịch. Muốn chạy ngầm thì bấm Home/tắt màn hình.

### Rớt kết nối & nhật ký sự kiện (thêm 12/2026)
- Chấm trạng thái ở màn chính theo CHIỀU ĐANG DÙNG (chiều mở sẵn còn lại có rớt cũng không báo): xanh = sẵn sàng,
  vàng = đang nối, đỏ "mất kết nối, đang thử lại…" = nối lại đã hỏng và đang chờ thử tiếp. Lúc đang nối lại, lý do
  kỹ thuật của lần rớt (nguyên văn) hiện thành một nhãn nhỏ; băng lỗi tạm thời tự gỡ khi nối lại được.
- Chính sách nối lại (`qwen/Reconnect.kt`, `Backoff`): kết nối đã sẵn sàng >30 s mà rớt thì nối lại NGAY; nối lại hỏng
  thì chờ 1→2→4…→30 s; close 1007 với lý do lạ (coi là giới hạn 10 kết nối/phút) chờ ít nhất 10 s. Có mạng lại
  (`ConnectivityManager` callback trong `TranslatorEngine`) thì bỏ thời gian chờ (`QwenSession.kick`).
- Âm thanh thu trong lúc đang nối/nối lại được giữ (≤8 s gần nhất, ≤15 s tuổi) và gửi bù sau `session.updated`
  (`AudioBacklog`; chỉ LiveTranslate, model hội thoại không gửi bù). Âm thanh đã gửi vào socket chết thì vẫn mất.
- Không coi là lỗi (không hiện băng đỏ, không chờ 10 s; `isRoutineClose` trong `QwenSession.kt`): server gửi `error` rồi
  đóng 1007 với "no semantic result after merged audio exceeded 30s", `response_idle_timeout` (900 s không có phản hồi:
  chiều mở sẵn không dùng bị đóng ~mỗi 15 phút), "model repeat output happened", "Response stream timeout
  (timeout_seconds=60, …)"; và việc model hội thoại tự mở phiên mới sau `MAX_CHAT_TURNS`. Kết nối đã chạy >30 s thì nối
  lại ngay; vừa mở đã bị đóng thì vẫn lùi 1→2→4 s để không mở liên tục.
- Lỗi không chặn hẳn của chiều mở sẵn KHÔNG dùng chỉ ghi nhật ký (`error not shown`), không hiện băng đỏ; key bị từ chối
  thì vẫn báo và dừng.
- Tài liệu Alibaba (đọc 12/2026) KHÔNG nêu thời gian chờ khi rảnh, thời lượng tối đa của một phiên hay yêu cầu
  heartbeat; chỉ nêu close 1007 và thông báo 60 s ở trên. Muốn biết lý do rớt thật thì xem nhật ký.
- Thấy trong nhật ký thật (06–07/12/2026, đã sửa 08/12): trước đây app coi mọi close 1007 là bị giới hạn nên chờ ≥10 s
  sau mỗi lần (tối 07/12: 27 lần, tổng ~243 s không dịch), và báo đỏ cả lỗi của chiều mở sẵn. Thêm một lỗi chạy đua:
  OkHttp có thể gọi `onClosed` (luồng ghi) trước khi `onClosing` (luồng đọc) xong, nên hai hàm phải phân loại giống nhau
  (`closeDrop`). Chưa từng thấy close vì giới hạn kết nối thật trong nhật ký, nên chưa biết nguyên văn lý do của nó.
- Nhật ký: `files/logs/events.log` (đầy 1 MB đổi thành `events.1.log`), cũng ra logcat tag `eTranslator`. Ghi: mỗi lần
  nối (thời gian bắt tay), lý do rớt + đã sẵn sàng bao lâu + số giây audio đã gửi, sự kiện `error`, thay đổi mạng,
  token và chi phí mỗi phiên. KHÔNG ghi nội dung câu nói/bản dịch hay API key. Đọc:
  `adb shell run-as app.etranslator cat files/logs/events.log`
- Logcat của S25 chỉ giữ ~20 phút (bộ đệm main 5 MB). Lịch sử dùng micro 7 ngày:
  `adb shell dumpsys appops --history --include-discrete 5000 --package app.etranslator`; lưu lượng mạng:
  `adb shell dumpsys netstats --full detail`.
- Test: `qwen/QwenSessionTest` chạy session thật với server WebSocket giả (MockWebServer).

### Lọc câu đã ở ngôn ngữ đích (thêm 12/2026)
- Mỗi chiều dịch bỏ câu có ngôn ngữ = ngôn ngữ đích của chiều đó: lớp 2 trên máy, tiết kiệm token (`lang/LanguageGate.kt`,
  Whisper tiny + VoxLingua107 ECAPA), và lớp 1 theo chữ phiên âm (`lang/LangFilter.kt`). Cách quyết định, mô hình, số đo:
  `app/src/main/java/app/etranslator/lang/CLAUDE.md`.
- Gỡ lỗi bộ lọc: Cài đặt > Gỡ lỗi ghi âm thanh + chữ vào `files/debug/` (có nội dung, khác nhật ký sự kiện).

### Lĩnh vực dịch & thuật ngữ (thêm 12/2026)
- `data/Glossary.kt`: 8 lĩnh vực (Chung, Thương mại, CNTT, Máy móc, Học thuật, Y tế, Pháp lý, Tài chính) + Tùy chỉnh.
  Mỗi lĩnh vực: mô tả + thuật ngữ theo chiều ("zh>vi", "vi>zh"); bộ soạn sẵn Trung→Việt (Việt→Trung đảo ngược),
  người dùng sửa được, lưu ở `files/glossary.json`; bảng "Cá nhân" áp dụng mọi lĩnh vực, ưu tiên khi trùng.
- LiveTranslate 3.8 KHÔNG có instructions/domain: chỉ gửi thuật ngữ qua `session.translation.corpus.phrases`
  (khóa = từ ngôn ngữ nguồn, khuyến nghị ≤1000). Audio Realtime: mô tả lĩnh vực + văn phong (Trang trọng/Thân mật)
  + ≤150 thuật ngữ trong `instructions`. Lĩnh vực chọn ở màn chính (khi đang dừng) hoặc Cài đặt.
- Mỗi engine một API key riêng (`liveKey`, `audioKey`); key cũ `api_key_enc` tự chuyển theo tiền tố `sk-sp-`.

### Giao diện expanda (thêm 12/2026)
Áp dụng `docs/brand/brand-identity.md` và phần đã có của `docs/ux/ux-spec.md`. Mới đổi phần nhìn và tên hiển thị;
các tính năng "mới" trong ux-spec (Học, Tôi, Đối diện, đăng nhập, số phút) CHƯA làm.
- Màu (`ui/Theme.kt`, `ExpandaTheme`): chỉ đen, trắng, xám của thương hiệu; KHÔNG dùng màu động của Android.
  Sáng/tối mặc định theo hệ thống; nút nhỏ ◐ trên thanh đầu màn Dịch (`ui/DisplayMenu.kt`) cho chọn Giao diện
  (theo hệ thống/sáng/tối) và Ngôn ngữ giao diện, áp dụng ngay, dùng được cả lúc đang dịch; Cài đặt > Hiển thị cũng có.
  Cài đặt kiểu Android (08/12/2026): trang đầu là danh sách mục (Tài khoản, Gói phút, Ngôn ngữ & lĩnh vực, Micro & loa,
  Lọc & tiết kiệm, Hiển thị; Nâng cao: Engine dịch, Gỡ lỗi), mỗi mục một trang con; thay đổi LƯU NGAY, không có nút Lưu. Sáng/tối riêng của app dùng `UiModeManager.setApplicationNightMode` (`ui/UiTheme.kt`, hệ thống
  tự lưu, Activity dựng lại) chứ không đổi màu trong Compose, để nền lúc khởi động (`res/values{,-night}/themes.xml`)
  và màu icon thanh trạng thái cũng đi theo.
- Ba màu chức năng (Trúc, Hổ phách, Đỏ) chỉ báo trạng thái, luôn kèm hình và chữ: `StatusMark` (chấm đặc = sẵn sàng,
  vòng hở quay = đang nối, gạch chéo = mất kết nối, hai vạch = tạm ngưng). Nút đang hoạt động đảo màu nên chọn sắc độ
  bằng `statusColorsOn(màu nền)`, không theo giao diện sáng/tối.
- Bản ghi: lời của họ là bong bóng sáng bên trái, lời của tôi là bong bóng đảo màu bên phải (`BubbleShape`, đuôi như
  bong bóng mặt gấu của logo). Câu cũ chỉ nhạt chữ (alpha 0,84 để chữ phụ vẫn đạt 4,5:1), không làm nhạt nền.
- Đang dịch thì phần chuẩn bị (cặp ngôn ngữ, lĩnh vực) thu lại. Trạng thái + ghi chú (nghe thấy, chi phí, giây đã chặn)
  gộp thành MỘT dòng. Cặp ngôn ngữ đổi được ngay trên màn Dịch.
- Logo: `tools/gen_brand_assets.py` sinh các vector drawable (biểu tượng, chữ, icon app, icon thông báo) từ thông số trong
  `docs/brand/gen_logo.py`; không sửa tay các file đó. Logo thiết kế lại 08/12/2026: mặt gấu trúc là bong bóng thoại,
  tên viết toàn chữ thường "expanda" (kể cả đầu câu). Biểu tượng là hình MỘT màu (lòng mặt, chấm mắt là lỗ khoét evenodd)
  để icon đơn sắc dùng nguyên hình. Chữ expanda là hình vẽ, không gõ bằng phông. Trên nền tối, biểu tượng nằm trong ô trắng
  (`Lockup`), không đảo màu.
- Hoạt ảnh lặp vô hạn phải KẾT THÚC ở trạng thái nhìn rõ nhất: máy bật "xóa hiệu ứng động" thì Compose nhảy tới giá trị cuối.
- Màn hình tách phần vẽ khỏi engine/nơi lưu (`TranslateScreen`, `SettingsContent`, `GlossaryContent`) để chụp ảnh trên JVM:
  `./gradlew testDebugUnitTest -Pscreenshots` (Robolectric + Roborazzi, 411 × 891 dp như S25 Ultra) ghi vào
  `app/build/screenshots/`. Phông trong ảnh là của Robolectric, không phải của One UI. Không có `-Pscreenshots` thì bỏ qua.

### Giao diện đa ngôn ngữ (thêm 12/2026)
- Tên hiển thị: expanda (`app_name`; mã gói vẫn là `app.etranslator`). Chuỗi giao diện nằm ở `res/values` (tiếng Anh, mặc định), `values-vi`, `values-zh-rCN`;
  thêm/sửa chuỗi phải sửa đủ cả 3. Không viết chuỗi hiển thị cứng trong Kotlin.
  Màn hình dùng chung lấy chuỗi từ enum `S` (`shared/.../text/S.kt`), cũng do script này sinh.
  Các file strings.xml được SINH bởi `python3 tools/gen_strings.py app/src/main/res`: sửa bảng trong script rồi chạy lại.
- Chọn ngôn ngữ giao diện trong Cài đặt (Android 13+, `ui/UiLanguage.kt` dùng LocaleManager; cũng có trong cài đặt
  hệ thống nhờ `res/xml/locales_config.xml`). Lần đầu đặt sẵn tiếng Việt.
- Mô tả lĩnh vực và thuật ngữ là dữ liệu gửi cho model, KHÔNG dịch theo giao diện.
- Pinyin (Cài đặt > Hiển thị, mặc định bật): `ui/Pinyin.kt` = bảng từ đa âm/thanh nhẹ tự soạn (khớp dài nhất)
  + ICU `Han-Latin` của Android cho phần còn lại. ICU một mình đọc sai từ đa âm (银行 yín xíng, 便宜 biàn yí):
  gặp lỗi thực tế thì thêm vào `WORDS`.

### App iPhone (thêm 09/12/2026)
- `ios/` (module Gradle `:ios`, Compose Multiplatform + `:shared`, XcodeGen). Build/cài lên iPhone đang cắm: `ios/run.sh`
  (`sim` cho Simulator, `log` kéo `Documents/events.log`). Mã thử `app.etranslator.dev`, ký bằng Personal Team (hết hạn 7 ngày).
- Bản đầu: đăng nhập/đăng ký/xác minh email (cùng máy chủ), Nói/Nghe với 2 phiên mở sẵn, chống vọng + chờ nói xong mới
  đọc ra loa, báo mức dùng mỗi 30 s, hết phút thì dừng, chạy khi khóa màn hình (UIBackgroundModes audio).
  Nói luôn dùng micro iPhone (micro Bose + loa ngoài không làm được trên iOS).
- Google trên iPhone: OAuth + PKCE trong ASWebAuthenticationSession, không SDK (`ios/.../GoogleSignIn.kt`, client iOS
  `GOOGLE_IOS_CLIENT_ID`, redirect `com.googleusercontent.apps.<id>:/oauthredirect`); ID token có aud = client iOS nên
  client này phải nằm trong `GOOGLE_CLIENT_IDS` của máy chủ. Đổi bundle ID thì phải tạo client iOS mới.
- Mô hình trên máy (10/12/2026, như Android): Silero VAD + cổng ngôn ngữ Whisper tiny + ECAPA + lọc theo chữ (lớp 1).
  Chạy bằng ONNX Runtime 1.28.0 (đúng bản của Android, vì ngưỡng cổng chỉnh theo điểm của bản này) qua API C:
  `ios/fetch_onnxruntime.sh` tải framework TĨNH từ gói NuGet `Microsoft.ML.OnnxRuntime` (kiểm SHA-256) vào
  `.deps/onnxruntime.xcframework`; download.onnxruntime.ai (nguồn của pod) lỗi chứng chỉ/404, GitHub không có bản iOS.
  Hàm C bọc trong `ios/src/nativeInterop/cinterop/ort.def`, Kotlin ở `ios/.../Onnx.kt`, `Models.kt`; Xcode liên kết
  `-framework onnxruntime -lc++` (project.yml) vì framework Kotlin cũng tĩnh. Mô hình lấy thẳng từ
  `app/src/main/assets/{lid,vad}` vào bundle (app +~88 MB). Test trên Simulator (mô hình thật, cùng số tham chiếu của test
  Android + cả chuỗi VAD → cổng): `./gradlew :ios:iosSimulatorArm64Test`. Lúc dừng, nhật ký ghi `lid timing` (thời gian chấm).
  Không nạp được mô hình thì lùi về VAD âm lượng / không chặn và báo trên dòng trạng thái.
- Bấm dừng: thôi thu micro nhưng vẫn nhận và đọc nốt bản dịch câu cuối (≤15 s). Có mạng lại thì nối lại ngay (`NetWatch`).
- Từ 11/12/2026 dùng chung màn hình với Android (`:ui`): Cài đặt, lĩnh vực/thuật ngữ, pinyin, giao diện 3 ngôn ngữ, sáng/tối, Ví &
  lịch sử, quên mật khẩu; lựa chọn lưu trong NSUserDefaults, token trong Keychain (`Stores.kt`). Không có: engine Audio Realtime,
  micro tai nghe, mô tả lĩnh vực. Băng lỗi đỏ tự gỡ khi nối lại được. Chuyển khoản chỉ hiện ở bản thử (bundle ID đuôi `.dev`).
- Màn hình khóa/Dynamic Island: Live Activity (target `ExpandaLive`, `ios/Live`, `ios/Shared`, `LiveActivity.swift`, `LiveBridge.kt`)
  hiện chiều dịch, trạng thái, đồng hồ, nút Dừng. Lần đầu iOS tự hỏi có cho phép không. Icon app sinh bởi `tools/gen_ios_icon.swift`.
- Thử trên Simulator với máy chủ chạy ở máy Mac: biến môi trường `EXPANDA_SERVER` (chỉ có tác dụng trên Simulator; Info.plist của
  bản thử phải cho phép HTTP nội bộ).
- CHƯA có: nạp tiền App Store (StoreKit 2), Đăng nhập bằng Apple. Chưa đo thời gian chấm và pin trên iPhone thật.

### App thử iOS (giai đoạn 0, thêm 12/2026)
- `ios-probe/`: app thử riêng (Gradle KMP + XcodeGen, KHÔNG dùng chung mã với app Android) để đo trên iPhone thật:
  micro iPhone + Bose A2DP (Nghe), micro iPhone + loa ngoài (Nói), micro Bose HFP + loa ngoài, chạy khi khóa màn hình,
  Qwen 3.8 qua Ktor Darwin, Keychain. Build/cài: `ios-probe/run.sh` (`sim`, `log`, `key`). Cách thử và kết quả: `ios-probe/README.md`.
- Kết quả 08/12/2026 (iPhone 14 Pro Max, iOS 18.6.2): Nghe (micro iPhone + Bose A2DP), Nói (micro iPhone + loa ngoài
  khi Bose vẫn nối), chạy khi khóa màn hình, Qwen qua Ktor: ĐƯỢC. Micro Bose + loa ngoài: KHÔNG ĐƯỢC (ép loa thì iOS đổi
  luôn micro về iPhone), nên app iOS không có nút "Nói" kiểu Android.
- Máy Mac: Xcode 27.2, XcodeGen; Kotlin 2.2.20 + Compose Multiplatform 1.9.0 + Ktor 3.3.3 build được cho iosArm64.
  Thành viên ObjC khai báo trong category (vd. `AVAudioSession.currentRoute`, `setActive`) phải import riêng
  (`platform.AVFAudio.currentRoute`).

## Tính năng MVP
1. **Chế độ Nghe**: mic điện thoại thu người nói → dịch sang tiếng Việt → phát vào tai nghe Bose (giữ A2DP chất lượng cao).
1b. **Nút "Nói"** (tab Nghe, phía trên nút Nghe): tôi nói tiếng mình qua mic tai nghe (Bose, SCO) → dịch sang tiếng họ
   → phát loa ngoài. Mic/đầu ra chỉnh trong Cài đặt (`speakMic`, `speakOutput`). Trong engine: `Mode.LISTEN` +
   `start(Direction.ME)` = chỉ mở 1 session chiều ME.
2. ~~Chế độ Hội thoại theo lượt~~: bỏ 08/12/2026. Không có tai nghe thì Cài đặt > Micro & loa > "Không dùng tai nghe"
   (cả hai chiều micro điện thoại, phát loa). Hai người nhìn chung một máy: màn Đối diện trong ux-spec (chưa làm).
3. Hiển thị text bản dịch (và text gốc nếu bật).
4. Chọn cặp ngôn ngữ, voice, bật/tắt voice clone.
5. Tự reconnect WebSocket khi rớt mạng (quan trọng ở Trung Quốc).

## Lưu ý kỹ thuật âm thanh
- Dùng mic Bose → Bluetooth chuyển sang HFP/SCO (~16 kHz, chất lượng phát cũng giảm). Ưu tiên mic điện thoại cho chế độ Nghe.
- Android chỉ thu 1 nguồn mic tại 1 thời điểm → hội thoại làm theo lượt.
- Chống vọng: `MediaRecorder.AudioSource.VOICE_COMMUNICATION` (AEC) hoặc tạm dừng gửi mic khi đang phát bản dịch qua loa.
  (Hiện dùng cách tạm dừng gửi mic, CHỈ khi micro là micro điện thoại; micro Bose không tắt vì gần như không thu tiếng loa.
  Chiều Nói ra loa: bản dịch được giữ tới khi tôi ngừng nói 0,8 s (tối đa 12 s) rồi mới đọc, để loa không đọc chen làm
  tắt micro giữa câu — lỗi "nói dài bị cắt dần" 09/12/2026. Nhật ký lúc dừng: `echo-muted`, `turn-holds`.)
- Chọn thiết bị âm thanh: `AudioManager.setCommunicationDevice()` (API 31+).
  (Hiện dùng `setPreferredDevice` trên AudioRecord/AudioTrack để không rời chế độ media/A2DP.)
- VAD phía client để không gửi khoảng lặng: Silero v4 (`assets/vad/silero_vad.onnx`, ngưỡng 0,4; chạy bằng ONNX Runtime Java
  trong `audio/SpeechDetector.kt`, cùng logic với sherpa-onnx đã dùng trước đây) thay VAD năng lượng vì lúc
  không ai nói, ồn nền vẫn làm VAD năng lượng gửi liên tục. Thử với ồn trắng/ồn trầm/tiếng gõ: 0% bị coi là giọng nói;
  giọng TTS 93%. Tùy chọn `NoiseSuppressor` của Android (mặc định tắt: có thể làm nhỏ giọng người ở xa).
- Bose QC Ultra không làm được "chế độ chia tai" (mỗi người 1 bên) — Bluetooth chuẩn chỉ có 1 luồng mic.

## Build & cài lên S25
- Cần JDK 17 + Android SDK (platform 36, build-tools 36). Có thể dùng Android Studio, hoặc toolchain cục bộ
  trong `.toolchain/` (gitignore): đặt `JAVA_HOME=.toolchain/jdk-17.0.21+9`, `local.properties` trỏ `sdk.dir` tới `.toolchain/sdk`.
  - macOS: `.toolchain/mac/` (JAVA_HOME=`.toolchain/mac/jdk-17.0.21.1+2/Contents/Home`, `sdk.dir=.toolchain/mac/sdk`,
    adb ở `.toolchain/mac/sdk/platform-tools/adb`).
- S25: bật Tùy chọn nhà phát triển (bấm 7 lần "Số hiệu bản tạo") → bật Gỡ lỗi USB → cắm USB.
- `./gradlew installDebug` hoặc `adb install -r app/build/outputs/apk/debug/app-debug.apk`
  (adb nằm ở `.toolchain/sdk/platform-tools/adb.exe`).
- Nếu cài APK thủ công: tắt "Trình chặn tự động" (Auto Blocker) trong Bảo mật & quyền riêng tư.
- Tùy chọn: GitHub Actions (`.github/workflows/build.yml`) build APK để tải thẳng về điện thoại.

## Giao tiếp
- Trả lời người dùng bằng tiếng Việt, xưng "tôi", gọi người dùng là "bạn".
