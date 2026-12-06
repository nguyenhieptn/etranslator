# EXPanda: hướng dẫn tạo logo

Phiên bản 0.1 (06/12/2026). Đi kèm [tài liệu nhận diện thương hiệu](brand-identity.md).

Các file trong `assets/` là bản dựng tham khảo, sinh bằng script:

```
python3 docs/brand/gen_logo.py docs/brand/assets
```

Muốn thử tỉ lệ khác thì sửa các thông số ở đầu `gen_logo.py` rồi chạy lại. Logo chính thức phải được vẽ lại và kiểm tra theo mục 8.

## 1. Ý tưởng

**Hai mảng mắt của gấu trúc là hai bong bóng thoại.** Hai người, hai thứ tiếng, một khuôn mặt.

- Năm khối đen trên nền trắng: hai tai, hai mảng mắt, một mũi.
- Khuôn mặt không có viền. Khoảng trắng chính là mặt gấu.
- Đuôi của hai bong bóng chĩa xuống và ra ngoài, về phía hai người đang nói. Hình dáng đó cũng trùng với mảng mắt xệ đặc trưng của gấu trúc.
- Không có chi tiết trang trí: không tròng mắt, không miệng, không lông.

## 2. Dựng biểu tượng

![Lưới dựng biểu tượng](assets/expanda-construction.svg)

Lưới 96 × 96 đơn vị, trục đối xứng dọc tại x = 48.

| Phần | Hình | Thông số |
|---|---|---|
| Tai | Hình tròn | Tâm (21, 24) và (75, 24); bán kính 13 |
| Mảng mắt | Elip | Tâm (32, 55) và (64, 55); bán trục 11,5 × 13,5; nghiêng 30°, đầu trên ngả vào trong |
| Đuôi bong bóng | Tam giác bo góc | Nhô 5,8 khỏi mép elip theo hướng xuống và ra ngoài (132° tính từ trục ngang); chân đuôi trải từ 104° đến 154° |
| Mũi | Tam giác ngược bo góc | Tâm (48, 76); rộng khoảng 12, cao khoảng 9 |

Quy tắc giữ khi chỉnh sửa:

- Mọi đường cong là cung tròn hoặc elip. Mọi góc nhọn đều bo.
- Hai nửa trái phải đối xứng tuyệt đối.
- Khe trắng giữa các khối không hẹp hơn 4 đơn vị, để hình không dính nhau khi thu nhỏ.
- Tai to hơn mảng mắt một chút và nằm xa nhau hơn mảng mắt, để hình đọc ra gấu trúc chứ không phải chuột.

## 3. Dựng chữ EXPanda

Chữ được vẽ bằng nét đều, không gõ từ phông có sẵn.

| Thông số | Giá trị | Tỉ lệ so với chiều cao chữ hoa |
|---|---|---|
| Chiều cao chữ hoa (E, X, P) và nét sổ của chữ d | 40 | 100% |
| Chiều cao chữ thường (a, n) | 28 | 70% |
| Độ dày nét | 7 | 17,5% |
| Đường kính ngoài của vòng tròn chữ a, d | 28 | 70% |
| Khoảng cách giữa các chữ | 6,5 | 16% |
| Bề rộng cả chữ | 227 | 5,7 lần |

- Chữ a là dạng một tầng: một vòng tròn trọn vẹn và một nét sổ bên phải. Chữ d là chữ a với nét sổ cao bằng chữ hoa.
- Vòng tròn của a, d và vòm của n cùng bán kính, lặp lại hình tròn của tai gấu.
- Đầu nét cắt phẳng. Chữ X bị cắt phẳng ở đỉnh và chân theo chiều cao chữ hoa.
- Ba chữ E, X, P đứng thành một cụm chữ hoa; không đổi màu, không tách riêng chữ P với phần sau.

## 4. Các phiên bản

| Phiên bản | Cấu tạo | Dùng khi |
|---|---|---|
| Logo ngang | Biểu tượng bên trái, chữ bên phải. Biểu tượng cao 1,6 lần chữ hoa; khe giữa hai phần bằng 0,35 lần chữ hoa; chữ canh giữa theo chiều dọc | Mặc định |
| Biểu tượng | Năm khối đen | Chỗ hẹp, nền sáng |
| Ô trắng | Biểu tượng nằm trong ô vuông trắng bo góc, chiếm 70% cạnh | Icon app; mọi nền tối hoặc nền ảnh |
| Chữ | Chỉ chữ EXPanda | Chỗ quá nhỏ cho biểu tượng, dòng tiêu đề |
| Đơn sắc | Năm khối cùng một màu trên nền bất kỳ | Chỉ ở nơi hệ thống bắt buộc: icon theo chủ đề của Android, icon thông báo |

Trên nền tối không đảo biểu tượng thành khối trắng (mặt gấu sẽ thành âm bản). Hãy dùng dạng ô trắng, chữ EXPanda màu trắng đặt bên cạnh.

## 5. Khoảng trống và kích thước tối thiểu

- **Khoảng trống quanh logo:** ít nhất bằng đường kính một tai gấu ở mọi phía.
- **Biểu tượng:** tối thiểu 20 px trên màn hình, 6 mm khi in. Ở 16 px (favicon) đuôi bong bóng không còn thấy rõ, chấp nhận được.
- **Logo ngang:** tối thiểu rộng 96 px trên màn hình, 25 mm khi in.

## 6. Icon app và file cần xuất

| Tài nguyên | Quy cách | Ghi chú |
|---|---|---|
| Android, lớp trước của icon thích ứng | Khung 108 × 108 dp | Đặt lưới 96 vào ô 60 dp ở chính giữa để nằm trọn vùng an toàn hình tròn 66 dp |
| Android, lớp nền | Trắng `#FFFFFF` | |
| Android, lớp đơn sắc | Cùng hình với lớp trước | Cho icon theo chủ đề (Android 13 trở lên) |
| Android, icon thông báo | 24 × 24 dp, trắng trên nền trong suốt | Dùng biểu tượng đơn sắc |
| Google Play | 512 × 512 px PNG | Ô trắng vuông đầy đủ, không tự bo góc |
| App Store | 1024 × 1024 px PNG, không trong suốt | Không tự bo góc; bản tối và bản phủ màu làm bằng công cụ icon của Xcode |
| Website | SVG, và PNG 32 px, 180 px | Favicon và icon màn hình chính |
| Bộ vector gốc | SVG và PDF | Biểu tượng, chữ, logo ngang, ô trắng |

Quy cách của hai chợ thay đổi theo thời gian: kiểm tra lại tài liệu hiện hành khi xuất file.

## 7. Không được làm

- Đổi màu logo, thêm chuyển màu, đổ bóng, viền.
- Thêm tròng mắt, miệng, lông, thân, hay bất kỳ chi tiết nào cho gấu.
- Vẽ viền khuôn mặt.
- Kéo dãn, xoay, nghiêng, hay đổi khoảng cách giữa các khối.
- Gõ lại chữ EXPanda bằng một phông khác.
- Tách "EX" với "Panda" bằng màu, khoảng trắng hay kiểu chữ.
- Đặt biểu tượng đen trực tiếp lên nền tối hoặc nền ảnh rối.
- Dùng màu chức năng (Trúc, Hổ phách, Đỏ) trong logo.

## 8. Quy trình tạo logo chính thức

1. **Khám phá:** dùng bản dựng trong `assets/` và các prompt ở mục 9 để xem nhiều phương án. Chọn tối đa ba phương án.
2. **Vẽ lại bằng vector:** dựng trên lưới 96 theo mục 2 và 3. Ảnh do AI sinh chỉ để tham khảo ý, không dùng trực tiếp làm logo.
3. **Thử thu nhỏ:** xem ở 16, 24, 48, 96 px và trong khung icon của cả hai hệ điều hành, trên nền sáng và nền tối.
4. **Thử lẫn với app khác:** đặt icon cạnh các app dịch và app có hình gấu trúc trên chợ, xem có nhận ra ngay không.
5. **Tra cứu:** kiểm tra hình và tên với đại diện sở hữu trí tuệ trước khi công bố.
6. **Xuất file** theo mục 6 và cập nhật lại thư mục `assets/`.

## 9. Prompt Qwen-Image để khám phá phương án

Dùng kích thước 1328 × 1328 cho hai prompt đầu, 1664 × 928 cho prompt thứ ba. Negative prompt để một dấu cách. Có thể nối hậu tố chính thức `，超清，4K，电影级构图` vào cuối. Ảnh sinh ra không chứa chữ; chữ EXPanda luôn được vẽ riêng.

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
- [ ] Nhìn kỹ thì thấy hai bong bóng thoại.
- [ ] Đọc được chữ EXPanda ở bề rộng 96 px.
- [ ] Chỉ có đen và trắng.
- [ ] Hiển thị đúng trong khung icon tròn, vuông bo góc và dạng đơn sắc của Android.
- [ ] Hiển thị đúng trên nền tối bằng dạng ô trắng.
- [ ] Không giống logo gấu trúc của tổ chức hay sản phẩm khác đã biết.
- [ ] Đã tra cứu nhãn hiệu cho cả tên và hình.
