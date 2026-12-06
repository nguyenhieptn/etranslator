# EXPanda: mô hình kiểm soát

Phiên bản 0.1 (06/12/2026). Ghi lại phân tích trong buổi thảo luận ngày 06/12/2026. Đây là thiết kế đề xuất; chưa lập trình.
Tài liệu liên quan: [relay](../architecture/relay.md), [mô hình kinh doanh](business-model.md), [kiến trúc bốn bước](../architecture/pipeline.md).

"Kiểm soát" ở đây gồm bốn câu hỏi: ai được dùng, dùng bao nhiêu, chủ app tốn bao nhiêu, và chống thất thoát thế nào.

## 1. Sáu lớp kiểm soát

| Lớp | Cơ chế |
|---|---|
| Truy cập | Đăng nhập bằng email kèm mã; token theo máy; tối đa 4 kết nối mỗi người; khóa và thu hồi từ trang quản trị |
| Mức dùng | Relay đếm giây âm thanh gửi lên, trừ số dư liên tục, hết thì ngắt; app không tự báo |
| Chi phí | Trần phút mỗi ngày cho từng người; trần chi tiêu ngày toàn hệ thống; key Alibaba chỉ mở model livetranslate; relay xếp lượt theo hạn mức 10 lần mở kết nối mỗi phút |
| Gian lận | Dùng thử gắn với email và thiết bị; xác thực biên lai ở máy chủ; hoàn tiền thì trừ lại phút; đối soát hằng ngày số phút đã trừ với số token Alibaba tính |
| Dữ liệu | Màn đồng ý; không lưu âm thanh hay câu nói; xóa tài khoản; nhật ký chỉ có số liệu |
| Tổ chức (làm sau) | Quản trị viên của khách chia phút, đặt hạn mức theo nhân viên, xem báo cáo |

## 2. Ảnh hưởng của xử lý tại máy

Theo [kiến trúc bốn bước](../architecture/pipeline.md), một phần đoạn nói bị bỏ hoặc được xử lý ngay trên điện thoại.

- **Relay chỉ thấy phần đi đám mây.** Việc trừ phút vì thế tự nhiên chỉ tính phần tốn tiền API.
- **Phần xử lý tại máy không cần kiểm soát chi phí**, vì không phát sinh chi phí. App tự đếm để thống kê, không dùng để tính tiền.
- **Dữ liệu trên máy:** Sổ câu, lịch sử phiên, bộ nhớ dịch và mẫu giọng của "khóa người nói" chỉ nằm trên điện thoại. Lịch sử phiên và bộ nhớ dịch đều mặc định tắt (đã chốt). Mẫu giọng là dữ liệu sinh trắc: chỉ giữ trong bộ nhớ và xóa khi dừng phiên.

## 3. Câu hỏi còn mở

1. Trần phút mỗi ngày cho từng người là bao nhiêu?
2. Dùng thử gắn theo thiết bị bằng cách nào khi không dùng dịch vụ Google?
3. Trang quản trị cần những chức năng gì ở bản đầu?
