package com.study.zazatvremote.domain.model

enum class RemoteMode {
    IR,
    WIFI
}

enum class IrProtocolType(val displayName: String) {
    NEC("NEC (38 kHz)"),
    SAMSUNG32("Samsung32 (38 kHz)"),
    SONY_SIRC("Sony SIRC (40 kHz)"),
    RC5("Philips RC5 (36 kHz)"),
    PRONTO_HEX("Pronto Hex")
}

enum class WifiTvProtocol(val displayName: String, val defaultPort: Int) {
    SAMSUNG_TIZEN("Samsung Tizen (WebSocket)", 8002),
    LG_WEBOS("LG webOS (SSAP WebSocket)", 3000),
    ROKU_ECP("Roku TV (HTTP ECP)", 8060),
    DLNA_UPNP("DLNA / UPnP (RenderingControl)", 49152)
}

data class IrKeySpec(
    val protocol: IrProtocolType,
    val address: Int = 0,
    val command: Int = 0,
    val bitCount: Int = 32,
    val prontoHex: String? = null
)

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
