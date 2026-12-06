# EXPanda: danh mục mô hình chạy trên máy (xử lý tại biên)

Phiên bản 0.2 (06/12/2026). Bản phân tích để chốt hướng; chưa lập trình gì ngoài các mục ghi "đã có".
Tài liệu liên quan: [kiến trúc bốn bước](pipeline.md), [relay](relay.md), [đặc tả UI/UX](../ux/ux-spec.md).

Tài liệu này là danh mục tra cứu: có những mô hình nào, nặng bao nhiêu, tiết kiệm được gì. Mỗi mô hình nằm ở bước nào của chuỗi Nghe rõ → Phân loại → Xử lý → Phản hồi thì xem [pipeline.md](pipeline.md). Ý "câu đơn giản dịch luôn tại máy" được phân tích ở mục 5.1 của tài liệu đó.

Mỗi số liệu ghi rõ loại nguồn:

- **Đo:** log thật trên Galaxy S25 hoặc phép thử đã chạy (ghi trong CLAUDE.md).
- **Tài liệu:** trang của nhà cung cấp, đọc ngày 06/12/2026 (danh sách ở mục 9).
- **Ước tính:** tôi tính từ giả định, chưa đo.

## 1. Kết luận ngắn

1. **88% chi phí là tiếng bản dịch do máy chủ đọc.** Mô hình trên máy đáng làm nhất là giọng đọc (TTS): máy chủ chỉ trả chữ, điện thoại tự đọc. Ước tính giảm khoảng 68% chi phí mỗi phút ở chiều áp dụng. Điều kiện: phải xác nhận cách tính phí khi chỉ nhận chữ, vì tài liệu không nêu.
2. **Lọc "không gửi" đã có hai lớp** (phát hiện tiếng nói, nhận diện ngôn ngữ). Lớp còn thiếu là nhận diện người nói: chỉ dịch người mình cần nghe, bỏ người nói tiếng Trung xung quanh.
3. **Tăng tốc rẻ nhất không cần mô hình mới:** cổng ngôn ngữ hiện giữ 1–2 giây đầu của mọi câu rồi mới gửi. Cho cổng nhớ quyết định của câu trước sẽ bỏ được độ trễ này ở phần lớn các câu.
4. **Nhận dạng tiếng Trung trên máy** làm được tính năng Luyện nói mà không tốn phút.
5. **Dịch hoàn toàn trên máy** chỉ nên là phương án dự phòng khi mất mạng, chưa thay được dịch vụ chính.
6. **Thư viện đang dùng đã chứa sẵn mã cho giọng đọc, nhận diện người nói và nhận dạng tiếng nói.** Thêm một trong các chức năng đó là thêm một file mô hình, không thêm thư viện. Riêng dịch văn bản trên máy thì cần thêm thư viện khác.

## 2. Tiền đi đâu

Giá Singapore của LiveTranslate 3.8 (theo CLAUDE.md):

| Khoản | Lượng token | Giá | USD mỗi phút | Tỉ trọng |
|---|---|---|---|---|
| Âm thanh gửi lên | 7 token/giây | 7,5 USD/1M | 0,00315 | 12% |
| Tiếng bản dịch trả về | 12,5 token/giây | 30 USD/1M | 0,0225 | 88% |
| **Tổng khi nhận tiếng** | | | **0,0257** | |
| Chữ bản dịch trả về (ước tính) | ~250 token/phút | 20 USD/1M | 0,005 | |
| **Tổng khi chỉ nhận chữ (ước tính)** | | | **0,0082** | |

Từ đó có bốn cách tiết kiệm, mức lợi rất khác nhau:

| Cách | Tiết kiệm trên mỗi phút được xử lý | Mô hình cần |
|---|---|---|
| Không gửi khoảng lặng và tiếng ồn | 0,003 USD (chỉ phần gửi lên) | Phát hiện tiếng nói (đã có) |
| Không gửi lời nói không cần dịch | 0,0257 USD (cả gửi và nhận) | Nhận diện ngôn ngữ (đã có), nhận diện người nói (mới) |
| Không nhận tiếng, điện thoại tự đọc | ~0,0175 USD | Giọng đọc trên máy (mới) |
| Không gọi máy chủ | 0,0257 USD | Nhận dạng, dịch, đọc trên máy; bộ nhớ câu |

**Ví dụ minh họa (ước tính):** buổi họp 60 phút ở chế độ Nghe, gồm 36 phút người Trung nói, 9 phút người Việt nói chen, 15 phút im lặng hoặc ồn.

| Cách xử lý | Gửi lên | Nhận về | Chi phí |
|---|---|---|---|
| Gửi tất cả | 60 phút | 45 phút tiếng | 1,20 USD |
| Thêm phát hiện tiếng nói | 45 phút | 45 phút tiếng | 1,15 USD |
| Thêm cổng ngôn ngữ (app hiện nay) | 36 phút | 36 phút tiếng | 0,92 USD |
| Thêm chỉ nhận chữ, đọc trên máy | 36 phút | 36 phút chữ | 0,29 USD |
| Thêm khóa người nói (giả sử 6 phút là người ngoài cuộc) | 30 phút | 30 phút chữ | 0,24 USD |

Áp vào mô hình giá đã lập (biên 25%, bán qua chợ, hệ số 1,85): hạng nhận tiếng từ máy chủ khoảng 1.275 đ/phút, hạng đọc trên máy khoảng 433 đ/phút với cùng biên lợi nhuận.

**Ba điều tài liệu của Alibaba xác nhận hoặc bỏ ngỏ:**

- Phiên 3.8 nhận `output_modalities: ["text"]` (chỉ chữ). Tài liệu **không nêu** cách tính phí ở chế độ này: phải đo bằng số token trong `response.done`.
- Ngôn ngữ nguồn ở 3.8 luôn tự nhận diện, không có tham số giới hạn. Muốn bỏ câu đã ở ngôn ngữ đích thì chỉ có cách lọc trên máy.
- Âm thanh gửi lên nhận hai định dạng: `pcm` và `opus`.

## 3. App đang có gì

| Thành phần | Mô hình | Kích thước | Số đo |
|---|---|---|---|
| Phát hiện tiếng nói | Silero VAD | 0,6 MB | Ồn trắng, ồn trầm, tiếng gõ: 0% bị coi là giọng nói; giọng đọc máy: 93% |
| Nhận diện ngôn ngữ nói | Whisper tiny, nén int8 | 41 MB | Nạp 0,3 giây; mỗi lần khoảng 73 ms, tối đa 206 ms trên S25 |
| Lọc theo chữ | Quy tắc chữ Hán và dấu tiếng Việt | 0 | Không tiết kiệm token, chỉ ẩn và tắt tiếng |
| Thư viện | sherpa-onnx 2.0.3 và ONNX Runtime, arm64 | 31 MB | |

Hai điều tôi kiểm tra trực tiếp trong repo:

- **Thư viện đã có sẵn mã** cho giọng đọc, nhận dạng tiếng nói (trực tuyến và theo đoạn), trích đặc trưng người nói, tách người nói, khử ồn (trực tuyến và theo đoạn), bắt từ khóa, phân loại âm thanh, thêm dấu câu, canh chữ theo tiếng.
- **Cổng ngôn ngữ không nhớ gì giữa các câu.** Mỗi đoạn nói bắt đầu lại ở trạng thái "chưa quyết định": giữ 1 giây, nếu chưa rõ thì giữ đủ 2 giây, rồi mới gửi bù. Mọi câu vì thế trễ thêm 1–2 giây ở đầu.

## 4. Từng nhóm mô hình

### 4.1 Giọng đọc trên máy (lợi lớn nhất)

**Cách làm:** mở phiên chỉ nhận chữ; chữ bản dịch về tới đâu, cắt theo dấu câu rồi đọc bằng mô hình trên máy.

**Nên áp dụng theo chiều:**

| Chiều | Ai nghe | Đề xuất |
|---|---|---|
| Họ nói, tôi nghe (chế độ Nghe) | Tôi, qua tai nghe, thường kéo dài cả buổi | Đọc trên máy: đây là nơi tốn nhiều phút nhất và người nghe là chính mình |
| Tôi nói, họ nghe (loa ngoài) | Người đối diện, từng câu ngắn | Giữ giọng của máy chủ: giọng nói thay mặt mình, thời lượng ngắn |

**Ứng viên** (kích thước theo tài liệu sherpa-onnx; ô trống là tài liệu không nêu):

| Mô hình | Ngôn ngữ | Kích thước | Ghi chú |
|---|---|---|---|
| Giọng đọc của hệ điều hành | Tùy máy | 0 MB trong app | Không kiểm soát được giọng và chất lượng; mỗi máy một khác. Chưa kiểm tra danh sách giọng trên S25 |
| Supertonic-3 (bản sherpa-onnx 05/2026) | 31 ngôn ngữ, có tiếng Việt, không có tiếng Trung | | 10 giọng, 24 kHz. Giấy phép chưa kiểm tra |
| Piper vi_VN: vais1000 (vừa), 25hours_single (thấp), vivos (rất thấp) | Việt | Ba giọng tổng 158 MB | 22,05 kHz. Kho giọng trên Hugging Face ghi giấy phép MIT, nhưng dự án Piper đã chuyển sang GPL-3.0 và mỗi giọng có nguồn dữ liệu riêng: phải kiểm tra trước khi dùng thương mại |
| Matcha zh-baker | Trung | 73 MB | Nhanh hơn thời gian thực cả trên Raspberry Pi 4 (hệ số 0,39–0,89) |
| MeloTTS zh_en | Trung và Anh | 163 MB | Trên Raspberry Pi 4 chậm hơn thời gian thực 2,5–6,7 lần |
| Kokoro đa ngôn ngữ v1.0 | Trung và Anh | 311 MB | Trên Raspberry Pi 4 chậm hơn thời gian thực 3,2–7,6 lần |
| Piper en_US (lessac, vừa) | Anh | 61 MB | Cùng lưu ý giấy phép như Piper vi_VN |

Không có mô hình nào đọc được cả ba thứ tiếng. Bước đầu chỉ cần một giọng tiếng Việt cho chiều Nghe.

**Được và mất:**

| | Tiếng từ máy chủ | Đọc trên máy |
|---|---|---|
| Chi phí mỗi phút | 0,0257 USD | ~0,0082 USD (ước tính) |
| Dữ liệu tải về | Khoảng 512 kbps | Vài kbps |
| Độ tự nhiên của giọng | Cao | Thấp hơn; cần nghe thử |
| Thời điểm bắt đầu phát | Ngay khi máy chủ có tiếng | Phải đợi đủ một vế câu rồi mới đọc; chưa đo |
| Clone giọng | Có | Không |
| Đọc tên riêng, số, từ tiếng Trung lẫn trong câu Việt | Tốt | Có thể sai; cần thử |

Dữ liệu tải về giảm mạnh là lợi ích riêng cho người dùng ở Trung Quốc nối qua Singapore trên mạng yếu.

**Lưu ý giấy phép:** trong thư viện 2.0.3 của app có dòng thông báo rằng từ bản 2.0.0 "espeak-ng is no longer used" (espeak-ng là thành phần GPL trước đây gây lo ngại). Tôi mới thấy dòng thông báo này, chưa xác minh sâu hơn. Giấy phép của từng mô hình giọng đọc vẫn phải kiểm tra riêng.

### 4.2 Nhận diện người nói: "khóa người nói" (mới)

**Vấn đề:** ở hội chợ, nhà máy, quán ăn tại Trung Quốc, xung quanh ai cũng nói tiếng Trung. Cổng ngôn ngữ cho qua tất cả, app dịch cả người ngoài cuộc, vừa tốn phút vừa rối.

**Cách làm:** người dùng chạm "Chỉ dịch người này" khi người cần nghe đang nói. App lấy mẫu giọng 5–10 giây, sau đó so mỗi đoạn nói mới với mẫu và chỉ gửi đoạn khớp. Cách vận hành giống cổng ngôn ngữ: chặn nhầm thì gửi bù.

| Mục | Nội dung |
|---|---|
| Mô hình | Thư viện nhận mô hình của WeSpeaker và 3D-Speaker (thông báo trong chính thư viện), tài liệu nêu thêm NeMo TitaNet-small |
| Kích thước | Tài liệu không nêu. Theo trí nhớ của tôi các mô hình này khoảng 25–40 MB; cần xác nhận |
| Tiết kiệm | Toàn bộ 0,0257 USD cho mỗi phút lời nói của người ngoài cuộc |
| Rủi ro | Độ chính xác khi micro điện thoại đặt xa 1–3 mét trong chỗ ồn chưa biết; phải đo |
| Dùng thêm | Tự chọn chiều trong Hội thoại theo giọng (giọng tôi thì dịch sang tiếng họ), không phụ thuộc ngôn ngữ đang nói |

### 4.3 Nhận diện ngôn ngữ: nâng cấp cổng hiện có

Không cần mô hình mới. Hai thay đổi về cách dùng:

| Thay đổi | Lợi ích | Rủi ro |
|---|---|---|
| **Nhớ quyết định của câu trước.** Câu mới bắt đầu trong vòng vài giây sau một câu đã cho qua thì gửi ngay, kiểm tra lại sau 1 giây | Bỏ độ trễ 1–2 giây ở đầu phần lớn các câu | Người khác nói chen thì lọt tối đa 1 giây, khoảng 0,0004 USD mỗi lần (ước tính) |
| **Tự chọn chiều.** Hai phiên đã mở sẵn; nghe ra tiếng Việt thì đưa vào chiều "tôi nói", tiếng Trung thì vào chiều "họ nói" | Hội thoại và màn Đối diện không cần bấm nút | Câu đầu mỗi lượt trễ 1–2 giây; nhận nhầm thì câu bị gửi sai chiều (lớp lọc theo chữ sẽ ẩn đi) |

Về mô hình: danh mục sherpa-onnx chỉ có họ Whisper cho việc này. SenseVoice nhận diện được Trung, Anh, Nhật, Hàn, Quảng Đông nhưng không có tiếng Việt, nên không thay được Whisper tiny.

### 4.4 Nhận dạng tiếng nói trên máy

| Mô hình | Ngôn ngữ | Kích thước | Kiểu | Ghi chú |
|---|---|---|---|---|
| Zipformer bilingual zh-en (bản thường và bản nhỏ) | Trung, Anh | | Trực tuyến | |
| Paraformer bilingual zh-en | Trung, Anh | | Trực tuyến | |
| FireRedASR v2 CTC (02/2026) | Trung, Anh, hơn 20 phương ngữ | | Trực tuyến trên Android | |
| SenseVoice | Trung, Anh, Nhật, Hàn, Quảng Đông | Khoảng 230 MB (số của bản chuyển đổi cộng đồng) | Theo đoạn | Kèm nhận diện ngôn ngữ, cảm xúc, sự kiện âm thanh |
| Zipformer-vi-30M (02/2026) | Việt | 32 MB | Theo đoạn, ghép với VAD | Huấn luyện khoảng 6.000 giờ |
| Zipformer-vi (04/2025) | Việt | 74 MB | Theo đoạn | Huấn luyện khoảng 70.000 giờ nhãn tự sinh |
| Qwen3-ASR-0.6B (03/2026) | Hơn 30 ngôn ngữ, có Việt, Trung, Anh | | Có phần trực tuyến | Dựa trên mô hình ngôn ngữ 0,6 tỉ tham số nên nặng hơn hẳn |

Tài liệu không có số đo tốc độ trên điện thoại cho các mô hình này.

Dùng vào việc gì:

| Việc | Đánh giá |
|---|---|
| **Luyện nói** trong khu Học: người học nói tiếng Trung, máy tự nhận chữ để so với câu mẫu | Nên làm. Không tốn phút, chạy được khi không có mạng. Tải mô hình khi người dùng mở Luyện nói lần đầu |
| Hiện chữ câu gốc ngay trên máy trước khi máy chủ trả lời | Ít lợi: máy chủ đã trả phiên âm câu gốc miễn phí |
| Thay phần nghe của dịch vụ chính | Không nên: xem mục 4.5 |

### 4.5 Dịch văn bản trên máy

| Mô hình | Việt ⇄ Trung | Kích thước | Giấy phép | Đánh giá |
|---|---|---|---|---|
| HY-MT1.5-1.8B của Tencent | Trực tiếp; có can thiệp thuật ngữ và ngữ cảnh | 3,3 GB; bản nén 2 bit 574 MB; bản 1,25 bit 440 MB | **Không tìm thấy** (trang giấy phép trả lỗi 404) | Ứng viên tốt nhất về kỹ thuật. Chất lượng mới chỉ có số do chính tác giả công bố; tốc độ trên điện thoại chưa có số |
| TranslateGemma 4B của Google | 55 ngôn ngữ; chưa xác nhận có tiếng Việt | 4 tỉ tham số | Điều khoản Gemma, có ràng buộc riêng | Nặng cho điện thoại |
| Google ML Kit | Có, nhưng đi vòng qua tiếng Anh | Khoảng 30 MB mỗi ngôn ngữ | Điều khoản ML Kit | Google mô tả là cho dịch "đơn giản, thông thường"; gói ngôn ngữ tải về từ máy chủ của Google |
| opus-mt-zh-vi | Chỉ Trung → Việt | | Apache-2.0 | Điểm BLEU 20,0 trên Tatoeba: yếu |
| MADLAD-400 3B | Trực tiếp | 11,8 GB; bản nén 1,65 GB | Apache 2.0 | Nặng và chậm cho điện thoại |
| NLLB-200 | | | CC-BY-NC, cấm thương mại | **Loại** |

**Vì sao chưa thay được dịch vụ chính:** ghép ba khâu trên máy (nhận dạng, dịch, đọc) thì lỗi của khâu trước truyền sang khâu sau, mất khả năng dịch song song khi người ta đang nói, và chất lượng nhận dạng trên máy ở chỗ ồn kém máy chủ.

**Dùng được vào việc gì:**

- Dự phòng khi mất mạng hẳn: có bản dịch thô còn hơn im lặng.
- Hạng "siêu tiết kiệm" kiểu lai: nhận dạng trên máy, gửi chữ lên dịch vụ dịch văn bản của Alibaba (`qwen-mt-flash`, `qwen-mt-lite`: có tiếng Việt, trả kết quả dần, có bảng thuật ngữ), đọc trên máy. Chi phí chỉ còn token chữ; giá chưa tra. Chất lượng phụ thuộc hoàn toàn vào khâu nhận dạng trên máy.

### 4.6 Các nhóm chỉ nên thử nghiệm

| Nhóm | Mô hình | Kích thước | Vì sao chưa ưu tiên |
|---|---|---|---|
| Khử ồn | GTCRN; DPDFNet | 0,5 MB; 8,5–14 MB | Không trực tiếp giảm token. Có thể làm máy chủ nghe kém đi và làm nhỏ giọng người ở xa. Nếu thử: chỉ khử ồn cho bản đưa vào bộ phân loại trên máy, vẫn gửi âm thanh gốc lên máy chủ |
| Phân loại âm thanh (nhạc, tivi, vỗ tay) | Zipformer AudioSet | 26 MB | Không phân biệt được lời nói trên tivi với lời nói thật |
| Phát hiện hết lượt nói | Smart Turn v3.2 | 8 MB; có tiếng Việt và tiếng Trung; BSD-2 | LiveTranslate tự ngắt câu ở máy chủ. Chỉ cần nếu sau này app phải tự chốt câu |
| Bắt từ khóa (ra lệnh bằng giọng) | Zipformer KWS | 4,4 MB | Chỉ có tiếng Trung và tiếng Anh, không có tiếng Việt |
| Phát hiện tiếng nói thay thế | TEN VAD | 0,1–0,3 MB | Silero đang đủ tốt; giấy phép TEN là Apache có sửa đổi, phải đọc kỹ |
| Mô hình ngôn ngữ nhỏ trên máy (Gemini Nano, Gemma) | | Hàng GB | Không phục vụ mục tiêu giảm token. Gemini Nano phụ thuộc dịch vụ Google và từng dòng máy, không có trên iOS (theo hiểu biết của tôi, lần này chưa tra lại) |

### 4.7 Tối ưu không cần mô hình

| Việc | Lợi ích | Ghi chú |
|---|---|---|
| Gửi âm thanh dạng Opus thay cho PCM | Dữ liệu gửi lên giảm khoảng 10 lần (từ khoảng 340 kbps còn khoảng 30 kbps): nối ổn định hơn trên mạng yếu | Máy chủ nhận Opus theo tài liệu; quy cách đóng gói chưa đọc kỹ. Cần thử xem có ảnh hưởng độ chính xác không |
| Bộ nhớ câu hay dùng | Câu trong Sổ câu phát lại bằng tiếng đã lưu hoặc giọng đọc trên máy: không tốn phút, phát tức thì | Gắn với thẻ câu trong đặc tả UI/UX |
| Nghe lại và nghe chậm trong khu Học bằng giọng đọc trên máy | Không cần lưu tiếng của máy chủ; chỉnh tốc độ tự do; chạy không mạng | Cần giọng đọc tiếng Trung (Matcha zh-baker, 73 MB) |

## 5. Thứ tự ưu tiên đề xuất

| Thứ tự | Việc | Lợi ích | Công sức | Điều chưa biết |
|---|---|---|---|---|
| 1 | Cổng ngôn ngữ nhớ quyết định của câu trước | Mỗi câu nhanh hơn 1–2 giây | Nhỏ | Tỉ lệ lọt khi có người nói chen |
| 2 | Chỉ nhận chữ, đọc tiếng Việt trên máy cho chiều Nghe | Giảm khoảng 68% chi phí chiều Nghe; tải về gần như bằng không | Vừa | Cách tính phí khi chỉ nhận chữ; chất lượng giọng; độ trễ |
| 3 | Khóa người nói | Bỏ toàn bộ chi phí cho người ngoài cuộc; bản dịch đỡ rối | Vừa | Độ chính xác khi thu xa, chỗ ồn |
| 4 | Tự chọn chiều bằng ngôn ngữ | Hội thoại không cần bấm nút | Nhỏ | Tỉ lệ nhận nhầm ở câu ngắn |
| 5 | Luyện nói bằng nhận dạng tiếng Trung trên máy | Tính năng học không tốn phút | Vừa | Độ chính xác với giọng người mới học |
| 6 | Gửi Opus | Ổn định hơn trên mạng yếu ở Trung Quốc | Nhỏ đến vừa | Quy cách Opus của máy chủ |
| 7 | Dịch dự phòng khi mất mạng | Không bị im lặng khi rớt mạng | Lớn | Giấy phép HY-MT; tốc độ và chất lượng trên máy |

## 6. Dung lượng, pin, iOS

- **Dung lượng:** mô hình đang đóng gói là 42 MB. Giọng đọc tiếng Việt, mô hình người nói, nhận dạng tiếng Trung, giọng đọc tiếng Trung cộng lại có thể thêm vài trăm MB. Đề xuất: chỉ đóng gói hai mô hình hiện có; phần còn lại tải khi người dùng bật tính năng, từ máy chủ của mình ở Singapore để tải được trong Trung Quốc.
- **Pin:** nhận diện ngôn ngữ chạy mỗi giây một lần, mỗi lần khoảng 73 ms, nên chiếm dưới một phần mười thời gian của hai nhân xử lý (ước tính). Nhận diện người nói thêm mức tương tự. Giọng đọc chỉ chạy khi có bản dịch. Nhận dạng tiếng nói liên tục là phần nặng nhất, nên chỉ bật trong Luyện nói.
- **iOS:** nên chọn mô hình chạy bằng sherpa-onnx để dùng chung cho cả hai hệ điều hành. Các giải pháp gắn với Google (ML Kit, Gemini Nano) không dùng chung được và khó hoạt động ở Trung Quốc.
- **Quyền riêng tư:** xử lý trên máy càng nhiều thì âm thanh gửi đi càng ít. Mẫu giọng của "khóa người nói" là dữ liệu sinh trắc: chỉ giữ trong bộ nhớ, xóa khi dừng phiên, không gửi đi.

## 7. Việc cần đo trước khi chốt

| Mã | Phép đo | Trả lời câu hỏi |
|---|---|---|
| T1 | Một phiên thật chỉ nhận chữ, đọc số token trong `response.done` | Chỉ nhận chữ tính phí thế nào; chữ về nhanh hay chậm hơn tiếng |
| T2 | Nghe thử ba giọng tiếng Việt (hệ điều hành, Supertonic-3, Piper) trên S25 | Giọng nào chấp nhận được; thời gian tới tiếng đầu tiên; đọc số và tên riêng |
| T3 | Khóa người nói ở khoảng cách 1–3 mét, có tiếng ồn quán | Tỉ lệ chặn nhầm và lọt nhầm |
| T4 | Chạy lại log các phiên thật qua cổng có "nhớ quyết định" | Bớt được bao nhiêu độ trễ, lọt thêm bao nhiêu giây |
| T5 | Nhận dạng tiếng Trung trên máy với giọng người Việt mới học | Có đủ chính xác để làm Luyện nói không |
| T6 | Gửi Opus tới máy chủ | Có nhận không; độ chính xác có đổi không |

T1 và T6 dùng API thật nên tốn một ít phí. Chưa phép đo nào được chạy.

## 8. Câu hỏi cần chủ dự án quyết

1. Có chấp nhận giọng đọc của máy cho chiều Nghe không, và đó là mặc định hay chỉ là hạng tiết kiệm?
2. Có cần app dịch được khi mất mạng hoàn toàn không? Đây là hạng mục đắt nhất.
3. Mức dung lượng tải thêm tối đa chấp nhận được cho mỗi tính năng?

## 9. Nguồn

- Danh mục mô hình sherpa-onnx: https://k2-fsa.github.io/sherpa/onnx/pretrained_models/index.html
- Giọng đọc và tốc độ trên Raspberry Pi: https://k2-fsa.github.io/sherpa/onnx/tts/all/ và https://k2-fsa.github.io/sherpa/onnx/tts/pretrained_models/rtf.html
- Giọng Piper tiếng Việt: https://huggingface.co/rhasspy/piper-voices/tree/main/vi/vi_VN
- Piper chuyển sang GPL-3.0: https://raw.githubusercontent.com/OHF-Voice/piper1-gpl/main/README.md
- Người nói, khử ồn, từ khóa, phân loại âm thanh, VAD: các trang con `speaker-identification`, `speech-enhancement`, `kws`, `audio-tagging`, `vad` của https://k2-fsa.github.io/sherpa/onnx/
- Smart Turn: https://github.com/pipecat-ai/smart-turn
- SenseVoice: https://github.com/FunAudioLLM/SenseVoice
- Qwen3-ASR: https://arxiv.org/abs/2601.21337
- HY-MT1.5: https://huggingface.co/tencent/HY-MT1.5-1.8B , https://huggingface.co/tencent/Hy-MT1.5-1.8B-2bit-GGUF , https://arxiv.org/abs/2512.24092
- TranslateGemma: https://huggingface.co/google/translategemma-4b-it
- ML Kit Translation: https://developers.google.com/ml-kit/language/translation
- opus-mt-zh-vi: https://huggingface.co/Helsinki-NLP/opus-mt-zh-vi
- NLLB-200: https://huggingface.co/facebook/nllb-200-distilled-600M
- MADLAD-400: https://huggingface.co/google/madlad400-3b-mt
- LiveTranslate (giao thức, định dạng, chế độ chỉ chữ): https://www.alibabacloud.com/help/en/model-studio/livetranslate-realtime-websocket-access và https://www.alibabacloud.com/help/en/model-studio/live-translator-client-events
- Dịch văn bản Qwen-MT: https://www.alibabacloud.com/help/en/model-studio/machine-translation
