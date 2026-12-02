package com.study.zazatvremote.core.wifi.discovery

import com.study.zazatvremote.domain.model.WifiTvProtocol

/**
 * Hợp nhất kết quả quét từ nhiều nguồn (mDNS _androidtvremote2, _googlecast, _viziocast, _amzn-wplay + SSDP UPnP/DIAL)
 * trên cùng một IP LAN:
 * - Giữ giao thức điều khiển đầy đủ phím có độ ưu tiên cao nhất (VD: ANDROID_TV_REMOTE thay vì DLNA_UPNP).
 * - Giữ lại `renderingControlUrl` từ bản tin DLNA để phục vụ cơ chế Tự động Check IR qua mạng LAN (`IrLanVerifier`).
 */
class NearbyTvMerger {

    private val byHost = LinkedHashMap<String, DiscoveredWifiTv>()

    @Synchronized
    fun upsert(candidate: DiscoveredWifiTv): DiscoveredWifiTv {
        val key = candidate.host.trim()
        val existing = byHost[key]
        if (existing == null) {
            byHost[key] = candidate
            return candidate
        }

        val candRank = protocolPriority(candidate.protocol)
        val existRank = protocolPriority(existing.protocol)
        val primary = if (candRank > existRank) candidate else existing
        val secondary = if (primary === candidate) existing else candidate

        val mergedName = chooseFriendlyName(primary.friendlyName, secondary.friendlyName, key)
        val mergedManufacturer = chooseSpecificBrand(primary.manufacturer, secondary.manufacturer)
        val mergedModel = primary.modelName.ifBlank { secondary.modelName }
        val mergedLocation = primary.locationUrl ?: secondary.locationUrl
        val mergedRenderUrl = primary.renderingControlUrl ?: secondary.renderingControlUrl

        val merged = primary.copy(
            friendlyName = mergedName,
            manufacturer = mergedManufacturer,
            modelName = mergedModel,
            locationUrl = mergedLocation,
            renderingControlUrl = mergedRenderUrl
        )
        byHost[key] = merged
        return merged
    }

    @Synchronized
    fun snapshot(): List<DiscoveredWifiTv> = byHost.values.toList()

    @Synchronized
    fun clear() {
        byHost.clear()
    }

    private fun chooseFriendlyName(a: String, b: String, host: String): String {
        val aGeneric = isGenericLabel(a, host)
        val bGeneric = isGenericLabel(b, host)
        return when {
            !aGeneric && bGeneric -> a
            aGeneric && !bGeneric -> b
            b.length > a.length && !bGeneric -> b
            else -> a.ifBlank { b }
        }
    }

    private fun isGenericLabel(label: String, host: String): Boolean {
        val low = label.trim().lowercase()
        return low.isEmpty() ||
            low.contains(host) ||
            low.endsWith("mediarenderer") ||
            low == "smart tv" ||
            low.startsWith("dlna")
    }

    private fun chooseSpecificBrand(a: String, b: String): String {
        val generic = setOf("", "android tv", "google tv", "dlna tv", "smart tv")
        val aGen = a.trim().lowercase() in generic
        val bGen = b.trim().lowercase() in generic
        return when {
            !aGen -> a
            !bGen -> b
            else -> a.ifBlank { b }
        }
    }

    companion object {
        fun protocolPriority(protocol: WifiTvProtocol): Int = when (protocol) {
            WifiTvProtocol.SAMSUNG_TIZEN -> 100
            WifiTvProtocol.LG_WEBOS -> 100
            WifiTvProtocol.ROKU_ECP -> 100
            WifiTvProtocol.ANDROID_TV_REMOTE -> 95
            WifiTvProtocol.VIZIO_SMARTCAST -> 92
            WifiTvProtocol.SONY_BRAVIA_IRCC -> 90
            WifiTvProtocol.PANASONIC_VIERA -> 88
            WifiTvProtocol.PHILIPS_JOINTSPACE -> 88
            WifiTvProtocol.XIAOMI_MITV_HTTP -> 87
            WifiTvProtocol.FIRE_TV_ADB -> 85
            WifiTvProtocol.DLNA_UPNP -> 20
        }
    }
}
