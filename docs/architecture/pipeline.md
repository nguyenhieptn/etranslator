# expanda: kiến trúc xử lý tiếng nói

Phiên bản 0.2 (06/12/2026). Chuỗi bốn bước và ba quy tắc ở mục 11 do chủ dự án chốt; phần chi tiết còn lại là đề xuất. Chưa lập trình gì ngoài các mục ghi "đã có".
Tài liệu liên quan: [danh mục mô hình trên máy](on-device-models.md), [relay](relay.md), [đặc tả UI/UX](../ux/ux-spec.md).
**Phản biện và ý tưởng mới:** [pipeline-review.md](pipeline-review.md). Tài liệu này chưa sửa theo phản biện đó; đang chờ chủ dự án quyết.

## 1. Chuỗi bốn bước

**Nghe rõ → Phân loại → Xử lý (tại máy hoặc đám mây) → Phản hồi**

```
 micro
   │
 ① NGHE RÕ ────── thu âm, chống vọng, tách đoạn có tiếng nói
   │ đoạn nói
 ② PHÂN LOẠI ──── có phải tiếng người? tiếng gì? ai nói? câu quen hay câu khó?
   │ quyết định
   ├─ BỎ ───────── ồn, câu đã ở ngôn ngữ đích, người ngoài cuộc
   ├─ TẠI MÁY ──── ③a  câu quen, câu đơn giản
   └─ ĐÁM MÂY ──── ③b  relay Singapore → LiveTranslate 3.8
   │ bản dịch
 ④ PHẢN HỒI ───── đọc lên, hiện chữ, báo trạng thái, ghi nhận, học lại
```

## 2. Nguyên tắc

1. **Rẻ trước, đắt sau.** Mỗi bước chỉ chuyển tiếp thứ mà bước sau thật sự cần. Câu hỏi nào trả lời được bằng mô hình nhỏ thì hỏi trước.
2. **Thà gửi lên đám mây còn hơn xử lý sai tại máy.** Chỉ đi đường tại máy khi chắc chắn. Nguyên tắc này nối dài nguyên tắc cổng ngôn ngữ đang dùng: thà gửi nhầm còn hơn bỏ nhầm.
3. **Không làm chậm đường chính.** Phân loại phải xong trong khoảng thời gian app vốn đang giữ âm thanh; câu dài đi đám mây ngay, không chờ.
4. **Mọi quyết định đều đo được.** Mỗi lần bỏ, xử lý tại máy hay gửi đi đều ghi vào nhật ký bằng số liệu, không ghi nội dung câu nói.
5. **Một chuỗi cho mọi trường hợp.** Cả hai chiều dịch, cả Android và iOS, cả hạng đầy đủ và hạng tiết kiệm đều đi qua bốn bước này.

## 3. Bước ① Nghe rõ

**Mục đích:** lấy được tiếng của người cần nghe, sạch nhất có thể, và không lấy thứ khác.

| Thành phần | Trạng thái | Ghi chú |
|---|---|---|
| Chọn micro theo chiều dịch (điện thoại hoặc tai nghe) | Đã có | |
| Chống vọng: tạm ngừng gửi khi đang phát bản dịch ra loa | Đã có | |
| Tách đoạn có tiếng nói bằng Silero VAD | Đã có | Ồn nền không bị coi là giọng nói trong phép thử |
| Giữ âm thanh trong lúc đang nối lại (tối đa 8 giây) | Đã có | |
| Khử ồn của Android | Đã có, mặc định tắt | Có thể làm nhỏ giọng người ở xa |
| Đo chất lượng tín hiệu: mức âm, méo do quá to, tiếng nói so với ồn | Đề xuất | Để nhắc "đưa điện thoại lại gần người nói" |
| Khử ồn bằng mô hình (GTCRN, DPDFNet) | Chỉ thử nghiệm | Nếu dùng: chỉ cho bản đưa vào bước Phân loại, vẫn gửi âm thanh gốc lên đám mây |

**Đầu ra:** từng đoạn nói (16 kHz) kèm độ dài và mức âm.

**Chỉ số cần đo:** tỉ lệ ồn bị coi là tiếng nói; tỉ lệ tiếng nói bị bỏ sót; độ trễ nhận ra đầu câu.

## 4. Bước ② Phân loại

**Mục đích:** quyết định số phận của từng đoạn nói trước khi tốn tiền.

Các câu hỏi được hỏi theo thứ tự từ rẻ tới đắt; trả lời được ở câu nào thì dừng ở đó:

| Thứ tự | Câu hỏi | Công cụ | Trạng thái | Kết quả |
|---|---|---|---|---|
| 1 | Có phải tiếng người không? | Silero VAD | Đã có | Không: bỏ |
| 2 | Đang nói tiếng gì? | Whisper tiny | Đã có | Đã là ngôn ngữ đích: bỏ. Đề xuất thêm: dùng kết quả để tự chọn chiều dịch |
| 3 | Ai đang nói? | Mô hình nhận diện người nói | Đề xuất | Người ngoài cuộc: bỏ (khi bật "khóa người nói") |
| 4 | Câu quen hay câu khó? | Nhận dạng tiếng nói trên máy và bảng câu | Đề xuất (ý của chủ dự án) | Khớp bảng: tại máy. Không khớp: đám mây |

**Đầu ra:** một trong ba quyết định (bỏ, tại máy, đám mây), kèm chiều dịch.

**Quy tắc thời gian:**

- Cổng hiện giữ 1–2 giây đầu mỗi đoạn để nhận diện ngôn ngữ. Các câu hỏi 3 và 4 dùng chung khoảng giữ này, không giữ thêm.
- Đoạn nói còn tiếp tục sau khoảng giữ thì đi đám mây ngay, kèm phần đã giữ.
- Đề xuất "nhớ quyết định": câu mới bắt đầu ngay sau một câu đã cho qua thì gửi liền, kiểm tra lại sau 1 giây. Việc này bỏ độ trễ 1–2 giây ở phần lớn các câu.

**Chỉ số cần đo:** tỉ lệ chặn nhầm và lọt nhầm của từng câu hỏi; thời gian từ đầu câu tới lúc có quyết định.

## 5. Bước ③ Xử lý

### 5.1 Nhánh tại máy: câu quen và câu đơn giản

Ý của chủ dự án: câu đơn giản thì dịch luôn tại máy ngay khi nghe thấy.

**Thế nào là "đơn giản":** đề xuất không dùng bộ chấm độ khó. Một câu được coi là đơn giản khi đủ bốn điều kiện:

1. Đoạn nói kết thúc trong khoảng 2,5 giây.
2. Nhận dạng tiếng nói trên máy cho kết quả với độ tin cao.
3. Chữ nhận được khớp một mục đã có sẵn bản dịch.
4. Câu không chứa số hay giá tiền. Các câu này luôn gửi lên đám mây (đã chốt).

```
đoạn nói kết thúc trong 2,5 giây?
   không ─→ ĐÁM MÂY (gửi ngay phần đã giữ, như hiện nay)
   có ───→ nhận dạng trên máy ─→ không có số, khớp một mục đã có bản dịch, đủ tin?
               có ────→ TẠI MÁY
               không ─→ ĐÁM MÂY (gửi phần đã giữ; chậm thêm đúng thời gian nhận dạng)
```

**Bốn mức "đã có bản dịch", rủi ro tăng dần:**

| Mức | Nguồn bản dịch | Có thể sai ở đâu | Cần gì | Đề xuất |
|---|---|---|---|---|
| 1. Bảng câu soạn sẵn | Câu chào, cảm ơn, đồng ý, từ chối, câu hỏi thông dụng; đã có người kiểm tra | Chỉ khi máy nghe nhầm | Nhận dạng trên máy; bảng câu ba ngôn ngữ | Làm trước |
| 2. Mẫu câu có số | Giá tiền, số lượng, giờ, ngày, dịch bằng quy tắc | Nghe nhầm số (四十 và 十四) | Bộ chuyển số Trung, Việt, Anh | **Đã chốt: không làm.** Câu có số hay giá tiền luôn gửi lên đám mây |
| 3. Bộ nhớ dịch cá nhân | Câu đã được đám mây dịch một lần, lần sau gặp lại thì dùng lại, kèm cả tiếng đã phát | Câu cùng chữ nhưng khác nghĩa theo ngữ cảnh | Lưu cặp câu và tiếng trên máy | **Đã chốt: mặc định tắt.** Người dùng tự bật trong mục Riêng tư |
| 4. Mô hình dịch nhỏ trên máy | Dịch câu ngắn tự do | Dịch sai mà không biết là sai | Mô hình 440–574 MB; giấy phép chưa rõ | Để sau |

**Đánh giá thẳng về lợi ích:**

- **Lợi chính là tốc độ và chạy được khi mất mạng**, không phải tiền. Một câu 1,5 giây đi đám mây tốn khoảng 0,0006 USD (khoảng 17 đồng). Xử lý tại máy tiết kiệm đúng số đó cho mỗi câu.
- **Mức tiết kiệm tính theo thời lượng, không theo số câu.** Câu đơn giản thì ngắn. Trong hội thoại mua bán chúng có thể chiếm nhiều câu nhưng ít thời lượng; trong buổi họp ở chế độ Nghe gần như không có. Tỉ lệ thật chưa đo.
- **Câu ngắn là trường hợp khó nhất của nhận dạng tiếng nói**, nhất là ở chỗ ồn và khi thu xa. Vì vậy mức 1 chỉ nhận khi khớp chính xác và độ tin cao.
- **Giọng đọc phải nhất quán.** Nếu câu tại máy dùng giọng khác câu từ đám mây thì người nghe thấy hai giọng xen nhau. Cách tránh: dùng hạng "đọc trên máy" cho mọi câu ở chiều đó, hoặc phát lại tiếng đã lưu của chính giọng đám mây (mức 3, khi người dùng bật bộ nhớ dịch).

**Mô hình cần cho nhánh này** (chi tiết ở [danh mục mô hình](on-device-models.md)):

| Việc | Ứng viên |
|---|---|
| Nhận dạng tiếng Trung và tiếng Anh | Zipformer hoặc Paraformer song ngữ zh-en (trực tuyến); FireRedASR v2 |
| Nhận dạng tiếng Việt | Zipformer-vi-30M (32 MB) |
| Bắt câu cố định tiếng Trung, tiếng Anh với mô hình rất nhỏ | Bắt từ khóa zh-en (4,4 MB); không có tiếng Việt |
| Đọc bản dịch | Giọng đọc trên máy, hoặc tiếng đã lưu |

### 5.2 Nhánh đám mây

Mọi đoạn nói không bị bỏ và không xử lý được tại máy đều đi qua [relay ở Singapore](relay.md) tới LiveTranslate 3.8.

| Hạng | Máy chủ trả về | Chi phí API mỗi phút |
|---|---|---|
| Đầy đủ | Chữ và tiếng | 0,0257 USD |
| Tiết kiệm (đề xuất) | Chỉ chữ; điện thoại tự đọc | Khoảng 0,008 USD (ước tính, chưa đo) |

### 5.3 Đoạn nói nào đi đâu

| Loại đoạn nói | Quyết định | Chi phí API |
|---|---|---|
| Im lặng, tiếng ồn | Bỏ | 0 |
| Câu đã ở ngôn ngữ đích | Bỏ | 0 |
| Người ngoài cuộc (khi bật khóa người nói) | Bỏ | 0 |
| Câu quen, câu đơn giản | Tại máy | 0 |
| Còn lại, hạng tiết kiệm | Đám mây, nhận chữ | Khoảng 0,008 USD/phút |
| Còn lại, hạng đầy đủ | Đám mây, nhận tiếng | 0,0257 USD/phút |

## 6. Bước ④ Phản hồi

**Mục đích:** đưa kết quả tới đúng người, qua đúng kênh, nhanh nhất, và cho người dùng biết app đang làm gì.

| Kênh | Nội dung | Trạng thái |
|---|---|---|
| Tiếng | Giọng của máy chủ | Đã có |
| Tiếng | Giọng đọc trên máy; tiếng đã lưu | Đề xuất |
| Chữ | Bản dịch, câu gốc, pinyin | Đã có |
| Tín hiệu | Chấm trạng thái, thanh âm lượng | Đã có |
| Tín hiệu | Rung, tiếng báo trong tai nghe | Đề xuất (đặc tả UI/UX mục 5.5) |
| Ghi nhận | Nhật ký số liệu; token và chi phí mỗi phiên | Đã có |
| Ghi nhận | Trừ phút của người dùng: chỉ tính phần đi đám mây | Đã chốt; chưa lập trình |
| Học lại | Câu hay vào Sổ câu; khi người dùng bật bộ nhớ dịch thì kết quả từ đám mây nạp vào đó | Đề xuất |

**Quy tắc đề xuất:**

- Câu xử lý tại máy có một dấu nhỏ để phân biệt. Chạm vào câu đó để yêu cầu máy chủ dịch lại.
- Câu xử lý tại máy không trừ phút (đã chốt).
- Relay chỉ thấy phần đi đám mây. Số câu xử lý tại máy do app tự đếm và chỉ dùng cho thống kê.

## 7. Hiện trạng theo từng bước

| Bước | Đã có trong app | Đề xuất thêm |
|---|---|---|
| ① Nghe rõ | Chọn micro, chống vọng, VAD, giữ đệm khi nối lại | Đo chất lượng tín hiệu; gửi dạng Opus |
| ② Phân loại | Có tiếng người không; tiếng gì (bỏ câu cùng ngôn ngữ đích) | Nhớ quyết định; tự chọn chiều; ai nói; câu quen hay khó |
| ③ Xử lý | Chỉ có nhánh đám mây, nối thẳng Qwen, nhận tiếng | Relay; hạng chỉ nhận chữ; nhánh tại máy |
| ④ Phản hồi | Phát tiếng máy chủ, hiện chữ và pinyin, nhật ký | Giọng đọc trên máy; rung và tiếng báo; trừ phút; học lại |

## 8. Thời gian mục tiêu cho từng bước

Các con số dưới đây là mục tiêu đề xuất, chưa đo.

| Bước | Mục tiêu |
|---|---|
| ① Nhận ra đầu câu | Dưới 0,2 giây |
| ② Có quyết định | Trong khoảng giữ sẵn: 1 giây, chậm nhất 2 giây; bằng 0 khi áp dụng "nhớ quyết định" |
| ③a Dịch tại máy | Dưới 0,3 giây sau khi dứt câu |
| ③b Đám mây | Chưa đo; phụ thuộc mạng |
| ④ Tiếng đầu tiên của giọng đọc trên máy | Dưới 0,3 giây sau khi có chữ |

## 9. Thứ tự làm đề xuất (khi bắt đầu lập trình)

| Thứ tự | Việc | Vì sao |
|---|---|---|
| A | Dựng khung bốn bước quanh mã hiện có, chưa đổi hành vi; thêm nhật ký quyết định | Có số liệu thật để quyết các bước sau |
| B | Nhớ quyết định; tự chọn chiều | Nhanh hơn ngay, không cần mô hình mới |
| C | Hạng chỉ nhận chữ và giọng đọc trên máy | Giảm chi phí nhiều nhất |
| D | Bảng câu và nhận dạng trên máy (mức 1) | Câu đơn giản trả lời tức thì |
| E | Khóa người nói | Bỏ chi phí cho người ngoài cuộc |
| F | Bộ nhớ dịch (tùy chọn, mặc định tắt); dịch dự phòng khi mất mạng | Dịch dự phòng còn chờ kiểm tra giấy phép mô hình |

## 10. Phép đo bổ sung

Nối tiếp các phép đo T1–T6 trong [danh mục mô hình](on-device-models.md).

| Mã | Phép đo | Trả lời câu hỏi |
|---|---|---|
| T7 | Tỉ lệ đoạn nói ngắn hơn 2,5 giây, tính theo thời lượng, trong hội thoại thật và trong buổi họp | Nhánh tại máy tiết kiệm được bao nhiêu |
| T8 | Độ chính xác nhận dạng trên máy với câu ngắn ở chỗ ồn; tỉ lệ câu có số bị nghe nhầm thành một câu trong bảng | Mức 1 có đủ an toàn không; câu có số có lọt vào nhánh tại máy không |
| T9 | Thời gian từ lúc dứt câu tới lúc có tiếng, nhánh tại máy so với nhánh đám mây | Nhánh tại máy nhanh hơn bao nhiêu |

## 11. Quy tắc đã chốt với chủ dự án (06/12/2026)

1. **Câu xử lý tại máy không trừ phút** của người dùng.
2. **Bộ nhớ dịch cá nhân mặc định tắt.** Người dùng tự bật nếu muốn; khi tắt, app không lưu cặp câu nào từ các buổi dịch.
3. **Số và giá tiền luôn gửi lên đám mây**, không xử lý tại máy.

Hệ quả của quy tắc 2 và 3: ở trạng thái mặc định, nhánh tại máy chỉ gồm bảng câu soạn sẵn (mức 1).

Tài liệu này hiện không còn câu hỏi mở.
