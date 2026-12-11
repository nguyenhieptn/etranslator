# lang/: lọc câu đã ở ngôn ngữ đích (thêm 12/2026)

VAD (Silero) nằm ở mục "Lưu ý kỹ thuật âm thanh" trong `CLAUDE.md` ở gốc repo.

Vấn đề: chế độ Nghe Trung→Việt thu cả người Việt nói chen; ở 3.8 ngôn ngữ nguồn tự nhận diện nên câu tiếng Việt
vẫn bị gửi, tính phí và "dịch" Việt→Việt. Mỗi chiều dịch bỏ câu có ngôn ngữ = ngôn ngữ đích của chiều đó.
- Lớp 2, trên máy, TIẾT KIỆM TOKEN (logic ở `shared/.../lang/GateLogic.kt`, dùng chung với iOS; `lang/LanguageGate.kt` chỉ
  chạy nó trên luồng riêng): mic → chống vọng → cổng → WebSocket. Mỗi 1 s, HAI mô hình
  (Whisper tiny + VoxLingua107 ECAPA, khác họ nên sai ở chỗ khác) chấm 3 s âm thanh gần nhất; mỗi mô hình cho
  x_m = điểm(đích) − max(điểm(nguồn), điểm(ngôn ngữ app còn lại) − biên) (biên: Whisper 4, ECAPA 2), x = x_whisper + x_ecapa
  − độ lệch theo cặp (`blockBias`: Nghe zh→vi 3, các chiều khác 2), cộng dồn có quên (e = 0,7·e + x, kẹp ±3). Đầu đoạn:
  e < −1,5 thì cho qua ngay, không thì quyết định ở 3 s (e > 0 hoặc chỉ toàn ồn -> chặn; ồn = Whisper xếp "nn" cao nhất,
  với ECAPA "nn" là tiếng Nynorsk thật). Đang gửi: e > 1 -> chặn; đang chặn: e < −1 -> mở lại, gửi bù ≤2 s.
  Đoạn < 0,6 s cho qua; một mô hình lỗi khi chấm thì cho qua. Chi tiết và lý do từng con số: chú thích trong GateLogic.
- Lớp 1, theo chữ (`lang/LangFilter.kt`): đoán ngôn ngữ từ phiên âm câu gốc (chữ Hán / dấu tiếng Việt), ẩn và
  không phát bản dịch của câu cùng ngôn ngữ đích. Audio chưa rõ câu gốc giữ tối đa 900 ms. Không tiết kiệm token.
- Mô hình trong `app/src/main/assets/lid/`, chạy thẳng bằng ONNX Runtime Java, chỉ build arm64-v8a:
  - Whisper tiny int8 (~43 MB; `lang/WhisperLid.kt`; đặc trưng log-mel tự tính ở `lang/WhisperFbank.kt`, giống
    kaldi-native-fbank của sherpa-onnx). Decoder gốc 90 MB đã nén bảng token embedding sang int8 bằng
    `tools/shrink_whisper_decoder.py` (kết quả như cũ).
  - VoxLingua107 ECAPA của SpeechBrain (`speechbrain/lang-id-voxlingua107-ecapa`, giấy phép Apache-2.0, 107 ngôn ngữ; thẻ mô
    hình ghi kém hơn với giọng có khẩu âm nước ngoài): `ecapa.fp16.onnx` 42,8 MB do `tools/export_ecapa.py` sinh (trọng số lưu
    fp16 + Cast; ONNX Runtime gập về fp32 khi nạp nên tốc độ và kết quả như fp32, lệch PyTorch ≤0,005). Trừ trung bình theo
    câu nằm trong ONNX; đặc trưng log-mel 60 kênh kiểu SpeechBrain tự tính ở `lang/EcapaFbank.kt`. `lang/EcapaLid.kt`.
    Khác Whisper int8, mô hình fp32 này không nhạy: Kotlin khớp Python tới 3e-5. Bản int8 động (22 MB) chậm hơn ~5 lần
    trên Mac nên không dùng. App chưa có màn ghi giấy phép bên thứ ba (Whisper MIT, Silero MIT, ONNX Runtime MIT, ECAPA
    Apache-2.0): cần thêm trước khi phát hành.
- App KHÔNG còn dùng sherpa-onnx (07/12/2026): AAR của nó kèm `libonnxruntime.so` 1.28.2 riêng, JNI của sherpa đòi
  `OrtGetApiBase@VERS_1.28.2` còn JNI của ONNX Runtime Java đòi `@VERS_1.28.0`; hai file cùng tên nên một tiến trình chỉ nạp
  được một bản -> "dlopen failed: cannot locate symbol OrtGetApiBase" trên máy (unit test JVM không bắt được vì không có sherpa).
  Silero VAD giờ cũng chạy bằng ONNX Runtime Java (`audio/SpeechDetector.kt`; logic chép từ VAD của sherpa-onnx 2.0.3 nằm ở
  `shared/.../audio/SileroVad.kt`, `SpeechDetectorTest` khớp sherpa từng khối 100 ms). Thêm thư viện native nào khác cũng phải kiểm `objdump -T` trên APK.
- iPhone (10/12/2026): cùng ba file mô hình và cùng logic (shared), chạy bằng ONNX Runtime 1.28.0 API C (xem mục App iPhone
  trong CLAUDE.md gốc). Trên Simulator arm64 so với số tham chiếu: Whisper lệch logit tối đa 0,34 (ngưỡng test 0,5), ECAPA
  ≤6e-5, Silero khớp sherpa từng khối; cả chuỗi với vad_test.wav ở Nghe Trung→Việt: gửi 0% tiếng Việt, 100% tiếng Trung,
  cửa sổ 3 s chấm trung vị ~200 ms (Mac). Chưa đo trên iPhone thật.
- Mô hình int8 lượng tử hóa động rất nhạy: nhiễu 1e-5 ở đầu vào làm logit đổi tới ~0,26, và ONNX Runtime 1.19 cho logit
  lệch 1.28 ~0,4 (độ lệch chuẩn 0,5). Chỉnh ngưỡng phải dùng điểm của ĐÚNG bản ONNX Runtime trong app (hiện 1.28).
- Log thật trên S25: Whisper tiny một mình (07/12/2026) mỗi lần chấm 89 ms (tối đa 111). Hai mô hình chạy lần lượt trên
  luồng của cổng: ĐO TRÊN S25 (07/12/2026, 9.841 lần chấm) cửa sổ 3 s trung vị 304 ms (p99 350, tối đa 520), 2 s 223 ms,
  1 s 142 ms -> ECAPA ~210 ms, chậm gấp ~9 lần so với Mac (ước 80 ms là sai). Vẫn theo kịp nhịp 1 s, nhưng mỗi quyết định
  trễ thêm ~0,2 s và tốn pin hơn. Hướng giảm chưa thử: chạy hai mô hình song song, thêm luồng cho ECAPA, chỉ gọi ECAPA khi
  Whisper phân vân.
  Logcat tag `LanguageGate`: mỗi lần chấm `lid top=… vi-zh=x whisper=… ecapa=… ev=e …ms in …ms` và mỗi quyết định
  `-> PASS|BLOCK (lang) at …ms`. Bản ghi gỡ lỗi lưu thêm `xs` (điểm riêng từng mô hình) cho mỗi lần chấm.
- Test: `./gradlew testDebugUnitTest` gồm `LanguageGateTest` (hai bộ chấm giả), `WhisperFbankTest` (so với
  kaldi-native-fbank), `WhisperLidTest` (chạy mô hình thật trên JVM bằng onnxruntime bản máy tính, so logit với Python),
  `EcapaFbankTest` (so với SpeechBrain, lệch 5e-4 dB), `EcapaLidTest` (mô hình thật, so với Python),
  `audio/SpeechDetectorTest` (VAD so với sherpa-onnx 2.0.3). Số liệu tham chiếu của ECAPA: `tools/export_ecapa.py --fixtures`.
  Chạy lại cổng trên bản ghi thật: `./gradlew testDebugUnitTest --tests '*GateReplayTest' -PlidReplay=<files/debug>`
  (`-PlidSwap=1`: đảo vai để đo chiều Nói) -> `app/build/gate_replay.json` (khối 100 ms nào đã gửi) + `_checks.json`
  (từng lần chấm, kèm điểm riêng từng mô hình).

## Lọt câu Việt→Việt khi dùng thật (07/12/2026: đã sửa cổng, chỉnh lại sau một buổi dùng thật, thêm ECAPA)
- Lớp 1 mù: ở phiên zh→vi, LiveTranslate 3.8 hay chép lời tiếng Việt thành CHỮ HÁN ở câu gốc
  (像我家车，开马自达，5.5百公里 → "Nhà em đi Mazda thì 5.5/100 km"), nên `ScriptLang` thấy "zh" và để lọt.
  Không thể dựa vào chữ của câu gốc để biết người nói dùng ngôn ngữ gì. Trên bản ghi: 152 câu gốc chữ Hán, 0 câu chữ Việt.
- Cổng cũ lọt: nó dùng nhãn cao nhất trong 99 ngôn ngữ (sherpa-onnx chỉ trả nhãn), mà với giọng thật qua mic điện thoại
  nhãn đổi liên tục (vi/th/id lẫn ko/en/ur/te/zh); đang chặn mà một cửa sổ ra nhãn khác là mở lại và gửi bù 2 s,
  "zh" ở 1 s thì cho qua sớm. Một đoạn ~29 s tiếng Việt bị gửi ~25 s.
- Bản ghi gỡ lỗi (Cài đặt > Gỡ lỗi, mặc định tắt; `diag/DebugRecorder.kt`): WAV từng đoạn đi vào cổng + `timeline.jsonl`
  (điểm/quyết định của cổng, chữ câu gốc/bản dịch, ghép cặp, lúc phát audio, câu bị lớp 1 ẩn). CÓ nội dung hội thoại:
  chỉ trong bộ nhớ riêng của app, tự xóa sau 7 ngày, tối đa 250 MB. Kéo về:
  `adb exec-out run-as app.etranslator tar c files/debug > debug.tar`
- Số đo trên bản ghi thật 07/12/2026 (85 đoạn, ~20 phút, người Việt và người Trung nói xen kẽ ở chế độ Nghe Trung→Việt).
  Đáp án = Whisper small, chỉ xét vi/zh/en, cửa sổ 4 s, xác suất ≥0,9 (đã đọc bản chép để kiểm): 195 s Việt, 357 s Trung.
  "Lọt" = phần giây tiếng Việt bị gửi; "chặn nhầm" = phần giây tiếng Trung không gửi.
  - Cổng cũ: lọt 67%, chặn nhầm 4%.
  - Cổng mới (mã Kotlin chạy lại trên bản ghi bằng GateReplayTest): lọt 25%, chặn nhầm 5%. Kiểm chéo chẵn/lẻ: 24–26% / 4–6%.
    Tiếng Trung đầu lượt bắt đầu được gửi sau trung bình ~1,8 s (cổng cũ ~1,9 s).
  - Mức sàn khi biết đúng ngôn ngữ nhưng trễ 1 s: lọt 11%, chặn nhầm 4% (người nói nối nhau không ngắt).
  - DÙNG THẬT chiều 07/12/2026 (bản cài lúc 12:17, ~35 phút Nghe Trung→Việt; đáp án Whisper small cửa sổ 4 s quanh từng giây):
    lọt 34% (235 s Việt), chặn nhầm Trung 9% (841 s) -> độ lệch −1 quá khớp buổi sáng. Phần chặn nhầm chủ yếu là các câu tiếng
    Trung NGẮN (3–8 s) bị chặn trọn: Whisper tiny vẫn xếp zh đầu nhưng chỉ hơn vi ~1 điểm. Trên S25 mỗi lần chấm 89 ms (tối đa 111).
  - Đường đánh đổi của Whisper tiny (chỉnh trên điểm máy ghi buổi chiều, kiểm tra trên buổi sáng): chặn nhầm ~2–3% -> lọt ~50%;
    ~4–5% -> lọt ~40%; ~6–9% -> lọt ~30%. Người dùng chọn mức ~4% ("bộ C": lệch −0,5, ngưỡng ±1, quên 0,7, kẹp ±3, cho qua
    sớm −1,5) -> chiều: lọt 43% / chặn nhầm 3,3%; sáng: 42% / 4,5%; câu tiếng Trung đầu lượt bắt đầu gửi sau ~1,6 s.
    Cho qua sớm phải nhỏ hơn mức kẹp: để −3 với kẹp ±3 thì không bao giờ cho qua sớm, câu nào cũng chờ đủ 3 s.
  - Điểm x của từng lần chấm đã nằm trong `checks` của timeline: mô phỏng lại cổng từ đó (x + độ lệch lúc ghi = điểm thô) tái
    hiện đúng 202/202 quyết định của máy, nên chỉnh tham số không cần chạy lại mô hình.
  - Chiều Nói, chỉ Whisper (chặn tiếng Trung, nguồn tiếng Việt; đảo vai trên ~45 phút bản ghi sáng + chiều,
    GateReplayTest `-PlidSwap=1`): lệch 3 chặn nhầm 1,7% lời tiếng Việt, chặn được 51% tiếng Trung; lệch 2: 5,2% / 68%;
    lệch 1: 13% / 81%. Chọn thận trọng vì ở chiều này chặn nhầm là mất lời của chính người dùng.
  - Giọng đọc macOS (tiếng Anh 76 s, Việt 20 s, Trung 40 s, nói liền) ở phiên Trung→Việt: gửi 100% tiếng Anh, 0% tiếng Việt,
    100% tiếng Trung. Không có "lối thoát" cho ngôn ngữ thứ ba thì chỉ gửi 47% tiếng Anh.
  - So mô hình (07/12/2026; ~3.100 cửa sổ của cổng ở cả hai buổi; chỉnh cổng trên buổi này, kiểm tra trên buổi kia):
    AUC tách vi/zh từng cửa sổ: Whisper tiny 0,925, Whisper base (fp32) 0,943, VoxLingua107 ECAPA (SpeechBrain) 0,947,
    tiny + ECAPA cộng điểm 0,969 (cửa sổ 3 s: 0,971). Qua cổng, ở chặn nhầm ~3–4%: tiny lọt 40–60%, tiny + ECAPA lọt
    25–35%. Hồi quy logistic học trên đặc trưng (tiny/base/ECAPA) với ~45 phút nhãn giả thì KÉM hơn (dữ liệu quá ít).
    ECAPA khác họ với Whisper small (đáp án) nên phần lợi không phải do giống người chấm; lợi của Whisper base có thể có.
    ECAPA xuất ONNX (sau bước đặc trưng: log-mel 60 kênh kiểu SpeechBrain, trừ trung bình theo câu): fp32 85 MB, khớp PyTorch,
    3 s mất 26 ms trên Mac; int8 động 22 MB nhưng chậm hơn ~5 lần trên Mac và lệch 0,28. Đã đưa vào app dạng fp16 (bên dưới).
  - ĐANG DÙNG từ 07/12/2026 (người dùng chọn ECAPA fp16): Whisper tiny + ECAPA, trọng số 1 + 1, biên 4 / 2, động học như bộ C.
    Điểm thật (Whisper: điểm máy ghi buổi chiều / JVM buổi sáng; ECAPA chấm lại), hai buổi chiều / sáng:
    - Nghe (lệch 3): lọt 28% / 26%, chặn nhầm Trung 3,1% / 4,7%, gửi tiếng Anh 93% / 63% (bộ C: 43% / 42%, 3,3% / 4,5%,
      92% / 56%). Chọn chỉ bằng buổi chiều cũng ra đúng bộ này, nên số của buổi sáng là số kiểm tra.
    - Nói (lệch 2): chặn nhầm lời Việt 1,3% / 0,5%, tiếng Trung vẫn gửi 46% / 53% (chỉ Whisper lệch 3: 2,6% / 0,5%, 47% / 52%).
    - Thang điểm thật (trung vị, cửa sổ 3 s): toàn tiếng Việt Whisper +1,3, ECAPA +9,6; toàn tiếng Trung Whisper −4,9,
      ECAPA −1,0: ECAPA nhận tiếng Việt rất chắc, Whisper nhận tiếng Trung chắc hơn -> bổ sung cho nhau.
    - Mã Kotlin thật (GateReplayTest, hai mô hình qua ONNX Runtime trên JVM) trên cả hai buổi: Nghe lọt 31% / 26%, chặn nhầm
      3,0% / 4,7%, tiếng Anh 95% / 63%; Nói chặn nhầm lời Việt 1,3% / 0,5%, tiếng Trung vẫn gửi 46% / 53% (khớp mô phỏng;
      buổi chiều lệch vài điểm vì mô phỏng dùng điểm Whisper do máy ghi).
    - APK debug 122 -> 165 MB.
    - DÙNG THẬT tối 07/12/2026 (bản cài 18:02, ~3,6 giờ Nghe Trung→Việt; chấm ~2,1 giờ còn âm thanh, 403 đoạn, cùng cách đáp án):
      lọt Việt 19% (1.910 s Việt), chặn nhầm Trung 6% (1.223 s), gửi tiếng Anh 83% (458 s). Hai phiên: 25% / 4% / 72% và
      18% / 7% / 86%. So với tiny một mình dùng thật buổi chiều (34% / 9%): tốt hơn cả hai chiều. Chiều Nói gần như không dùng.
    - Trên cửa sổ 3 s "sạch" (cả 3 giây cùng một ngôn ngữ theo đáp án) của buổi đó, điểm ghép (chưa trừ độ lệch) > 3: Việt 97%,
      Trung 5%, Anh 16%. ECAPA: Việt trung vị +11,1 (100% > 0), Trung −0,3 (46% > 0: ECAPA yếu với tiếng Trung); Whisper:
      Việt +2,6, Trung −4,4 (3% > 0). Vậy phần lọt/chặn nhầm còn lại chủ yếu nằm ở chỗ chuyển người nói, câu ngắn và nhịp
      quyết định, không phải ở mô hình nhận sai cửa sổ rõ ràng. Giây Trung bị chặn nhầm: 50 s giữa đoạn, 22 s đầu đoạn, 4 s đuôi.
    - App giữ tối đa 250 MB bản ghi (~2 giờ): buổi dài thì âm thanh các đoạn cũ bị xóa (timeline còn) nên chỉ chấm được phần
      còn lại; `teacher.py` bỏ qua đoạn không còn WAV.
  - Whisper base: chỉ nhỉnh hơn tiny một chút mà nặng gấp ~3, không đáng. Đệm 300 khung thay vì 1000 như sherpa: độ chính xác
    như cũ, nhanh gấp ~2. Gửi bù 3 s thay vì 2 s: lọt +4 điểm, chặn nhầm chỉ −1.
  - Các cặp có tiếng Anh chưa có bản ghi thật: dùng độ lệch thận trọng của chiều Nói (2). Có bản ghi thì chỉnh lại `blockBias`.
