# expanda: sổ ý tưởng

Mọi ý chủ dự án đưa ra, theo thứ tự thời gian, kèm nơi đã xếp vào. Cách xếp mô tả ở [README](README.md) mục 6.

Trạng thái: **đã chốt** (là quyết định), **đã phân tích** (có tài liệu, chờ quyết hoặc chờ đo), **mới ghi** (chưa phân tích).

## 06/12/2026

| # | Ý của chủ dự án | Xếp vào | Trạng thái |
|---|---|---|---|
| 1 | Lập kế hoạch đưa app lên Google Play và App Store | [store-release](product/store-release.md) | Đã phân tích |
| 2 | Chủ app trả tiền API; có công ty phần mềm ở Việt Nam để đứng tên | [store-release](product/store-release.md) | Đã chốt |
| 3 | Relay phải chạy được cả ở Trung Quốc; key cấp theo từng người dùng để sau còn tính phí | [relay](architecture/relay.md) | Đã chốt: một relay ở Singapore |
| 4 | Chưa cần chợ đại lục; người Trung Quốc ở nước ngoài có dùng được không | [store-release](product/store-release.md) mục 4 | Đã phân tích |
| 5 | Đăng nhập bằng email; chỉ dùng LiveTranslate 3.8 | [relay](architecture/relay.md) | Đã chốt |
| 6 | Phân tích kỹ trước khi làm, gồm mô hình kiểm soát và mô hình kinh doanh | [business-model](product/business-model.md), [control-model](product/control-model.md) | Đã phân tích |
| 7 | Mô hình giá: chi phí gốc mỗi phút và biên mong muốn cho ra bảng giá | [pricing-model](product/pricing-model.md) | Đã phân tích; chờ biên mong muốn và chi phí thật |
| 8 | Đặt tên: ePanda, rồi EXPANDA | [naming](brand/naming.md) | Đã chốt: expanda |
| 9 | Dùng màu trắng đen của gấu trúc; viết tài liệu nhận diện và hướng dẫn tạo logo | [brand-identity](brand/brand-identity.md), [logo-guide](brand/logo-guide.md) | Đã phân tích; logo mới là bản tham khảo |
| 10 | Đặc tả UI/UX tối ưu cho người dùng phiên dịch và người học tiếng | [ux-spec](ux/ux-spec.md) | Đã phân tích |
| 11 | Người học là người Việt hoặc người nói tiếng Anh học tiếng Trung; lịch sử tắt; ba mục Dịch, Học, Tôi | [ux-spec](ux/ux-spec.md) | Đã chốt |
| 12 | Dùng mô hình chạy trên điện thoại để phân loại và xử lý tại biên, tiết kiệm token, tăng tốc | [on-device-models](architecture/on-device-models.md) | Đã phân tích; chờ đo T1–T6 |
| 13 | Câu đơn giản thì dịch luôn tại máy ngay khi nghe thấy | [pipeline](architecture/pipeline.md) mục 5.1 | Đã phân tích; chờ đo T7–T9 |
| 14 | Kiến trúc: Nghe rõ → Phân loại → Xử lý (tại máy hoặc đám mây) → Phản hồi | [pipeline](architecture/pipeline.md) | Đã chốt làm xương sống |
| 15 | Câu xử lý tại máy không trừ phút; bộ nhớ dịch cá nhân tắt; số và giá tiền luôn gửi lên đám mây | [pipeline](architecture/pipeline.md) mục 11 | Đã chốt |
| 16 | Phân tích, phản biện pipeline và tìm ý tưởng | [pipeline-review](architecture/pipeline-review.md) | Đã phân tích; chờ quyết bốn câu hỏi ở mục 6 |
| 17 | Thêm phần nhận diện môi trường xung quanh để chọn luồng xử lý phù hợp | [pipeline-review](architecture/pipeline-review.md) mục 3.12 | Mới ghi; chủ dự án sẽ suy nghĩ thêm |

## 08/12/2026

| # | Ý của chủ dự án | Xếp vào | Trạng thái |
|---|---|---|---|
| 18 | Thêm máy chủ quản lý: key Alibaba được mã hóa bằng một khóa khác lưu trên máy chủ và xoay vòng; app gọi máy chủ khi khởi động | [relay](architecture/relay.md) mục 9 | Đã chốt: máy chủ cấp key tạm ([token-server](architecture/token-server.md)) |
| 19 | Tên viết toàn chữ thường "expanda"; thiết kế lại logo | [brand-identity](brand/brand-identity.md), [logo-guide](brand/logo-guide.md) | Đã chốt tên; logo mới chờ chủ dự án duyệt |
| 20 | Đăng nhập Gmail luôn được không | [token-server](architecture/token-server.md) mục 7 | Đã phân tích; để sau (không chạy ở Trung Quốc) |
| 21 | Cho đăng ký tên đăng nhập và mật khẩu kèm email | [token-server](architecture/token-server.md) mục 7 | Đã chốt, đã làm |
| 22 | Web admin xem người dùng, tính billing, quản lý kinh doanh; Cài đặt app có quản lý gói/thanh toán; mỗi tài khoản mới thử 10 phút | [token-server](architecture/token-server.md) mục 8 | Đã làm (thanh toán chuyển khoản; Play Billing để sau) |

## 09/12/2026

| # | Ý của chủ dự án | Xếp vào | Trạng thái |
|---|---|---|---|
| 23 | Chọn "môi trường" dịch và tự nhận ra môi trường (chạy trên máy, không dùng AI đám mây) để gợi ý cho người dùng xác nhận | Kế hoạch trong hội thoại 09/12; chờ chốt rồi mới viết tài liệu | Mới ghi |
