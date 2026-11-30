# ZazaTvRemote Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Xây dựng hoàn chỉnh project Android Studio `ZazaTvRemote` điều khiển TV thật qua hồng ngoại (`ConsumerIrManager` + bộ mã hóa NEC/Samsung32/Sony SIRC/RC5/ProntoHex + Smart Match) và qua mạng Wi-Fi LAN (SSDP Multicast + driver Samsung Tizen, LG webOS, Roku ECP, DLNA UPnP).

**Architecture:** Ứng dụng sử dụng một giao diện điều khiển chung `TvTransport` nhận enum `TvKey` chuẩn, điều phối xuống hai nhánh thực thi thực tế: `IrTvTransport` (sinh chuỗi xung micro-giây và phát qua phần cứng `ConsumerIrManager`) và `WifiTvTransport` (giao tiếp HTTP/SOAP/WebSocket qua `OkHttp` tới Smart TV tìm thấy bằng SSDP). Dữ liệu Remote đã lưu và pairing token được lưu JSON qua `Gson` trong `SharedPreferences`.

**Tech Stack:** Kotlin `2.4.0`, AGP `9.2.1`, Gradle `9.4.1`, Android SDK `24..37`, XML `ViewBinding`, Material 3, Kotlin Coroutines, `OkHttp 4.12.0`, `Gson 2.13.2`, JUnit `4.13.2`.

**Spec:** `/home/thai/.gemini/antigravity-cli/brain/137060f6-f726-4b46-9fc9-d2d11144ccaf/2026-11-30-zaza-tv-remote-design.md` (sao chép vào `/home/thai/StudioProjects/ZazaTvRemote/docs/superpowers/specs/2026-11-30-zaza-tv-remote-design.md` ở Task 1).

## Global Constraints

- Project root: `/home/thai/StudioProjects/ZazaTvRemote`, namespace & `applicationId`: `com.study.zazatvremote`.
- Toolchain khớp `/home/thai/StudioProjects/house-control-android`: Gradle `9.4.1`, AGP `9.2.1`, Kotlin plugin `2.4.0`, `compileSdk = release(37)`, `targetSdk = 37`, `minSdk = 24`, `JavaVersion.VERSION_11`, `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2`.
- Không sử dụng bất kỳ file `.so` nào từ `zaza-remote-5-4-5.apk`; không tạo Mock TV Server hay vẽ mô phỏng sóng giả lập.
- `<uses-feature android:name="android.hardware.consumerir" android:required="false" />` để cài được trên cả máy không có mắt hồng ngoại; `android:usesCleartextTraffic="true"` cho giao thức HTTP/WS LAN.
- Dùng `Gson` và `javax.xml.parsers.DocumentBuilderFactory` (thay vì `org.json` / `android.util.Xml` bị stub trong `android.jar`) để toàn bộ logic mã hóa, phân tích gói tin và lưu trữ chạy được trực tiếp bằng `./gradlew testDebugUnitTest` trên JVM.

## Review Focus

1. **Chuỗi Pronto Hex sai định dạng hoặc chia cho 0 (`freqCode == 0000`, header khác `0000`, thiếu token so với độ dài khai báo)**: `ProntoHexDecoder.decode()` phải trả `Result.failure(IllegalArgumentException)` rõ ràng thay vì văng `ArithmeticException` hay `IndexOutOfBoundsException` (kiểm thử ở Task 2).
2. **Điện thoại không có mắt IR hoặc chỉ hỗ trợ dải tần hẹp (`38000..38000 Hz`) khi phát Sony 40 kHz / RC5 36 kHz**: `IrHardwareTransmitter` phải trả `TransportResult.HardwareUnavailable` khi `hasIrEmitter() == false`, và kẹp (clamp) tần số về dải `CarrierFrequencyRange` gần nhất kèm ghi chú chẩn đoán thay vì làm văng ngoại lệ phần cứng (kiểm thử ở Task 2).
3. **Header SSDP viết thường/hoa lẫn lộn và `controlURL` tương đối trong XML UPnP (`upnp/control/render` không có dấu `/` đầu, `/upnp/...`, hoặc full URL)**: Bộ phân tích SSDP & UPnP phải đọc header không phân biệt hoa thường và ghép URL chuẩn xác từ `LOCATION` gốc mà không sinh `//` thừa hay thiếu `/` (kiểm thử ở Task 4).
4. **Gói XML UPnP độc hại chứa `DOCTYPE` / XXE từ mạng Wi-Fi công cộng**: `UpnpDeviceXmlParser` phải bật `http://apache.org/xml/features/disallow-doctype-decl` để từ chối an toàn mọi payload chứa `DOCTYPE`/XXE (kiểm thử ở Task 4).
5. **Tên ứng dụng có khoảng trắng và mất `token`/`client-key` sau lần ghép đôi đầu tiên trên TV Samsung Tizen / LG webOS**: Tên ứng dụng trên query `?name=` của Samsung phải mã hóa Base64 `NO_WRAP`, và ngay khi nhận `token` (Samsung) hoặc `client-key` (LG), driver phải gọi callback cập nhật vào `SavedRemoteRepository` để các lần bấm sau không hiện lại popup xin quyền trên TV (kiểm thử ở Task 5).

---

### File Structure Map

```text
/home/thai/StudioProjects/ZazaTvRemote/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── local.properties
├── gradle/
│   ├── libs.versions.toml
│   └── wrapper/{gradle-wrapper.jar, gradle-wrapper.properties}
├── docs/superpowers/
│   ├── specs/2026-11-30-zaza-tv-remote-design.md
│   └── plans/2026-11-30-zaza-tv-remote-plan.md
└── app/
    ├── build.gradle.kts
    ├── proguard-rules.pro
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── assets/ir_tv_brands.json
        │   ├── java/com/study/zazatvremote/
        │   │   ├── domain/model/{TvKey.kt, RemoteModels.kt, TransportResult.kt}
        │   │   ├── domain/transport/TvTransport.kt
        │   │   ├── data/repository/SavedRemoteRepository.kt
        │   │   ├── core/ir/
        │   │   │   ├── IrSignal.kt
        │   │   │   ├── IrHardwareTransmitter.kt
        │   │   │   ├── IrTvTransport.kt
        │   │   │   ├── protocol/{IrProtocolEncoder.kt, NecEncoder.kt, Samsung32Encoder.kt, SonySircEncoder.kt, Rc5Encoder.kt, ProntoHexDecoder.kt}
        │   │   │   └── database/{IrBrandModels.kt, IrBrandRepository.kt, SmartMatchSession.kt}
        │   │   ├── core/wifi/
        │   │   │   ├── WifiTvTransport.kt
        │   │   │   ├── discovery/{DiscoveredWifiTv.kt, SsdpResponseParser.kt, UpnpDeviceXmlParser.kt, SsdpDiscoveryScanner.kt}
        │   │   │   └── driver/{WifiTvDriver.kt, LanTlsHelper.kt, SamsungTizenDriver.kt, LgWebOsDriver.kt, RokuEcpDriver.kt, DlnaUpnpDriver.kt}
        │   │   └── ui/
        │   │       ├── main/{MainActivity.kt, SavedRemoteAdapter.kt}
        │   │       ├── ir/AddIrTvActivity.kt
        │   │       ├── wifi/{AddWifiTvActivity.kt, DiscoveredTvAdapter.kt}
        │   │       └── remote/RemoteControlActivity.kt
        │   └── res/ (layouts, drawables, values)
        └── test/java/com/study/zazatvremote/
            ├── data/SavedRemoteRepositoryTest.kt
            ├── core/ir/{IrEncodersTest.kt, ProntoHexDecoderTest.kt, IrHardwareTransmitterTest.kt, SmartMatchSessionTest.kt}
            └── core/wifi/{SsdpAndUpnpParserTest.kt, WifiDriversPayloadTest.kt}
```

---

### Task 1: Khởi tạo Project Gradle, Lưu Spec/Plan & Domain/Repository Cốt lõi

**Files:**
- Create: `/home/thai/StudioProjects/ZazaTvRemote/{settings.gradle.kts, build.gradle.kts, gradle.properties, local.properties, .gitignore}`
- Create: `/home/thai/StudioProjects/ZazaTvRemote/gradle/libs.versions.toml` (sao chép wrapper từ `/home/thai/StudioProjects/house-control-android/gradle/wrapper/`)
- Create: `/home/thai/StudioProjects/ZazaTvRemote/docs/superpowers/{specs/2026-11-30-zaza-tv-remote-design.md, plans/2026-11-30-zaza-tv-remote-plan.md}`
- Create: `app/build.gradle.kts`, `app/proguard-rules.pro`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/strings.xml`, `app/src/main/res/values/themes.xml`
- Create: `app/src/main/java/com/study/zazatvremote/domain/model/{TvKey.kt, RemoteModels.kt, TransportResult.kt}`
- Create: `app/src/main/java/com/study/zazatvremote/domain/transport/TvTransport.kt`
- Create: `app/src/main/java/com/study/zazatvremote/data/repository/SavedRemoteRepository.kt`
- Test: `app/src/test/java/com/study/zazatvremote/data/SavedRemoteRepositoryTest.kt`

**Interfaces:**
- Produces:
  - `enum class TvKey(val labelVi: String)` gồm 26 phím: `POWER`, `SOURCE`, `MUTE`, `VOL_UP`, `VOL_DOWN`, `CH_UP`, `CH_DOWN`, `DPAD_UP`, `DPAD_DOWN`, `DPAD_LEFT`, `DPAD_RIGHT`, `DPAD_CENTER`, `BACK`, `HOME`, `MENU`, `EXIT`, `NUM_0`..`NUM_9`.
  - `enum class RemoteMode { IR, WIFI }`, `enum class IrProtocolType { NEC, SAMSUNG32, SONY_SIRC, RC5, PRONTO_HEX }`, `enum class WifiTvProtocol { SAMSUNG_TIZEN, LG_WEBOS, ROKU_ECP, DLNA_UPNP }`.
  - `data class IrKeySpec(val protocol: IrProtocolType, val address: Int = 0, val command: Int = 0, val bitCount: Int = 32, val prontoHex: String? = null)`
  - `data class SavedTvRemote(val id: String, val name: String, val brand: String, val mode: RemoteMode, val irKeys: Map<TvKey, IrKeySpec> = emptyMap(), val wifiHost: String? = null, val wifiPort: Int? = null, val wifiProtocol: WifiTvProtocol? = null, val controlUrl: String? = null, val authToken: String? = null)`
  - `sealed class TransportResult { data class Success(val detail: String) : TransportResult(); data class HardwareUnavailable(val reason: String) : TransportResult(); data class PairingRequired(val instruction: String) : TransportResult(); data class NetworkError(val reason: String) : TransportResult(); data class UnsupportedKey(val reason: String) : TransportResult() }`
  - `interface TvTransport { suspend fun sendKey(key: TvKey): TransportResult; fun close() }`
  - `interface KeyValueStore { fun getString(key: String): String?; fun putString(key: String, value: String) }` (cài đặt thật bọc `SharedPreferences`, dễ inject in-memory store khi test)
  - `class SavedRemoteRepository(private val store: KeyValueStore)` với `fun getAll(): List<SavedTvRemote>`, `fun getById(id: String): SavedTvRemote?`, `fun save(remote: SavedTvRemote)`, `fun updateAuthToken(id: String, token: String)`, `fun delete(id: String)`.

- [ ] **Step 1: Tạo khung Gradle project, sao chép spec/plan vào `docs/superpowers/`, khởi tạo Git và viết failing test `SavedRemoteRepositoryTest.kt`**

```kotlin
@Test
fun save_and_updateAuthToken_persistsIrAndWifiRemotes() {
    val repo = SavedRemoteRepository(InMemoryKeyValueStore())
    val irRemote = SavedTvRemote(
        id = "ir-1", name = "TV Phòng khách", brand = "LG", mode = RemoteMode.IR,
        irKeys = mapOf(TvKey.POWER to IrKeySpec(IrProtocolType.NEC, address = 0x04, command = 0x08))
    )
    val wifiRemote = SavedTvRemote(
        id = "wifi-1", name = "Samsung QLED", brand = "Samsung", mode = RemoteMode.WIFI,
        wifiHost = "192.168.1.50", wifiPort = 8002, wifiProtocol = WifiTvProtocol.SAMSUNG_TIZEN
    )
    repo.save(irRemote)
    repo.save(wifiRemote)
    repo.updateAuthToken("wifi-1", "12345678")

    assertEquals(2, repo.getAll().size)
    assertEquals(0x08, repo.getById("ir-1")?.irKeys?.get(TvKey.POWER)?.command)
    assertEquals("12345678", repo.getById("wifi-1")?.authToken)
}
```

- [ ] **Step 2: Chạy test để xác nhận fail (chưa có class domain/repository)**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest`
Expected: FAIL compilation (`Unresolved reference: SavedRemoteRepository`).

- [ ] **Step 3: Cài đặt các model domain, `TvTransport` và `SavedRemoteRepository` (dùng `Gson`)**

- [ ] **Step 4: Chạy lại unit test xác nhận pass**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest`
Expected: `BUILD SUCCESSFUL`, `SavedRemoteRepositoryTest` PASS.

- [ ] **Step 5: Commit Task 1**

```bash
git add .
git commit -m "chore: scaffold ZazaTvRemote project and core domain models"
```

---

### Task 2: Bộ mã hóa giao thức IR (`NEC`, `Samsung32`, `Sony SIRC`, `RC5`, `ProntoHex`) & `IrHardwareTransmitter`

**Files:**
- Create: `app/src/main/java/com/study/zazatvremote/core/ir/IrSignal.kt`
- Create: `app/src/main/java/com/study/zazatvremote/core/ir/protocol/{IrProtocolEncoder.kt, NecEncoder.kt, Samsung32Encoder.kt, SonySircEncoder.kt, Rc5Encoder.kt, ProntoHexDecoder.kt}`
- Create: `app/src/main/java/com/study/zazatvremote/core/ir/{IrHardwareTransmitter.kt, IrTvTransport.kt}`
- Test: `app/src/test/java/com/study/zazatvremote/core/ir/{IrEncodersTest.kt, ProntoHexDecoderTest.kt, IrHardwareTransmitterTest.kt}`

**Interfaces:**
- Consumes: `TvKey`, `IrProtocolType`, `IrKeySpec`, `SavedTvRemote`, `TransportResult`, `TvTransport` (Task 1).
- Produces:
  - `data class IrSignal(val frequencyHz: Int, val patternMicros: IntArray, val summary: String)`
  - `object NecEncoder { fun encode(address: Int, command: Int): IrSignal }` — 38000 Hz, leader `9000, 4500`, 32-bit LSB-first (`address` 8-bit + `~address` 8-bit, hoặc 16-bit extended nếu `address > 0xFF`; `command` 8-bit + `~command` 8-bit), bit 0 = `560, 560`, bit 1 = `560, 1690`, trailer `560, 40000` (68 phần tử chẵn mark/space).
  - `object Samsung32Encoder { fun encode(address: Int, command: Int): IrSignal }` — 38000 Hz, leader `4500, 4500`, 32-bit LSB-first (`address` 8-bit lặp 2 lần + `command` 8-bit + `~command` 8-bit), bit 0 = `560, 560`, bit 1 = `560, 1690`, trailer `560, 40000`.
  - `object SonySircEncoder { fun encode(address: Int, command: Int, bitCount: Int = 12): IrSignal }` — 40000 Hz, leader `2400, 600`, LSB-first (7-bit `command` + 5/8/13-bit `address`), bit 0 = `600, 600`, bit 1 = `1200, 600`, lặp 3 khung cách nhau `25000µs`.
  - `class Rc5Encoder { fun encode(address: Int, command: Int): IrSignal }` — 36000 Hz, Manchester bi-phase 14-bit (`S1=1`, `S2`, `toggle` đảo `0/1` sau mỗi lần gọi, 5-bit `address`, 6-bit `command`), đơn vị nửa bit `889µs`, gộp các xung kề nhau cùng mức logic thành dãy mark/space chuẩn.
  - `object ProntoHexDecoder { fun decode(prontoHex: String): Result<IrSignal> }` — chỉ chấp nhận raw modulated `0000`, kiểm tra `freqCode > 0` và tổng số word khớp `4 + 2 * (seq1Pairs + seq2Pairs)`.
  - `interface ConsumerIrGateway { val hasIrEmitter: Boolean; fun getCarrierRanges(): List<IntRange>; fun transmit(carrierFrequency: Int, pattern: IntArray) }` + `AndroidConsumerIrGateway(context: Context)`.
  - `class IrHardwareTransmitter(private val gateway: ConsumerIrGateway)` với `fun transmit(signal: IrSignal): TransportResult`.
  - `class IrTvTransport(private val remote: SavedTvRemote, private val transmitter: IrHardwareTransmitter, private val rc5Encoder: Rc5Encoder = Rc5Encoder()) : TvTransport`.

- [ ] **Step 1: Viết bộ failing tests cho 4 chuẩn IR, Pronto Hex lỗi/hợp lệ (Review Focus #1) và frequency clamping/missing emitter (Review Focus #2)**

```kotlin
@Test
fun necEncoder_lgPower_generates38kHzAnd68Pulses() {
    val signal = NecEncoder.encode(address = 0x04, command = 0x08)
    assertEquals(38000, signal.frequencyHz)
    assertEquals(68, signal.patternMicros.size)
    assertEquals(9000, signal.patternMicros[0])
    assertEquals(4500, signal.patternMicros[1])
}

@Test
fun rc5Encoder_consecutiveCalls_flipsToggleBit() {
    val encoder = Rc5Encoder()
    val first = encoder.encode(address = 0, command = 12)
    val second = encoder.encode(address = 0, command = 12)
    assertFalse(first.patternMicros.contentEquals(second.patternMicros))
}

@Test
fun prontoHexDecoder_zeroFreqOrTruncated_returnsFailure() {
    assertTrue(ProntoHexDecoder.decode("0000 0000 0001 0000 0010 0020").isFailure)
    assertTrue(ProntoHexDecoder.decode("0100 006D 0001 0000 0010 0020").isFailure)
    assertTrue(ProntoHexDecoder.decode("0000 006D 0002 0000 0010 0020").isFailure)
}

@Test
fun irHardwareTransmitter_clampsOutOfRangeFrequencyAndRejectsMissingIr() {
    val noIr = IrHardwareTransmitter(FakeIrGateway(hasIrEmitter = false))
    assertTrue(noIr.transmit(IrSignal(38000, intArrayOf(9000, 4500), "NEC")) is TransportResult.HardwareUnavailable)

    val fake = FakeIrGateway(hasIrEmitter = true, ranges = listOf(38000..38000))
    val tx = IrHardwareTransmitter(fake)
    val res = tx.transmit(IrSignal(40000, intArrayOf(2400, 600), "SIRC12"))
    assertTrue(res is TransportResult.Success)
    assertEquals(38000, fake.lastFrequency)
}
```

- [ ] **Step 2: Chạy test để xác nhận fail**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest`
Expected: FAIL compilation.

- [ ] **Step 3: Cài đặt các encoder IR, `ProntoHexDecoder`, `IrHardwareTransmitter` và `IrTvTransport`**

- [ ] **Step 4: Chạy lại unit test xác nhận pass toàn bộ**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest`
Expected: PASS.

- [ ] **Step 5: Commit Task 2**

```bash
git add app/src/main/java/com/study/zazatvremote/core/ir app/src/test/java/com/study/zazatvremote/core/ir
git commit -m "feat(ir): implement NEC, Samsung32, Sony SIRC, RC5, ProntoHex and ConsumerIrManager transmitter"
```

---

### Task 3: Cơ sở dữ liệu Hãng TV Hồng ngoại (`ir_tv_brands.json`) & Luồng Dò mã `SmartMatchSession`

**Files:**
- Create: `app/src/main/assets/ir_tv_brands.json`
- Create: `app/src/main/java/com/study/zazatvremote/core/ir/database/{IrBrandModels.kt, IrBrandRepository.kt, SmartMatchSession.kt}`
- Test: `app/src/test/java/com/study/zazatvremote/core/ir/SmartMatchSessionTest.kt`

**Interfaces:**
- Consumes: `TvKey`, `IrKeySpec`, `IrProtocolType`, `SavedTvRemote` (Task 1).
- Produces:
  - `data class IrCodeSet(val codeSetId: String, val label: String, val protocol: IrProtocolType, val keys: Map<TvKey, IrKeySpec>)`
  - `data class IrTvBrand(val brandId: String, val brandName: String, val codeSets: List<IrCodeSet>)`
  - `class IrBrandRepository(private val jsonProvider: () -> String)` + constructor phụ nhận `Context` đọc `assets/ir_tv_brands.json`; hàm `fun getBrands(): List<IrTvBrand>`, `fun getBrandById(id: String): IrTvBrand?`.
  - `class SmartMatchSession(val brand: IrTvBrand)` với `val currentIndex: Int`, `val totalCandidates: Int`, `val currentCandidate: IrCodeSet`, `val recommendedTestKeys: List<TvKey>` (`POWER`, `VOL_UP`, `MUTE`), `fun markCurrentRejected(): Boolean` (chuyển sang bộ mã kế tiếp, trả `false` nếu đã hết bộ mã), `fun buildSavedRemote(customName: String): SavedTvRemote`.

- [ ] **Step 1: Viết failing test kiểm tra tải file thật `src/main/assets/ir_tv_brands.json` (đủ 10 hãng TV lớn, mọi bộ mã đều có phím cốt lõi) và bước chuyển `SmartMatchSession`**

```kotlin
@Test
fun irBrandRepository_loadsAllTenMajorBrandsAndValidKeys() {
    val json = File("src/main/assets/ir_tv_brands.json").readText()
    val repo = IrBrandRepository { json }
    val brands = repo.getBrands()
    assertTrue(brands.size >= 10)
    brands.forEach { brand ->
        assertTrue(brand.codeSets.isNotEmpty())
        brand.codeSets.forEach { set ->
            assertTrue(set.keys.containsKey(TvKey.POWER))
            assertTrue(set.keys.containsKey(TvKey.VOL_UP))
            assertTrue(set.keys.containsKey(TvKey.MUTE))
        }
    }
}

@Test
fun smartMatchSession_advancesCandidatesAndBuildsSavedRemote() {
    val json = File("src/main/assets/ir_tv_brands.json").readText()
    val samsung = IrBrandRepository { json }.getBrands().first { it.brandName.equals("Samsung", true) }
    val session = SmartMatchSession(samsung)
    assertEquals(0, session.currentIndex)
    if (session.totalCandidates > 1) {
        assertTrue(session.markCurrentRejected())
        assertEquals(1, session.currentIndex)
    }
    val saved = session.buildSavedRemote("Samsung Phòng ngủ")
    assertEquals("Samsung Phòng ngủ", saved.name)
    assertTrue(saved.irKeys.containsKey(TvKey.POWER))
}
```

- [ ] **Step 2: Chạy test để xác nhận fail**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest`
Expected: FAIL.

- [ ] **Step 3: Tạo `assets/ir_tv_brands.json` với bộ mã thực tế của 10 hãng TV (Samsung, LG, Sony, TCL, Xiaomi, Panasonic, Philips, Toshiba, Sharp, Hisense — đầy đủ 26 phím chuẩn) và cài đặt `IrBrandRepository`, `SmartMatchSession`**

- [ ] **Step 4: Chạy lại unit test xác nhận pass**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest`
Expected: PASS.

- [ ] **Step 5: Commit Task 3**

```bash
git add app/src/main/assets/ir_tv_brands.json app/src/main/java/com/study/zazatvremote/core/ir/database app/src/test/java/com/study/zazatvremote/core/ir/SmartMatchSessionTest.kt
git commit -m "feat(ir-db): add 10-brand TV IR database and step-by-step SmartMatchSession"
```

---

### Task 4: Quét mạng LAN bằng SSDP (`239.255.255.250:1900`) & Phân tích XML Thiết bị UPnP An toàn

**Files:**
- Create: `app/src/main/java/com/study/zazatvremote/core/wifi/discovery/{DiscoveredWifiTv.kt, SsdpResponseParser.kt, UpnpDeviceXmlParser.kt, SsdpDiscoveryScanner.kt}`
- Test: `app/src/test/java/com/study/zazatvremote/core/wifi/SsdpAndUpnpParserTest.kt`

**Interfaces:**
- Consumes: `WifiTvProtocol`, `SavedTvRemote`, `RemoteMode` (Task 1).
- Produces:
  - `data class DiscoveredWifiTv(val usn: String, val host: String, val port: Int, val friendlyName: String, val manufacturer: String, val modelName: String, val protocol: WifiTvProtocol, val locationUrl: String?, val renderingControlUrl: String? = null)` với `fun toSavedRemote(customName: String = friendlyName): SavedTvRemote`.
  - `object SsdpResponseParser { fun parse(rawPacket: String, senderIp: String): SsdpHeaders? }` — đọc không phân biệt hoa thường các header `LOCATION`, `ST`, `USN`, `SERVER`.
  - `object UpnpDeviceXmlParser { fun parse(xml: String, baseLocationUrl: String): UpnpDeviceDetails }` — chặn XXE/DOCTYPE (`disallow-doctype-decl`), trích `friendlyName`, `manufacturer`, `modelName`, tìm `urn:schemas-upnp-org:service:RenderingControl:1` -> chuẩn hóa `controlURL` thành URL tuyệt đối dựa trên `URI(baseLocationUrl).resolve(...)`, và phân loại `WifiTvProtocol` + cổng mặc định (`SAMSUNG_TIZEN` `:8002`, `LG_WEBOS` `:3000`, `ROKU_ECP` `:8060`, còn lại `DLNA_UPNP`).
  - `class SsdpDiscoveryScanner(private val context: Context, private val httpClient: OkHttpClient)` với `fun scanLan(timeoutMs: Long = 3500L): Flow<DiscoveredWifiTv>` (giữ `WifiManager.MulticastLock("zaza_ssdp_lock")` trong khối `try/finally`, gửi `M-SEARCH` cho `ssdp:all`, `roku:ecp`, `urn:schemas-upnp-org:device:MediaRenderer:1`, `urn:dial-multiscreen-org:service:dial:1`).

- [ ] **Step 1: Viết failing tests kiểm tra phân tích SSDP lowercase headers, ghép `controlURL` tương đối (Review Focus #3), nhận diện Samsung/LG/Roku/DLNA và chặn XXE DOCTYPE (Review Focus #4)**

```kotlin
@Test
fun ssdpAndUpnpParser_resolvesCaseInsensitiveHeadersAndRelativeControlUrl() {
    val packet = "HTTP/1.1 200 OK\r\nlocation: http://192.168.1.88:49152/rootDesc.xml\r\nusn: uuid:tv-1\r\nst: upnp:rootdevice\r\nserver: Linux UPnP/1.0\r\n\r\n"
    val headers = SsdpResponseParser.parse(packet, "192.168.1.88")
    assertNotNull(headers)
    assertEquals("http://192.168.1.88:49152/rootDesc.xml", headers?.location)

    val xml = """
        <root xmlns="urn:schemas-upnp-org:device-1-0">
          <device>
            <friendlyName>Sony Bravia</friendlyName>
            <manufacturer>Sony Corporation</manufacturer>
            <serviceList>
              <service>
                <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                <controlURL>upnp/control/render</controlURL>
              </service>
            </serviceList>
          </device>
        </root>
    """.trimIndent()
    val details = UpnpDeviceXmlParser.parse(xml, headers!!.location!!)
    assertEquals("http://192.168.1.88:49152/upnp/control/render", details.renderingControlUrl)
    assertEquals(WifiTvProtocol.DLNA_UPNP, details.detectedProtocol)
}

@Test
fun upnpDeviceXmlParser_rejectsDoctypeXxePayloadSafely() {
    val xxeXml = """
        <?xml version="1.0"?>
        <!DOCTYPE lolz [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
        <root><device><friendlyName>&xxe;</friendlyName></device></root>
    """.trimIndent()
    assertThrows(Exception::class.java) {
        UpnpDeviceXmlParser.parse(xxeXml, "http://192.168.1.99:8080/desc.xml")
    }
}
```

- [ ] **Step 2: Chạy test để xác nhận fail**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest`
Expected: FAIL.

- [ ] **Step 3: Cài đặt `DiscoveredWifiTv`, `SsdpResponseParser`, `UpnpDeviceXmlParser` và `SsdpDiscoveryScanner`**

- [ ] **Step 4: Chạy lại unit test xác nhận pass**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest`
Expected: PASS.

- [ ] **Step 5: Commit Task 4**

```bash
git add app/src/main/java/com/study/zazatvremote/core/wifi/discovery app/src/test/java/com/study/zazatvremote/core/wifi/SsdpAndUpnpParserTest.kt
git commit -m "feat(wifi-discovery): implement SSDP multicast scanner and XXE-safe UPnP parser"
```

---

### Task 5: Cài đặt 4 Driver Smart TV Wi-Fi (`SamsungTizen`, `LgWebOs`, `RokuEcp`, `DlnaUpnp`) & `WifiTvTransport`

**Files:**
- Create: `app/src/main/java/com/study/zazatvremote/core/wifi/driver/{WifiTvDriver.kt, LanTlsHelper.kt, SamsungTizenDriver.kt, LgWebOsDriver.kt, RokuEcpDriver.kt, DlnaUpnpDriver.kt}`
- Create: `app/src/main/java/com/study/zazatvremote/core/wifi/WifiTvTransport.kt`
- Test: `app/src/test/java/com/study/zazatvremote/core/wifi/WifiDriversPayloadTest.kt`

**Interfaces:**
- Consumes: `TvKey`, `WifiTvProtocol`, `SavedTvRemote`, `TransportResult`, `TvTransport` (Task 1).
- Produces:
  - `interface WifiTvDriver { suspend fun sendKey(key: TvKey): TransportResult; fun close() }`
  - `SamsungTizenDriver(host: String, port: Int = 8002, initialToken: String?, client: OkHttpClient, onTokenReceived: (String) -> Unit)` — dựng URL `ws/wss` với `name=<Base64UrlSafeNoWrap("ZazaTvRemote Study")>` và `&token=<token>` khi có; ánh xạ `TvKey` sang mã `KEY_*` của Tizen (`KEY_POWER`, `KEY_VOLUP`, `KEY_VOLDOWN`, `KEY_MUTE`, `KEY_CHUP`, `KEY_CHDOWN`, `KEY_UP`..`KEY_ENTER`, `KEY_RETURN`, `KEY_HOME`, `KEY_MENU`, `KEY_SOURCE`, `KEY_0`..`KEY_9`); bóc `data.token` từ gói `ms.channel.connect` và báo `PairingRequired` nếu nhận `ms.channel.unauthorized` / timeout chờ bấm Allow trên TV.
  - `LgWebOsDriver(host: String, port: Int = 3000, initialClientKey: String?, client: OkHttpClient, onClientKeyReceived: (String) -> Unit)` — thực hiện `register` handshake với manifest quyền điều khiển (`CONTROL_AUDIO`, `CONTROL_POWER`, `CONTROL_INPUT_JOYSTICK`, `CONTROL_MOUSE_AND_KEYBOARD`), lưu `client-key` khi nhận `registered`, gửi SSAP request cho `VOL_UP/VOL_DOWN/MUTE/POWER` và mở socket phụ từ `ssap://com.webos.service.networkinput/getPointerInputSocket` gửi frame `type:button\nname:<KEY>\n\n` cho điều hướng/kênh/số.
  - `RokuEcpDriver(host: String, port: Int = 8060, client: OkHttpClient)` — gửi `POST http://<host>:<port>/keypress/<RokuKey>` với body rỗng.
  - `DlnaUpnpDriver(controlUrl: String, client: OkHttpClient)` — gửi SOAP `GetVolume` / `SetVolume` (±2 đơn vị trong khoảng `0..100`) / `GetMute` / `SetMute` tới `urn:schemas-upnp-org:service:RenderingControl:1`; trả `TransportResult.UnsupportedKey` rõ ràng với các phím điều hướng không thuộc chuẩn `RenderingControl`.
  - `class WifiTvTransport(remote: SavedTvRemote, httpClient: OkHttpClient, onTokenUpdated: (String) -> Unit) : TvTransport`.

- [ ] **Step 1: Viết failing tests kiểm tra URL/Base64/token extraction của Samsung (Review Focus #5), frame SSAP/button của LG webOS, đường dẫn Roku ECP và SOAP envelope DLNA**

```kotlin
@Test
fun samsungTizen_buildsNoWrapBase64UrlAndExtractsPairingToken() {
    val url = SamsungTizenDriver.buildEndpointUrl(
        host = "192.168.1.50", port = 8002, appName = "Zaza Tv Study", token = "998877"
    )
    assertFalse(url.contains("\n"))
    assertTrue(url.startsWith("wss://192.168.1.50:8002/api/v2/channels/samsung.remote.control?name="))
    assertTrue(url.endsWith("&token=998877"))

    val connectMsg = """{"event":"ms.channel.connect","data":{"id":"1","token":"55443322"}}"""
    assertEquals("55443322", SamsungTizenDriver.extractTokenIfPresent(connectMsg))
}

@Test
fun lgWebOsAndRokuAndDlna_buildExactProtocolPayloads() {
    assertEquals("type:button\nname:UP\n\n", LgWebOsDriver.buildButtonSocketFrame(TvKey.DPAD_UP))
    assertEquals("http://192.168.1.60:8060/keypress/VolumeUp", RokuEcpDriver.buildKeyUrl("192.168.1.60", 8060, TvKey.VOL_UP))
    val soap = DlnaUpnpDriver.buildSetVolumeSoap(desiredVolume = 24)
    assertTrue(soap.contains("<u:SetVolume xmlns:u=\"urn:schemas-upnp-org:service:RenderingControl:1\">"))
    assertTrue(soap.contains("<DesiredVolume>24</DesiredVolume>"))
}
```

- [ ] **Step 2: Chạy test để xác nhận fail**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest`
Expected: FAIL.

- [ ] **Step 3: Cài đặt `LanTlsHelper`, 4 driver Wi-Fi TV và `WifiTvTransport`**

- [ ] **Step 4: Chạy lại unit test xác nhận pass**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest`
Expected: PASS.

- [ ] **Step 5: Commit Task 5**

```bash
git add app/src/main/java/com/study/zazatvremote/core/wifi app/src/test/java/com/study/zazatvremote/core/wifi/WifiDriversPayloadTest.kt
git commit -m "feat(wifi-drivers): add Samsung Tizen, LG webOS, Roku ECP, and DLNA UPnP drivers"
```

---

### Task 6: Xây dựng 4 Màn hình UI Material 3 (`ViewBinding`), Rung phản hồi, Log Kỹ thuật & Build APK Hoàn chỉnh

**Files:**
- Create: `app/src/main/res/layout/{activity_main.xml, item_saved_remote.xml, activity_add_ir_tv.xml, dialog_pronto_hex.xml, activity_add_wifi_tv.xml, item_discovered_tv.xml, dialog_manual_wifi.xml, activity_remote_control.xml, bottom_sheet_numpad.xml}`
- Create: `app/src/main/res/drawable/` (vector icons cho nguồn, D-Pad, âm lượng, kênh, IR, Wi-Fi)
- Modify: `app/src/main/res/values/{strings.xml, colors.xml, themes.xml}`, `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/java/com/study/zazatvremote/ui/main/{MainActivity.kt, SavedRemoteAdapter.kt}`
- Create: `app/src/main/java/com/study/zazatvremote/ui/ir/AddIrTvActivity.kt`
- Create: `app/src/main/java/com/study/zazatvremote/ui/wifi/{AddWifiTvActivity.kt, DiscoveredTvAdapter.kt}`
- Create: `app/src/main/java/com/study/zazatvremote/ui/remote/RemoteControlActivity.kt`

**Interfaces:**
- Consumes: Toàn bộ domain, `SavedRemoteRepository`, `IrBrandRepository`, `SmartMatchSession`, `ProntoHexDecoder`, `IrHardwareTransmitter`, `IrTvTransport`, `SsdpDiscoveryScanner`, `WifiTvTransport` (Tasks 1–5).
- Produces:
  - `MainActivity`: Banner kiểm tra trực tiếp `ConsumerIrManager.hasIrEmitter()` (kèm dải Hz hỗ trợ) & trạng thái mạng Wi-Fi hiện tại; danh sách `RecyclerView` các Remote đã lưu (mở hoặc xóa); 2 nút thêm mới (**Thêm TV Hồng ngoại** / **Quét TV Wi-Fi**).
  - `AddIrTvActivity`: Chọn hãng TV -> giao diện **Smart Match** hiển thị bộ mã thứ `i/N`, 3 nút bấm phát sóng thật ngay lập tức (`POWER`, `VOL_UP`, `MUTE`), nút **"Không nhận - Thử mã tiếp"** và **"TV đã nhận - Lưu Remote"**, kèm nút mở hộp thoại dán mã **Pronto Hex** tùy chỉnh để kiểm tra/lưu.
  - `AddWifiTvActivity`: Nút quét mạng LAN bằng `SsdpDiscoveryScanner` (cập nhật danh sách TV tìm thấy theo thời gian thực, chọn để lưu và mở màn hình điều khiển) + hộp thoại **Nhập IP thủ công** (`host`, `port`, `WifiTvProtocol`).
  - `RemoteControlActivity`: Nhận `extra_remote_id`, khởi tạo `IrTvTransport` hoặc `WifiTvTransport` tương ứng, gắn toàn bộ 26 phím `TvKey` (kèm `BottomSheetDialog` cho phím số `0..9`), rung phản hồi xúc giác nhẹ khi nhấn phím và cập nhật hộp **Nhật ký Tín hiệu Thực tế** ở cuối màn hình với thông tin kỹ thuật thật từ `TransportResult` (hoặc hướng dẫn bấm *Allow* trên TV khi `PairingRequired`).

- [ ] **Step 1: Tạo các vector drawable, màu sắc Material 3 và 9 file layout XML (`ViewBinding`)**

- [ ] **Step 2: Cài đặt `MainActivity`, `AddIrTvActivity`, `AddWifiTvActivity`, `RemoteControlActivity` và khai báo đầy đủ Activity trong `AndroidManifest.xml`**

- [ ] **Step 3: Chạy kiểm tra toàn diện Unit Tests, Android Lint và đóng gói APK (`assembleDebug`)**

Run: `JAVA_HOME=/media/thai/420af88b-a1a2-423f-af3a-ed7a3f52c537/home/thaiv1/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2 ./gradlew testDebugUnitTest lintDebug assembleDebug`
Expected: `BUILD SUCCESSFUL`, 0 lỗi biên dịch, sinh ra file `/home/thai/StudioProjects/ZazaTvRemote/app/build/outputs/apk/debug/app-debug.apk`.

- [ ] **Step 4: Kiểm tra APK đầu ra bằng `aapt2 dump badging`**

Run: `/home/thai/Android/Sdk/build-tools/36.1.0/aapt2 dump badging /home/thai/StudioProjects/ZazaTvRemote/app/build/outputs/apk/debug/app-debug.apk | head -n 20` (hoặc bản `aapt2` mới nhất trong `build-tools`)
Expected: Hiển thị `package: name='com.study.zazatvremote'`, quyền `TRANSMIT_IR`, `INTERNET`, `CHANGE_WIFI_MULTICAST_STATE` và `launchable-activity: name='com.study.zazatvremote.ui.main.MainActivity'`.

- [ ] **Step 5: Commit hoàn tất Task 6**

```bash
git add .
git commit -m "feat(ui): implement Material 3 TV remote screens and verify APK build"
```
