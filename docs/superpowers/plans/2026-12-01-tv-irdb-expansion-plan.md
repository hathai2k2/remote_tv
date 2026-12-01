# TV IR Database & Multi-Protocol Expansion Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Mở rộng kho mã hồng ngoại (IR) riêng cho TV lên ≥ 200 hãng và ≥ 600 bộ mã thực tế theo kiến trúc chỉ mục nhẹ + chia file JSON theo hãng, bổ sung 8 chuẩn phát xung IR mới và giao diện tìm kiếm hãng tức thì.

**Architecture:** Một script Python biên dịch dữ liệu từ các kho IR mở (`probonopd/irdb`, `Flipper-IRDB`, `SmartIR`, LIRC TV & bảng mã hãng phổ biến tại VN) thành file chỉ mục nhẹ `assets/ir/tv_brands_index.json` và các mảnh `assets/ir/brands/<brandId>.json`. Tầng Kotlin bổ sung các encoder xung hồng ngoại chuẩn xác theo micro-giây (`NEC_EXT`, `NECX`, `KASEIKYO`, `RC6`, `JVC`, `SHARP`, `RCA`, `RAW`), nạp lười dữ liệu theo hãng qua `IrBrandRepository`, và cung cấp tìm kiếm hãng không dấu + điều hướng Smart Match hai chiều trên `AddIrTvActivity`.

**Tech Stack:** Kotlin 2.4, Android SDK 24–37 (`ConsumerIrManager`), Material 3 (`BottomSheetDialog`, `ChipGroup`, `RecyclerView`), Gson, JUnit 4, Python 3 (offline asset compiler).

**Spec:** `docs/superpowers/specs/2026-12-01-tv-irdb-expansion-design.md`

## Global Constraints

- Tuyệt đối không nhúng, giải mã trái phép hay vượt kiểm tra chữ ký của `liblocalirdb.so` / `libtiqiaadev.so` từ APK Zaza gốc.
- Kho dữ liệu TV đóng gói 100% offline trong `app/src/main/assets/ir/` với **≥ 200 hãng TV** và **≥ 600 bộ mã TV độc lập đã khử trùng lặp**.
- Tương thích ngược hoàn toàn với các `SavedTvRemote` đã lưu trong `SharedPreferences` (Gson reflection có thể gán `0` hoặc `null` cho trường mới bị khuyết trong JSON cũ).
- Mọi mảng xung truyền xuống `ConsumerIrManager.transmit()` bắt buộc có số phần tử **chẵn** (Mark/Space xen kẽ, kết thúc bằng Space) và mọi giá trị `> 0`.
- Khi chạy Gradle từ terminal, luôn đặt `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2`.

## Review Focus

1. **Gson deserialize JSON cũ hoặc JSON rút gọn bị khuyết trường tùy chọn (`subdevice`, `oemId`, `frequencyHz`, `bitCount`)**: Dùng kiểu nullable (`Int? = null`) kèm thuộc tính tính toán an toàn (`effectiveOemId`, `effectiveFrequencyHz`, `effectiveBitCount`) để Gson không biến trường khuyết thành `0` làm sai địa chỉ NEC/Kaseikyo hay tần số sóng mang -> kiểm thử tại **Task 1**.
2. **Mảng xung `RAW` có độ dài lẻ hoặc chứa giá trị `<= 0`**: `RawSignalBuilder` phải từ chối mảng rỗng/chứa số `<= 0` bằng `Result.failure` và tự bù thêm `40000µs` trailing space nếu mảng có độ dài lẻ để `ConsumerIrManager` không ném `IllegalArgumentException` -> kiểm thử tại **Task 1**.
3. **Bit đảo trạng thái (toggle bit) của `RC6` không đổi khi bấm liên tiếp trong lúc thử Smart Match**: `Rc6Encoder` phải giữ trạng thái toggle và được tái sử dụng xuyên suốt phiên trong `IrTvTransport` lẫn `SmartMatchSession` tương tự `Rc5Encoder` -> kiểm thử tại **Task 1 & Task 3**.
4. **Tìm kiếm hãng có dấu tiếng Việt, khoảng trắng thừa hoặc ký tự đặc biệt (`"Sâm Sung"`, `"  lg  "`, `"bang & olufsen"`)**: Chuẩn hóa chuỗi bằng `Normalizer.Form.NFD` + đổi `đ/Đ -> d`, khớp tên chính và `aliases` mà không dùng Regex không thoát ký tự -> kiểm thử tại **Task 3**.
5. **Xung đột tên file hoa/thường trên `AssetManager` hoặc lệch `codeSetCount` giữa chỉ mục và file hãng**: Mọi `brandId` chỉ chứa `[a-z0-9_]+` viết thường, gộp trùng hãng cùng slug, và kiểm thử toàn bộ danh sách hãng trong `tv_brands_index.json` đều nạp được file shard thực tế khớp `codeSetCount` -> kiểm thử tại **Task 2 & Task 3**.

---

### Task 1: Multi-Protocol TV IR Encoders & Backward-Compatible `IrKeySpec`

**Files:**
- Modify: `app/src/main/java/com/study/zazatvremote/domain/model/RemoteModels.kt`
- Modify: `app/src/main/java/com/study/zazatvremote/core/ir/protocol/NecEncoder.kt`
- Create: `app/src/main/java/com/study/zazatvremote/core/ir/protocol/KaseikyoEncoder.kt`
- Create: `app/src/main/java/com/study/zazatvremote/core/ir/protocol/Rc6Encoder.kt`
- Create: `app/src/main/java/com/study/zazatvremote/core/ir/protocol/JvcSharpRcaEncoders.kt`
- Modify: `app/src/main/java/com/study/zazatvremote/core/ir/IrTvTransport.kt`
- Test: `app/src/test/java/com/study/zazatvremote/core/ir/IrEncodersTest.kt`
- Test: `app/src/test/java/com/study/zazatvremote/data/SavedRemoteRepositoryTest.kt`

**Interfaces:**
- Produces:
  - `enum class IrProtocolType`: `NEC`, `NEC_EXT`, `NECX`, `SAMSUNG32`, `SONY_SIRC`, `RC5`, `RC6`, `KASEIKYO`, `JVC`, `SHARP`, `RCA`, `PRONTO_HEX`, `RAW`
  - `data class IrKeySpec(val protocol: IrProtocolType, val address: Int = 0, val subdevice: Int? = null, val command: Int = 0, val bitCount: Int = 32, val oemId: Int? = null, val frequencyHz: Int? = null, val prontoHex: String? = null, val rawPattern: List<Int>? = null)` với `effectiveOemId: Int` (`0x2002` mặc định) và `effectiveFrequencyHz: Int` (`38000` mặc định)
  - `NecEncoder.encode(address: Int, command: Int, subdevice: Int? = null, leaderMarkMicros: Int = 9000): IrSignal`
  - `KaseikyoEncoder.encode(address: Int, subdevice: Int, command: Int, oemId: Int = 0x2002): IrSignal` (37 kHz, 48-bit LSB-first -> 98 xung)
  - `class Rc6Encoder { fun encode(address: Int, command: Int): IrSignal }` (36 kHz, Mode 0, 444µs unit, toggle bit đảo mỗi lần gọi)
  - `JvcEncoder.encode(address: Int, command: Int): IrSignal` (38 kHz, 16-bit LSB-first -> 36 xung)
  - `SharpEncoder.encode(address: Int, command: Int): IrSignal` (38 kHz, 2 khung 15-bit cách nhau 40000µs, khung 2 đảo 8 bit command + 2 bit cuối -> 64 xung)
  - `RcaEncoder.encode(address: Int, command: Int): IrSignal` (56 kHz, 24-bit MSB-first gồm `addr4 + cmd8 + ~addr4 + ~cmd8` -> 52 xung)
  - `RawSignalBuilder.build(frequencyHz: Int, rawPattern: List<Int>?): Result<IrSignal>`
  - `class IrTvTransport(remote: SavedTvRemote, transmitter: IrHardwareTransmitter, rc5Encoder: Rc5Encoder = Rc5Encoder(), rc6Encoder: Rc6Encoder = Rc6Encoder())`

- [ ] **Step 1: Viết các unit test đang fail cho 8 giao thức mới và tính tương thích ngược JSON cũ**

Thêm vào `IrEncodersTest.kt`:
```kotlin
@Test
fun necExtendedAndNecx_encodeSubdeviceAndCustomLeaderMark() {
    val ext = NecEncoder.encode(address = 0x04, command = 0x08, subdevice = 0xFB, leaderMarkMicros = 9000)
    val necx = NecEncoder.encode(address = 0x07, command = 0x02, subdevice = 0x07, leaderMarkMicros = 4500)
    assertEquals(9000, ext.patternMicros[0])
    assertEquals(4500, necx.patternMicros[0])
    assertEquals(68, necx.patternMicros.size)
}

@Test
fun kaseikyoEncoder_panasonicPower_generates37kHzAnd98PulsesWithValidXorChecksum() {
    val signal = KaseikyoEncoder.encode(address = 0x00, subdevice = 0x80, command = 0x3D)
    assertEquals(37000, signal.frequencyHz)
    assertEquals(98, signal.patternMicros.size)
    assertEquals(3456, signal.patternMicros[0])
    assertEquals(1728, signal.patternMicros[1])
}

@Test
fun rc6Encoder_consecutiveCalls_flipsTrailerToggleAndKeepsEvenPositivePulses() {
    val encoder = Rc6Encoder()
    val first = encoder.encode(address = 0x00, command = 0x0C)
    val second = encoder.encode(address = 0x00, command = 0x0C)
    assertEquals(36000, first.frequencyHz)
    assertEquals(2666, first.patternMicros[0])
    assertEquals(889, first.patternMicros[1])
    assertTrue(first.patternMicros.size % 2 == 0)
    assertTrue(first.patternMicros.all { it > 0 })
    assertFalse(first.patternMicros.contentEquals(second.patternMicros))
}

@Test
fun jvcSharpRcaAndRaw_generateValidConsumerIrPatternsAndRejectMalformedRaw() {
    val jvc = JvcEncoder.encode(address = 0x03, command = 0x17)
    assertEquals(38000, jvc.frequencyHz)
    assertEquals(36, jvc.patternMicros.size)

    val sharp = SharpEncoder.encode(address = 0x01, command = 0x16)
    assertEquals(38000, sharp.frequencyHz)
    assertEquals(64, sharp.patternMicros.size)

    val rca = RcaEncoder.encode(address = 0x0F, command = 0x2A)
    assertEquals(56000, rca.frequencyHz)
    assertEquals(52, rca.patternMicros.size)

    val paddedRaw = RawSignalBuilder.build(38000, listOf(9000, 4500, 560)).getOrThrow()
    assertEquals(4, paddedRaw.patternMicros.size)
    assertEquals(40000, paddedRaw.patternMicros[3])

    assertTrue(RawSignalBuilder.build(38000, emptyList()).isFailure)
    assertTrue(RawSignalBuilder.build(38000, listOf(9000, 0, 560, 560)).isFailure)
}
```
Và thêm vào `SavedRemoteRepositoryTest.kt` test `legacyJsonWithoutNewIrKeySpecFields_deserializesWithSafeDefaults()` nạp chuỗi JSON cũ `[{"id":"old-1","name":"LG Cũ","brand":"LG","mode":"IR","irKeys":{"POWER":{"protocol":"NEC","address":4,"command":8,"bitCount":32}}}]` vào `KeyValueStore` rồi kiểm tra `subdevice == null`, `effectiveOemId == 0x2002`, `effectiveFrequencyHz == 38000`.

- [ ] **Step 2: Chạy test để xác nhận RED**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest --console=plain`
Expected: FAIL với lỗi biên dịch thiếu `KaseikyoEncoder`, `Rc6Encoder`, `JvcEncoder`, `SharpEncoder`, `RcaEncoder`, `RawSignalBuilder`.

- [ ] **Step 3: Cài đặt mở rộng `RemoteModels.kt`, các bộ encoder trong `core/ir/protocol/` và nối vào `IrTvTransport.kt`**

- Trong `NecEncoder.encode`: nếu `subdevice != null && subdevice >= 0`, ghép `addrWord = (address and 0xFF) or ((subdevice and 0xFF) shl 8)`; ngược lại giữ nguyên bù đảo `(a.inv() and 0xFF) shl 8`; dùng `leaderMarkMicros` cho `pulses[0]`.
- Trong `KaseikyoEncoder`: 6 byte LSB-first gồm `oemLow = oemId and 0xFF` (0x02), `oemHigh = (oemId ushr 8) and 0xFF` (0x20), `parity4 = ((oemLow xor oemHigh) and 0x0F) xor (((oemLow xor oemHigh) ushr 4) and 0x0F)`, `byte2 = parity4 or ((address and 0x0F) shl 4)`, `byte3 = subdevice and 0xFF`, `byte4 = command and 0xFF`, `byte5 = byte2 xor byte3 xor byte4`.
- Trong `Rc6Encoder`: Leader `2666/889`, start bit `1` + 3 mode bits `0,0,0` (nửa chu kỳ `444µs`: bit 1 = Mark->Space, bit 0 = Space->Mark), tiếp theo 1 trailer toggle bit chu kỳ gấp đôi (`889µs` mỗi nửa), sau đó 16 bit MSB-first `(address8 << 8) | command8` với nửa chu kỳ `444µs`; gộp các đoạn cùng trạng thái liên tiếp và bảo đảm chẵn phần tử kết thúc bằng trailing space `89000µs`.
- Trong `IrTvTransport.kt`: xử lý đủ 13 giá trị `IrProtocolType` (với `SONY_SIRC` truyền `if (spec.bitCount in listOf(12, 15, 20)) spec.bitCount else 12`).

- [ ] **Step 4: Chạy test để xác nhận GREEN**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest --console=plain`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 5: Commit Task 1**

```bash
git add app/src/main/java/com/study/zazatvremote/domain/model/RemoteModels.kt \
        app/src/main/java/com/study/zazatvremote/core/ir/ \
        app/src/test/java/com/study/zazatvremote/core/ir/IrEncodersTest.kt \
        app/src/test/java/com/study/zazatvremote/data/SavedRemoteRepositoryTest.kt
git commit -m "feat(ir): add 8 TV IR protocol encoders and backward-compatible IrKeySpec"
```

---

### Task 2: Open-Source TV IR Database Compiler & Sharded Assets (`≥ 200` Brands, `≥ 600` Code Sets)

**Files:**
- Create: `scripts/compile_tv_irdb.py`
- Create: `app/src/main/assets/ir/tv_brands_index.json`
- Create: `app/src/main/assets/ir/brands/*.json`
- Delete: `app/src/main/assets/ir_tv_brands.json`

**Interfaces:**
- Produces:
  - `app/src/main/assets/ir/tv_brands_index.json`: mảng JSON các đối tượng `{"brandId": "samsung", "brandName": "Samsung", "aliases": ["samsung tv", ...], "codeSetCount": 24, "popularRank": 1}` (với `popularRank` từ `1..20` cho các hãng phổ biến tại VN/toàn cầu, `999` cho các hãng còn lại).
  - `app/src/main/assets/ir/brands/<brandId>.json`: đối tượng JSON `IrTvBrand` (`brandId`, `brandName`, `codeSets`), trong đó mỗi `IrCodeSet` có `codeSetId`, `label`, `protocol` (khớp tên enum `IrProtocolType`), và `keys` ánh xạ tên `TvKey` sang `IrKeySpec` gọn nhẹ (lược bỏ các trường `null`/mặc định không dùng).

- [ ] **Step 1: Viết script biên dịch dữ liệu `scripts/compile_tv_irdb.py`**

Script tổng hợp và chuẩn hóa từ:
1. Kho `probonopd/irdb` (các thư mục thiết bị TV/LCD/LED/Plasma/Display CSV).
2. Kho `Lucaslhm/Flipper-IRDB` & `UberGuidoZ/Flipper-IRDB` (`TVs/**/*.ir` cả `parsed` lẫn `raw`).
3. Kho `smartHomeHub/SmartIR` (`codes/media_player/*.json`) & LIRC TV remotes / bảng mã chassis chuẩn cho các thương hiệu TV phổ biến tại Việt Nam & châu Á (Samsung, LG, Sony, TCL, Casper, Panasonic, Philips, Xiaomi, Coocaa, Sharp, Toshiba, Skyworth, Hisense, Asanzo, Aqua, Darling, Arirang, iFFALCON, Sansui, Changhong, Konka, Haier, Vizio, JVC, Hitachi, Sanyo, Pioneer, AOC, BenQ, ViewSonic...).
- Ánh xạ tên nút đa dạng (`power`, `pwr`, `power_toggle`, `vol+`, `vol_up`, `volume_up`, `vol-`, `mute`, `ch+`, `channel_up`, `source`, `input`, `tv_av`, `up`, `down`, `left`, `right`, `ok`, `enter`, `select`, `back`, `return`, `home`, `smart_hub`, `menu`, `settings`, `exit`, `0`..`9`) sang 26 khóa `TvKey`.
- Chỉ giữ các bộ mã có ít nhất phím `POWER` và ≥ 3 phím hợp lệ; khử trùng lặp theo chữ ký `(protocol, address, subdevice, powerCommand, volUpCommand)`; sắp xếp bộ mã nhiều phím nhất lên đầu mỗi hãng.

- [ ] **Step 2: Chạy `scripts/compile_tv_irdb.py` và xóa `app/src/main/assets/ir_tv_brands.json` cũ**

Run: `python3 scripts/compile_tv_irdb.py && rm -f app/src/main/assets/ir_tv_brands.json`
Expected: Xuất ra thống kê `Brands >= 200`, `Total codeSets >= 600`, không có lỗi validation.

- [ ] **Step 3: Kiểm chứng tính toàn vẹn của toàn bộ file JSON đã sinh**

Run: `python3 scripts/compile_tv_irdb.py --verify-only`
Expected: Xác nhận mọi `brandId` chỉ chứa `[a-z0-9_]+`, mọi file `assets/ir/brands/<brandId>.json` tồn tại, `codeSetCount == len(codeSets)`, mọi `protocol` thuộc tập `IrProtocolType`, mọi tên phím thuộc 26 giá trị `TvKey`.

- [ ] **Step 4: Commit Task 2**

```bash
git add scripts/compile_tv_irdb.py app/src/main/assets/
git commit -m "feat(irdb): compile sharded open-source TV IR database with 200+ brands"
```

---

### Task 3: Sharded `IrBrandRepository`, Accent-Insensitive Search & Bidirectional `SmartMatchSession`

**Files:**
- Modify: `app/src/main/java/com/study/zazatvremote/core/ir/database/IrBrandModels.kt`
- Modify: `app/src/main/java/com/study/zazatvremote/core/ir/database/IrBrandRepository.kt`
- Modify: `app/src/main/java/com/study/zazatvremote/core/ir/database/SmartMatchSession.kt`
- Test: `app/src/test/java/com/study/zazatvremote/core/ir/SmartMatchSessionTest.kt`

**Interfaces:**
- Consumes: `assets/ir/tv_brands_index.json`, `assets/ir/brands/<brandId>.json`, `Rc6Encoder`
- Produces:
  - `data class IrTvBrandSummary(val brandId: String, val brandName: String, val aliases: List<String> = emptyList(), val codeSetCount: Int, val popularRank: Int = 999)`
  - `class IrBrandRepository(private val indexProvider: () -> String, private val brandShardProvider: (String) -> String?)` + `constructor(context: Context)`
    - `fun getBrandSummaries(): List<IrTvBrandSummary>` (sắp xếp theo `popularRank` tăng dần rồi `brandName` A–Z)
    - `fun getPopularBrands(limit: Int = 10): List<IrTvBrandSummary>`
    - `fun searchBrands(query: String): List<IrTvBrandSummary>`
    - `fun getBrandById(brandId: String): IrTvBrand?` (có cache trong bộ nhớ)
    - `val totalBrandCount: Int` & `val totalCodeSetCount: Int`
  - `SmartMatchSession`:
    - `fun nextCandidate(): Boolean` (giữ `markCurrentRejected()` gọi sang `nextCandidate()` để tương thích)
    - `fun previousCandidate(): Boolean` (nếu `currentIndex > 0` giảm 1 và trả `true`, nếu đang ở `0` nhảy vòng về `totalCandidates - 1` hoặc trả `false` — chốt: trả `false` khi ở `0` giống `nextCandidate()` trả `false` ở cuối, kèm `wrapToEnd()` để UI chủ động quay vòng kèm Toast rõ ràng!)

- [ ] **Step 1: Cập nhật `SmartMatchSessionTest.kt` với các bài test kiểm tra kho ≥ 200 hãng, tìm kiếm không dấu, điều hướng hai chiều và toggle RC5/RC6**

Kiểm tra trực tiếp trên thư mục `app/src/main/assets/ir/`:
1. `shardedIrDatabase_containsOver200BrandsOver600CodeSetsAndValidShards()`: xác nhận `repo.totalBrandCount >= 200`, `repo.totalCodeSetCount >= 600`, mọi `summary` trong `getBrandSummaries()` đều nạp được `getBrandById(summary.brandId)` không null, khớp `codeSetCount == brand.codeSets.size`, và có mặt các hãng `Samsung`, `LG`, `Sony`, `Panasonic`, `TCL`, `Casper`, `Coocaa`, `Skyworth`, `Asanzo`, `Xiaomi`.
2. `searchBrands_handlesVietnameseAccentsAliasesAndSpecialCharacters()`: kiểm tra `searchBrands("  Sâm Sung ")` ra `Samsung` đầu tiên, `searchBrands("bang &")` không crash, `searchBrands("")` trả toàn bộ danh sách.
3. `smartMatchSession_supportsForwardBackwardNavigationAndRc6Toggle()`: kiểm tra `nextCandidate()`, `previousCandidate()`, `wrapToEnd()`, `resetToStart()`, và kiểm tra 2 lần `transmitTestKey` liên tiếp trên bộ mã `RC6` tạo ra 2 mảng xung khác nhau (toggle bit đảo).

- [ ] **Step 2: Chạy test để xác nhận RED**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest --console=plain`
Expected: FAIL do thiếu `IrTvBrandSummary`, `searchBrands`, `previousCandidate`.

- [ ] **Step 3: Cài đặt `IrBrandModels.kt`, `IrBrandRepository.kt` và `SmartMatchSession.kt`**

- Trong `IrBrandRepository`: chuẩn hóa từ khóa tìm kiếm bằng `java.text.Normalizer.normalize(input.trim(), Normalizer.Form.NFD).replace("\\p{InCombiningDiacriticalMarks}+".toRegex(), "").replace('đ', 'd').replace('Đ', 'D').lowercase(Locale.ROOT)` (ngoài ra lọc khớp cả chuỗi đã bỏ khoảng trắng để `"sâm sung"` khớp `"samsung"`!).
- Trong `SmartMatchSession`: giữ cả `private val rc5Encoder = Rc5Encoder()` và `private val rc6Encoder = Rc6Encoder()` truyền vào `IrTvTransport`.

- [ ] **Step 4: Chạy test để xác nhận GREEN**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest --console=plain`
Expected: `BUILD SUCCESSFUL` (bao gồm kiểm chứng toàn bộ >200 file shard JSON thật).

- [ ] **Step 5: Commit Task 3**

```bash
git add app/src/main/java/com/study/zazatvremote/core/ir/database/ \
        app/src/test/java/com/study/zazatvremote/core/ir/SmartMatchSessionTest.kt
git commit -m "feat(ir): add sharded brand repository, search, and bidirectional smart match"
```

---

### Task 4: Searchable Brand Picker BottomSheet & Enhanced Smart Match UI (`AddIrTvActivity`)

**Files:**
- Create: `app/src/main/res/layout/bottom_sheet_brand_picker.xml`
- Create: `app/src/main/res/layout/item_ir_brand.xml`
- Create: `app/src/main/java/com/study/zazatvremote/ui/ir/IrBrandAdapter.kt`
- Modify: `app/src/main/res/layout/activity_add_ir_tv.xml`
- Modify: `app/src/main/java/com/study/zazatvremote/ui/ir/AddIrTvActivity.kt`

**Interfaces:**
- Consumes: `IrBrandRepository`, `IrTvBrandSummary`, `SmartMatchSession`

- [ ] **Step 1: Tạo layout & adapter cho bộ chọn hãng có tìm kiếm (`bottom_sheet_brand_picker.xml`, `item_ir_brand.xml`, `IrBrandAdapter.kt`)**

- `bottom_sheet_brand_picker.xml`: Tiêu đề hiển thị tổng số hãng & bộ mã (`"Kho mã TV Offline: X hãng • Y bộ mã"`), ô `EditText` (`etSearchBrand`) có gợi ý `"Tìm tên hãng TV (VD: Samsung, Casper, Coocaa, Sony...)"`, nhãn trạng thái rỗng `tvNoBrandMatch`, và `RecyclerView` (`rvBrands`).
- `item_ir_brand.xml` + `IrBrandAdapter`: dùng `ListAdapter<IrTvBrandSummary, ...>` hiển thị tên hãng đậm bên trái và huy hiệu `"N bộ mã"` bên phải.

- [ ] **Step 2: Nâng cấp `activity_add_ir_tv.xml` và `AddIrTvActivity.kt`**

- Thay `Spinner` cũ bằng:
  - Dòng thống kê kho mã (`tvIrDbStats`: `"Kho offline: X hãng TV • Y bộ mã thực tế"`).
  - Nút chọn hãng lớn dạng thẻ/outlined (`btnSelectBrand`: hiển thị hãng đang chọn + `"Đổi / Tìm hãng 🔍"` mở `BottomSheetDialog` tìm kiếm).
  - Thanh cuộn ngang `HorizontalScrollView` chứa `ChipGroup` (`chipGroupPopularBrands`) với 10 hãng phổ biến nhất để chạm đổi hãng bằng 1 cú nhấp.
- Nâng cấp thẻ thử mã Smart Match:
  - Hiển thị `"Bộ mã X / N: <label>"` và `"Giao thức: <displayName> • Hỗ trợ M/26 phím"`.
  - 4 nút thử nhanh: `Nguồn` (`btnTestPower`), `Vol +` (`btnTestVolUp`), `Vol -` (`btnTestVolDown`), `Mute` (`btnTestMute`).
  - Hàng điều hướng bộ mã gồm `« Mã trước` (`btnPrevCodeSet`), `Mã tiếp »` (`btnNextCodeSet`) và nút chính `TV nhận • Lưu Remote` (`btnConfirmSaveIr`).

- [ ] **Step 3: Chạy kiểm chứng toàn bộ Unit Tests, Android Lint và đóng gói APK**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest lintDebug assembleDebug --console=plain`
Expected: `BUILD SUCCESSFUL`, `0` lỗi unit test, `0` lỗi lint, sinh file `app/build/outputs/apk/debug/app-debug.apk`.

- [ ] **Step 4: Commit Task 4**

```bash
git add app/src/main/res/layout/ app/src/main/java/com/study/zazatvremote/ui/ir/
git commit -m "feat(ui): add searchable TV brand picker and bidirectional smart match controls"
```
