# expanda: mô hình định giá

> 09/12/2026: hệ thống tính bằng USD (giá mỗi phút = (x + h) × K, không nhân tỷ giá T); các bảng VND bên dưới là
> bản phân tích ban đầu, quy ra USD theo T = 26.000. Xem docs/architecture/token-server.md mục 8.

Phiên bản 0.1 (06/12/2026). Mô hình tham số: đưa chi phí gốc và biên mong muốn vào là ra bảng giá. Đây mới là mô hình; chưa chốt giá.
Tài liệu liên quan: [mô hình kinh doanh](business-model.md).

Qua chợ với biên 30%, giá bán xấp xỉ 2 lần chi phí gốc.

## 1. Tham số đầu vào

| Ký hiệu | Ý nghĩa | Giá trị giả định | Cách chốt |
|---|---|---|---|
| x | Chi phí API mỗi phút tính tiền | 0,0257 USD (giọng của máy chủ) | Đo từ `events.log` |
| h | Hạ tầng relay mỗi phút | 0,0008 USD | Ước tính, đo sau |
| ℓ | Hao hụt: dùng thử, người duyệt, phần lẻ không tính tiền | 5% | Giả định |
| v | VAT nằm trong giá | 10% | Kế toán xác nhận |
| f | Phí chợ | 15% (bán trực tiếp: 0) | Theo chợ |
| r | Tỷ lệ hoàn tiền | 2% (bán trực tiếp: 0) | Giả định |
| T | Tỷ giá | 26.000 đ/USD | Cập nhật định kỳ |
| m | Biên mong muốn | Chủ dự án chọn | Theo từng gói |

Biên m là lãi gộp trên doanh thu thực nhận, tức sau VAT, phí chợ và hoàn tiền.

## 2. Công thức

```
Giá mỗi phút (đ) = (x + h) × T × K
K = (1 + ℓ) × (1 + v) / ((1 − m) × (1 − f) × (1 − r))
```

Hệ số K theo biên và kênh bán:

| Biên m | Qua chợ | Bán trực tiếp |
|---|---|---|
| 20% | 1,73 | 1,44 |
| 25% | 1,85 | 1,54 |
| 30% | 1,98 | 1,65 |
| 40% | 2,31 | 1,93 |
| 50% | 2,77 | 2,31 |

## 3. Bảng giá mẫu

Với x = 0,0257 USD/phút, bán qua chợ, mỗi gói một biên mục tiêu, giá làm tròn lên mức kết thúc bằng 9.000 đ:

| Gói | Biên mục tiêu | Giá tính ra | Giá niêm yết | Đơn giá | Biên thực |
|---|---|---|---|---|---|
| 30 phút | 40% | 47.800 đ | 49.000 đ | 98.000 đ/giờ | 41% |
| 120 phút | 30% | 164.000 đ | 169.000 đ | 84.500 đ/giờ | 32% |
| 300 phút | 25% | 382.600 đ | 389.000 đ | 77.800 đ/giờ | 26% |
| 600 phút | 20% | 717.400 đ | 719.000 đ | 71.900 đ/giờ | 20% |

- **Bán trực tiếp cho doanh nghiệp, biên 30%:** 1.138 đ/phút, tức 68.300 đ/giờ.
- **Hạng chỉ nhận chữ** (x ước tính 0,008 USD): gói 120 phút ra 59.000 đ, gói 600 phút ra 239.000 đ.

## 4. Độ nhạy và hòa vốn

- **Theo x:** ở biên 30% qua chợ, x từ 0,015 đến 0,030 USD cho giá từ 815 đến 1.588 đ/phút. Mỗi 0,005 USD chênh lệch làm giá đổi khoảng 260 đ/phút, nên đo x thật là việc đầu tiên.
- **Đơn vị tính tiền:** x phải đo theo đúng loại phút tính cho khách. Nếu tính theo phút đồng hồ thay vì phút âm thanh thực gửi, x nhân thêm tỷ lệ thời gian có tiếng nói.
- **Chi phí cố định F mỗi tháng:** số phút hòa vốn = F × T / (thực nhận mỗi phút − chi phí mỗi phút). Ở biên 30% mỗi phút đóng góp 310 đ, nên F = 150 USD (giả định) cần khoảng 209 giờ bán ra mỗi tháng.

## 5. Cần gì để chốt bảng giá thật

1. Biên mong muốn cho từng gói.
2. 1–2 giờ nhật ký dùng thật để đo x.
3. Kết quả phép đo T1 (cách tính phí khi chỉ nhận chữ) trong [danh mục mô hình trên máy](../architecture/on-device-models.md).
