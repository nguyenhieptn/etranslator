# expanda: hướng dẫn tạo logo

Phiên bản 0.2 (08/12/2026): thiết kế lại theo yêu cầu của chủ dự án; tên viết toàn chữ thường. Bản 0.1 (06/12/2026) dùng
mảng mắt hình bong bóng thoại; bỏ vì đuôi chĩa xuống làm gấu trông như đang khóc và ở cỡ nhỏ thành vết lem.
Đi kèm [tài liệu nhận diện thương hiệu](brand-identity.md).

Mọi file trong `assets/` và icon Android sinh từ một nguồn thông số:

```
python3 docs/brand/gen_logo.py docs/brand/assets      # SVG trong assets/
python3 tools/gen_brand_assets.py app/src/main/res     # vector drawable của app
```

Muốn chỉnh thì sửa thông số ở đầu `gen_logo.py` rồi chạy lại cả hai lệnh.

## 1. Ý tưởng

**Mặt gấu trúc chính là một bong bóng thoại:** gấu trúc đang nói, tức là phiên dịch viên nằm trong tai bạn.

- Viền đen tròn của khuôn mặt có một đuôi ở dưới bên trái, như bong bóng thoại của người nói.
- Hai tai tròn nhô lên trên viền, nên dù thu nhỏ vẫn nhận ra gấu trúc.
- Hai mảng mắt là elip nghiêng, đầu trên ngả vào trong (dáng mắt gấu trúc thật); chấm sáng trong mắt làm mặt có hồn,
  không bị đọc thành đầu lâu.
- Mũi tam giác ngược bo tròn. Không có miệng, lông, thân.

## 2. Dựng biểu tượng

![Lưới dựng biểu tượng](assets/expanda-construction.svg)

Lưới 96 × 96 đơn vị, trục đối xứng dọc tại x = 48 (trừ đuôi bong bóng).

| Phần | Hình | Thông số |
|---|---|---|
| Mặt | Vòng tròn | Tâm (48, 54); bán kính đường tâm 33; viền dày 7 |
| Đuôi bong bóng | Tam giác bo mũi, đặc | Chân đuôi trải từ 114° đến 150° (chiều kim đồng hồ từ trục ngang); mũi theo hướng 134°, nhô 13 khỏi mép ngoài viền |
| Tai | Hình tròn | Tâm (21,5; 21,5) và (74,5; 21,5); bán kính 12; không lấn vào lòng mặt |
| Mảng mắt | Elip | Tâm (35, 52) và (61, 52); bán trục 8,6 × 11,6; nghiêng 32° |
| Chấm sáng | Hình tròn khoét trong mắt | Bán kính 2,6; lệch 2,2 vào trong và 3,2 lên trên so với tâm mắt |
| Mũi | Tam giác ngược bo tròn | Tâm (48, 69); rộng khoảng 15, cao khoảng 10 |

Quy tắc giữ khi chỉnh sửa:

- Biểu tượng chỉ là hình tô **một màu**: lòng mặt và chấm sáng là lỗ khoét (fill-rule evenodd), không phải hình trắng
  đặt chồng. Nhờ vậy dạng đơn sắc (icon thông báo, icon theo chủ đề) dùng nguyên hình.
- Mọi đường cong là cung tròn hoặc elip. Mũi đuôi và mũi gấu đều bo.
- Khe trắng giữa các khối không hẹp hơn 4 đơn vị. Tai không lấn vào lòng mặt (script tự kiểm tra).

## 3. Dựng chữ expanda

Chữ thường, vẽ bằng nét đều, không gõ từ phông có sẵn.

| Thông số | Giá trị |
|---|---|
| Chiều cao chữ thường (x-height) | 28 |
| Nét lên (chữ d) / nét xuống (chữ p) | 40 tính từ đỉnh khung / 12 dưới đường chân chữ |
| Khung chữ | cao 52; đường chân chữ ở y = 40 |
| Độ dày nét | 7 |
| Bán kính đường tâm của mọi vòng chữ (e, p, a, n, d) | 10,5 |
| Khoảng cách giữa các chữ | 6 |

- Mọi vòng chữ cùng một bán kính, lặp lại hình tròn của mặt gấu.
- Chữ e: thanh ngang qua tâm, miệng mở ở dưới bên phải (tới góc 38°).
- Chữ a là dạng một tầng: vòng tròn và nét sổ bên phải; d là a có nét sổ cao tới đỉnh khung; p có thân trái kéo xuống dưới dòng.
- Đầu nét cắt phẳng. Chữ x bị cắt phẳng ở đỉnh và chân theo chiều cao chữ thường.
- Tâm vùng chữ thường (y = 26) trùng tâm khung chữ, nên canh giữa khung chữ theo chiều dọc là canh giữa phần chữ thường.

## 4. Các phiên bản

| Phiên bản | Cấu tạo | Dùng khi |
|---|---|---|
| Logo ngang | Biểu tượng bên trái, chữ bên phải. Biểu tượng cao 1,8 lần nét lên của chữ; khe bằng 0,19 lần biểu tượng; chữ canh giữa theo chiều dọc | Mặc định |
| Biểu tượng | Hình một màu | Chỗ hẹp, nền sáng |
| Ô trắng | Biểu tượng trong ô vuông trắng bo góc (bán kính 22% cạnh), chiếm 72% cạnh | Icon app; mọi nền tối hoặc nền ảnh |
| Chữ | Chỉ chữ expanda | Chỗ quá nhỏ cho biểu tượng, dòng tiêu đề |
| Đơn sắc | Hình một màu trên nền trong suốt | Chỉ ở nơi hệ thống bắt buộc: icon theo chủ đề của Android, icon thông báo |

Trên nền tối không đảo biểu tượng thành hình trắng (lòng mặt thành đen, mặt gấu thành âm bản). Dùng dạng ô trắng, chữ expanda màu trắng đặt bên cạnh.

## 5. Khoảng trống và kích thước tối thiểu

- **Khoảng trống quanh logo:** ít nhất bằng đường kính một tai gấu ở mọi phía.
- **Biểu tượng:** tối thiểu 20 px trên màn hình, 6 mm khi in. Ở 16 px chấm sáng trong mắt không còn thấy, chấp nhận được.
- **Logo ngang:** tối thiểu rộng 96 px trên màn hình, 25 mm khi in.

## 6. Icon app và file cần xuất

| Tài nguyên | Quy cách | Ghi chú |
|---|---|---|
| Android, lớp trước của icon thích ứng | Khung 108 × 108 dp | Lưới 96 thu 0,6 (57,6 dp) ở giữa, để mũi đuôi (cách tâm 32,4 dp) nằm trong vùng an toàn bán kính 33 dp |
| Android, lớp nền | Trắng `#FFFFFF` | |
| Android, lớp đơn sắc | Cùng hình với lớp trước | Cho icon theo chủ đề (Android 13 trở lên) |
| Android, icon thông báo | 24 × 24 dp, trắng trên nền trong suốt | Dùng biểu tượng đơn sắc |
| Google Play | 512 × 512 px PNG | Ô trắng vuông đầy đủ, không tự bo góc |
| App Store | 1024 × 1024 px PNG, không trong suốt | Không tự bo góc; bản tối và bản phủ màu làm bằng công cụ icon của Xcode |
| Website | SVG, và PNG 32 px, 180 px | Favicon và icon màn hình chính |
| Bộ vector gốc | SVG và PDF | Biểu tượng, chữ, logo ngang, ô trắng |

Quy cách của hai chợ thay đổi theo thời gian: kiểm tra lại tài liệu hiện hành khi xuất file.

## 7. Không được làm

- Đổi màu logo, thêm chuyển màu, đổ bóng.
- Thêm miệng, lông, thân, hay chi tiết nào khác cho gấu.
- Đổi đuôi bong bóng sang bên phải hay bỏ đuôi.
- Kéo dãn, xoay, nghiêng, hay đổi khoảng cách giữa các phần.
- Gõ lại chữ expanda bằng một phông khác, hay viết hoa bất kỳ chữ nào.
- Tách "ex" với "panda" bằng màu, khoảng trắng hay kiểu chữ.
- Đặt biểu tượng đen trực tiếp lên nền tối hoặc nền ảnh rối.
- Dùng màu chức năng (Trúc, Hổ phách, Đỏ) trong logo.

## 8. Quy trình chốt logo

1. **Xem trên máy thật:** icon app trên màn hình chính S25 (dạng tròn, vuông bo góc, icon theo chủ đề), icon thông báo, logo trên thanh đầu app ở giao diện sáng và tối.
2. **Thử thu nhỏ:** xem ở 16, 24, 48, 96 px (đã có trong `assets/expanda-overview.svg`).
3. **Thử lẫn với app khác:** đặt icon cạnh các app dịch và app có hình gấu trúc trên chợ, xem có nhận ra ngay không.
4. **Tra cứu:** kiểm tra hình và tên với đại diện sở hữu trí tuệ trước khi công bố.
5. **Xuất file** theo mục 6.

## 9. Prompt Qwen-Image để khám phá phương án

Dùng kích thước 1328 × 1328 cho hai prompt đầu, 1664 × 928 cho prompt thứ ba. Negative prompt để một dấu cách. Có thể nối hậu tố chính thức `，超清，4K，电影级构图` vào cuối. Ảnh sinh ra không chứa chữ; chữ expanda luôn được vẽ riêng. Các prompt dưới đây viết cho thiết kế 0.1 (mảng mắt là bong bóng thoại), chỉ còn giá trị tham khảo.

**Phương án A: biểu tượng phẳng**

```
极简主义标志设计，扁平矢量风格，纯白色背景的正中央是一个由五个纯黑色几何图形组成的大熊猫正面头像：上方左右各有一个实心圆形作为耳朵，中部左右各有一个略微向外倾斜的椭圆形对话气泡作为眼斑，两个气泡的小尖角分别指向左下方和右下方，下方正中是一个小小的圆角倒三角形鼻子。熊猫的脸部轮廓完全由留白表现，图形左右严格对称，边缘干净锐利，造型圆润饱满，整体只有纯黑与纯白两种颜色，高对比，四周大面积留白，中心构图，正面平视视角
```

Nghĩa: logo tối giản, vector phẳng; giữa nền trắng là mặt gấu trúc nhìn thẳng gồm năm khối đen (hai tai tròn, hai mảng mắt là bong bóng thoại hơi nghiêng ra ngoài với đuôi chĩa xuống hai bên, một mũi tam giác ngược bo góc); mặt gấu là khoảng trắng; đối xứng, chỉ đen và trắng.

**Phương án B: icon app**

```
手机应用图标设计，扁平矢量风格，一个纯白色的圆角正方形图标位于画面正中，图标内部是极简的大熊猫正面头像，由纯黑色几何图形组成：左上和右上各有一个实心圆形耳朵，中间是两个略微向外倾斜的椭圆形对话气泡眼斑，气泡的小尖角分别指向左下和右下，下方正中是一个圆角倒三角形小鼻子。图形占图标面积约七成，左右对称，边缘干净。图标外是浅灰色的纯色背景，图标下方有一圈柔和的浅浅投影，整体只有黑、白、浅灰三种颜色，中心构图
```

Nghĩa: icon app là ô vuông trắng bo góc ở giữa ảnh, bên trong là mặt gấu trúc năm khối đen như phương án A, chiếm khoảng 70% ô; nền ngoài xám nhạt, bóng đổ rất nhẹ dưới icon.

**Phương án C: hình minh họa cho ảnh bìa trên chợ**

```
扁平插画风格，黑白双色横幅海报，画面右侧是一只造型极简的大熊猫半身像，圆圆的黑色耳朵，眼斑是两个对话气泡的形状，一只耳朵里戴着小巧的白色无线耳机，神情平静专注，正在认真聆听。画面左侧是大面积的米白色留白，熊猫身旁飘着两个大小不同的黑色对话气泡，气泡之间由几道由短到长的弧形声波相连。整体只有纯黑、纯白和米白三种颜色，造型由圆形和圆角几何图形构成，边缘干净，高对比，三分法构图
```

Nghĩa: tranh phẳng đen trắng khổ ngang; bên phải là gấu trúc tối giản nửa người, mảng mắt hình bong bóng thoại, đeo một tai nghe không dây màu trắng, đang chăm chú nghe; bên trái để trống màu trắng ngà cho logo và khẩu hiệu; hai bong bóng thoại nối nhau bằng vài vòng sóng âm.

## 10. Danh sách kiểm tra trước khi chốt

- [ ] Nhận ra gấu trúc ở 24 px.
- [ ] Nhìn ra mặt gấu là một bong bóng thoại.
- [ ] Đọc được chữ expanda ở bề rộng 96 px.
- [ ] Chỉ có đen và trắng.
- [ ] Hiển thị đúng trong khung icon tròn, vuông bo góc và dạng đơn sắc của Android.
- [ ] Hiển thị đúng trên nền tối bằng dạng ô trắng.
- [ ] Không giống logo gấu trúc của tổ chức hay sản phẩm khác đã biết.
- [ ] Đã tra cứu nhãn hiệu cho cả tên và hình.
