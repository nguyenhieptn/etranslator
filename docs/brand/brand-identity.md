# expanda: nhận diện thương hiệu

Phiên bản 0.1 (06/12/2026), bản đề xuất để chốt. Tài liệu đi kèm: [hướng dẫn tạo logo](logo-guide.md), [tra cứu tên](naming.md), [đặc tả UI/UX](../ux/ux-spec.md). Mục lục chung: [README](../README.md).

![Tổng quan logo expanda](assets/expanda-overview.svg)

## Trạng thái

- Tên **expanda** do chủ dự án chọn ngày 06/12/2026; cách viết đổi sang toàn chữ thường ngày 08/12/2026. Tên **chưa** được tra cứu ở cơ sở dữ liệu nhãn hiệu chính thức (WIPO, Cục Sở hữu trí tuệ Việt Nam, Trung Quốc) và chưa nộp đơn.
- Logo thiết kế lại ngày 08/12/2026 (mặt gấu trúc là bong bóng thoại, chữ thường). Các hình trong `assets/` sinh bằng `gen_logo.py`; chưa tra cứu hình.
- Khẩu hiệu, bảng màu chức năng và phông chữ là đề xuất, chờ chốt.
- Trong app (06/12/2026): tên hiển thị `app_name` đã là expanda và giao diện đã dùng bảng màu, logo tham khảo của tài liệu này. Mã gói (`applicationId`) vẫn là `app.etranslator`, chưa đổi.

## 1. Tên và cách viết

| Quy tắc | Đúng | Sai |
|---|---|---|
| Toàn chữ thường, kể cả đầu câu và tiêu đề | expanda | Expanda, expanda, ExPanda, EXPANDA |
| Luôn viết liền một chữ | expanda | ex panda, ex-panda, exp anda |
| Không gọi tắt | expanda | panda, exp, "app panda" |
| Không dịch tên sang chữ Hán có 熊猫 | expanda | 熊猫翻译, ex熊猫 |

- **Cách đọc:** "ếch-pan-đa" (tiếng Anh: /ɪkˈspændə/).
- **Cách hiểu:** tên gợi từ "expand" (mở rộng). Viết thường đều cả chữ để đọc thành một từ, không tách "panda" ra. Gấu trúc là hình ảnh nhận diện, không phải một từ tách riêng trong tên.
- **Khi buộc phải viết hoa** (biểu mẫu pháp lý, nơi hệ thống tự viết hoa): EXPANDA. Ở mọi chỗ khác giữ chữ thường.
- **Dòng mô tả đi kèm** (tên không tự nói ra công dụng):

| Ngôn ngữ | Tên hiển thị trên chợ (tối đa 30 ký tự) |
|---|---|
| Tiếng Việt | expanda: Phiên dịch trực tiếp |
| English | expanda: Live Interpreter |
| 简体中文 | expanda：实时语音翻译 |

## 2. Ý tưởng thương hiệu

**expanda là phiên dịch viên nằm trong tai bạn:** người kia nói, bạn nghe bằng tiếng mình; bạn nói, họ nghe bằng tiếng họ.

- **Người dùng chính:** người Việt làm việc, buôn bán, du lịch với người Trung Quốc; doanh nghiệp có quản lý hoặc đối tác Trung Quốc; người Trung Quốc ở Việt Nam; người Việt và người nói tiếng Anh đang học tiếng Trung.
- **Hai màu đen trắng** của gấu trúc mang ba nghĩa: hai ngôn ngữ, hai người đang nói chuyện, và sự rõ ràng (tương phản cao nhất).
- **Tính cách:**

| Là | Không là |
|---|---|
| Điềm tĩnh, rõ ràng | Ồn ào, khoe công nghệ |
| Đáng tin trong việc nghiêm túc | Dễ thương kiểu trẻ con |
| Thân thiện, gần gũi | Suồng sã |
| Gọn, đi thẳng vào việc | Dài dòng, nhiều thuật ngữ |

- **Khẩu hiệu đề xuất:**

| Ngôn ngữ | Khẩu hiệu |
|---|---|
| Tiếng Việt | Nghe là hiểu. Nói là thông. |
| English | Hear it. Say it. Understood. |
| 简体中文 | 听得懂，说得通。 |

## 3. Logo

Logo gồm **biểu tượng** (mặt gấu trúc chính là một bong bóng thoại: viền đen có đuôi ở dưới bên trái, hai tai nhô trên viền, hai mảng mắt có chấm sáng, một mũi) và **chữ expanda** viết thường. Ý: gấu trúc đang nói, tức là phiên dịch viên.

| Phiên bản | File tham khảo | Dùng khi |
|---|---|---|
| Biểu tượng | `assets/expanda-symbol.svg` | Chỗ hẹp, đã rõ đây là expanda |
| Chữ | `assets/expanda-wordmark.svg` | Đầu trang, văn bản, chỗ biểu tượng quá nhỏ |
| Logo ngang | `assets/expanda-lockup-horizontal.svg` | Mặc định cho website, tài liệu, trang chợ |
| Icon app | `assets/expanda-app-icon.svg` | Icon ứng dụng; cũng là dạng dùng trên nền tối |

Quy tắc dựng hình, khoảng trống, kích thước tối thiểu và các lỗi cần tránh nằm trong [logo-guide.md](logo-guide.md).

## 4. Màu sắc

Thương hiệu chỉ có đen và trắng. Logo không bao giờ dùng màu khác.

**Màu thương hiệu**

| Tên | Mã | Dùng cho |
|---|---|---|
| Đen Gấu | `#0E0E10` | Logo, chữ chính, nút chính, nền giao diện tối |
| Trắng | `#FFFFFF` | Nền icon, bề mặt thẻ, chữ trên nền đen |
| Giấy | `#F6F5F2` | Nền trang ở giao diện sáng, nền tài liệu |

**Thang xám** (chỉ để phân cấp giao diện, không dùng trong logo)

| Tên | Mã | Dùng cho | Tương phản |
|---|---|---|---|
| Than | `#1C1C1F` | Bề mặt thẻ ở giao diện tối | Chữ trắng 17,0:1 |
| Đá | `#2E2E33` | Đường kẻ, viền ở giao diện tối | |
| Tro | `#6B6B73` | Chữ phụ ở giao diện sáng | 5,3:1 trên trắng; 4,8:1 trên Giấy |
| Sương | `#A8A8B0` | Chữ phụ ở giao diện tối | 8,2:1 trên Đen Gấu |
| Mây | `#D9D9DE` | Đường kẻ, viền ở giao diện sáng | |

Đen Gấu trên Trắng đạt 19,3:1; trên Giấy đạt 17,7:1.

**Màu chức năng** (chỉ báo trạng thái trong app; không phải màu thương hiệu, không dùng để trang trí)

| Trạng thái | Giao diện sáng | Giao diện tối | Ý nghĩa trong app |
|---|---|---|---|
| Trúc | `#1B7F4D` | `#3CCB85` | Sẵn sàng, đang nghe, đang dịch |
| Hổ phách | `#9A5B00` | `#F2B33D` | Đang kết nối |
| Đỏ | `#C5303A` | `#FF6B6B` | Mất kết nối, lỗi, hết phút |

Cả sáu màu đạt từ 4,5:1 trở lên trên nền tương ứng. Trạng thái luôn có chữ hoặc biểu tượng đi kèm, không chỉ dựa vào màu.

## 5. Chữ

| Nơi dùng | Phông | Ghi chú |
|---|---|---|
| Chữ trong logo | Vẽ riêng | Không gõ bằng phông; xem logo-guide.md |
| Tài liệu, website, hình trên chợ (Việt, Anh) | Be Vietnam Pro | Giấy phép OFL; dấu tiếng Việt vẽ tốt. Đậm 600–700 cho tiêu đề, 400 cho nội dung |
| Tài liệu, website, hình trên chợ (Trung) | Noto Sans SC | Giấy phép OFL |
| Trong app | Phông hệ thống | Android: Roboto và Noto Sans CJK; iOS: SF Pro và PingFang SC. Không đóng gói phông để app nhẹ và đủ chữ Hán |

- Tiêu đề viết hoa chữ đầu câu, không viết hoa toàn bộ.
- Số liệu (phút còn lại, giá tiền) dùng chữ số đều cột nếu phông hỗ trợ.
- Bản dịch hiển thị trong app là nội dung quan trọng nhất trên màn hình: chữ to, đậm vừa, tương phản tối đa.

## 6. Giọng văn

Viết như một phiên dịch viên giỏi nói: ngắn, đúng, lịch sự, không thừa.

- Gọi người dùng là "bạn" (tiếng Trung: 您 ở chỗ trang trọng như thanh toán và điều khoản, 你 ở chỗ còn lại).
- Nói việc đang xảy ra và việc người dùng làm được tiếp theo.
- Không dùng thuật ngữ kỹ thuật (WebSocket, token, session) trong giao diện.
- Không dấu chấm than, không biểu tượng cảm xúc trong thông báo lỗi và thanh toán.

| Tình huống | Tiếng Việt | English | 简体中文 |
|---|---|---|---|
| Đang chạy | Đang nghe… | Listening… | 正在聆听… |
| Mất mạng | Mất kết nối, đang thử lại… | Connection lost. Retrying… | 连接已断开，正在重试… |
| Hết phút | Bạn đã dùng hết phút dịch. Mua thêm để tiếp tục. | You're out of minutes. Top up to continue. | 翻译时长已用完，充值后可继续使用。 |
| Xin đồng ý | Âm thanh được gửi tới Alibaba Cloud để dịch và không được lưu lại. | Audio is sent to Alibaba Cloud for translation and is not stored. | 音频将发送至阿里云进行翻译，不会被保存。 |

Các câu trên là ví dụ về giọng văn. Chuỗi thật của app vẫn do `tools/gen_strings.py` sinh ra.

## 7. Hình ảnh và minh họa

- Chỉ dùng Đen Gấu, Trắng và Giấy. Không chuyển màu, không đổ bóng mềm, không tô xám để tạo khối.
- Hình dựng từ hình tròn và hình bo góc, cùng ngôn ngữ với logo.
- Gấu trúc trong minh họa là dạng hình học tối giản, không vẽ kiểu hoạt hình có biểu cảm, không vẽ gấu trúc tả thực.
- Ảnh chụp (nếu dùng trên trang chợ): chuyển đen trắng, tương phản cao; ưu tiên cảnh hai người nói chuyện và tai nghe.

## 8. Áp dụng

**Giao diện app (Material 3)**

| Vai trò | Giao diện sáng | Giao diện tối |
|---|---|---|
| Nền | Giấy `#F6F5F2` | Đen Gấu `#0E0E10` |
| Bề mặt thẻ | Trắng `#FFFFFF` | Than `#1C1C1F` |
| Chữ chính | Đen Gấu | Trắng |
| Chữ phụ | Tro | Sương |
| Nút chính (nền / chữ) | Đen Gấu / Trắng | Trắng / Đen Gấu |
| Viền, đường kẻ | Mây | Đá |

Nút Nghe và nút Nói đang hoạt động: nền đảo màu so với lúc nghỉ, kèm chấm trạng thái màu chức năng.

**Trang chợ ứng dụng**

| Tài nguyên | Kích thước | Ghi chú |
|---|---|---|
| Icon Google Play | 512 × 512 px, PNG | Hình vuông đầy đủ, chợ tự bo góc |
| Ảnh bìa Google Play | 1024 × 500 px | Nền Giấy hoặc Đen Gấu, logo ngang và khẩu hiệu |
| Icon App Store | 1024 × 1024 px, PNG không trong suốt | Hệ thống tự bo góc |
| Ảnh chụp màn hình | Theo yêu cầu từng chợ | Khung đen trắng, mỗi ảnh một câu lợi ích |

Kiểm tra lại quy định hiện hành của từng chợ khi xuất file.

## 9. Ranh giới pháp lý

- **Chữ "Panda":** PANDA đã được Panda Security đăng ký cho phần mềm, và 熊猫 PANDA là nhãn hiệu nổi tiếng của Panda Electronics tại Trung Quốc. Vì vậy không bao giờ dùng "Panda" đứng riêng, không tách "ex panda", không đặt tên chữ Hán có 熊猫.
- **Hình gấu trúc:** không vẽ gấu trúc toàn thân hay tả thực (tránh giống logo của WWF). Biểu tượng của expanda chỉ là khuôn mặt hình học trong một bong bóng thoại.
- **Ký hiệu:** dùng ™ nếu cần; chỉ dùng ® sau khi có văn bằng.
- **Việc cần làm trước khi công bố:** tra cứu tên và hình ở ba nơi nêu trên qua đại diện sở hữu trí tuệ, rồi nộp đơn tại Việt Nam cho nhóm 9 và 42.

## 10. Việc còn mở

1. Chốt khẩu hiệu (cách viết đã chốt: expanda, toàn chữ thường).
2. Tra cứu nhãn hiệu chính thức; giữ tên miền.
3. Thử logo mới ở cỡ nhỏ trên máy thật và tra cứu hình (xem logo-guide.md mục 8, 10).
4. Quyết định có tên chữ Hán hay chỉ dùng chữ Latin ở thị trường Trung Quốc.
5. Đổi mã gói (`applicationId`) của app. Tên hiển thị và bảng màu đã áp dụng ngày 06/12/2026.
