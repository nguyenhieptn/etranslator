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
- Server tự đóng với lỗi "no semantic result after merged audio exceeded 60s" → reconnect và gửi lại `session.update`.
  Bị rate limit: close code 1007 → reconnect với backoff lũy thừa.

### Engine thứ hai: Audio Realtime của gói Token Plan (thêm 11/2026)
- Key Token Plan (`sk-sp-...`) KHÔNG có model livetranslate và không dùng được trên endpoint dashscope.
  Gói này có `qwen-audio-3.0-realtime-plus` (model hội thoại giọng nói) tại
  `wss://token-plan.maas.qwencloudapi.com/api-ws/v1/realtime?model=qwen-audio-3.0-realtime-plus`.
- App ra lệnh cho nó làm phiên dịch qua `session.instructions`. Giao thức kiểu Omni (cấu trúc phẳng):
  `session.update {modalities, instructions, input_audio_format:"pcm16", output_audio_format:"pcm16", voice, turn_detection}`.
  Audio ra PCM16 24 kHz. Tên event trả về giống 3.8 (`response.audio.delta`, `response.audio_transcript.delta|done`,
  `conversation.item.input_audio_transcription.completed`).
- PHẢI dùng `turn_detection: null` và app tự chốt câu (`input_audio_buffer.commit` + `response.create`):
  với `server_vad`, câu sau cắt ngang tiếng bản dịch câu trước (`interrupt_response:false` bị bỏ qua).
- Dịch theo từng câu (trễ ~2 s sau khi dứt câu), không có clone giọng. Chọn engine trong Cài đặt.
- Chỉ MỘT lượt dịch tại một thời điểm: câu chốt khi model còn đang trả lời thì giữ trong buffer (`deferred`) và
  chốt khi `response.done`. Gửi `response.create` chồng nhau làm các lượt xếp hàng, dịch trễ rồi đọc dồn/đọc lặp.
- Model nhớ lịch sử và hay đọc lại bản dịch cũ (nhất là khi nhận đoạn chỉ có ồn): instructions yêu cầu chỉ dịch
  audio mới nhất, im lặng nếu không có tiếng nói; mở phiên mới sau 10 lượt (`MAX_CHAT_TURNS`).

## Kiến trúc
- Giai đoạn 1 (dùng cá nhân): app kết nối THẲNG Qwen, không server trung gian.
  - API key loại **Custom**, chỉ mở quyền model livetranslate; đặt cảnh báo chi tiêu.
  - KHÔNG hardcode key. Nhập key ở màn Settings, lưu mã hóa bằng Android Keystore. Không commit key.
- Giai đoạn 2 (chia sẻ app): temporary API key (`st-...`, TTL 1–1800 s) cấp bởi 1 hàm backend nhỏ;
  app lấy token mới trước mỗi lần (re)connect.
- Endpoint/region/key để trong cấu hình để đổi Singapore ⇄ Beijing (`dashscope.aliyuncs.com`) không cần sửa code.

### Mã nguồn (`app/src/main/java/app/etranslator/`)
- `qwen/QwenSession.kt`: 1 session dịch 1 chiều, tự reconnect (backoff 1→30 s).
- `audio/MicCapture.kt`: mic điện thoại 16 kHz + VAD (Silero qua `audio/SpeechDetector.kt`, dự phòng theo năng lượng). `audio/PcmPlayer.kt`: phát 24 kHz, ép loa ngoài hoặc theo tai nghe.
- `TranslatorEngine.kt`: điều phối chế độ/chiều/chống vọng/ước tính chi phí. `TranslatorService.kt`: foreground service microphone.
- `data/Settings.kt`: cấu hình + mã hóa API key. `ui/`: màn chính và Cài đặt (Compose).
- `lang/`: lọc người nói cùng ngôn ngữ đích (xem mục dưới).
- Cả tab Nghe và Hội thoại đều mở sẵn 2 session (THEM→tiếng tôi, ME→tiếng họ) và chỉ đổi luồng mic,
  để đổi chiều tức thì, không tốn quota 10 RPM. Tab Nghe: nút Nghe = THEM, nút Nói = ME; đang chạy chạm nút kia
  để chuyển, chạm nút đang sáng để dừng. Mỗi chiều có micro riêng (`micSource`/`speakMic`): đổi chiều mà khác
  micro thì đóng/mở lại MicCapture và định tuyến SCO (`TranslatorEngine.setActive`).
- Màn chính: thanh âm lượng micro (`micLevel`) và loa (`outLevel`) trên nút đang hoạt động; cỡ chữ `textSize`.

### Lọc câu đã ở ngôn ngữ đích (thêm 12/2026)
Vấn đề: chế độ Nghe Trung→Việt thu cả người Việt nói chen; ở 3.8 ngôn ngữ nguồn tự nhận diện nên câu tiếng Việt
vẫn bị gửi, tính phí và "dịch" Việt→Việt. Mỗi chiều dịch bỏ câu có ngôn ngữ = ngôn ngữ đích của chiều đó.
- Lớp 2, trên máy, TIẾT KIỆM TOKEN (`lang/LanguageGate.kt`): mic → chống vọng → cổng → WebSocket. Giữ 1 s đầu mỗi đoạn,
  Whisper tiny nhận diện; rõ là ngôn ngữ khác thì cho qua, không thì chờ đủ 2 s để quyết định. Đang gửi thì
  kiểm tra lại mỗi 1 s trên cửa sổ 2 s; đang chặn mà thấy ngôn ngữ khác thì mở lại và gửi bù ≤2 s vừa chặn
  (chặn nhầm chỉ gây trễ). Đoạn < 0,6 s cho qua. Whisper hay nhầm Việt → th/lo/km nên gộp vào (`spokenCodesOf`).
- Lớp 1, theo chữ (`lang/LangFilter.kt`): đoán ngôn ngữ từ phiên âm câu gốc (chữ Hán / dấu tiếng Việt), ẩn và
  không phát bản dịch của câu cùng ngôn ngữ đích. Audio chưa rõ câu gốc giữ tối đa 900 ms. Không tiết kiệm token.
- Mô hình: sherpa-onnx `SpokenLanguageIdentification` + Whisper tiny int8 trong `app/src/main/assets/lid/` (~43 MB).
  Decoder gốc 90 MB đã nén bảng token embedding sang int8 bằng `tools/shrink_whisper_decoder.py` (kết quả như cũ).
  AAR sherpa-onnx không có trên Maven: `app/build.gradle.kts` tự tải vào `.deps/` và kiểm SHA-256. Chỉ build arm64-v8a.
- Đo thử bằng giọng TTS macOS (16 câu vi/zh/en): đoạn 2 s đúng 16/16, chưa thấy tiếng Trung bị nhận là tiếng Việt;
  đoạn 1 s hay nhầm Việt→zh/th (nên chỉ cho qua sớm, không chặn sớm). Cần kiểm chứng với giọng thật, chỗ ồn.
- Log thật trên S25 (12/2026): nạp mô hình 0,3 s, mỗi lần nhận diện ~73 ms (tối đa 206 ms). Tiếng ồn/khoảng chờ
  bị Whisper đoán "en"/"nn"/ja/ko -> chỉ cho qua sớm ở 1 s khi đúng ngôn ngữ nguồn dự kiến (`expected`);
  tiếng Việt hay bị nhận thành th/tl/ms/id.
- VAD: Silero (`assets/vad/silero_vad.onnx`, ngưỡng 0,4) thay VAD năng lượng vì lúc không ai nói, ồn nền vẫn
  làm VAD năng lượng gửi liên tục. Thử với ồn trắng/ồn trầm/tiếng gõ: 0% bị coi là giọng nói; giọng TTS 93%.
  Tùy chọn `NoiseSuppressor` của Android (mặc định tắt: có thể làm nhỏ giọng người ở xa).
- Unit test: `./gradlew testDebugUnitTest` (bộ phân loại giả cho cổng, và test lớp 1).

### Lĩnh vực dịch & thuật ngữ (thêm 12/2026)
- `data/Glossary.kt`: 8 lĩnh vực (Chung, Thương mại, CNTT, Máy móc, Học thuật, Y tế, Pháp lý, Tài chính) + Tùy chỉnh.
  Mỗi lĩnh vực: mô tả + thuật ngữ theo chiều ("zh>vi", "vi>zh"); bộ soạn sẵn Trung→Việt (Việt→Trung đảo ngược),
  người dùng sửa được, lưu ở `files/glossary.json`; bảng "Cá nhân" áp dụng mọi lĩnh vực, ưu tiên khi trùng.
- LiveTranslate 3.8 KHÔNG có instructions/domain: chỉ gửi thuật ngữ qua `session.translation.corpus.phrases`
  (khóa = từ ngôn ngữ nguồn, khuyến nghị ≤1000). Audio Realtime: mô tả lĩnh vực + văn phong (Trang trọng/Thân mật)
  + ≤150 thuật ngữ trong `instructions`. Lĩnh vực chọn ở màn chính (khi đang dừng) hoặc Cài đặt.
- Mỗi engine một API key riêng (`liveKey`, `audioKey`); key cũ `api_key_enc` tự chuyển theo tiền tố `sk-sp-`.

### Giao diện đa ngôn ngữ (thêm 12/2026)
- Tên app: eTranslator. Chuỗi giao diện nằm ở `res/values` (tiếng Anh, mặc định), `values-vi`, `values-zh-rCN`;
  thêm/sửa chuỗi phải sửa đủ cả 3. Không viết chuỗi hiển thị cứng trong Kotlin.
  Các file strings.xml được SINH bởi `python3 tools/gen_strings.py app/src/main/res`: sửa bảng trong script rồi chạy lại.
- Chọn ngôn ngữ giao diện trong Cài đặt (Android 13+, `ui/UiLanguage.kt` dùng LocaleManager; cũng có trong cài đặt
  hệ thống nhờ `res/xml/locales_config.xml`). Lần đầu đặt sẵn tiếng Việt.
- Mô tả lĩnh vực và thuật ngữ là dữ liệu gửi cho model, KHÔNG dịch theo giao diện.
- Pinyin (Cài đặt > Hiển thị, mặc định bật): `ui/Pinyin.kt` = bảng từ đa âm/thanh nhẹ tự soạn (khớp dài nhất)
  + ICU `Han-Latin` của Android cho phần còn lại. ICU một mình đọc sai từ đa âm (银行 yín xíng, 便宜 biàn yí):
  gặp lỗi thực tế thì thêm vào `WORDS`.

## Tính năng MVP
1. **Chế độ Nghe**: mic điện thoại thu người nói → dịch sang tiếng Việt → phát vào tai nghe Bose (giữ A2DP chất lượng cao).
1b. **Nút "Nói"** (tab Nghe, phía trên nút Nghe): tôi nói tiếng mình qua mic tai nghe (Bose, SCO) → dịch sang tiếng họ
   → phát loa ngoài. Mic/đầu ra chỉnh trong Cài đặt (`speakMic`, `speakOutput`). Trong engine: `Mode.LISTEN` +
   `start(Direction.ME)` = chỉ mở 1 session chiều ME.
2. **Chế độ Hội thoại theo lượt**: nút "Tôi nói" (Việt→Trung/Anh, phát loa ngoài) và "Họ nói" (Trung/Anh→Việt, phát vào tai nghe).
   Mỗi chiều 1 session với ngôn ngữ đích riêng.
3. Hiển thị text bản dịch (và text gốc nếu bật).
4. Chọn cặp ngôn ngữ, voice, bật/tắt voice clone.
5. Tự reconnect WebSocket khi rớt mạng (quan trọng ở Trung Quốc).

## Lưu ý kỹ thuật âm thanh
- Dùng mic Bose → Bluetooth chuyển sang HFP/SCO (~16 kHz, chất lượng phát cũng giảm). Ưu tiên mic điện thoại cho chế độ Nghe.
- Android chỉ thu 1 nguồn mic tại 1 thời điểm → hội thoại làm theo lượt.
- Chống vọng: `MediaRecorder.AudioSource.VOICE_COMMUNICATION` (AEC) hoặc tạm dừng gửi mic khi đang phát bản dịch qua loa.
  (Hiện dùng cách tạm dừng gửi mic.)
- Chọn thiết bị âm thanh: `AudioManager.setCommunicationDevice()` (API 31+).
  (Hiện dùng `setPreferredDevice` trên AudioRecord/AudioTrack để không rời chế độ media/A2DP.)
- Nên có VAD phía client để không gửi khoảng lặng (giảm chi phí).
- Bose QC Ultra không làm được "chế độ chia tai" (mỗi người 1 bên) — Bluetooth chuẩn chỉ có 1 luồng mic.

## Stack
- Kotlin, Jetpack Compose, minSdk 31, targetSdk mới nhất.
- OkHttp (WebSocket), kotlinx.serialization (JSON), Coroutines/Flow.
- AudioRecord (16 kHz PCM16) → base64 → `input_audio_buffer.append`; AudioTrack (24 kHz) phát audio delta.
- Quyền: RECORD_AUDIO, INTERNET, BLUETOOTH_CONNECT, FOREGROUND_SERVICE (+ microphone type) để chạy khi tắt màn hình.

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
