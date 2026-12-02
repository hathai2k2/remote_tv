package com.study.zazatvremote.core.wifi.discovery

import com.study.zazatvremote.domain.model.RemoteMode
import com.study.zazatvremote.domain.model.SavedTvRemote
import com.study.zazatvremote.domain.model.WifiTvProtocol
import java.util.UUID

data class DiscoveredWifiTv(
    val usn: String,
    val host: String,
    val port: Int,
    val friendlyName: String,
    val manufacturer: String,
    val modelName: String,
    val protocol: WifiTvProtocol,
    val locationUrl: String?,
    val renderingControlUrl: String? = null
) {
    fun toSavedRemote(customName: String = friendlyName): SavedTvRemote {
        val cleanName = customName.trim().ifEmpty { "$manufacturer TV ($host)" }
        val cleanBrand = manufacturer.trim().ifEmpty {
            when (protocol) {
                WifiTvProtocol.ANDROID_TV_REMOTE -> "Android TV"
                WifiTvProtocol.SAMSUNG_TIZEN -> "Samsung"
                WifiTvProtocol.LG_WEBOS -> "LG"
                WifiTvProtocol.ROKU_ECP -> "Roku"
                WifiTvProtocol.SONY_BRAVIA_IRCC -> "Sony"
                WifiTvProtocol.PANASONIC_VIERA -> "Panasonic"
                WifiTvProtocol.PHILIPS_JOINTSPACE -> "Philips"
                WifiTvProtocol.VIZIO_SMARTCAST -> "Vizio"
                WifiTvProtocol.XIAOMI_MITV_HTTP -> "Xiaomi"
                WifiTvProtocol.FIRE_TV_ADB -> "Fire TV"
                WifiTvProtocol.DLNA_UPNP -> "DLNA TV"
            }
        }
        return SavedTvRemote(
            id = "wifi_${host.replace('.', '_')}_${protocol.name.lowercase()}_${UUID.randomUUID().toString().take(6)}",
            name = cleanName,
            brand = cleanBrand,
            mode = RemoteMode.WIFI,
            wifiHost = host,
            wifiPort = port,
            wifiProtocol = protocol,
            controlUrl = renderingControlUrl
        )
    }
}
