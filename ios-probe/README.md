# App thử iOS (giai đoạn 0)

Mục đích: kiểm tra trên iPhone thật những thứ chỉ máy thật mới trả lời được, trước khi làm app iOS đầy đủ bằng
Kotlin Multiplatform + Compose Multiplatform:

1. Chế độ Nghe: thu bằng micro iPhone trong khi phát bản dịch ra tai nghe Bose qua A2DP (tiếng nghe rõ, không phải chất lượng cuộc gọi).
2. Chế độ Nói: micro iPhone + loa ngoài trong khi tai nghe Bose vẫn đang kết nối.
3. Micro Bose (HFP) đi cùng loa ngoài. Dự đoán là iOS không cho; đây là chức năng nút "Nói" trên Android.
4. Chạy tiếp khi khóa màn hình (chế độ nền `audio`).
5. Kết nối Qwen LiveTranslate 3.8 bằng Ktor (engine Darwin), có header `Authorization: Bearer`; đo độ trễ và việc nối lại.
6. Lưu API key trong Keychain.

Đây là app dùng một lần cho người phát triển nên không có VAD, bộ lọc ngôn ngữ, thuật ngữ hay bộ chuỗi 3 ngôn ngữ.
App gửi mọi âm thanh micro lên Qwen, nên tốn khoảng 0,3–1 USD cho 30 phút thử.

## Build và cài

Cần Xcode (đã đăng nhập Apple ID), XcodeGen (`brew install xcodegen`) và JDK 17 trong `.toolchain/mac`.

```
ios-probe/run.sh        # build, cài và mở trên iPhone đang cắm cáp
ios-probe/run.sh sim    # Simulator
ios-probe/run.sh log    # kéo nhật ký Documents/probe.log từ iPhone về ios-probe/build/probe.log
ios-probe/run.sh key    # chép API key đang có trong bộ nhớ tạm của Mac vào app (không in ra)
```

- Gradle build framework tĩnh `Probe` (`linkDebugFrameworkIosArm64` / `...IosSimulatorArm64`).
- XcodeGen sinh `EXPandaProbe.xcodeproj` từ `project.yml`; file này không lưu trong git.
- `xcodebuild -allowProvisioningUpdates` tự tạo chứng chỉ và profile bằng Personal Team.
- `devicectl` cài và mở app.
- Tài khoản miễn phí: app hết hạn sau 7 ngày, chạy lại `run.sh` để cài lại.
- Lần đầu cài trên iPhone, phải tin cậy Apple ID của bạn: Cài đặt > Cài đặt chung > Quản lý VPN & thiết bị.

Mã nguồn nằm ở `src/iosMain/kotlin/app/etranslator/probe/`:

| File | Nội dung |
|---|---|
| `AudioIO.kt` | AVAudioSession, AVAudioEngine, đổi về 16 kHz, phát 24 kHz |
| `QwenLink.kt` | Giao thức 3.8, giống `qwen/QwenSession.kt` của Android |
| `KeyStore.kt` | Keychain |
| `Probe.kt` | Điều khiển, số liệu, nhật ký |
| `Main.kt` | Giao diện Compose |

## Các bước thử (khoảng 20–30 phút, đeo Bose)

1. Mở app EXPanda Probe.
   - Nhập API key LiveTranslate (cùng key `sk-…` của engine LiveTranslate trên Android), một trong ba cách:
     - copy key trên iPhone rồi bấm **Dán key từ bộ nhớ tạm** (iOS hỏi "Cho phép dán");
     - copy key trên Mac (Cmd+C) rồi chạy `ios-probe/run.sh key`: key được chép vào app, app lưu vào Keychain
       rồi xóa file, lệnh không in key ra;
     - gõ vào ô rồi bấm **Lưu key**. Ô không che chữ để kiểm được key.
   - Nếu tài khoản dùng địa chỉ riêng theo workspace thì sửa ô "Địa chỉ WebSocket".
   - Cho phép micro khi app hỏi.
2. **Thử micro Bose + loa ngoài**, khoảng 30 giây.
   - Đeo Bose rồi nói vào tai nghe.
   - Ghi lại dòng "Âm thanh" (micro nào, ra đâu).
   - Xem thanh Micro có nhảy theo giọng không. Nếu thấy nghi ngờ thì gõ nhẹ vào tai nghe hoặc che micro iPhone để biết đang thu từ đâu.
   - Bấm lại để dừng.
3. **Nghe**, khoảng 5 phút. Mở video hoặc nhờ người nói tiếng Trung gần iPhone.
   - Bản dịch tiếng Việt phải phát vào Bose, tiếng rõ (không rè như cuộc gọi).
   - Để ý độ trễ.
4. Đang Nghe thì **khóa màn hình khoảng 2 phút**, nguồn tiếng Trung vẫn phát. Mở khóa ra:
   - Trong lúc khóa có nghe bản dịch không?
   - Nhật ký có dòng `stats: app=background` mà `sent` vẫn > 0 không?
5. **Nói**, khoảng 3 phút, Bose vẫn kết nối.
   - Nói tiếng Việt vào iPhone; bản dịch tiếng Trung phải phát ra loa iPhone, không ra Bose.
   - Xem app có tự dịch lại tiếng loa của chính nó không.
6. Không bắt buộc: đang Nghe thì tắt rồi bật Wi-Fi/4G để xem app có tự nối lại không.
7. Báo "xong" kèm cảm nhận (tiếng, độ trễ, lỗi gặp phải). Để iPhone cắm cáp để tôi chạy `run.sh log` lấy nhật ký.

Nhật ký ghi: thời gian bắt tay, lý do rớt, lỗi, đường âm thanh (loại cổng, không ghi tên thiết bị),
số khối âm thanh mỗi 10 s, độ trễ, trạng thái app. Nhật ký KHÔNG ghi câu nói, bản dịch hay key;
chữ của câu nói và bản dịch chỉ hiện trên màn hình.

## Kết quả trên iPhone 14 Pro Max, iOS 18.6.2, Bose QC Ultra Earbuds (08/12/2026)

| Câu hỏi | Kết quả |
|---|---|
| Nghe: micro iPhone thu, phát vào Bose ở chất lượng A2DP | **Được.** Đường âm thanh `in MicrophoneBuiltIn · out BluetoothA2DPOutput`; tiếng rõ, gần như không thấy trễ (người dùng nhận xét) |
| Nói: micro iPhone thu, phát ra loa ngoài khi Bose vẫn nối | **Được** (`overrideOutputAudioPort(.speaker)`). Tạm ngắt micro khi đang phát bản dịch giúp app không tự dịch lại tiếng loa của mình |
| Micro Bose (HFP) cùng loa ngoài, tức nút "Nói" của Android | **Không được.** Chọn micro HFP thì cả micro lẫn đầu ra đều là Bose; ép ra loa ngoài thì iOS đổi luôn micro về micro iPhone |
| Khóa màn hình | **Vẫn thu, gửi và phát bản dịch** (chế độ nền `audio`). Đã thấy thu được 55 s và phát bản dịch trong 15 s lúc khóa |
| Qwen 3.8 qua Ktor (engine Darwin), header Bearer | **Được.** Mở socket sau 0,34–0,84 s, sẵn sàng sau 0,45–0,94 s; từ chữ câu gốc đầu tiên tới tiếng dịch đầu tiên: trung vị khoảng 0,2 s |
| Cắm/rút Bose, bị ngắt âm thanh (thông báo, Siri) | **Tự chạy tiếp:** dựng lại AVAudioEngine khi có `AVAudioEngineConfigurationChangeNotification` |
| Keychain | **Được**, sau khi sửa (xem bên dưới) |

Chưa đo: phiên Nghe dài hơn vài phút khi khóa màn hình, nối lại khi đổi mạng, mức pin và CPU, các mô hình ONNX trên iOS.

Lỗi gặp phải; app iOS thật cần tránh:
- **Category ObjC:** thành viên khai báo trong category (`AVAudioSession.currentRoute`, `setActive`, `availableInputs`,
  `NSFileHandle.seekToEndOfFile`...) phải import riêng (`platform.AVFAudio.currentRoute`), nếu không sẽ báo "Unresolved reference".
- **Keychain:** dựng truy vấn bằng NSMutableDictionary thì `SecItemCopyMatching` trả -50 (errSecParam): giá trị true đi
  qua lớp chuyển kiểu của Kotlin không còn là CFBoolean. Phải dựng bằng `CFDictionaryCreateMutable` + `kCFBooleanTrue`.
  Lưu được mà đọc không được, và lỗi chỉ hiện trên màn hình: mọi lỗi hiện ra màn hình phải ghi cả vào nhật ký.
- **Ktor Darwin:** sau khi server đóng phiên (vd. "model repeat output happened"), `closeReason.await()` có thể không
  bao giờ xong, nên app không nối lại. Chỉ chờ có thời hạn rồi tự hủy phiên. Đã kiểm bằng server WebSocket giả
  (`PROBE_URL=ws://127.0.0.1:8765/`, cần `NSAllowsLocalNetworking`).
- **Đầu ra mặc định:** `playAndRecord` mặc định phát ra loa thoại (áp tai mới nghe). Chế độ Nghe cần
  `.defaultToSpeaker` (có tai nghe thì vẫn ra tai nghe).
- **Server từ chối key (HTTP 401/403):** dừng hẳn, không thử lại liên tục (mỗi lần mở tính vào giới hạn 10 kết nối/phút).
- **Thử mà không chạm màn hình:** mở app với biến môi trường `PROBE_AUTOSTART=LISTEN|SPEAK|BOSE_TEST`
  (`SIMCTL_CHILD_…` với simctl, `--environment-variables` với devicectl).
