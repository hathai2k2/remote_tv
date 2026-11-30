# Thiết kế Project Học tập: ZazaTvRemote (Điều khiển TV qua Hồng ngoại IR & Wi-Fi)

## 1. Mục đích & Lý do
Dự án này được thiết kế dựa trên kết quả dịch ngược kiến trúc của [zaza-remote-5-4-5.apk](file:///media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/Documents/new_app/zaza-remote-5-4-5.apk) (`com.tiqiaa.remote`), nhằm xây dựng một project Android Studio sạch, dễ đọc, biên dịch chuẩn bằng Gradle để phục vụ mục đích học tập hai cơ chế điều khiển TV thực tế trên Android:

1. **Điều khiển TV qua mắt hồng ngoại nội bộ (Built-in IR Blaster)** bằng API hệ thống `ConsumerIrManager` và các bộ mã hóa giao thức xung hồng ngoại viết thuần bằng Kotlin.
2. **Điều khiển Smart TV qua mạng nội bộ (Wi-Fi / LAN)** bằng cơ chế quét đa hướng **SSDP Multicast (`239.255.255.250:1900`)** và giao thức điều khiển qua WebSocket / HTTP REST / SOAP theo từng hãng TV.

> [!IMPORTANT]
> Trong APK gốc, các thư viện C/C++ độc quyền (`liblocalirdb.so`, `libtiqiaadev.so`) khóa chặt chữ ký số của nhà phát hành và che giấu thuật toán bên trong mã máy. Việc viết lại toàn bộ tầng mã hóa xung IR và giao thức mạng Wi-Fi bằng Kotlin thuần giúp mã nguồn minh bạch 100%, biên dịch độc lập và đọc hiểu được từng bit xung cũng như từng gói tin mạng.

---

## 2. Mục tiêu, Phi mục tiêu & Điều tránh tuyệt đối

### Mục tiêu (Goals)
- **Kiến trúc `TvTransport` hợp nhất**: Dùng chung bộ phím chuẩn `TvKey` (`POWER`, `SOURCE`, `MUTE`, `VOL_UP`, `VOL_DOWN`, `CH_UP`, `CH_DOWN`, `DPAD_UP/DOWN/LEFT/RIGHT/CENTER`, `BACK`, `HOME`, `MENU`, `NUM_0..NUM_9`) cho cả điều khiển IR lẫn Wi-Fi.
- **Nhánh IR TV (Phần cứng thật)**:
  - Kiểm tra phần cứng thực tế qua `ConsumerIrManager.hasIrEmitter()` và dải tần số `getCarrierFrequencies()`.
  - Cài đặt thuần Kotlin các bộ mã hóa giao thức IR TV phổ biến nhất:
    - **NEC (32-bit, 38 kHz)**: LG, Xiaomi, TCL, Hisense, Toshiba và phần lớn Android TV Box.
    - **Samsung32 (32-bit, 38 kHz)**: TV Samsung hồng ngoại.
    - **Sony SIRC (12-bit / 15-bit / 20-bit, 40 kHz)**: TV Sony Bravia.
    - **Philips RC5 (14-bit Manchester bi-phase, 36 kHz)**: TV Philips (có đảo toggle-bit mỗi lần nhấn phím).
    - **Pronto Hex Decoder**: Giải mã chuỗi Pronto Hex (`0000 006D ...`) sang tần số sóng mang Hz và mảng xung micro-giây để thử nghiệm mã tùy chỉnh bất kỳ.
  - Kho dữ liệu mẫu (`assets/ir_tv_brands.json`) gồm nhiều bộ mã cho các hãng TV lớn + luồng **Dò mã từng bước (Smart Match)** tương tự `irdbGetTestKeys` của ZaZa Remote (bấm thử `POWER` / `VOL_UP` / `MUTE` -> xác nhận TV phản hồi -> lưu Remote).
- **Nhánh Wi-Fi Smart TV (Mạng LAN thật)**:
  - Quét thiết bị thật trong mạng LAN bằng `WifiManager.MulticastLock` + UDP **SSDP `M-SEARCH` (`239.255.255.250:1900`)**, tải và phân tích file XML mô tả thiết bị (`LOCATION` header) để nhận diện hãng, model và giao thức điều khiển; kèm tùy chọn nhập IP thủ công khi router bật AP Isolation.
  - Cài đặt 4 driver điều khiển mạng thực tế qua `OkHttp`:
    - **Samsung Tizen Smart TV**: WebSocket `ws://<ip>:8001/api/v2/channels/samsung.remote.control?name=...` và `wss://<ip>:8002/...` (chấp nhận self-signed TLS nội bộ trên cổng 8002, lưu lại `token` sau khi người dùng bấm *Allow* trên TV).
    - **LG webOS TV**: Giao thức SSAP qua WebSocket `ws://<ip>:3000` (`register` handshake lưu `client-key`, mở socket phím `getPointerInputSocket` cho cụm điều hướng/số/kênh và gửi URI `ssap://...` cho âm lượng/nguồn).
    - **Roku TV**: Giao thức ECP qua HTTP `POST http://<ip>:8060/keypress/<Key>`.
    - **Generic DLNA / UPnP TV**: Gửi SOAP Action tới dịch vụ `RenderingControl` (`GetVolume`, `SetVolume`, `SetMute`) đọc từ XML thiết bị.
- **Lưu trữ cục bộ**: Lưu danh sách Remote IR & Wi-Fi đã ghép đôi (cùng IP, giao thức, `token`/`client-key`) dưới dạng JSON trong `SharedPreferences`.

### Phi mục tiêu (Non-Goals)
- Không làm Mock TV Server hay vẽ mô phỏng sóng IR giả lập (theo **Cách 2**: thuần giao tiếp phần cứng và mạng thực tế).
- Không bao gồm điều hòa, quạt, ổ cắm thông minh, phụ kiện phát IR rời (USB/Audio/BLE), quảng cáo hay tài khoản.

### Điều tránh tuyệt đối (Anti-Goals)
- Không nhúng hay can thiệp vào các thư viện `.so` độc quyền của APK gốc.
- Không trả về trạng thái "thành công giả": khi điện thoại không có cổng IR hoặc TV từ chối kết nối/chưa cấp quyền ghép đôi, ứng dụng hiển thị rõ mã lỗi kỹ thuật thực tế trên thanh chẩn đoán để phục vụ học tập.

---

## 3. Các hướng tiếp cận đã cân nhắc
1. **Cách 1 — `TvTransport` hợp nhất kèm Mock TV & IR Waveform Visualizer**: Thuận tiện khi chạy thử trên máy ảo, nhưng thêm ~20% code mô phỏng ngoài phạm vi giao tiếp thiết bị thật.
2. **Cách 2 (Đã chọn) — Thuần điều khiển phần cứng & mạng thật với `TvTransport` hợp nhất**: Code gọn, sạch, đi thẳng vào `ConsumerIrManager` và các giao thức mạng LAN/WebSocket/HTTP thực tế của Smart TV.
3. **Cách 3 — Tách rời hoàn toàn 2 module `ir-tv` và `wifi-tv`**: Giống cấu trúc lịch sử của ZaZa Remote nhưng lặp lại giao diện bàn phím điều khiển TV.

---

## 4. Kiến trúc tổng thể & Luồng dữ liệu

```mermaid
flowchart TD
    UI["RemoteControlActivity (Bàn phím TV + Thanh chẩn đoán kỹ thuật)"]
    REPO["SavedRemoteRepository (JSON SharedPreferences)"]
    TRANS["TvTransport (Interface điều khiển chung)"]

    subgraph IR["Nhánh Hồng ngoại (core.ir)"]
        ENC["IrProtocolEncoder (NEC / Samsung32 / Sony SIRC / RC5 / ProntoHex)"]
        CIR["IrHardwareTransmitter (Android ConsumerIrManager)"]
        IRDB["IrBrandRepository (assets/ir_tv_brands.json + Smart Match)"]
    end

    subgraph WIFI["Nhánh Mạng nội bộ (core.wifi)"]
        SSDP["SsdpDiscoveryScanner (UDP 239.255.255.250:1900 + UPnP XML)"]
        TIZEN["SamsungTizenDriver (WS :8001 / WSS :8002 + Token)"]
        WEBOS["LgWebOsDriver (WS :3000 SSAP + PointerSocket)"]
        ROKU["RokuEcpDriver (HTTP POST :8060/keypress)"]
        DLNA["DlnaUpnpDriver (SOAP RenderingControl)"]
    end

    UI --> TRANS
    UI --> REPO
    IRDB --> REPO
    SSDP --> REPO
    TRANS --> ENC --> CIR
    TRANS --> TIZEN
    TRANS --> WEBOS
    TRANS --> ROKU
    TRANS --> DLNA
```

### Cấu trúc màn hình (`com.study.zazatvremote.ui`)
1. **`MainActivity`**: Hiển thị trạng thái phần cứng IR (`hasIrEmitter`) & kết nối Wi-Fi hiện tại, danh sách các TV đã lưu (nhãn `IR` hoặc `Wi-Fi`), nút thêm **TV Hồng ngoại (IR)** và **TV Wi-Fi (Quét LAN)**.
2. **`AddIrTvActivity`**: Chọn hãng TV -> màn hình **Smart Match** thử từng bộ mã (`POWER`, `VOL_UP`, `MUTE`) để chốt bộ mã khớp với TV thật, kèm mục nhập thử chuỗi **Pronto Hex** tùy chỉnh.
3. **`AddWifiTvActivity`**: Nút quét mạng LAN bằng SSDP theo thời gian thực + hộp thoại thêm thủ công bằng địa chỉ IP và loại giao thức TV.
4. **`RemoteControlActivity`**: Bàn phím điều khiển TV đầy đủ (Nguồn, Nguồn vào, Tắt tiếng, D-Pad 5 chiều, Back, Home, Menu, Vol +/-, Ch +/-, hộp phím số 0–9) + thanh log kỹ thuật trực tiếp ở cuối màn hình hiển thị đúng khung xung/gói tin vừa truyền đi.

---

## 5. Ràng buộc kỹ thuật & Các lựa chọn mặc định
- **Vị trí khởi tạo**: `/home/thai/StudioProjects/ZazaTvRemote` (khi tạo repo sẽ lưu kèm bản thiết kế này tại `docs/superpowers/specs/2026-11-30-zaza-tv-remote-design.md`).
- **Toolchain đồng bộ với [house-control-android](file:///home/thai/StudioProjects/house-control-android/app/build.gradle.kts)**:
  - Gradle `9.4.1`, AGP `9.2.1`, Kotlin `2.4.0`, `compileSdk 37`, `targetSdk 37`, `minSdk 24`, Java `11`.
  - UI: XML `ViewBinding` + Material 3; Network: `OkHttp 4.12.0` + `kotlinx-coroutines-android`.
- **Manifest Permissions**: `TRANSMIT_IR` (`android.hardware.consumerir` đặt `required="false"` để cài được trên cả máy không có mắt IR), `INTERNET`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `ACCESS_NETWORK_STATE`, `VIBRATE`, và `usesCleartextTraffic="true"` cho giao thức LAN nội bộ.
- **Kiểm thử tự động (Unit Tests)**: Bộ JUnit4 kiểm tra chính xác độ dài xung và bit-order của `NecEncoder`, `Samsung32Encoder`, `SonySircEncoder`, `Rc5Encoder`, `ProntoHexDecoder`, bộ đọc header `SsdpDiscoveryScanner` và hàm dựng gói tin của các driver Wi-Fi.
