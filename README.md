# ZazaTvRemote (Project Học tập Android IR & Wi-Fi TV)

Project Android Studio sạch được thiết kế từ việc phân tích kiến trúc của `zaza-remote-5-4-5.apk` (`com.tiqiaa.remote`), tập trung vào hai cơ chế điều khiển TV thực tế:

1. **Điều khiển TV qua mắt hồng ngoại nội bộ (`ConsumerIrManager`)**:
   - Đối chiếu với `com.icontrol.dev.KitkatIRDevice` & `com.tiqiaa.local.LocalIrDb` trong APK gốc, viết lại minh bạch 100% bằng Kotlin thuần tại `core/ir/`:
     - `NecEncoder` (38 kHz, 32-bit LSB-first — LG, TCL, Xiaomi, Toshiba, Hisense...)
     - `Samsung32Encoder` (38 kHz, 32-bit LSB-first — Samsung TV)
     - `SonySircEncoder` (40 kHz, 12/15/20-bit lặp 3 khung — Sony Bravia)
     - `Rc5Encoder` (36 kHz, 14-bit Manchester bi-phase có đảo toggle-bit — Philips TV)
     - `ProntoHexDecoder` (giải mã chuỗi `0000 <freq> ...` tùy chỉnh)
   - Kho mã 10 hãng TV (`app/src/main/assets/ir_tv_brands.json`) và luồng dò mã từng bước `SmartMatchSession`.

2. **Điều khiển Smart TV qua mạng nội bộ Wi-Fi LAN (`core/wifi/`)**:
   - Quét đa hướng UDP **SSDP `M-SEARCH` (`239.255.255.250:1900`)** với `WifiManager.MulticastLock` + phân tích XML mô tả thiết bị UPnP (`UpnpDeviceXmlParser` chống XXE).
   - 4 driver điều khiển thực tế qua `OkHttp`:
     - `SamsungTizenDriver`: WebSocket `wss://<ip>:8002/api/v2/channels/samsung.remote.control` (lưu `token` sau khi bấm *Allow* trên TV).
     - `LgWebOsDriver`: SSAP WebSocket `ws://<ip>:3000` (lưu `client-key` + `PointerInputSocket`).
     - `RokuEcpDriver`: HTTP `POST http://<ip>:8060/keypress/<Key>`.
     - `DlnaUpnpDriver`: SOAP `RenderingControl:1` (`GetVolume`, `SetVolume`, `SetMute`).

## Lệnh Build & Kiểm thử

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

File APK xuất ra tại: `app/build/outputs/apk/debug/app-debug.apk`.
