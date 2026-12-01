# Qwen S2S Translator (Android)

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

## Kiến trúc
- Giai đoạn 1 (dùng cá nhân): app kết nối THẲNG Qwen, không server trung gian.
  - API key loại **Custom**, chỉ mở quyền model livetranslate; đặt cảnh báo chi tiêu.
  - KHÔNG hardcode key. Nhập key ở màn Settings, lưu mã hóa bằng Android Keystore. Không commit key.
- Giai đoạn 2 (chia sẻ app): temporary API key (`st-...`, TTL 1–1800 s) cấp bởi 1 hàm backend nhỏ;
  app lấy token mới trước mỗi lần (re)connect.
- Endpoint/region/key để trong cấu hình để đổi Singapore ⇄ Beijing (`dashscope.aliyuncs.com`) không cần sửa code.

### Mã nguồn (`app/src/main/java/app/etranslator/`)
- `qwen/QwenSession.kt`: 1 session dịch 1 chiều, tự reconnect (backoff 1→30 s).
- `audio/MicCapture.kt`: mic điện thoại 16 kHz + VAD năng lượng. `audio/PcmPlayer.kt`: phát 24 kHz, ép loa ngoài hoặc theo tai nghe.
- `TranslatorEngine.kt`: điều phối chế độ/chiều/chống vọng/ước tính chi phí. `TranslatorService.kt`: foreground service microphone.
- `data/Settings.kt`: cấu hình + mã hóa API key. `ui/`: màn chính và Cài đặt (Compose).
- Chế độ Hội thoại mở sẵn 2 session song song (ME→tiếng họ, THEM→tiếng tôi) và chỉ đổi luồng mic,
  để việc đổi lượt không tốn quota 10 RPM.

## Tính năng MVP
1. **Chế độ Nghe**: mic điện thoại thu người nói → dịch sang tiếng Việt → phát vào tai nghe Bose (giữ A2DP chất lượng cao).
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
- S25: bật Tùy chọn nhà phát triển (bấm 7 lần "Số hiệu bản tạo") → bật Gỡ lỗi USB → cắm USB.
- `./gradlew installDebug` hoặc `adb install -r app/build/outputs/apk/debug/app-debug.apk`
  (adb nằm ở `.toolchain/sdk/platform-tools/adb.exe`).
- Nếu cài APK thủ công: tắt "Trình chặn tự động" (Auto Blocker) trong Bảo mật & quyền riêng tư.
- Tùy chọn: GitHub Actions (`.github/workflows/build.yml`) build APK để tải thẳng về điện thoại.

## Giao tiếp
- Trả lời người dùng bằng tiếng Việt, xưng "tôi", gọi người dùng là "bạn".
