# expanda: relay và đường truyền (nhánh đám mây)

Phiên bản 0.1 (06/12/2026). Ghi lại phân tích và quyết định trong buổi thảo luận ngày 06/12/2026. Chưa lập trình, chưa tạo máy chủ.
Tài liệu liên quan: [kiến trúc bốn bước](pipeline.md) (relay là nhánh ③b), [mô hình kiểm soát](../product/control-model.md).

> **08/12/2026:** bước hiện tại dùng [máy chủ cấp key tạm](token-server.md) thay cho relay. Tài liệu này giữ lại cho khi cần đếm phút chính xác.

## 1. Quyết định đã chốt

- **Một relay WebSocket duy nhất đặt ở Alibaba Cloud Singapore** cho mọi người dùng, kể cả người đang ở trong Trung Quốc.
- Chủ app trả tiền API. Người dùng cuối không nhập key.
- Người dùng đăng nhập bằng email kèm mã xác nhận.
- Bản lên chợ chỉ dùng LiveTranslate 3.8.

## 2. Cách hoạt động

| Đoạn | Nội dung |
|---|---|
| App → relay | App nối tới relay bằng token của người dùng |
| Relay → Qwen | Relay nối Qwen Singapore bằng key gốc. Key không rời máy chủ |
| Giao thức | Relay chuyển tiếp nguyên giao thức 3.8, nên phía app gần như chỉ đổi địa chỉ và cách xác thực |
| Tính phút | Relay đếm số giây âm thanh chuyển tiếp, trừ vào số dư của người dùng và ngắt khi hết. App không tự báo mức dùng |
| Đối soát | Relay đọc số token trong `response.done` để so số phút đã trừ với chi phí Alibaba tính |
| Đường truyền | Máy chủ gắn địa chỉ IP loại BGP (Multi-ISP) Pro |

**"Key theo user" nghĩa là gì:** mỗi người dùng có một tài khoản trong hệ thống của mình, không phải một key Alibaba riêng. Tạo key Alibaba cho từng người không có lợi, vì hạn mức vẫn tính gộp trên cả tài khoản.

## 3. Vì sao đặt ở Singapore

- **Không đặt được ở Bắc Kinh:** máy chủ ở đại lục buộc tên miền phải có ICP, và ICP đòi pháp nhân đăng ký tại đại lục. Công ty Việt Nam không xin được.
- **Singapore không cần ICP:** ICP chỉ bắt buộc khi máy chủ hoặc điểm vào nằm ở đại lục.
- **So với cho app nối thẳng Bắc Kinh bằng key tạm**, relay Singapore có ba cái lợi:
  - Đếm phút chính xác theo từng người và cắt được khi hết số dư.
  - Chỉ cần một key vùng Singapore.
  - Âm thanh chỉ xử lý ở Singapore, không phải khai báo xử lý dữ liệu tại Trung Quốc.

## 4. Chất lượng đường từ Trung Quốc ra Singapore

- **Rủi ro:** Alibaba cảnh báo truy cập từ đại lục ra máy chủ ngoài đại lục có thể trễ cao và mất gói, nhất là giờ cao điểm.
- **Cách giảm:** gắn cho relay một địa chỉ IP loại BGP (Multi-ISP) Pro, đi đường truyền riêng của nhà mạng về đại lục. Loại này mua được ở Singapore theo kiểu trả theo dùng, và tài liệu không yêu cầu ICP.
- **Mức cải thiện:** Alibaba chỉ công bố một phép đo, Hàng Châu đến Manila: thời gian kết nối giảm từ 229 ms xuống 80 ms. Chưa có số liệu cho Singapore.
- **Chi phí:** loại Pro tính giá riêng, không dùng được gói lưu lượng; chưa có bảng giá. Lưu lượng ra tối đa khoảng 0,23 GB cho mỗi giờ phát bản dịch liên tục.
- **Lưu ý khi tạo:** loại đường truyền chọn lúc tạo địa chỉ IP và không đổi được sau đó.

Hai việc giảm tải cho đường này nằm ở [danh mục mô hình](on-device-models.md): gửi âm thanh dạng Opus (dữ liệu gửi lên giảm khoảng 10 lần) và hạng chỉ nhận chữ (dữ liệu tải về gần như bằng không).

## 5. Phương án dự phòng: nối thẳng Bắc Kinh

Chỉ bật nếu đo tại chỗ thấy đường Singapore kém. Chưa làm.

- App nối thẳng điểm cuối Bắc Kinh của Alibaba bằng key tạm (`st-`, sống 1–1800 giây, không thu hồi được) do máy chủ của mình cấp.
- Cái giá:
  - Số phút tính theo thời gian cấp key và app báo về, không chính xác bằng relay.
  - Cần bật Model Studio vùng Bắc Kinh và tạo key riêng; chưa xác nhận tài khoản quốc tế bật được vùng này.
  - Âm thanh được xử lý tại Trung Quốc đại lục, phải ghi rõ trong màn đồng ý và chính sách quyền riêng tư.

## 6. Hạn mức của Alibaba

| Hạn mức mặc định | Ý nghĩa |
|---|---|
| 10 lần mở kết nối mỗi phút | Tính trên cả tài khoản, không theo từng key. Relay phải xếp lượt mở kết nối |
| 100.000 token mỗi phút | Đủ cho khoảng 85 luồng nói cùng lúc; tôi ước đủ cho khoảng 1.000 người trả tiền |

Xin nâng hạn mức là điều kiện trước khi mở công khai. Chủ dự án đã quyết để việc này tính sau.

## 7. Chưa kiểm chứng

- Chất lượng thực tế từ trong Trung Quốc tới relay Singapore.
- Bảng giá của địa chỉ IP loại Pro.
- Điểm vào đại lục của Global Accelerator có cần ICP không (tôi cho là có, chưa tìm được tài liệu xác nhận).

## 8. Nguồn

- EIP BGP (Multi-ISP) Pro: https://www.alibabacloud.com/help/en/eip/use-cases/use-boutique-eip-to-optimize-access-to-international-business-in-mainland-china
- Global Accelerator tăng tốc Model Studio: https://www.alibabacloud.com/help/en/ga/use-cases/ga-accelerates-model-studio
- Timeout khi nối máy chủ ngoài đại lục: https://alibabacloud.com/help/en/simple-application-server/support/a-timeout-error-occurs-when-i-connect-to-a-server-deployed-outside-the-chinese-mainland
- Vùng và kết nối mạng: https://help.aliyun.com/en/simple-application-server/product-overview/regions-and-network-connectivity
- Các vùng của Model Studio: https://www.alibabacloud.com/help/en/model-studio/regions.md
- ICP cho doanh nghiệp ngoài đại lục: https://www.alibabacloud.com/help/en/icp-filing/basic-icp-service/product-overview/icp-filing-application-for-enterprises-outside-the-chinese-mainland
- Tạo temporary API key: https://www.alibabacloud.com/help/en/model-studio/generate-temporary-api-key
- Rate limit: https://help.aliyun.com/en/model-studio/rate-limit
- Hóa đơn và quản lý chi phí: https://help.aliyun.com/en/model-studio/bill-query-and-cost-management

## 9. Ý 08/12/2026: gửi key Alibaba đã mã hóa cho app

**Ý của chủ dự án:** key Alibaba được mã hóa bằng một khóa khác. Khóa này nằm trên máy chủ và được xoay vòng. App gọi máy chủ khi khởi động để lấy khóa.

**Nhận xét: cách này không giữ được key.**
- Muốn nối Qwen, app phải giải mã ra key gốc và gửi nó trong header `Authorization`. Ai cài app trên máy của mình đều đọc được key: chặn bắt gói tin trên máy (cài chứng chỉ riêng), móc vào bộ nhớ (Frida), hoặc gọi máy chủ như app vẫn gọi.
- Lớp mã hóa thêm không có tác dụng. Kẻ tấn công đã có cả bản mã lẫn khóa giải mã. Đường truyền tới máy chủ vốn đã được TLS mã hóa.
- Xoay khóa bọc không làm đổi key Alibaba. Key đã lộ thì dùng được cho tới khi xóa nó trên Alibaba, và mọi máy đang dùng phải đổi theo.
- Không đếm được phút theo từng người và không cắt được người hết số dư, trái với quyết định "chủ app trả tiền, tính phí theo user".

**Phần đúng của ý này** là máy chủ quản lý quyền truy cập và app hỏi máy chủ trước khi dịch. Có hai cách làm đúng:

| | A. Máy chủ cấp key tạm (`st-`) | B. Relay (đã chốt) |
|---|---|---|
| Cách chạy | App đăng nhập → máy chủ kiểm tra số dư → gọi Alibaba tạo key tạm → app dùng key tạm nối thẳng Qwen | App nối relay bằng token của mình; relay nối Qwen bằng key gốc |
| Key gốc | Không rời máy chủ. Key tạm lộ thì chỉ dùng được tới khi hết hạn (≤30 phút, chọn ngắn, vd. 5 phút) | Không rời máy chủ |
| Âm thanh đi qua máy chủ mình | Không. Không tốn băng thông, không thêm độ trễ | Có. Thêm một chặng, tốn băng thông |
| Đếm phút, cắt khi hết | Ước lượng: tính theo lần cấp key và app báo về. Không thu hồi được key tạm giữa chừng | Chính xác, cắt ngay |
| Công làm máy chủ | Nhỏ: một hàm HTTP + đăng nhập + cơ sở dữ liệu | Lớn hơn: máy chủ WebSocket chạy liên tục, xếp lượt 10 kết nối/phút |
| Sửa app | Gọi máy chủ lấy key trước mỗi lần (nối lại); phần còn lại giữ nguyên | Đổi địa chỉ và cách xác thực |

Đề xuất của tôi: làm **A trước** như bước đệm (dùng thử với nhóm nhỏ, chưa bán), giữ **B** cho bản bán công khai. Phần đăng nhập, số dư và trang quản trị của A dùng lại được nguyên cho B. Cả hai đều nên thêm Play Integrity (Android) / App Attest (iOS) để máy chủ chỉ phục vụ app thật.

**Đã thử thật 08/12/2026** (từ Mac ở Việt Nam, host `dashscope-intl.aliyuncs.com`, không cần Workspace ID, key gốc loại `sk-ws-`):
- Xin key tạm: `POST /api/v1/tokens?expire_in_seconds=N` trả HTTP 200 trong 137–628 ms, key dạng `st-` dài 52 ký tự.
- Key tạm mở được WebSocket LiveTranslate 3.8 (`qwen3.8-livetranslate-flash-realtime`): nhận `session.created`, `session.updated`, `session.finished` như key gốc. Phía app chỉ đổi giá trị trong header `Authorization`.
- Xin hạn 2 s thì Alibaba trả hạn 60 s. Hạn ngắn nhất thực tế có vẻ là 60 s, khác tài liệu (1–1800 s).
- Key đã hết hạn thì bị từ chối ngay lúc bắt tay (socket đóng 1006).
- Phiên mở trước khi key hết hạn vẫn chạy bình thường sau khi key hết hạn (giữ 80 s với key 60 s). Hạn chỉ kiểm tra lúc mở kết nối, nên phiên đang chạy không cắt được bằng cách cho key hết hạn.

**Hệ quả cho phương án A:** khả thi. Máy chủ cấp key hạn ngắn (60–300 s) trước mỗi lần (nối lại). Số phút vẫn phải dựa vào app báo về, và người cố ý có thể giữ một phiên rất lâu từ một key, nên máy chủ cần giới hạn số lần cấp key theo người và đối soát với hóa đơn Alibaba.
