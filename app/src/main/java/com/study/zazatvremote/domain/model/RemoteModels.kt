package com.study.zazatvremote.domain.model

enum class RemoteMode {
    IR,
    WIFI,
    HYBRID
}

enum class IrProtocolType(val displayName: String) {
    NEC("NEC (38 kHz)"),
    NEC_EXT("NEC Extended 16-bit (38 kHz)"),
    NECX("NECx (38 kHz)"),
    NEC42("NEC 42-bit (38 kHz)"),
    NEC42_EXT("NEC 42-bit Ext (38 kHz)"),
    SAMSUNG32("Samsung32 (38 kHz)"),
    SONY_SIRC("Sony SIRC (40 kHz)"),
    RC5("Philips RC5 (36 kHz)"),
    RC6("Philips RC6 (36 kHz)"),
    KASEIKYO("Panasonic / Kaseikyo (37 kHz)"),
    JVC("JVC (38 kHz)"),
    SHARP("Sharp (38 kHz)"),
    RCA("RCA (56 kHz)"),
    RCA_38("TCL / Thomson RCA-38 (38 kHz)"),
    XIAOMI("Xiaomi 20-bit (38 kHz)"),
    PRONTO_HEX("Pronto Hex"),
    RAW("Raw IR Timing")
}

enum class WifiTvProtocol(val displayName: String, val defaultPort: Int) {
    ANDROID_TV_REMOTE("Android TV / Google TV (TLS v2)", 6466),
    SAMSUNG_TIZEN("Samsung Tizen (WebSocket)", 8002),
    LG_WEBOS("LG webOS (SSAP WebSocket)", 3000),
    ROKU_ECP("Roku TV (HTTP ECP)", 8060),
    SONY_BRAVIA_IRCC("Sony Bravia (HTTP IRCC)", 80),
    PANASONIC_VIERA("Panasonic Viera (NRC SOAP)", 55000),
    PHILIPS_JOINTSPACE("Philips JointSpace (HTTP JSON)", 1925),
    VIZIO_SMARTCAST("Vizio SmartCast (HTTPS)", 7345),
    XIAOMI_MITV_HTTP("Xiaomi Mi TV / PatchWall (HTTP)", 6095),
    FIRE_TV_ADB("Amazon Fire TV (ADB LAN)", 5555),
    DLNA_UPNP("DLNA / UPnP (RenderingControl)", 49152)
}

data class IrKeySpec(
    val protocol: IrProtocolType,
    val address: Int = 0,
    val subdevice: Int? = null,
    val command: Int = 0,
    val bitCount: Int? = null,
    val oemId: Int? = null,
    val frequencyHz: Int? = null,
    val prontoHex: String? = null,
    val rawPattern: List<Int>? = null
) {
    val effectiveBitCount: Int
        get() = bitCount?.takeIf { it > 0 } ?: 32

    val effectiveOemId: Int
        get() = oemId?.takeIf { it > 0 } ?: 0x2002

    val effectiveFrequencyHz: Int
        get() = frequencyHz?.takeIf { it > 0 } ?: 38000
}

data class SavedTvRemote(
    val id: String,
    val name: String,
    val brand: String,
    val mode: RemoteMode,
    val irKeys: Map<TvKey, IrKeySpec> = emptyMap(),
    val wifiHost: String? = null,
    val wifiPort: Int? = null,
    val wifiProtocol: WifiTvProtocol? = null,
    val controlUrl: String? = null,
    val authToken: String? = null
)
