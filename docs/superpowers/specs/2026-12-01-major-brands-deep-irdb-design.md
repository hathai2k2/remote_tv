# Thiết kế Chuyên sâu Kho mã IR cho Các Hãng TV Lớn & Tìm kiếm Model Remote

**Ngày:** 2026-12-01  
**Dự án:** `ZazaTvRemote` (`/home/thai/StudioProjects/ZazaTvRemote`)  
**Quy mô:** Nâng cấp mở rộng chuyên sâu (Small Feature Upgrade)

---

## 1. Mục đích & Lý do
Người dùng cần kho mã hồng ngoại **dày và sát thực tế hơn nữa cho các thương hiệu TV lớn** (Samsung, LG, Sony, TCL, Panasonic, Philips, Sharp, Toshiba, Casper, Hisense, Skyworth, Coocaa, Xiaomi, JVC, Hitachi, Sanyo, Haier/Aqua, Changhong, Konka, Vizio, Asanzo...). Bản trước mới dừng ở 601 bộ mã do chưa nạp kho chính thức `flipperdevices/irdb` (3.051 hồ sơ TV) và gộp trùng chỉ theo 3 phím `(Nguồn, Vol+, Kênh+)`, vô tình loại bỏ hàng trăm đời remote khác mã `Home`, `Source`, `Menu`, `Back`, `OK`.

## 2. Mục tiêu, Phi mục tiêu & Ràng buộc
- **Mục tiêu:**
  - Nạp thêm kho chính thức **`flipperdevices/irdb`** (`database/categories/TVs`, MIT) và **`irplus-codes`** (TV XML), nâng tổng kho lên **≥ 1.500 bộ mã TV thực tế**, trong đó nhóm ~35–40 hãng TV lớn đạt chiều sâu **từ hàng chục đến >100 bộ mã/hãng**.
  - Bổ sung chuẩn sóng **`NEC42` / `NEC42_EXT` (42-bit @ 38 kHz -> 88 xung)** (hơn 3.700 tín hiệu Sanyo/Hitachi/Aiwa/Pioneer), hỗ trợ từ lệnh 16-bit của `NEC_EXT`, bit mở rộng **`RC5X`** (`s2 = 0`), và hậu tố nút học lệnh `_r`.
  - Khử trùng theo **toàn bộ 26 phím** cho các hãng TV lớn, nhưng **sắp xếp phân tầng thông minh**: đưa nhóm đại diện khác mã `(Nguồn, Vol+)` lên đầu danh sách để bấm dò mù nhanh trúng nhất, xếp các biến thể đời máy/phím phụ (`BN59-...`, `AKB...`, `RM-ED...`, `Viera...`) kế tiếp.
  - Thêm hộp **Chọn / Tìm nhanh Model Remote trong hãng** trên `AddIrTvActivity` và `SmartMatchSession.jumpTo(index)` để gõ mã điều khiển/model nhảy thẳng tới bộ mã mong muốn bằng 1 chạm.
- **Phi mục tiêu & Ràng buộc:** Không nhúng thư viện `.so` gốc của Zaza; giữ nguyên kiến trúc chia mảnh `assets/ir/` và tương thích ngược `SavedTvRemote` cũ.

## 3. Các phương án đã cân nhắc (Approaches)
1. **Cách 1 (Đã chọn):** Giữ đủ biến thể 26 phím cho ~40 hãng TV lớn (trần tới 120 bộ/hãng) + sắp xếp ưu tiên khác mã Nguồn lên đầu + thêm hộp tìm/chọn nhanh mã Model trong hãng; vẫn giữ các hãng nhỏ gọn nhẹ ở dưới.
2. **Cách 2:** Xóa hẳn ~230 hãng nhỏ, chỉ giữ ~40 hãng lớn — gọn danh sách nhưng mất khả năng cứu cánh khi gặp TV hãng lạ.
3. **Cách 3:** Chỉ bơm thêm dữ liệu mà không thêm hộp chọn model — phải bấm *"Mã tiếp"* hàng chục/trăm lần khi tìm đúng đời máy.

## 4. Chi tiết kỹ thuật chốt triển khai
- **`RemoteModels.kt` & `NecEncoder.kt` & `IrTvTransport.kt`:** Thêm `IrProtocolType.NEC42` và `IrProtocolType.NEC42_EXT` (`NecEncoder.encode42(address, command, extended = false)` phát 88 xung @ 38 kHz); hỗ trợ `command > 0xFF` (16-bit command) trên `NEC_EXT`.
- **`scripts/compile_tv_irdb.py`:** Nạp `flipper-official-irdb/database/categories/TVs`, `irplus-codes` (file TV), chuẩn hóa hậu tố `_r`, giải mã `RC5X` (`cmd | 0x40`) và `NEC42`/`NEC42ext`. Áp dụng chữ ký 26 phím + trần `120` bộ mã cho ~40 hãng TV lớn (các hãng phụ giữ chữ ký rút gọn & trần `15` bộ mã để APK gọn nhẹ), sắp xếp các họ sóng `(POWER, VOL_UP)` khác nhau lên đầu mỗi hãng.
- **`SmartMatchSession.kt` & `AddIrTvActivity.kt`:** Bổ sung `SmartMatchSession.jumpTo(index: Int)` và nút/tiêu đề bộ mã bấm mở `BottomSheetDialog` tìm kiếm trong danh sách `codeSets` của hãng hiện tại (hiển thị `#X • <tên model/remote> • <giao thức> • <số phím>`).
