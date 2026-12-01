# Deep Major-Brand TV IRDB & Model Picker Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Mở rộng chuyên sâu kho mã IR cho ~40 hãng TV lớn lên ≥ 1.500 bộ mã từ kho chính thức `flipperdevices/irdb` + `irplus-codes`, bổ sung chuẩn sóng `NEC42` / `NEC42_EXT` & `RC5X`, sắp xếp 2 tầng thông minh và thêm hộp tìm/nhảy nhanh theo mã Model Remote trong từng hãng.

**Architecture:** Nâng cấp `NecEncoder` hỗ trợ khung 42-bit (`NEC42`, `NEC42_EXT` trên `Long` 64-bit) và từ lệnh 16-bit trên `NEC_EXT`. Mở rộng `scripts/compile_tv_irdb.py` nạp kho `flipperdevices/irdb` (3.051 hồ sơ TV), khử trùng toàn bộ 26 phím cho ~40 hãng TV lớn (trần 120 bộ/hãng) và phân tầng ưu tiên các họ sóng `(POWER, VOL_UP)` khác nhau lên đầu danh sách. Bổ sung `SmartMatchSession.jumpTo` / `searchCandidates` và `BottomSheetDialog` chọn nhanh model trong hãng trên `AddIrTvActivity`.

**Tech Stack:** Kotlin 2.4, Android SDK 24–37, Material 3 (`BottomSheetDialog`, `ListAdapter`), Gson, JUnit 4, Python 3.

**Spec:** `docs/superpowers/specs/2026-12-01-major-brands-deep-irdb-design.md`

## Global Constraints

- Không nhúng hay can thiệp các thư viện `.so` khóa chữ ký từ APK Zaza gốc.
- Giữ nguyên kiến trúc chia mảnh `assets/ir/tv_brands_index.json` + `assets/ir/brands/<brandId>.json` và tương thích ngược `SavedTvRemote` cũ.
- Kho mã sau biên dịch phải đạt **≥ 1.500 bộ mã TV**, trong đó các hãng chủ lực đạt chiều sâu lớn (`Samsung ≥ 40`, `Sony ≥ 40`, `LG ≥ 30`, `Panasonic ≥ 30`, `Philips ≥ 40`).
- Mọi mảng xung phát ra phải có số phần tử chẵn và toàn bộ giá trị `> 0`.
- Đặt `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2` khi gọi `./gradlew`.

## Review Focus

1. **Tràn số 32-bit `Int` khi dịch bit khung 42-bit của `NEC42` / `NEC42_EXT`**: Trong Kotlin, `Int shl 34` bị cắt modulo 32 thành `shl 2`; bắt buộc dùng `Long` (`0x1FFFL`, `0x3FFFFFFL`, `1L`, `shl 13/26/34`) xuyên suốt `NecEncoder.encode42` -> kiểm thử bit thứ 34..41 tại **Task 1**.
2. **Mất bit mở rộng `s2 = 0` trên giao thức `RC5X` từ Flipper**: Flipper lưu `RC5X` với `command` `0..63`, phải bật bit `0x40` (`(c0 & 0x3F) | 0x40`) để `Rc5Encoder` phát `s2 = 0` đúng chuẩn -> kiểm thử tại **Task 2 & Task 3**.
3. **Hàng chục bộ mã cùng xung `POWER` đứng dồn ở đầu hãng lớn làm chậm dò mù**: Bắt buộc sắp xếp **Tầng 1** (mỗi họ `(POWER, VOL_UP)` khác nhau cử 1 bộ mã nhiều phím nhất lên đầu) trước **Tầng 2** (các biến thể đời máy khác phím `HOME`/`MENU`/`SOURCE`) -> kiểm thử tính phân biệt `POWER`/`VOL_UP` của các phần tử đầu hãng Samsung/LG tại **Task 3**.
4. **`SmartMatchSession.jumpTo(index)` nhận chỉ số âm hoặc vượt `totalCandidates`**: Phải trả `false` an toàn và giữ nguyên `currentIndex`, không ném ngoại lệ -> kiểm thử tại **Task 3**.
5. **Tìm mã điều khiển viết liền, cách khoảng hoặc thiếu dấu gạch nối (`"bn59 01175"`, `"rmed047"`)**: `searchCandidates(query)` phải so khớp cả chuỗi thường lẫn chuỗi chỉ giữ `[a-z0-9]` để khớp `"BN59-01175N"` hay `"RM-ED047"` -> kiểm thử tại **Task 3**.

---

### Task 1: `NEC42` / `NEC42_EXT` (42-bit) & 16-bit `NEC_EXT` Command Encoders

**Files:**
- Modify: `app/src/main/java/com/study/zazatvremote/domain/model/RemoteModels.kt`
- Modify: `app/src/main/java/com/study/zazatvremote/core/ir/protocol/NecEncoder.kt`
- Modify: `app/src/main/java/com/study/zazatvremote/core/ir/IrTvTransport.kt`
- Test: `app/src/test/java/com/study/zazatvremote/core/ir/IrEncodersTest.kt`

**Interfaces:**
- Produces:
  - `IrProtocolType.NEC42("NEC 42-bit (38 kHz)")` và `IrProtocolType.NEC42_EXT("NEC 42-bit Ext (38 kHz)")`
  - `NecEncoder.encode42(address: Int, command: Int, extended: Boolean = false): IrSignal` (38 kHz, leader `9000/4500`, 42 bits LSB-first trên `Long`, stop `560/40000` -> `88` xung)
  - `NecEncoder.encode`: khi `command > 0xFF` giữ nguyên từ 16-bit `command and 0xFFFF` (phục vụ `NECext` 16-bit command thực thụ), khi `command in 0..0xFF` vẫn ghép `cmd or (~cmd shl 8)`.

- [ ] **Step 1: Viết unit test đang fail trong `IrEncodersTest.kt`**

Thêm `nec42And16BitNecExtCommand_encodeAll42BitsOnLongWithoutOverflow()`:
- Kiểm tra `NecEncoder.encode42(address = 0x011F, command = 0x16, extended = false)` trả `frequencyHz == 38000`, `patternMicros.size == 88`, và kiểm tra bit 34 (`(~0x16) & 1 == 1` -> space ở xung `2 + 34*2 + 1 = 71` bằng `1690`) cùng bit 35 (`((~0x16) >> 1) & 1 == 0` -> space ở xung `73` bằng `560`) để chứng minh không bị tràn 32-bit.
- Kiểm tra `NecEncoder.encode42(address = 0x02A551F, command = 0x9966, extended = true)` có `size == 88`.
- Kiểm tra `IrTvTransport.transmitSpec` gửi thành công `IrProtocolType.NEC42` và `IrProtocolType.NEC42_EXT`.

- [ ] **Step 2: Chạy test xác nhận RED**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest --console=plain`
Expected: FAIL do thiếu `NEC42`, `NEC42_EXT`, `encode42`.

- [ ] **Step 3: Cài đặt `RemoteModels.kt`, `NecEncoder.kt`, `IrTvTransport.kt`**

- Trong `NecEncoder.encode42`:
  - `extended == false`: `val addr13 = address.toLong() and 0x1FFFL`, `val invAddr13 = addr13.inv() and 0x1FFFL`, `val cmd8 = command.toLong() and 0xFFL`, `val invCmd8 = cmd8.inv() and 0xFFL`, `frame42 = addr13 or (invAddr13 shl 13) or (cmd8 shl 26) or (invCmd8 shl 34)`.
  - `extended == true`: `frame42 = (address.toLong() and 0x3FFFFFFL) or ((command.toLong() and 0xFFFFL) shl 26)`.

- [ ] **Step 4: Chạy test xác nhận GREEN & Commit**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest --console=plain`
Expected: `BUILD SUCCESSFUL`

```bash
git add app/src/main/java/com/study/zazatvremote/domain/model/RemoteModels.kt \
        app/src/main/java/com/study/zazatvremote/core/ir/protocol/NecEncoder.kt \
        app/src/main/java/com/study/zazatvremote/core/ir/IrTvTransport.kt \
        app/src/test/java/com/study/zazatvremote/core/ir/IrEncodersTest.kt
git commit -m "feat(ir): add NEC42/NEC42ext 42-bit encoders and 16-bit NECext command support"
```

---

### Task 2: Deep Major-Brand TV IRDB Compiler (`≥ 1,500` Code Sets, 2-Tier Ordering)

**Files:**
- Modify: `scripts/compile_tv_irdb.py`
- Modify: `app/src/main/assets/ir/tv_brands_index.json` & `app/src/main/assets/ir/brands/*.json`

- [ ] **Step 1: Nâng cấp `scripts/compile_tv_irdb.py`**

1. Nạp thêm `src_dir / "flipper-official-irdb" / "database" / "categories" / "TVs"` (ưu tiên cao `weight = 80`) và các file TV hợp lệ trong `src_dir / "irplus-codes" / "codes"` (`HITACHI/RC-49141 (TV).xml`, `LG/AKB74915318.xml`).
2. Trong `map_key_name`: cắt hậu tố `_r` ở cuối (`re.sub(r"_r$", "", s)`), thêm ánh xạ `--` / `tv_list` / `guide` hợp lý nếu khớp, giữ nguyên lọc chặt các phím PIP/Power-Off rời.
3. Trong `map_flipper_signal`:
   - `proto == "RC5X"` -> `{"protocol": "RC5", "address": b0 & 0x1F, "command": (c0 & 0x3F) | 0x40}`.
   - `proto == "NEC42"` -> `addr13 = (b0 | (b1 << 8)) & 0x1FFF`, trả `{"protocol": "NEC42", "address": addr13, "command": c0 & 0xFF}`.
   - `proto == "NEC42ext"` -> `addr26 = (b0 | (b1 << 8) | (b2 << 16) | (b3 << 24)) & 0x3FFFFFF`, `cmd16 = (c0 | (c1 << 8)) & 0xFFFF`, trả `{"protocol": "NEC42_EXT", "address": addr26, "command": cmd16}`.
   - `proto == "NECext"`: nếu `c1 != 0 and (c0 ^ c1) != 0xFF`, truyền `command = c0 | (c1 << 8)` để giữ trọn 16-bit command.
4. Định nghĩa tập `MAJOR_TV_BRANDS` (~40 hãng lớn toàn cầu & VN):
   - Khử trùng bằng chữ ký **đầy đủ 26 phím** `full_keymap_signature(keys)` với trần `MAX_MAJOR_CODESETS = 120` (các hãng nhỏ giữ chữ ký rút gọn & trần `12`).
   - **Sắp xếp 2 tầng (Two-Tier Smart Match Sort):** Nhóm theo `power_vol_signature(keys)`; lấy đại diện nhiều phím nhất của mỗi nhóm đưa vào **Tier 1** (sắp giảm dần theo số phím & trọng số nguồn), phần biến thể đời máy còn lại đưa vào **Tier 2** (sắp giảm dần theo số phím) rồi nối `Tier 1 + Tier 2`.

- [ ] **Step 2: Chạy biên dịch & kiểm chứng toàn vẹn dữ liệu**

Run: `python3 scripts/compile_tv_irdb.py && python3 scripts/compile_tv_irdb.py --verify-only`
Expected: `VERIFY OK` với `Total codeSets >= 1500`, `Samsung >= 40`, `Sony >= 40`, `LG >= 30`, `Panasonic >= 30`, `Philips >= 40`.

- [ ] **Step 3: Commit Task 2**

```bash
git add scripts/compile_tv_irdb.py app/src/main/assets/ir/
git commit -m "feat(irdb): expand major TV brands to 1500+ code sets with 2-tier smart ordering"
```

---

### Task 3: `SmartMatchSession` Model Search/Jump & In-Brand Model Picker UI (`AddIrTvActivity`)

**Files:**
- Modify: `app/src/main/java/com/study/zazatvremote/core/ir/database/SmartMatchSession.kt`
- Create: `app/src/main/java/com/study/zazatvremote/ui/ir/IrCodeSetAdapter.kt`
- Modify: `app/src/main/res/layout/activity_add_ir_tv.xml`
- Modify: `app/src/main/java/com/study/zazatvremote/ui/ir/AddIrTvActivity.kt`
- Test: `app/src/test/java/com/study/zazatvremote/core/ir/SmartMatchSessionTest.kt`

**Interfaces:**
- Produces on `SmartMatchSession`:
  - `data class IndexedCodeSet(val index: Int, val codeSet: IrCodeSet)`
  - `fun jumpTo(index: Int): Boolean` (trả `true` và cập nhật `currentIndex` nếu `index in 0 until totalCandidates`, ngược lại trả `false`)
  - `fun searchCandidates(query: String): List<IndexedCodeSet>` (lọc không dấu + so khớp chuỗi chữ-số liền nhau cho mã model như `"bn59 01175"`, `"akb750"`, `"rmed047"`)

- [ ] **Step 1: Viết các unit test đang fail trong `SmartMatchSessionTest.kt`**

1. Mở rộng test kho dữ liệu: xác nhận `repo.totalCodeSetCount >= 1500`, `samsung.codeSets.size >= 40`, `sony.codeSets.size >= 40`, `lg.codeSets.size >= 30`, `panasonic.codeSets.size >= 30`, và kiểm tra **Tầng 1** của `samsung` có tối thiểu 3 bộ mã đầu tiên mang chữ ký `(POWER, VOL_UP)` hoàn toàn khác nhau!
2. Thêm `smartMatchSession_jumpToAndSearchCandidates_handlesBoundsAndModelCodes()`: kiểm tra `jumpTo(-1) == false`, `jumpTo(9999) == false`, `jumpTo(5) == true && session.currentIndex == 5`, và `searchCandidates` khớp mã model viết liền không dấu gạch nối.

- [ ] **Step 2: Chạy test xác nhận RED**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest --console=plain`
Expected: FAIL do thiếu `jumpTo`, `searchCandidates`, `IndexedCodeSet`.

- [ ] **Step 3: Cài đặt `SmartMatchSession.kt`, `IrCodeSetAdapter.kt` và nâng cấp `AddIrTvActivity`**

- Tạo `IrCodeSetAdapter` tái sử dụng layout `item_ir_brand.xml` (hiển thị `#${index + 1} • ${codeSet.label}` ở dòng chính, `${codeSet.protocol.displayName}` ở dòng phụ và `${codeSet.keys.size}/26 phím` ở huy hiệu phải).
- Thêm nút `btnPickCodeSet` (`"Danh sách / Tìm mã Model trong hãng"`) ngay dưới tiêu đề bộ mã trên `activity_add_ir_tv.xml` mở `BottomSheetDialog` tìm kiếm trong `session.searchCandidates(...)` và nhảy thẳng tới `session.jumpTo(chosen.index)`.
- Tiện tay chuẩn hóa cuộn về đầu danh sách (`rvBrands.scrollToPosition(0)`) khi gõ lọc và bỏ qua reset phiên nếu chạm lại vào chip hãng đang chọn.

- [ ] **Step 4: Chạy toàn bộ Unit Tests, Android Lint và đóng gói APK**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest lintDebug assembleDebug --console=plain`
Expected: `BUILD SUCCESSFUL`, `0` lỗi unit test, `0` lỗi lint.

- [ ] **Step 5: Commit Task 3**

```bash
git add app/src/main/java/com/study/zazatvremote/core/ir/database/SmartMatchSession.kt \
        app/src/main/java/com/study/zazatvremote/ui/ir/ \
        app/src/main/res/layout/activity_add_ir_tv.xml \
        app/src/test/java/com/study/zazatvremote/core/ir/SmartMatchSessionTest.kt
git commit -m "feat(ui): add in-brand model search/jump picker for deep major-brand IR sets"
```
