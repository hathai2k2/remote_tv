# Thiết kế Mở rộng Kho mã Hồng ngoại (IR) TV & Bộ phát đa giao thức

**Ngày:** 2026-12-01  
**Dự án:** `ZazaTvRemote` (`/home/thai/StudioProjects/ZazaTvRemote`)  
**Quy mô:** Nâng cấp tính năng trọng tâm (Small-to-Medium Feature Upgrade)

---

## 1. Mục đích & Lý do (Intent & Why)
 Kho dữ liệu IR ban đầu của `ZazaTvRemote` mới dừng ở mức mẫu thử học tập (10 hãng × 2 bộ mã = 20 bộ mã, 4 giao thức cơ bản), quá ít khi đặt cạnh ứng dụng thực tế và thiếu nhiều hãng phổ biến tại Việt Nam (Casper, Coocaa, Asanzo, Skyworth, Aqua...) cũng như các dòng TV dùng chuẩn sóng Panasonic/Kaseikyo, NEC mở rộng 16-bit, Philips RC6, Sharp, JVC, RCA. Bản nâng cấp này xây dựng kho mã **riêng cho TV** thật dày từ các nguồn dữ liệu mở uy tín, bổ sung bộ mã hóa đa giao thức bằng Kotlin thuần và giao diện tìm kiếm hãng tức thì.

---

## 2. Mục tiêu, Phi mục tiêu & Ràng buộc

### Mục tiêu (Goals)
- **Kho mã TV dày & thực tế:** Đóng gói **≥ 200 hãng TV** và **≥ 600 bộ mã điều khiển TV độc lập (đã khử trùng lặp)** từ các kho mã nguồn mở cộng đồng (`probonopd/irdb`, `Flipper-IRDB`, `SmartIR` media_player, dữ liệu LIRC TV & bảng mã chassis phổ biến tại VN).
- **Mở rộng bộ phát giao thức TV (`core/ir/protocol/`):** Hỗ trợ thêm **7 chuẩn mã hóa mới** bên cạnh `NEC`, `SAMSUNG32`, `SONY_SIRC`, `RC5`, `PRONTO_HEX`:
  1. `NEC_EXT` (NEC 16-bit address / `subdevice`, phổ biến trên LG, TCL, Xiaomi, Casper, Skyworth, Hisense).
  2. `NECX` (NECx1 / NECx2 leader `4500µs`, phổ biến trên Samsung đời cũ & nhiều TV OEM).
  3. `KASEIKYO` (Panasonic / Kaseikyo 48-bit @ 37 kHz cho Panasonic, JVC/Technics biến thể).
  4. `RC6` (Philips RC6 Mode 0 @ 36 kHz có bit đảo trailer cho Smart TV Philips đời mới).
  5. `JVC` (JVC 16-bit @ 38 kHz).
  6. `SHARP` (Sharp 15-bit khung kép đảo bit @ 38 kHz).
  7. `RCA` (RCA 24-bit @ 56 kHz) & `RAW` (mảng xung micro-giây trực tiếp từ các bản thu thực tế).
- **Tìm kiếm hãng & Dò mã nhanh (`AddIrTvActivity`):**
  - Thay `Spinner` cứng bằng ô tìm kiếm hãng theo thời gian thực + dải chip chọn nhanh các hãng TV phổ biến tại Việt Nam + danh sách lọc gọn nhẹ.
  - Bổ sung nút **« Mã trước** bên cạnh **Mã tiếp »** trong `SmartMatchSession` để lùi lại ngay khi bấm quá tay trên các hãng có 20–50 bộ mã.

### Phi mục tiêu (Non-Goals)
- Không mở rộng sang điều hòa (AC), quạt, máy chiếu hay đầu thu riêng ngoài mảng TV.
- Không cần kết nối server cloud để tải mã online (toàn bộ kho mã TV hoạt động 100% offline trong APK).

### Chống mục tiêu & Ràng buộc (Anti-Goals & Constraints)
- **Tuyệt đối không** nhúng, giải mã trái phép hay vượt kiểm tra chữ ký của `liblocalirdb.so` / `libtiqiaadev.so` từ APK Zaza gốc.
- **Tương thích ngược dữ liệu đã lưu:** Giữ nguyên khả năng đọc các `SavedTvRemote` cũ trong `SharedPreferences` (các trường mới trong `IrKeySpec` đều có giá trị mặc định an toàn).
- **Không giật cục Main Thread:** Khởi tạo màn hình dò mã chỉ đọc file chỉ mục nhẹ (`tv_brands_index.json`), không giải nén toàn bộ hàng chục nghìn phím bấm cùng lúc lên RAM.

---

## 3. Các phương án kiến trúc đã cân nhắc (Approaches)

1. **Cách 1 — Chỉ mục nhẹ + Chia file JSON theo từng hãng (Đã chọn):**
   - Tách `assets/ir/tv_brands_index.json` (~20–35 KB chứa `brandId`, `brandName`, `aliases`, `codeSetCount`, `popularRank`) và `assets/ir/brands/<brandId>.json` cho từng hãng.
   - *Ưu điểm:* Tốc độ mở màn hình và lọc tìm kiếm tức thì (< 5 ms), RAM cực thấp, dữ liệu JSON dễ đọc trực tiếp trong Android Studio cho mục đích học tập, không tốn bước copy DB lúc khởi chạy.
   - *Nhược điểm:* Sinh nhiều file JSON nhỏ trong `assets/ir/brands/` (được tự động hóa hoàn toàn bằng script biên dịch dữ liệu).
2. **Cách 2 — Đóng gói SQLite `assets/ir_tv.db`:**
   - Truy vấn SQL nhanh nhưng phải copy file `.db` ra bộ nhớ trong lần đầu mở app, quản lý version DB và khó đọc trực tiếp mã hồng ngoại bằng mắt thường.
3. **Cách 3 — Một file `ir_tv_brands.json` nguyên khối duy nhất:**
   - Ít thay đổi cấu trúc thư mục nhưng parse 4–6 MB JSON lồng nhau gây tốn bộ nhớ và trễ khi mở màn hình.

---

## 4. Thiết kế chi tiết các thành phần đã chốt

### 4.1. Cấu trúc dữ liệu & Tương thích ngược (`domain/model/RemoteModels.kt`)
- Mở rộng `IrProtocolType`:
  `NEC`, `NEC_EXT`, `NECX`, `SAMSUNG32`, `SONY_SIRC`, `RC5`, `RC6`, `KASEIKYO`, `JVC`, `SHARP`, `RCA`, `PRONTO_HEX`, `RAW`.
- Mở rộng `IrKeySpec`:
  ```kotlin
  data class IrKeySpec(
      val protocol: IrProtocolType,
      val address: Int = 0,
      val subdevice: Int = -1,
      val command: Int = 0,
      val bitCount: Int = 32,
      val oemId: Int = 0x2002,
      val frequencyHz: Int = 38000,
      val prontoHex: String? = null,
      val rawPattern: List<Int>? = null
  )
  ```

### 4.2. Pipeline biên dịch kho mã TV mở (`scripts/compile_tv_irdb.py`)
- Script Python chạy offline để chuẩn hóa tên phím từ `probonopd/irdb` (CSV), `Flipper-IRDB` (`TVs/**/*.ir`), và `SmartIR` (JSON TV) sang `TvKey` chuẩn của ứng dụng (`POWER`, `MUTE`, `VOL_UP`, `VOL_DOWN`, `CH_UP`, `CH_DOWN`, `SOURCE`, `DPAD_*`, `BACK`, `HOME`, `MENU`, `EXIT`, `NUM_0`..`NUM_9`).
- Tự động:
  - Loại bỏ các bộ mã không có tối thiểu phím `POWER` hoặc cặp phím âm lượng.
  - Khử trùng lặp (deduplicate) các bộ mã có cùng `(protocol, address, subdevice, powerCommand, volUpCommand)` trong cùng một hãng.
  - Sắp xếp các bộ mã đầy đủ nhiều phím nhất lên đầu mỗi hãng để tăng xác suất trúng ngay từ bộ mã 1–3 khi dò Smart Match.
  - Bổ sung alias tìm kiếm & nhóm hãng phổ biến tại Việt Nam (Samsung, LG, Sony, TCL, Casper, Panasonic, Sony, Philips, Xiaomi, Coocaa, Sharp, Toshiba, Skyworth, Hisense, Asanzo, Aqua...).
  - Xuất `app/src/main/assets/ir/tv_brands_index.json` và `app/src/main/assets/ir/brands/<brandId>.json`, đồng thời xóa file mẫu cũ `assets/ir_tv_brands.json`.

### 4.3. Repository & Tìm kiếm hãng (`core/ir/database/`)
- `IrTvBrandSummary(brandId, brandName, aliases, codeSetCount, popularRank)` cho danh sách & tìm kiếm nhanh.
- `IrBrandRepository`:
  - `getBrandSummaries(): List<IrTvBrandSummary>` (sắp xếp các hãng phổ biến lên đầu, sau đó theo bảng chữ cái A–Z).
  - `searchBrands(query: String): List<IrTvBrandSummary>` (bỏ dấu tiếng Việt, không phân biệt hoa thường, khớp `brandName` hoặc `aliases`, ưu tiên khớp tiền tố).
  - `getBrandById(brandId: String): IrTvBrand?` (nạp lười từ `ir/brands/<brandId>.json` và lưu cache nhẹ trong bộ nhớ).
- `SmartMatchSession`:
  - Bổ sung `previousCandidate(): Boolean` để lùi về bộ mã trước đó (hỗ trợ vòng lặp hai chiều) và giữ nguyên trạng thái toggle bit cho cả `RC5` lẫn `RC6`.

### 4.4. Giao diện Dò mã IR mới (`AddIrTvActivity` & `activity_add_ir_tv.xml`)
- Khu vực chọn hãng mới:
  - Ô nhập tìm kiếm nhanh (`etSearchBrand`) kèm hiển thị tổng số hãng/bộ mã đang khớp.
  - Hàng chip chọn nhanh các hãng TV phổ biến (Samsung, LG, Sony, TCL, Casper, Panasonic, Xiaomi, Philips, Sharp, Toshiba).
  - Nút/khung hiển thị hãng đang chọn mở BottomSheet danh sách đầy đủ hàng trăm hãng (hoặc lọc trực tiếp ngay khi gõ) bằng `RecyclerView` mượt mà.
- Khu vực thử mã Smart Match:
  - Hiển thị rõ `"Bộ mã X / N • < nhãn giao thức & số phím hỗ trợ >"`.
  - Bổ sung thêm các phím thử nhanh (`Nguồn`, `Vol +`, `Vol -`, `Mute`) và cặp nút điều hướng **« Mã trước** / **Mã tiếp »** trước khi bấm **TV nhận • Lưu**.

---

## 5. Phần để dành cho bước lập kế hoạch & cài đặt (Left to Builder)
- Chi tiết thông số chu kỳ xung (microseconds) chính xác của từng bộ encoder (`KaseikyoEncoder`, `Rc6Encoder`, `SharpEncoder`, `JvcEncoder`, `RcaEncoder`, `NecEncoder` mở rộng) sẽ được kiểm thử đơn vị (TDD) từng giao thức.
- Tinh chỉnh bảng từ điển ánh xạ tên nút bấm tiếng Anh đa dạng trong kho mở (ví dụ `PWR`, `Power_toggle`, `KEY_POWER`, `Vol+`, `Volume_up`, `Input`, `TV/AV`) về 26 giá trị `TvKey`.
