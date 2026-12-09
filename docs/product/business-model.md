# expanda: mô hình kinh doanh

Phiên bản 0.1 (06/12/2026). Ghi lại phân tích trong buổi thảo luận ngày 06/12/2026. Các con số là ước tính trên giả định; chưa đo từ dữ liệu dùng thật.
Tài liệu liên quan: [mô hình định giá](pricing-model.md), [mô hình kiểm soát](control-model.md), [kiến trúc bốn bước](../architecture/pipeline.md).

## 1. Chi phí gốc

Giả định: 26.000 đ/USD, giá bán đã gồm VAT 10%, phí chợ 15%.

| Chế độ | Chi phí API | Hòa vốn khi bán qua chợ | Hòa vốn khi bán trực tiếp |
|---|---|---|---|
| Giọng của máy chủ | 667 đ/phút (1,54 USD/giờ) | 53.500 đ/giờ | 45.400 đ/giờ |
| Chỉ nhận chữ, điện thoại tự đọc (ước tính) | 207 đ/phút (0,48 USD/giờ) | 17.700 đ/giờ | 15.100 đ/giờ |

88% chi phí là tiếng bản dịch do máy chủ phát ra. Đây là đòn bẩy giảm giá lớn nhất; cách thực hiện nằm ở [danh mục mô hình trên máy](../architecture/on-device-models.md).

## 2. Thị trường và giá tham chiếu

- **Đối thủ:** Felo bán gói 120 phút giá 3,9 USD (khoảng 50.700 đ/giờ) và 39,9 USD/tháng không giới hạn. Live Interpreter thu 0,35 USD/phút. Voicelate thu 5 EUR cho 30 phút.
- **So với người thật:** phiên dịch tiếng Trung tự do nhận 300.000–1.500.000 đ/giờ.
- **Quy mô:** năm 2025 có 5,3 triệu lượt khách Trung Quốc đến Việt Nam, và Việt Nam là một trong các nguồn khách lớn nhất của Trung Quốc.

## 3. Biên lợi nhuận mỏng

Với giọng của máy chủ: 1.000 người trả tiền, mỗi người 3 giờ/tháng ở 85.000 đ/giờ cho doanh thu 255 triệu đ nhưng lãi gộp chỉ khoảng 2.800 USD/tháng.

Năng lực: hạn mức mặc định 100.000 token/phút của Alibaba đủ cho khoảng 85 người nói cùng lúc; tôi ước đủ cho khoảng 1.000 người trả tiền.

## 4. Đề xuất

1. **Bán gói phút trả trước**, không bán thuê bao không giới hạn. Giọng của máy chủ không xuống dưới khoảng 70.000 đ/giờ.
2. **Thêm hạng tiết kiệm** (chỉ nhận chữ, điện thoại tự đọc) để cạnh tranh giá với Felo.
3. **Bán trực tiếp cho doanh nghiệp** theo hợp đồng và hóa đơn: không mất phí chợ, biên tốt nhất. Quy định của hai chợ về kiểu bán này chưa đối chiếu.
4. **Dùng thử 10 phút** cho mỗi tài khoản.

Bảng giá cụ thể tính theo [mô hình định giá](pricing-model.md). Bảng gói mẫu lập trước đó trong buổi thảo luận đã được thay bằng bảng trong tài liệu ấy.

## 5. Ảnh hưởng của xử lý tại máy tới mô hình kinh doanh

- **Hạng tiết kiệm vẫn có tiếng:** nhờ giọng đọc trên máy, hạng rẻ không phải là hạng "chỉ phụ đề". Ước tính khoảng 433 đ/phút so với 1.275 đ/phút ở cùng biên 25%.
- **Câu xử lý tại máy không tốn API và không trừ phút** (đã chốt). Đây là một điểm bán hàng: câu đơn giản miễn phí, dùng được khi mất mạng.
- **Tính năng học không tốn phút** nếu ôn tập và luyện nói chạy trên máy.

## 6. Cần kiểm chứng trước khi làm

1. **Chi phí thật:** app đã ghi token và chi phí mỗi phiên vào `events.log`. Lấy 1–2 giờ dùng thật để thay con số 1,54 USD/giờ.
2. **Hạng tiết kiệm:** thử chỉ nhận chữ kèm giọng đọc trên máy xem chất lượng có chấp nhận được không, và cách Alibaba tính phí ở chế độ đó.
3. **Alibaba:** hỏi về nâng hạn mức, điều khoản cho app thương mại và chiết khấu theo sản lượng.
4. **Giá:** hỏi 10–20 người dùng mục tiêu mức sẵn sàng trả.
5. **Pháp lý:** kế toán xác nhận thuế bán qua chợ; kiểm tra quy định Việt Nam về chuyển dữ liệu giọng nói ra nước ngoài.

## 7. Câu hỏi cần chủ dự án quyết

1. Tính tiền theo phút âm thanh thực gửi (tôi đề xuất, biên ổn định) hay theo phút đồng hồ?
2. Có làm hạng tiết kiệm ngay bản đầu không?
3. Ưu tiên khách cá nhân qua chợ hay doanh nghiệp bán trực tiếp?
4. Biên mong muốn cho từng gói?

## 8. Nguồn

- Felo Translator, bảng giá: https://home-next-dev.felo.me/pricing
- Live Interpreter trên App Store: https://apps.apple.com/us/app/id6760232407
- Voicelate trên Capterra: https://www.capterra.com/p/10039624/Voicelate/
- Google Play, phí dịch vụ: https://support.google.com/googleplay/android-developer/answer/112622
- Apple, cập nhật thuế và giá: https://developer.apple.com/news/?id=yo2104n5
- VietNamNet, khách quốc tế 2025: https://vietnamnet.vn/khach-quoc-te-cao-ky-luc-du-lich-viet-nam-nam-2025-thang-lon-2479099.html
- VOV, Việt Nam là nguồn khách hàng đầu của Trung Quốc: https://vov.vn/du-lich/viet-nam-la-nguon-khach-quoc-te-hang-dau-tai-trung-quoc-post1317444.vov
- JobsGO, thu nhập phiên dịch tiếng Trung: https://jobsgo.vn/muc-luong-phien-dich-tieng-trung.html
