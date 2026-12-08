# qwen/: ghi chú cho engine thứ hai

Giao thức LiveTranslate 3.8 (engine chính) nằm trong `CLAUDE.md` ở gốc repo.

## Engine thứ hai: Audio Realtime của gói Token Plan (thêm 11/2026)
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
