# EXPanda: kế hoạch lên Google Play và App Store

Phiên bản 0.1 (06/12/2026). Ghi lại phân tích và quyết định trong buổi thảo luận ngày 06/12/2026. Đây là kế hoạch; chưa làm bước nào.
Tài liệu liên quan: [relay](../architecture/relay.md), [mô hình kinh doanh](business-model.md), [mô hình kiểm soát](control-model.md).

## 1. Kết luận

Đưa bản Android lên Google Play không khó về kỹ thuật, app đã gần đạt. Ba việc định hình cả kế hoạch: ai trả tiền API (kéo theo máy chủ và hạn mức của Alibaba), bản iOS là một app phải viết mới, và ràng buộc "dùng được ở Trung Quốc".

## 2. Hiện trạng trong repo

| | Nội dung |
|---|---|
| Đã đạt | `targetSdk 36` (Play bắt buộc từ 31/08/2026); thư viện native căn trang 16 KB; foreground service đã khai báo loại `microphone` |
| Còn thiếu | Ký bản phát hành và build AAB; màn xin đồng ý gửi âm thanh; chính sách quyền riêng tư; toàn bộ phần tài khoản và thanh toán |
| Cần chốt sớm | `applicationId` hiện là `app.etranslator` và không đổi được sau khi phát hành. Tên dự án đã đổi thành EXPanda, nên phải chốt mã định danh mới trước lần phát hành đầu |

## 3. Quyết định đã chốt

| Việc | Quyết định |
|---|---|
| Ai trả tiền API | Chủ app trả; người dùng mua gói phút. Ghi nhận mức dùng theo từng người để tính phí |
| Máy chủ | Một relay ở Alibaba Cloud Singapore cho mọi người dùng |
| Đăng nhập | Email kèm mã xác nhận. Không dùng Google Sign-In vì bị chặn ở Trung Quốc |
| Engine | Chỉ LiveTranslate 3.8; bỏ engine Audio Realtime của gói Token Plan |
| iOS | Kotlin Multiplatform và Compose Multiplatform |
| Tuân thủ | Có màn đồng ý gửi âm thanh; ẩn clone giọng ở bản đầu |
| Chợ đại lục | Chưa lên; nhưng app phải chạy tốt khi người dùng đang ở Trung Quốc |
| Tài khoản developer | Dạng tổ chức, đứng tên công ty phần mềm ở Việt Nam |
| Nâng hạn mức Alibaba | Tính sau; vẫn là điều kiện trước khi mở công khai |

## 4. Ràng buộc Trung Quốc

- **Không lên được chợ đại lục:** App Store đại lục đòi số ICP (cần pháp nhân Trung Quốc); Google Play không hoạt động ở đó. Phát hành ở Việt Nam và các nước khác; người dùng cài và mua phút trước khi đi.
- **Lúc chạy:** app không được phụ thuộc Firebase, Google Sign-In hay Play Services vì bị chặn. Số dư kiểm tra qua máy chủ riêng ở Singapore.
- **Người Trung Quốc ở nước ngoài dùng được**, với ba giới hạn:
  - Chợ tính theo vùng của tài khoản, không theo quốc tịch. Apple ID vùng đại lục không thấy app. Máy Android mua ở đại lục không có Google Play; muốn phục vụ thì sau này phát APK từ website.
  - App chỉ có ba ngôn ngữ Việt, Trung, Anh.
  - Lần đầu mở, app đang ép giao diện tiếng Việt và đặt "tiếng của tôi" là tiếng Việt. Bản lên chợ nên lấy theo ngôn ngữ máy.

## 5. iOS

- **Dùng chung với Android:** giao thức Qwen, điều phối, cổng ngôn ngữ, thuật ngữ, giao diện Compose.
- **Viết riêng cho iOS:** thu và phát âm thanh, Keychain, cầu nối sherpa-onnx. Đổi lại phải tách module và thay OkHttp.
- **Một tính năng không mang sang được:** nút "Nói" dùng micro tai nghe Bluetooth và phát loa ngoài. iOS buộc micro Bluetooth và đầu ra đi cùng một thiết bị, nên chiều Nói phải dùng micro điện thoại.
- **Chế độ Nghe** (micro điện thoại, phát vào tai nghe) làm được.
- Nên thử âm thanh 3–5 ngày trên iPhone thật trước khi đầu tư chuyển đổi.

## 6. Tuân thủ

- Màn đồng ý trước lần gửi âm thanh đầu tiên, nêu rõ gửi cho Alibaba Cloud (quy định 5.1.2(i) của Apple), kèm chính sách quyền riêng tư và khai báo dữ liệu trên cả hai chợ.
- Google Play yêu cầu giải trình foreground service microphone kèm video minh họa.
- Clone giọng ở chế độ Nghe là clone giọng người đối diện chưa đồng ý: ẩn trong bản lên chợ đầu tiên.
- Có tài khoản người dùng thì phải có chức năng xóa tài khoản, và cấp sẵn số dư cho người duyệt app. Yêu cầu xóa tài khoản tôi nêu theo hiểu biết sẵn có, chưa đối chiếu lại.

## 7. Tài khoản developer

| Chợ | Phí | Ghi chú |
|---|---|---|
| Google Play | 25 USD một lần | Tài khoản cá nhân phải thử kín ít nhất 12 người trong 14 ngày liên tục; tài khoản tổ chức được miễn |
| Apple | 99 USD mỗi năm | |

Cả hai chợ đều cần mã D-U-N-S của công ty. Đây là việc chờ lâu nhất nên làm trước tiên.

## 8. Thứ tự làm

1. **Relay và máy chủ** tài khoản, số dư phút.
2. **Sửa app Android:** đăng nhập, nối qua relay, màn đồng ý, ẩn clone giọng, ngôn ngữ mặc định theo máy, đổi tên và mã định danh, build AAB ký phát hành.
3. **Lên Google Play** bằng tài khoản công ty: thử nội bộ rồi phát hành chính thức.
4. **Bán gói phút** qua Play Billing.
5. **iOS:** thử âm thanh, chuyển sang Kotlin Multiplatform, TestFlight rồi App Store.

Ước lượng thô ban đầu: 2–3 tuần cho bản Android và máy chủ; 6–8 tuần tiếp cho iOS. Chưa tính các hạng mục mới trong [kiến trúc bốn bước](../architecture/pipeline.md) và [đặc tả UI/UX](../ux/ux-spec.md).

## 9. Việc của chủ dự án

- Lấy D-U-N-S và mở hai tài khoản developer dạng tổ chức.
- Tạo máy chủ Singapore kèm địa chỉ IP loại Pro trên tài khoản Alibaba.
- Xin nâng hạn mức trước khi mở công khai.
- Tra cứu nhãn hiệu EXPanda (xem [tra cứu tên](../brand/naming.md)).

## 10. Nguồn

- Google Play, yêu cầu thử kín với tài khoản cá nhân mới: https://support.google.com/googleplay/android-developer/answer/14151465
- Google Play, yêu cầu target API: https://developer.android.com/google/play/requirements/target-sdk
- Apple siết quy định chia sẻ dữ liệu với AI bên thứ ba: https://techcrunch.com/2025/11/13/apples-new-app-review-guidelines-clamp-down-on-apps-sharing-personal-data-with-third-party-ai
- Apple Developer Forums, mẫu từ chối theo 5.1.2(i): https://developer.apple.com/forums/thread/815109
- Apple Developer Forums, micro Bluetooth cùng loa trong: https://developer.apple.com/forums/thread/130898
- Alibaba Cloud, tổng quan ICP: https://intl.aliyun.com/icp
