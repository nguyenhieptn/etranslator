# expanda: phản biện kiến trúc bốn bước và ý tưởng mới

Phiên bản 0.1 (06/12/2026). Phản biện [pipeline.md](pipeline.md). Chưa có gì ở đây được chốt; `pipeline.md` chưa sửa theo tài liệu này.
Các nhận định về mã hiện tại đã đối chiếu với repo ngày 06/12/2026. Mọi ý tưởng đều chưa thử.

## 1. Kết luận ngắn

Khung Nghe rõ → Phân loại → Xử lý → Phản hồi đúng hướng. Có ba lỗ hổng cần sửa trước khi lập trình:

1. **Nhánh tại máy làm chậm mọi câu.** Muốn biết một câu có kết thúc trong 2,5 giây không thì phải giữ âm thanh tới 2,5 giây, với mọi câu chứ không riêng câu đơn giản. Điều này trái nguyên tắc 3 của chính pipeline ("không làm chậm đường chính") và mâu thuẫn với đề xuất "nhớ quyết định".
2. **Lời người đối diện nói chen bị mất.** Khi loa đang đọc bản dịch, app bỏ hẳn âm thanh micro. Người đối diện nói lúc đó thì không ai biết lời họ đã mất.
3. **Không có vòng phản hồi.** Phiên âm câu gốc của LiveTranslate 3.8 luôn có và miễn phí. Đó là đáp án sẵn để tự chấm các bộ phân loại trên máy ngay trên dữ liệu dùng thật, nhưng pipeline chưa dùng tới.

Năm ý tưởng đáng làm nhất:

| Ý tưởng | Lợi ích chính | Mục |
|---|---|---|
| Chấm ngầm bằng phiên âm miễn phí | Biết bộ phân loại nào đủ tin trước khi cho nó chặn hay tự dịch | 3.1 |
| Câu nhanh: chạm để nói | Chiều "Tôi nói" có câu đơn giản tức thì, không cần nhận dạng | 3.3 |
| Đang nhìn màn hình thì chỉ chữ | Cắt tiền tiếng (88% chi phí) trong lúc người dùng đọc phụ đề | 3.2 |
| Giữ micro mở khi loa đang đọc | Không mất lời người đối diện | 3.4 |
| Tăng tốc phát khi bản dịch dồn | Bản dịch không trễ dần trong buổi họp | 3.5 |

## 2. Phản biện

### 2.1 Pipeline coi tiếng nói là đoạn rời, nhưng LiveTranslate dịch theo dòng

- **Thực tế trong mã:** app gửi âm thanh liên tục (`input_audio_buffer.append`). Máy chủ tự cắt câu và bắt đầu dịch khi người ta còn đang nói.
- **Hệ quả:** mọi quyết định "theo đoạn" ở bước ② đều buộc phải giữ âm thanh lại trước khi gửi, tức là cộng thêm độ trễ vào đầu câu.
- **Đề xuất:** tách hai loại quyết định.

| Loại | Có giữ âm thanh không | Gồm |
|---|---|---|
| Quyết định chặn | Có, ở đầu câu | Có tiếng người không, tiếng gì, ai nói, tự dịch hay gửi đi |
| Quyết định không chặn | Không, chạy song song | Chọn đầu ra, ghi nhận, đo lường |

- **Thêm quy tắc "ngân sách giữ":** tổng thời gian giữ ở đầu câu không quá 1 giây (đề xuất). Mọi bộ phân loại chạy song song trên cùng bộ đệm. Hết giờ mà chưa có kết luận thì mặc định gửi đi.

### 2.2 Ngưỡng 2,5 giây làm chậm mọi câu

- Hiện nay cổng ngôn ngữ cho qua sau 1 giây khi đã rõ tiếng. Nhánh tại máy với ngưỡng 2,5 giây kéo thời gian giữ của mọi câu dài thêm tới 1,5 giây.
- **Đề xuất:** chỉ xét nhánh tại máy cho đoạn nói kết thúc trong ngân sách giữ, khoảng 1–1,2 giây. Câu trong bảng câu soạn sẵn (谢谢, 好的, 没问题, 多少钱) phần lớn ngắn hơn mức này (ước tính, cần đo T7). Câu dài hơn vẫn gửi lên như hiện nay, không chậm thêm.

### 2.3 "Nhớ quyết định" và nhánh tại máy loại trừ nhau

"Nhớ quyết định" gửi ngay câu nối tiếp, không giữ, nên câu đó không còn cơ hội xử lý tại máy. Hai cách giải:

| Phương án | Cách làm | Được | Mất |
|---|---|---|---|
| A (đề xuất) | Nhánh tại máy chỉ áp dụng cho câu mở đầu một lượt nói, tức là sau một khoảng lặng dài (ví dụ trên 3 giây) | Đơn giản; không trễ thêm; không tốn tiền thừa | Câu đơn giản giữa lượt vẫn đi đám mây |
| B | Chạy đua: luôn gửi lên, đồng thời xử lý tại máy; tại máy xong trước và đủ chắc thì phát ngay, bỏ bản dịch đám mây của câu đó | Nhanh nhất | Vẫn trả tiền đám mây. Khó ghép bản dịch đám mây với đúng câu vì máy chủ có thể gộp "好的，那明天见" thành một câu |

### 2.4 Tiền đề "câu đơn giản cần tăng tốc" chưa được kiểm chứng

- Câu ngắn có thể chính là loại câu đám mây dịch nhanh nhất. Nếu phép đo T9 cho thấy đám mây trả bản dịch của "谢谢" trong dưới 1 giây, nhánh tại máy bằng nhận dạng chủ yếu chỉ còn giá trị khi mất mạng.
- **Đề xuất:** đo T9 trước khi đầu tư vào nhận dạng câu đơn giản. Riêng chiều "Tôi nói" có cách rẻ và chắc hơn: câu nhanh (mục 3.3).

### 2.5 Chống vọng làm mất lời nói chen

- **Thực tế trong mã:** khi bản dịch đang phát ra loa và micro nghe được loa, app không gửi gì (`TranslatorEngine`, đoạn chống vọng).
- **Hệ quả:** khi nút Nói phát ra loa ngoài và ở màn Đối diện, người đối diện nói chen lúc loa đang đọc thì lời họ mất. Không ai biết.
- Pipeline ghi "chống vọng: đã có" ở bước ①, nên rủi ro này bị che. Cách xử lý ở mục 3.4.

### 2.6 "Bỏ" là quyết định nguy hiểm nhất nhưng gần như không lấy lại được

- Nguyên tắc 2 nói "thà gửi lên còn hơn xử lý sai tại máy", nhưng bước ② có ba đường bỏ: ồn, câu đã ở ngôn ngữ đích, người ngoài cuộc.
- Bỏ nhầm thì người dùng mất thông tin mà không biết. Cổng ngôn ngữ có gửi bù trong 2 giây; khóa người nói chưa có cơ chế nào.
- Mỗi đoạn bị bỏ cũng là một đoạn máy chủ không nghe thấy. Nếu bỏ nhầm một vế câu, bản dịch vế sau có thể sai nghĩa vì thiếu ngữ cảnh.
- Cách xử lý ở mục 3.6.

### 2.7 Thiếu phân tầng theo thời gian

Bước ② đang trộn các quyết định có nhịp rất khác nhau. Đề xuất tách ba tầng:

| Tầng | Đổi khi nào | Quyết định |
|---|---|---|
| Phiên | Lúc bắt đầu, hoặc khi người dùng đổi cài đặt | Hạng dịch vụ, lĩnh vực, thuật ngữ, giọng, đầu ra chữ hay tiếng |
| Lượt | Khi người nói đổi | Chiều dịch, người nói |
| Đoạn | Mỗi đoạn nói | Bỏ, tự dịch hay gửi đi |

Tầng phiên phụ thuộc một điều chưa biết: tài liệu Alibaba chưa nói có gửi `session.update` giữa phiên để đổi đầu ra hay thuật ngữ được không (phép đo T10).

### 2.8 Bước ② chỉ nhìn vào âm thanh

Nên thêm đầu vào về hoàn cảnh (chủ dự án mở rộng ý này thành "nhận diện môi trường xung quanh", ghi ở mục 3.12):

| Đầu vào | Ảnh hưởng tới quyết định |
|---|---|
| Mạng yếu | Chỉ nhận chữ, gửi dạng nén Opus |
| Mất mạng | Chuyển sang chế độ dự phòng (mục 3.9) |
| Số dư sắp hết | Gợi ý hạng tiết kiệm |
| Màn hình bật và app đang mở | Có thể chỉ cần chữ (mục 3.2) |
| Tai nghe đang đeo hay không | Chọn nơi phát |

### 2.9 Pipeline đi một chiều

Không có đường nào từ ④ quay về ②: kết quả của đám mây không được dùng để chấm hay chỉnh các bộ phân loại trên máy, và không có dấu vết thời gian của từng đoạn qua bốn bước. Cách xử lý ở mục 3.1 và 3.8.

## 3. Ý tưởng mới

Công sức là ước lượng thô: nhỏ (vài ngày), vừa (một đến hai tuần), lớn (hơn hai tuần).

### 3.1 Chấm ngầm bằng phiên âm miễn phí

**Bước:** ④ quay về ②. **Công sức:** vừa.

- Ở bản 3.8, phiên âm câu gốc luôn có và không tính phí. Dùng nó làm đáp án để chấm các bộ phân loại trên máy, ngay trên dữ liệu dùng thật, không cần thu âm hay lưu nội dung.
- **Cổng ngôn ngữ:** so kết luận của Whisper với chữ viết trong phiên âm (chữ Hán hay dấu tiếng Việt; app đã có sẵn cách nhận này trong `LangFilter`).
- **Nhánh tại máy:** chạy nhận dạng và so bảng câu ở chế độ ngầm (không phát ra), rồi so với phiên âm và bản dịch của đám mây.
- **Nhật ký** chỉ ghi số lần đúng, sai, không ghi nội dung.
- **Quy tắc:** một bộ phân loại chỉ được phép chặn hay tự dịch thật sau khi chế độ ngầm đạt ngưỡng (đề xuất: ít nhất 99% đúng trên ít nhất 500 đoạn).
- **Giới hạn:** đoạn đã bị bỏ thì không có đáp án. Muốn chấm cả chiều bỏ, thỉnh thoảng (ví dụ 2%) cho qua một đoạn đáng lẽ bị bỏ; việc này tốn một ít phí.
- Cách này thay được một phần các phép đo thủ công T4 và T8.

### 3.2 Đang nhìn màn hình thì chỉ chữ

**Bước:** ④, tầng phiên. **Công sức:** nhỏ đến vừa.

- Khi màn hình đang bật và app ở trước mặt, người dùng đọc phụ đề. Khi màn hình tắt hoặc máy trong túi, người dùng cần tiếng.
- Một tùy chọn "Tự tắt tiếng khi đang xem màn hình" có thể bỏ tiền tiếng (88% chi phí) trong những lúc đó.
- **Điều chưa biết:** đổi đầu ra giữa phiên có được không (T10). Nếu không, phải mở lại phiên (tốn hạn mức 10 lần mở mỗi phút).
- Với hạng đọc trên máy, việc này đơn giản hơn: máy chủ luôn chỉ trả chữ, điện thoại chỉ đọc khi cần.

### 3.3 Câu nhanh: chạm để nói

**Bước:** ③ tại máy, chiều "Tôi nói". **Công sức:** nhỏ.

- Thay vì nói rồi chờ máy nhận dạng câu đơn giản, người dùng chạm một nút câu soạn sẵn ("Bao nhiêu tiền?", "Đắt quá", "Cảm ơn", "Xin nói chậm lại"). App phát ngay tiếng Trung đã tạo sẵn.
- Không trễ, không tốn phút, không sai nhận dạng, dùng được ở chợ ồn.
- Tiếng được tạo sẵn một lần bằng giọng chất lượng cao, nên không có chuyện hai giọng xen nhau.
- Theo quyết định số 18, câu nhanh không chứa số hay giá tiền.
- Câu nhanh cũng là tài liệu học cho khu Học.
- **Điều chưa biết:** điều khoản của Alibaba về việc lưu và phát lại tiếng do dịch vụ tạo ra. Nếu không được, dùng giọng đọc trên máy.

### 3.4 Giữ micro mở khi loa đang đọc

**Bước:** ①. Ba mức, nên làm lần lượt:

| Mức | Cách làm | Công sức | Điều chưa biết |
|---|---|---|---|
| c. Báo cho người dùng | Có tiếng người trong lúc loa đọc thì hiện "Có người nói chen, chưa dịch" thay vì im lặng | Nhỏ | Không |
| a. Khử vọng của hệ thống | Thu bằng nguồn dành cho cuộc gọi kèm bộ khử vọng của Android; hệ thống tự trừ tiếng loa | Vừa | Chất lượng với người nói ở xa; ảnh hưởng tới cách định tuyến tai nghe |
| b. Nhận ra giọng bản dịch | Giọng bản dịch là một giọng cố định đã biết. Mô hình nhận diện người nói (cùng mô hình của "khóa người nói") phân biệt giọng bản dịch với người thật; đoạn nào là người thật thì gửi đi và hạ âm lượng loa | Vừa | Chưa ai thử theo cách này, theo những gì tôi biết |

Phép đo T11 cho biết vấn đề lớn tới đâu: đếm số lần có tiếng người trong lúc loa đang đọc. Đếm được từ nhật ký, không cần nội dung.

### 3.5 Tăng tốc phát khi bản dịch dồn

**Bước:** ④. **Công sức:** nhỏ.

- Người nói nhanh thì tiếng bản dịch xếp hàng và trễ dần. Khi hàng chờ vượt vài giây, phát nhanh 1,1–1,3 lần mà giữ cao độ, giống phiên dịch viên nén câu.
- Chạy trên máy, không tốn phí. Theo hiểu biết của tôi, bộ phát âm thanh của Android chỉnh được tốc độ mà giữ cao độ; cần thử.
- **Điều chưa biết:** hàng chờ có thật sự dồn trong buổi họp không (phép đo T12).

### 3.6 Hoàn tác bỏ qua

**Bước:** ② và ④. **Công sức:** vừa.

- Giữ âm thanh bị bỏ trong bộ nhớ tạm 30 giây, chỉ trong RAM, không ghi file, xóa khi dừng.
- Bản ghi hiện "↷ Đã bỏ qua một đoạn" (app đã hiện dạng tương tự cho câu cùng ngôn ngữ). Chạm vào thì gửi đoạn đó đi dịch.
- Bỏ nhầm thành sửa được. Chỉ tốn tiền khi người dùng chạm.
- **Điều chưa biết:** gửi một đoạn cũ sau các đoạn mới có làm rối cách máy chủ ghép câu không.

### 3.7 Mẫu giọng của chính người dùng

**Bước:** ②, tầng lượt. **Công sức:** vừa.

- Người dùng đăng ký giọng mình một lần. Mẫu giọng chỉ lưu trên máy, phải có đồng ý vì là dữ liệu sinh trắc.
- **Tự chọn chiều chính xác hơn:** biết "đây là tôi" thì không cần đoán chiều theo ngôn ngữ.
- **Mở ra chế độ "tập nói thật" cho người học:** người học nói tiếng Trung với người Trung thì app không dịch câu đó (họ đã hiểu) mà chỉ hiện phiên âm để người học kiểm tra mình nói đúng chưa. Khi người học chuyển sang tiếng Việt, app dịch như thường. Với cách chọn chiều theo ngôn ngữ, câu tiếng Trung của người học sẽ bị dịch nhầm sang tiếng Việt hoặc bị bỏ.
- **Mâu thuẫn cần quyết:** mô hình kiểm soát đang ghi mẫu giọng chỉ giữ trong RAM và xóa khi dừng. Quy tắc đó viết cho giọng người khác; giọng của chính người dùng thì cần một quyết định riêng.

### 3.8 Dấu vết của từng đoạn nói

**Bước:** cả bốn. **Công sức:** nhỏ.

- Mỗi đoạn nói mang một mã và ghi thời điểm qua từng bước: bắt đầu nói, có quyết định, bắt đầu gửi, chữ đầu tiên về, tiếng đầu tiên phát.
- Biết độ trễ nằm ở bước nào. Chỉ ghi số liệu, không ghi nội dung, nối vào `events.log` có sẵn.
- Đây là điều kiện để làm việc A trong thứ tự ưu tiên của pipeline.

### 3.9 Chép lời khi mất mạng

**Bước:** ③ dự phòng. **Công sức:** vừa.

- Rẻ hơn nhiều so với dịch hoàn toàn trên máy: khi mất đám mây, hiện chữ tiếng Trung do máy tự nhận dạng, kèm pinyin.
- Người học và người biết chút tiếng Trung vẫn theo được.
- Không cần mô hình dịch có giấy phép chưa rõ. Dùng chung mô hình nhận dạng tiếng Trung với tính năng Luyện nói.

### 3.10 Tiếng báo cho người đối diện

**Bước:** ④. **Công sức:** nhỏ.

- Khi phát ra loa, phát một tiếng ngắn trước mỗi bản dịch để người đối diện biết "đây là bản dịch" và biết khi nào tới lượt họ.
- Màn Đối diện hiện "Đang dịch…" bằng tiếng của họ.

### 3.11 Thêm thuật ngữ ngay từ bản ghi

**Bước:** ④ quay về tầng phiên. **Công sức:** nhỏ.

- Chạm một từ dịch sai trong bản ghi để thêm vào bảng thuật ngữ cá nhân (đã có sẵn bảng này và cách gửi thuật ngữ cho LiveTranslate).
- Áp dụng từ phiên sau, hoặc ngay lập tức nếu đổi được thuật ngữ giữa phiên (T10).

### 3.12 Nhận diện môi trường xung quanh (ý của chủ dự án, mới ghi)

**Trạng thái:** chủ dự án nêu ngày 06/12/2026 và sẽ suy nghĩ thêm. Phần dưới chỉ là ghi chép ban đầu để khỏi mất ý, chưa phân tích kỹ và chưa chốt điều gì.

**Ý chính:** app nhận ra mình đang ở môi trường nào rồi chọn luồng xử lý phù hợp, thay vì một cấu hình cho mọi nơi. Ý này mở rộng mục 2.8: ở đó mới có các tín hiệu về máy và mạng, còn đây là âm thanh của chính môi trường.

**Tín hiệu có thể dùng:**

| Nguồn | Tín hiệu | Hiện có trong app chưa |
|---|---|---|
| Micro | Mức ồn nền | Đã có (`MicCapture` đang tự đo để chỉnh ngưỡng) |
| Micro | Tỉ lệ thời gian có tiếng người | Đã có VAD; chưa tổng hợp |
| Micro | Có nhiều người nói xen nhau không | Chưa |
| Micro | Có nhạc, tivi, xe cộ, tiếng vọng phòng lớn không | Chưa. Thư viện đang dùng có sẵn mô hình phân loại âm thanh (khoảng 26 MB) |
| Cổng ngôn ngữ | Tỉ lệ tiếng Việt, tiếng Trung, tiếng Anh nghe được xung quanh | Đã có kết quả từng đoạn; chưa tổng hợp |
| Máy | Mạng, pin, màn hình, tai nghe, đang di chuyển hay đứng yên | Có sẵn trong Android; app mới dùng trạng thái mạng |

**Ví dụ môi trường và luồng có thể khác nhau:**

| Môi trường | Điều có thể đổi |
|---|---|
| Phòng họp yên tĩnh, một người nói | Ngưỡng nhận tiếng nói nhạy hơn; ưu tiên chế độ Nghe; tắt khử ồn |
| Chợ, đường phố, nhà hàng | Gợi ý khóa người nói; bật khử ồn cho bộ phân loại; ưu tiên câu nhanh; loa to hơn |
| Hội chợ, sự kiện đông người nói tiếng Trung | Gợi ý khóa người nói ngay từ đầu |
| Trên xe, taxi | Ưu tiên Nói/Nghe không tai nghe hoặc Đối diện; tính tới mạng chập chờn |
| Có tivi hoặc nhạc | Bỏ qua lời nói phát ra từ loa thiết bị khác |

**Câu hỏi để suy nghĩ tiếp:**

1. App tự đổi luồng, hay chỉ gợi ý để người dùng chạm xác nhận?
2. Cần bao nhiêu loại môi trường? Ít loại thì dễ hiểu, nhiều loại thì sát thực tế hơn.
3. Có dùng vị trí hay camera không? Hai nguồn này cần thêm quyền và cần cân nhắc về riêng tư; bảng trên cố ý chưa đưa vào.
4. Nhận diện một lần lúc bắt đầu, hay liên tục trong suốt phiên?

## 4. Đề xuất sửa pipeline (chờ chủ dự án đồng ý)

1. Thêm quy tắc ngân sách giữ (tối đa khoảng 1 giây) và tách quyết định chặn với quyết định không chặn.
2. Nhánh tại máy: thay ngưỡng 2,5 giây bằng "kết thúc trong ngân sách giữ", và chỉ áp dụng cho câu mở đầu lượt (phương án A).
3. Bước ①: thêm rủi ro "nói chen khi loa đang đọc" và cách xử lý ở mục 3.4.
4. Thêm vòng phản hồi ④ → ② (chấm ngầm) và dấu vết từng đoạn.
5. Thêm ba tầng thời gian và các đầu vào về hoàn cảnh cho bước ②.
6. Đổi thứ tự ưu tiên:

| Thứ tự | Việc |
|---|---|
| A | Khung bốn bước, dấu vết từng đoạn, chấm ngầm |
| B | Nhớ quyết định |
| C | Chỉ nhận chữ và giọng đọc trên máy |
| D | Các việc nhỏ về trải nghiệm: báo nói chen, tiếng báo cho người đối diện, tăng tốc phát |
| E | Câu nhanh cho chiều "Tôi nói" |
| F | Khóa người nói, mẫu giọng của chính người dùng |
| G | Nhận dạng câu đơn giản tại máy: chỉ khi chấm ngầm đạt ngưỡng và T9 cho thấy có lợi |
| H | Chép lời khi mất mạng; dịch dự phòng trên máy |

## 5. Phép đo bổ sung

Nối tiếp T1–T9 trong [danh mục mô hình](on-device-models.md) và [pipeline](pipeline.md).

| Mã | Phép đo | Trả lời câu hỏi |
|---|---|---|
| T10 | Gửi `session.update` giữa phiên để đổi đầu ra và thuật ngữ | Có đổi được mà không mở lại phiên không |
| T11 | Đếm số lần có tiếng người trong lúc loa đang đọc bản dịch | Bao nhiêu lời nói chen đang bị mất |
| T12 | Độ dài hàng chờ tiếng bản dịch trong buổi họp thật | Có cần tăng tốc phát không |

## 6. Câu hỏi cần chủ dự án quyết

1. Đồng ý sửa pipeline theo mục 4 không?
2. Nhánh tại máy theo phương án A (chỉ câu mở đầu lượt) hay B (chạy đua, nhanh hơn nhưng vẫn trả tiền đám mây)?
3. Có cho lưu mẫu giọng của chính người dùng trên máy (kèm đồng ý) không? Việc này mở ra tự chọn chiều chính xác và chế độ "tập nói thật".
4. Thêm "câu nhanh" (chạm để nói) vào màn Dịch không?
5. Nhận diện môi trường xung quanh: chủ dự án đang suy nghĩ; các câu hỏi riêng nằm ở mục 3.12.
