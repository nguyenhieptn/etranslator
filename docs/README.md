# Tài liệu dự án expanda

Cập nhật: 06/12/2026.

Thư mục này chứa toàn bộ phân tích và thiết kế trước khi lập trình cho việc đưa app (tên cũ trong mã nguồn: eTranslator) lên Google Play và App Store dưới tên expanda. **Tất cả là kế hoạch và đề xuất; chưa có phần nào được lập trình**, trừ những mục các tài liệu ghi rõ "đã có".

## 1. Bản đồ tài liệu

| Nhóm | Tài liệu | Nội dung |
|---|---|---|
| **Kiến trúc** | [architecture/pipeline.md](architecture/pipeline.md) | Xương sống: Nghe rõ → Phân loại → Xử lý (tại máy hoặc đám mây) → Phản hồi. Dịch câu đơn giản tại máy |
| | [architecture/pipeline-review.md](architecture/pipeline-review.md) | Phản biện pipeline: ba lỗ hổng, mười một ý tưởng mới, đề xuất sửa |
| | [architecture/on-device-models.md](architecture/on-device-models.md) | Danh mục mô hình chạy trên điện thoại: giọng đọc, người nói, ngôn ngữ, nhận dạng, dịch; chi phí tiết kiệm được |
| | [architecture/relay.md](architecture/relay.md) | Relay ở Singapore, đường truyền từ Trung Quốc, hạn mức của Alibaba |
| | [architecture/token-server.md](architecture/token-server.md) | Máy chủ cấp key tạm: API, phần app, khác gì relay |
| **Sản phẩm** | [product/store-release.md](product/store-release.md) | Kế hoạch lên hai chợ: hiện trạng, tuân thủ, tài khoản, iOS, thứ tự làm |
| | [product/business-model.md](product/business-model.md) | Chi phí gốc, thị trường, đề xuất cách bán |
| | [product/pricing-model.md](product/pricing-model.md) | Công thức và tham số định giá, bảng giá mẫu |
| | [product/control-model.md](product/control-model.md) | Ai được dùng, dùng bao nhiêu, chống thất thoát |
| **Trải nghiệm** | [ux/ux-spec.md](ux/ux-spec.md) | Đặc tả UI/UX cho người dùng phiên dịch và người học tiếng Trung |
| **Thương hiệu** | [brand/brand-identity.md](brand/brand-identity.md) | Tên, màu đen trắng, chữ, giọng văn |
| | [brand/logo-guide.md](brand/logo-guide.md) | Cách dựng logo, các phiên bản, prompt tạo ảnh |
| | [brand/naming.md](brand/naming.md) | Kết quả tra cứu tên ePanda và EXPANDA |
| | `brand/assets/`, `brand/gen_logo.py` | Bản vẽ logo tham khảo và script sinh ra chúng |
| **Sổ ý tưởng** | [ideas.md](ideas.md) | Mọi ý chủ dự án đã đưa, theo ngày, kèm nơi đã xếp vào |

## 2. Kiến trúc trong một dòng

**Nghe rõ → Phân loại → Xử lý (tại máy hoặc đám mây) → Phản hồi.** Mỗi đoạn nói được thu sạch, rồi phân loại để bỏ đi, xử lý ngay trên điện thoại, hoặc gửi lên đám mây; kết quả quay về thành tiếng, chữ và tín hiệu. Chi tiết ở [pipeline.md](architecture/pipeline.md).

## 3. Quyết định đã chốt

Chốt ngày 06/12/2026, trừ dòng có ghi ngày khác.

| # | Quyết định | Tài liệu |
|---|---|---|
| 1 | Làm kế hoạch và phân tích kỹ trước; chưa lập trình cho tới khi chủ dự án nói bắt đầu | |
| 2 | Tên dự án là expanda (08/12/2026: viết toàn chữ thường); nhận diện dùng hai màu đen trắng của gấu trúc | [naming](brand/naming.md), [brand-identity](brand/brand-identity.md) |
| 3 | Chủ app trả tiền API; người dùng mua phút; ghi nhận mức dùng theo từng người | [business-model](product/business-model.md) |
| 4 | Một relay duy nhất ở Alibaba Cloud Singapore cho mọi người dùng, kể cả ở Trung Quốc | [relay](architecture/relay.md) |
| 5 | Đăng nhập bằng email kèm mã xác nhận | [relay](architecture/relay.md) |
| 6 | Bản lên chợ chỉ dùng LiveTranslate 3.8 | [store-release](product/store-release.md) |
| 7 | iOS làm bằng Kotlin Multiplatform | [store-release](product/store-release.md) |
| 8 | Có màn đồng ý gửi âm thanh; ẩn clone giọng ở bản đầu | [store-release](product/store-release.md) |
| 9 | Chưa lên chợ Trung Quốc đại lục, nhưng app phải chạy tốt ở Trung Quốc | [store-release](product/store-release.md) |
| 10 | Tài khoản developer dạng tổ chức, đứng tên công ty | [store-release](product/store-release.md) |
| 11 | Xin nâng hạn mức Alibaba: tính sau | [relay](architecture/relay.md) |
| 12 | App có ba mục: Dịch, Học, Tôi | [ux-spec](ux/ux-spec.md) |
| 13 | Khu Học dành cho người Việt hoặc người nói tiếng Anh học tiếng Trung | [ux-spec](ux/ux-spec.md) |
| 14 | Lịch sử phiên mặc định tắt | [ux-spec](ux/ux-spec.md) |
| 15 | Kiến trúc xử lý gồm bốn bước: Nghe rõ → Phân loại → Xử lý (tại máy hoặc đám mây) → Phản hồi | [pipeline](architecture/pipeline.md) |
| 16 | Câu xử lý tại máy không trừ phút của người dùng | [pipeline](architecture/pipeline.md) mục 11 |
| 17 | Bộ nhớ dịch cá nhân mặc định tắt | [pipeline](architecture/pipeline.md) mục 11 |
| 18 | Số và giá tiền luôn gửi lên đám mây, không xử lý tại máy | [pipeline](architecture/pipeline.md) mục 11 |
| 19 | (08/12/2026) Máy chủ cấp key tạm `st-` cho app; app nối thẳng Qwen. Thay cho relay ở bước hiện tại | [token-server](architecture/token-server.md) |
| 20 | (08/12/2026) Tài khoản bằng tên đăng nhập + email + mật khẩu (email xác minh bằng mã); thay cho đăng nhập chỉ bằng mã (quyết định 5). Đăng nhập Google để sau | [token-server](architecture/token-server.md) mục 7 |
| 21 | (08/12/2026) Tính tiền theo giây âm thanh thực gửi; dùng thử 10 phút mỗi email; bản đầu thanh toán bằng chuyển khoản + VietQR, quản trị xác nhận ở `/admin` | [token-server](architecture/token-server.md) mục 8 |

## 4. Câu hỏi đang chờ chủ dự án

| Chủ đề | Câu hỏi | Tài liệu |
|---|---|---|
| Kiến trúc | Sửa pipeline theo phản biện không? Nhánh tại máy theo phương án A hay B? Lưu mẫu giọng của chính người dùng? Thêm câu nhanh? | [pipeline-review](architecture/pipeline-review.md) mục 6 |
| | Nhận diện môi trường xung quanh: tự đổi luồng hay chỉ gợi ý; bao nhiêu loại môi trường; có dùng vị trí, camera không (chủ dự án đang suy nghĩ) | [pipeline-review](architecture/pipeline-review.md) mục 3.12 |
| Mô hình trên máy | Chấp nhận giọng đọc của máy cho chiều Nghe không; mặc định hay hạng tiết kiệm? | [on-device-models](architecture/on-device-models.md) mục 8 |
| | Có cần dịch được khi mất mạng hoàn toàn không? | [on-device-models](architecture/on-device-models.md) mục 8 |
| | Mỗi tính năng được tải thêm tối đa bao nhiêu MB? | [on-device-models](architecture/on-device-models.md) mục 8 |
| Kinh doanh | Tính tiền theo phút âm thanh thực gửi hay phút đồng hồ? | [business-model](product/business-model.md) mục 7 |
| | Có làm hạng tiết kiệm ngay bản đầu không? | [business-model](product/business-model.md) mục 7 |
| | Ưu tiên khách cá nhân qua chợ hay doanh nghiệp bán trực tiếp? | [business-model](product/business-model.md) mục 7 |
| | Biên mong muốn cho từng gói? | [pricing-model](product/pricing-model.md) mục 5 |
| Trải nghiệm | Luyện nói tính phút hay miễn phí; nguồn từ điển; âm Hán Việt; mục Học khi không có tiếng Trung | [ux-spec](ux/ux-spec.md) mục 12 |
| Thương hiệu | Chốt khẩu hiệu; tên chữ Hán; mã định danh ứng dụng mới | [brand-identity](brand/brand-identity.md) mục 10, [naming](brand/naming.md) mục 5 |

## 5. Việc cần đo và kiểm chứng

- **Mười hai phép đo kỹ thuật** T1–T12: [on-device-models](architecture/on-device-models.md) mục 7, [pipeline](architecture/pipeline.md) mục 10 và [pipeline-review](architecture/pipeline-review.md) mục 5. Chưa phép đo nào được chạy.
- **Chi phí thật mỗi phút** từ nhật ký dùng thật: [pricing-model](product/pricing-model.md).
- **Tra cứu nhãn hiệu chính thức** cho expanda: [naming](brand/naming.md).
- **Đường truyền thực tế** từ trong Trung Quốc tới Singapore: [relay](architecture/relay.md).

## 6. Cách sắp xếp nội dung mới

Chủ dự án đưa ý tưởng theo bất kỳ thứ tự nào. Mỗi ý được xử lý như sau:

1. Ghi nguyên ý vào [ideas.md](ideas.md) kèm ngày.
2. Xếp vào tài liệu theo chủ đề:

| Ý thuộc loại | Xếp vào |
|---|---|
| Thu âm, micro, tiếng ồn | [pipeline](architecture/pipeline.md), bước ① |
| Lọc, nhận diện, chọn đường xử lý | [pipeline](architecture/pipeline.md), bước ② |
| Nhận diện môi trường, hoàn cảnh sử dụng | [pipeline-review](architecture/pipeline-review.md) mục 2.8 và 3.12 (sẽ chuyển vào pipeline khi chốt) |
| Dịch tại máy, đám mây, mô hình | [pipeline](architecture/pipeline.md) bước ③ và [on-device-models](architecture/on-device-models.md) |
| Giọng đọc, hiển thị, báo hiệu | [pipeline](architecture/pipeline.md) bước ④ và [ux-spec](ux/ux-spec.md) |
| Máy chủ, tài khoản, đếm phút | [relay](architecture/relay.md), [control-model](product/control-model.md) |
| Giá, gói, kênh bán | [business-model](product/business-model.md), [pricing-model](product/pricing-model.md) |
| Màn hình, luồng dùng, học tiếng | [ux-spec](ux/ux-spec.md) |
| Tên, logo, màu, giọng văn | [brand/](brand/brand-identity.md) |
| Chợ ứng dụng, pháp lý, iOS | [store-release](product/store-release.md) |

3. Nếu ý đó là một quyết định, thêm vào bảng ở mục 3. Nếu sinh ra câu hỏi, thêm vào mục 4.
4. Ý nào mâu thuẫn với quyết định cũ thì ghi rõ ở cả hai nơi và hỏi lại chủ dự án.
