# expanda: đặc tả UI/UX cho phiên dịch và học tiếng

Phiên bản 0.3 (09/12/2026). Chưa có phần nào trong tài liệu này được lập trình, trừ các mục ghi "đã có".

**Đổi ở bản 0.3 (chủ dự án duyệt 08/12/2026):** bỏ chế độ Hội thoại (hai nút Nói và Nghe với micro và đầu ra riêng
từng chiều đã bao trọn nó); hai nút nằm cạnh nhau, gọn; trạng thái và các ghi chú gộp thành một dòng; Cài đặt kiểu
Android (danh sách mục, mỗi mục một trang, lưu ngay); đăng nhập bằng tên đăng nhập + email + mật khẩu.

**Đã chốt với chủ dự án (06/12/2026):**

- App có ba mục chính: Dịch, Học, Tôi.
- Khu Học dành cho người Việt hoặc người nói tiếng Anh học tiếng Trung.
- Lịch sử phiên mặc định tắt.

Các phần còn lại là đề xuất.

Tài liệu liên quan: [nhận diện thương hiệu](../brand/brand-identity.md), [hướng dẫn logo](../brand/logo-guide.md), [kiến trúc bốn bước](../architecture/pipeline.md). Mục lục chung: [README](../README.md).

## 1. Hai kiểu người dùng, hai nhu cầu trái ngược

| | Người dùng phiên dịch | Người học tiếng Trung |
|---|---|---|
| Mắt nhìn vào đâu | Người đối diện, không nhìn màn hình | Màn hình |
| Cần gì ở bản dịch | Nhanh, đúng ý, nghe là xong | Chậm lại, xem kỹ chữ, cách đọc, nghĩa |
| Sau buổi nói chuyện | Không cần gì thêm | Muốn xem lại, lưu, ôn tập |
| Điều tệ nhất | App im lặng mà không biết vì sao | Câu hay vừa nghe bị trôi mất |
| Thước đo thành công | Cuộc nói chuyện trôi chảy | Nhớ được câu, nói lại được |

Vì vậy app có hai kiểu hiển thị cho cùng một bản dịch, và một khu riêng để học lại sau khi nói chuyện. Lần đầu mở app hỏi một câu: "Bạn dùng expanda chủ yếu để phiên dịch, học tiếng Trung, hay cả hai?" và đặt sẵn kiểu hiển thị theo câu trả lời. Người dùng đổi được bất cứ lúc nào.

Người học ở đây là người Việt hoặc người nói tiếng Anh đang học tiếng Trung. Chiều ngược lại (người Trung học tiếng Việt hay tiếng Anh) không nằm trong phạm vi.

## 2. Nguyên tắc thiết kế

1. **Một chạm là chạy.** Mở app, chạm một nút là bắt đầu dịch. Không màn hình trung gian.
2. **Biết trạng thái mà không cần đọc.** Mỗi trạng thái có đủ bốn tín hiệu: hình dạng, chữ, rung, và tiếng báo trong tai nghe. Màu chỉ là tín hiệu phụ.
3. **Tai nghe là giao diện chính khi phiên dịch.** Điện thoại có thể nằm trong túi; mọi việc quan trọng (sẵn sàng, mất kết nối, sắp hết phút) phải nghe được.
4. **Không bao giờ làm người dùng mất mặt.** App không tự phát bản dịch ra loa ngoài khi tai nghe rớt giữa cuộc họp, không kêu to, không hiện lỗi kỹ thuật cho người đối diện thấy.
5. **Cho thấy app đã nghe gì.** Câu gốc luôn hiện ra ngay khi đang nói, để người dùng tin và phát hiện nghe nhầm.
6. **Học từ chính cuộc nói chuyện của mình.** Tài liệu học là các câu người dùng đã thật sự gặp, không phải giáo trình soạn sẵn.
7. **Ôn tập không tốn phút.** Mọi tính năng xem lại và ôn tập chạy trên máy, không gọi dịch vụ dịch.
8. **Đen trắng, chữ to, ít thứ.** Theo nhận diện thương hiệu; mỗi màn hình chỉ có một việc chính.

## 3. Cấu trúc ứng dụng

Thanh điều hướng dưới cùng có ba mục (đã chốt):

| Mục | Nội dung | Ghi chú |
|---|---|---|
| **Dịch** | Màn dịch trực tiếp: hai nút Nói và Nghe; màn Đối diện (mới) | Màn mặc định khi mở app |
| **Học** | Sổ câu, Ôn tập, Luyện nói, Lịch sử | Chạy trên máy, không cần mạng (trừ Luyện nói) |
| **Tôi** | Số phút còn lại, mua thêm, tài khoản, cài đặt | |

Khi đang dịch, thanh điều hướng ẩn đi để tránh chạm nhầm; nút Dừng luôn nhìn thấy.

## 4. Luồng lần đầu sử dụng

| Bước | Nội dung | Quy tắc |
|---|---|---|
| 1 | Ngôn ngữ giao diện | Lấy theo ngôn ngữ máy, không hỏi; đổi được trong Cài đặt |
| 2 | Đăng nhập / Đăng ký | Đăng ký bằng tên đăng nhập + email + mật khẩu, xác minh email bằng mã 6 số (gửi lại sau 60 giây); đăng nhập bằng tên hoặc email + mật khẩu; quên mật khẩu qua mã email (đã có) |
| 3 | Đồng ý gửi âm thanh | Một màn hình, hai câu: âm thanh gửi tới Alibaba Cloud để dịch; không lưu lại. Phải chạm "Đồng ý" mới dùng được |
| 4 | Cặp ngôn ngữ | "Tôi nói" và "Họ nói"; đoán sẵn theo ngôn ngữ máy |
| 5 | Mục đích dùng | Phiên dịch, học tiếng Trung, hoặc cả hai. Chỉ hỏi khi "Tôi nói" là tiếng Việt hoặc tiếng Anh và "Họ nói" là tiếng Trung |
| 6 | Dùng thử | Vào thẳng màn Dịch, hiện "Bạn có 10 phút dùng thử" |

Quyền micro và quyền thông báo chỉ xin khi người dùng chạm nút dịch lần đầu (đã có), không xin ở màn chào.

## 5. Khu Dịch

### 5.1 Bố cục màn Dịch

```
expanda              (xóa) (◐) (Cài đặt)
[ Việt ⇄ Trung ]   [ Thương mại ]          ← chỉ khi đang dừng
● Sẵn sàng · nghe: Trung · $0,42 · chặn 95 s
------------------------------------------------
  câu gốc của họ, chữ nhỏ
  BẢN DỊCH, CHỮ TO
                         câu tôi vừa nói, chữ nhỏ
                              BẢN DỊCH, CHỮ TO
------------------------------------------------
( 🎤 Nói          )   ( 👂 Nghe ●       )
(   Việt → Trung  )   (    ▁▃▅▇▅  🔈    )
  Chạm nút kia để chuyển · chạm nút đang sáng để dừng
------------------------------------------------
   Dịch            Học             Tôi
```

| Vùng | Nội dung | Hành vi |
|---|---|---|
| Dòng đầu | Tên app, nút xóa bản ghi, nút giao diện ◐, nút Cài đặt | Đã có. Số phút còn lại hiện ở Cài đặt > Gói phút; đưa lên dòng đầu là mới |
| Dòng chọn | Cặp ngôn ngữ, lĩnh vực | Đổi được khi đang dừng; ẩn đi khi đang dịch. Cả hai đã có ngay trên màn Dịch |
| Trạng thái | MỘT dòng: dấu + chữ (Sẵn sàng, Đang nối, Mất kết nối) rồi các ghi chú cách nhau bằng " · ": ngôn ngữ vừa nghe thấy, lý do rớt khi đang nối lại, chi phí ước tính, số giây đã chặn | Đã có. Dài quá thì cắt bằng "…". Băng thông báo cần bấm (thông báo tắt, lỗi) vẫn là ô riêng bên dưới |
| Bản ghi | Các câu theo thứ tự thời gian; câu mới nhất có viền, câu cũ mờ dần | Đã có. Chạm một câu để mở thẻ câu (mới, mục 6.1) |
| Nút chiều dịch | Hai nút viên thuốc cạnh nhau, cao 64 dp: Nói bên trái, Nghe bên phải (gần ngón cái). Mỗi nút: đĩa biểu tượng, tên, dòng phụ (Nói: "Việt → Trung"; Nghe: "Tiếng Trung"). Đang chạy: nút đảo màu, dấu trạng thái sau tên, dòng phụ thành sóng micro + loa | Đã có: chạm để bắt đầu, chạm nút kia để đổi chiều, chạm nút đang sáng để dừng |

### 5.2 Các cách dùng

Chỉ còn một màn Dịch với hai nút; tình huống khác nhau chỉ khác ở micro và đầu ra của từng nút (Cài đặt > Micro & loa).
Chế độ Hội thoại theo lượt đã bỏ (08/12/2026) vì trùng chức năng.

| Cách dùng | Tình huống | Micro | Nơi phát bản dịch | Trạng thái |
|---|---|---|---|---|
| **Nghe** | Họp, hội thảo, nhà máy, xem trình bày | Điện thoại | Tai nghe của tôi | Đã có |
| **Nói** | Tôi trả lời người đối diện | Tai nghe (Bose) | Loa ngoài | Đã có |
| **Không dùng tai nghe** | Hai người cầm chung điện thoại | Điện thoại (cả hai chiều) | Loa ngoài (cả hai chiều) | Đã có: một nút đặt sẵn trong Cài đặt > Micro & loa |
| **Đối diện** | Hai người nhìn chung một điện thoại đặt giữa bàn | Điện thoại | Loa ngoài | Mới |

### 5.3 Màn Đối diện (mới)

Màn hình chia đôi theo chiều ngang. Nửa trên xoay 180 độ cho người đối diện đọc, bằng tiếng của họ. Nửa dưới cho tôi, bằng tiếng của tôi.

- Mỗi nửa chỉ hiện câu mới nhất bằng ngôn ngữ của người ngồi phía đó, cỡ chữ tối thiểu 28 sp.
- Mỗi nửa có một nút nói riêng; người nào nói thì chạm nút phía mình.
- Không hiện số phút, chi phí, lỗi kỹ thuật ở nửa của người đối diện.

### 5.4 Thẻ giới thiệu (mới)

Một màn hình toàn chữ to bằng tiếng của người đối diện, đưa cho họ xem trước khi bắt đầu:
"Xin chào. Tôi đang dùng ứng dụng phiên dịch. Xin hãy nói bình thường, ứng dụng sẽ dịch cho tôi."

Mở bằng một nút nhỏ cạnh nút Nói. Câu chữ soạn sẵn cho cả ba ngôn ngữ, người dùng sửa được.

### 5.5 Trạng thái và phản hồi

| Sự kiện | Trên màn hình | Rung | Trong tai nghe |
|---|---|---|---|
| Sẵn sàng dịch | Chấm Trúc, "Sẵn sàng" | Một nhịp ngắn | Một tiếng "tinh" đi lên |
| Đổi chiều dịch | Nút mới sáng, nút cũ tắt | Một nhịp ngắn | Hai nốt ngắn |
| Đang nghe thấy tiếng nói | Thanh âm lượng chạy trên nút (đã có) | Không | Không |
| Đang phát bản dịch | Biểu tượng loa sáng (đã có) | Không | Chính bản dịch |
| Đang nối lại | Chấm Hổ phách, "Đang nối…" | Không | Không |
| Mất kết nối quá 3 giây | Chấm Đỏ, "Mất kết nối, đang thử lại…" (đã có) | Hai nhịp | Một tiếng trầm đi xuống |
| Có lại kết nối | Chấm Trúc | Một nhịp ngắn | Tiếng "tinh" đi lên |
| Còn 5 phút, còn 1 phút | Số phút đổi sang Hổ phách rồi Đỏ | Một nhịp | Câu nói ngắn bằng tiếng của tôi: "Còn 5 phút" |
| Hết phút | Tấm thông báo có nút Mua thêm | Hai nhịp | "Đã hết phút dịch" |
| Tai nghe rớt khi đang Nghe | Tạm dừng phát, hỏi "Phát ra loa ngoài?" | Hai nhịp | Không phát gì ra loa cho tới khi người dùng đồng ý |
| Micro quá nhỏ trong 10 giây | Gợi ý "Đưa điện thoại lại gần người nói" | Không | Không |

Tiếng báo dài dưới 0,3 giây, theo âm lượng media, tắt được trong Cài đặt.

### 5.6 Điều khiển khi không cầm máy

| Nơi điều khiển | Thao tác | Trạng thái |
|---|---|---|
| Thông báo đang chạy và màn hình khóa | Ba nút: Nghe, Nói, Dừng; dòng chữ hiện chiều đang dịch và số phút còn lại | Thông báo và nút Dừng đã có; nút Nghe, nút Nói và số phút là mới |
| Nút trên tai nghe (phát/dừng) | Một lần bấm: đổi chiều Nghe và Nói | Mới; cần thử trên từng loại tai nghe |
| Màn hình tắt | App vẫn dịch (đã có) | |

### 5.7 Kết thúc phiên

Khi dừng, hiện một dòng tóm tắt ngay trên bản ghi: thời lượng, số phút đã trừ, số câu. Nếu người dùng thuộc nhóm học tiếng, thêm nút "Lưu các câu hay" để chọn câu đưa vào Sổ câu.

## 6. Khu Học

Khu Học phục vụ người Việt hoặc người nói tiếng Anh học tiếng Trung (đã chốt).

- **Nội dung học luôn là câu tiếng Trung**, chữ giản thể, kèm pinyin. Nghĩa hiện bằng ngôn ngữ "Tôi nói" của người học: tiếng Việt hoặc tiếng Anh.
- **Cả hai chiều dịch đều là tài liệu học.** Câu họ nói bằng tiếng Trung dùng để luyện nghe hiểu. Bản dịch tiếng Trung của câu tôi nói dùng để học cách nói.
- **Thanh điệu** thể hiện bằng dấu trên pinyin, không tô màu theo thanh, để giữ giao diện đen trắng.
- **Khi không có tiếng Trung để học** (người dùng chọn "Tôi nói" là tiếng Trung, hoặc dùng cặp Anh → Việt): mục Học chỉ còn Sổ câu và Lịch sử; không có pinyin, ôn tập, luyện nói. Đây là đề xuất, xem mục 12.

### 6.1 Thẻ câu

Chạm một câu bất kỳ trong bản ghi hoặc trong Sổ câu để mở thẻ:

```
------------------------------------------------
 CHỮ HÁN, RẤT TO
 pinyin canh dưới từng chữ
 Nghĩa bằng tiếng Việt hoặc tiếng Anh
------------------------------------------------
 (Nghe lại)  (Chậm 0,75×)  (Lưu)  (Sao chép)
------------------------------------------------
 Từ trong câu: chạm một từ để xem nghĩa
```

| Thành phần | Quy tắc | Phụ thuộc kỹ thuật |
|---|---|---|
| Chữ và pinyin | Pinyin canh theo từng chữ thay cho một dòng riêng như hiện nay | Bảng pinyin đã có; cần cách dàn chữ mới |
| Nghe lại | Phát lại tiếng bản dịch của câu đó; có tốc độ 0,75× | Phải giữ lại âm thanh của câu trên máy; hiện app chỉ phát rồi bỏ |
| Lưu | Đưa câu vào Sổ câu, kèm lĩnh vực và ngày | Kho dữ liệu trên máy |
| Tra từ | Chạm một từ để xem pinyin và nghĩa bằng tiếng Việt hoặc tiếng Anh | Cần tách từ và hai bộ từ điển có giấy phép phù hợp: Trung–Việt và Trung–Anh |
| Âm Hán Việt | Tùy chọn cho người học là người Việt: hiện âm Hán Việt của từ (银行: ngân hàng) để dễ nhớ | Đề xuất mới; cần bảng âm Hán Việt có giấy phép phù hợp |

### 6.2 Kiểu hiển thị khi đang dịch

| | Kiểu Phiên dịch | Kiểu Học |
|---|---|---|
| Dòng chính (to, đậm) | Bản dịch | Câu tiếng Trung, dù đó là lời họ nói hay bản dịch lời tôi |
| Dòng phụ (nhỏ, mờ) | Câu gốc | Nghĩa bằng tiếng của tôi |
| Pinyin | Tắt | Bật, canh theo chữ |
| Che nghĩa | Không | Tùy chọn: nghĩa ẩn, chạm mới hiện, để tự đoán trước |
| Tiếng bản dịch | Bật | Tùy chọn "chỉ phụ đề": tắt tiếng dịch để nghe tiếng gốc và đọc chữ |

"Chỉ phụ đề" không dùng giọng đọc của dịch vụ nên tốn ít chi phí hơn nhiều; đây là chỗ để gắn hạng giá tiết kiệm nếu mô hình kinh doanh có hạng đó.

### 6.3 Sổ câu và Lịch sử

- **Sổ câu:** các câu người dùng chủ động lưu. Tìm theo chữ, lọc theo lĩnh vực và ngày. Xuất ra file văn bản.
- **Lịch sử phiên:** toàn bộ bản ghi của các buổi dịch. **Mặc định tắt** (đã chốt), vì bản ghi chứa lời của người khác và nội dung công việc. Khi bật, người dùng chọn thời hạn tự xóa (7, 30, 90 ngày).
- Cả hai chỉ nằm trên máy, không gửi lên máy chủ. Có nút "Xóa tất cả".
- Hiện nay bản ghi chỉ nằm trong bộ nhớ (200 câu gần nhất) và mất khi đóng app; cả hai mục này đều cần kho dữ liệu trên máy.

### 6.4 Ôn tập

Ôn theo kiểu thẻ ghi nhớ lặp lại ngắt quãng: câu nào nhớ rõ thì lâu mới hỏi lại, câu nào quên thì hỏi lại sớm.

- Thẻ nhận biết: mặt trước là chữ Hán, hoặc chỉ phát tiếng; mặt sau là pinyin và nghĩa bằng tiếng Việt hoặc tiếng Anh.
- Thẻ nói lại: mặt trước là nghĩa; mặt sau là câu tiếng Trung, pinyin và nút nghe.
- Sau mỗi thẻ chọn một trong ba: Quên, Nhớ mờ, Nhớ rõ. Khoảng ôn kế tiếp: 1, 3, 7, 16, 35 ngày.
- Mỗi lần ôn tối đa 20 thẻ, khoảng 5 phút. Màn Học hiện "Hôm nay có 12 câu cần ôn".
- Chạy hoàn toàn trên máy, không tốn phút.

### 6.5 Luyện nói

1. App phát một câu trong Sổ câu.
2. Người học nói lại bằng tiếng Trung.
3. App phiên âm lời người học và so với câu mẫu, tô đậm các chữ khớp, gạch dưới các chữ lệch.

Giới hạn cần nói rõ với người dùng: đây là so chữ nhận được, không phải chấm điểm phát âm, và không chỉ ra được lỗi thanh điệu. Luyện nói có gửi âm thanh đi nên tính phút.

### 6.6 Tiến độ

Một màn hình nhỏ trong khu Học: số câu đã lưu, số câu đã thuộc, số ngày ôn liên tiếp. Không dùng điểm thưởng, huy hiệu hay thông báo thúc giục.

## 7. Khu Tôi

| Mục | Nội dung |
|---|---|
| Số phút | Số phút còn lại, lịch sử phút, đơn gần đây (đã có ở Cài đặt > Gói phút) |
| Mua thêm | Các gói phút; giá và số phút hiện rõ, không có lựa chọn mặc định đánh lừa. Bản đầu: chuyển khoản + mã VietQR (đã có) |
| Tài khoản | Tên đăng nhập, email, đăng xuất, xóa tài khoản (đã có) |
| Cài đặt thường dùng | Ngôn ngữ giao diện, cặp ngôn ngữ, lĩnh vực và thuật ngữ, giọng đọc, cấu hình âm thanh, cỡ chữ, kiểu hiển thị, tiếng báo |
| Riêng tư | Lịch sử phiên (mặc định tắt), bộ nhớ dịch cá nhân (mặc định tắt), thời hạn tự xóa, xóa tất cả, xem lại nội dung đã đồng ý |
| Nâng cao | Các tùy chọn kỹ thuật hiện có: nhận diện giọng nói, khử ồn, lọc câu cùng ngôn ngữ, micro và đầu ra từng chiều |

Các mục chỉ dành cho bản cá nhân hiện nay (API key, vùng máy chủ, model, engine) không xuất hiện trong bản lên chợ.

### 7.1 Màn Cài đặt hiện tại (đã có, 08/12/2026)

Trước khi có khu Tôi, Cài đặt theo kiểu Android: trang đầu là danh sách mục, mỗi dòng có biểu tượng, tên, một dòng tóm tắt
và mũi tên; chạm mở trang con có nút quay lại. Thay đổi được lưu ngay, không có nút Lưu.

| Mục | Dòng tóm tắt | Trong trang |
|---|---|---|
| Tài khoản | tên · email | Đăng xuất, Xóa tài khoản |
| Gói phút | Còn X phút | Số dư, mua gói, đơn gần đây, lịch sử phút |
| Ngôn ngữ & lĩnh vực | Việt ⇄ Trung · lĩnh vực | Cặp ngôn ngữ, lĩnh vực, thuật ngữ |
| Micro & loa | Micro và loa cho Nghe, Nói | Micro + đầu ra từng chiều; nút "Không dùng tai nghe" |
| Lọc & tiết kiệm | Bỏ câu không cần dịch | Các bộ lọc |
| Hiển thị | Sáng/tối, cỡ chữ, câu gốc, pinyin, ngôn ngữ giao diện | (áp dụng ngay) |
| Nâng cao › Engine dịch | engine · giọng đọc, API key | |
| Nâng cao › Gỡ lỗi | Ghi âm để phân tích bộ lọc | |

## 8. Quy cách giao diện

| Hạng mục | Quy cách |
|---|---|
| Vùng chạm | Tối thiểu 48 × 48 dp; nút chiều dịch cao tối thiểu 72 dp |
| Cỡ chữ bản dịch | Mặc định 21 sp, bốn mức từ 0,85× đến 1,45× (đã có); màn Đối diện tối thiểu 28 sp |
| Tương phản | Chữ trên nền đạt từ 4,5:1; bản dịch dùng Đen Gấu trên Trắng hoặc ngược lại |
| Màu | Chỉ đen, trắng, xám; ba màu chức năng chỉ cho trạng thái, luôn kèm chữ (đã có, thay cho màu động theo hình nền của Android) |
| Giao diện tối | Tự theo hệ thống, hoặc chọn tay Sáng/Tối bằng nút nhỏ trên thanh đầu (đã có, cùng chỗ đổi ngôn ngữ giao diện). Nên dùng trong phòng họp |
| Chuyển động | Chỉ dùng để báo trạng thái (thanh âm lượng, viền nút đang chạy); tôn trọng thiết lập giảm chuyển động của máy |
| Một tay | Mọi thao tác khi đang dịch nằm ở nửa dưới màn hình |
| Trình đọc màn hình | Mọi nút có nhãn; trạng thái kết nối được đọc lên khi thay đổi |
| Ngôn ngữ | Mọi chuỗi có đủ ba bản Việt, Anh, Trung; bố cục chịu được chuỗi dài hơn 40% |

## 9. Khác biệt trên iOS

- Trên iOS không thu bằng micro tai nghe Bluetooth và phát ra loa điện thoại cùng lúc được. Cấu hình "Trò chuyện có tai nghe" trên iOS dùng micro điện thoại cho lời tôi.
- Nút trên tai nghe và nút trên màn hình khóa dùng cơ chế của iOS; hành vi phải giống Android ở mức người dùng thấy.

## 10. Thước đo trải nghiệm

| Thước đo | Mục tiêu |
|---|---|
| Số lần chạm từ lúc mở app tới lúc bắt đầu dịch | 1 |
| Thời gian từ lúc chạm tới lúc "Sẵn sàng" trên mạng tốt | Dưới 3 giây |
| Phản hồi khi đổi chiều (hình và rung) | Dưới 0,1 giây |
| Người dùng mới hoàn tất lần đầu sử dụng | Dưới 2 phút |
| Tỉ lệ phiên dịch có lỗi mà người dùng không được báo | 0 |
| Người học quay lại ôn trong 7 ngày | Theo dõi, chưa đặt mục tiêu |

Các con số trên là mục tiêu đề xuất, chưa đo trên app thật.

## 11. Thứ tự ưu tiên đề xuất

| Đợt | Hạng mục |
|---|---|
| **1. Bản lên chợ đầu tiên** | Lần đầu sử dụng (đăng nhập, đồng ý), số phút và mua thêm, cặp ngôn ngữ trên màn Dịch, ba cấu hình âm thanh, hai kiểu hiển thị, tiếng báo và rung, xử lý tai nghe rớt, tóm tắt cuối phiên, ẩn mục kỹ thuật |
| **2. Phiên dịch tốt hơn** | Nút trên thông báo và màn hình khóa, màn Đối diện, thẻ giới thiệu, nút trên tai nghe |
| **3. Học tiếng cơ bản** | Thẻ câu, nghe lại, Sổ câu, pinyin canh theo chữ, che bản dịch, chỉ phụ đề |
| **4. Học tiếng đầy đủ** | Ôn tập, Lịch sử phiên, tra từ, Luyện nói, tiến độ |

## 12. Câu hỏi còn mở

1. Luyện nói tính phút như phiên dịch hay theo giá riêng? Nếu nhận dạng tiếng Trung chạy trên máy thì Luyện nói không tốn phút; xem [danh mục mô hình trên máy](../architecture/on-device-models.md), mục 4.4.
2. Chọn nguồn từ điển Trung–Việt và Trung–Anh nào cho tra từ, với giấy phép nào?
3. Có làm tùy chọn âm Hán Việt cho người học là người Việt không?
4. Khi không có tiếng Trung để học, mục Học chỉ còn Sổ câu và Lịch sử (đề xuất), hay ẩn hẳn?
