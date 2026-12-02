package com.study.zazatvremote.domain.model

import com.study.zazatvremote.core.wifi.discovery.DiscoveredWifiTv
import java.util.Locale

data class MajorBrandEntry(
    val id: String,
    val displayName: String,
    val shortBadge: String,
    val accentHex: String,
    val irBrandId: String,
    val defaultWifiProtocol: WifiTvProtocol,
    val isOsPlatform: Boolean,
    val keywords: List<String>
)

object MajorBrandCatalog {

    val featuredEntries: List<MajorBrandEntry> = listOf(
        // Hàng 1: Android | Google TV | Fire TV
        MajorBrandEntry(
            id = "android",
            displayName = "Android",
            shortBadge = "AND",
            accentHex = "#4ADE80",
            irBrandId = "android",
            defaultWifiProtocol = WifiTvProtocol.ANDROID_TV_REMOTE,
            isOsPlatform = true,
            keywords = listOf("android tv", "androidtv", "shield", "mibox", "mi box", "mecool", "bravia", "atv")
        ),
        MajorBrandEntry(
            id = "google_tv",
            displayName = "Google TV",
            shortBadge = "GTV",
            accentHex = "#38BDF8",
            irBrandId = "google_tv",
            defaultWifiProtocol = WifiTvProtocol.ANDROID_TV_REMOTE,
            isOsPlatform = true,
            keywords = listOf("google tv", "googletv", "chromecast", "onn 4k")
        ),
        MajorBrandEntry(
            id = "fire_tv",
            displayName = "Fire TV",
            shortBadge = "FIRE",
            accentHex = "#FB923C",
            irBrandId = "fire_tv",
            defaultWifiProtocol = WifiTvProtocol.FIRE_TV_ADB,
            isOsPlatform = true,
            keywords = listOf("fire tv", "firetv", "amazon", "aftt", "aftmm", "aftka", "aftkrt", "omni")
        ),
        // Hàng 2: Roku | Samsung | TCL
        MajorBrandEntry(
            id = "roku",
            displayName = "Roku",
            shortBadge = "ROKU",
            accentHex = "#C084FC",
            irBrandId = "roku",
            defaultWifiProtocol = WifiTvProtocol.ROKU_ECP,
            isOsPlatform = true,
            keywords = listOf("roku")
        ),
        MajorBrandEntry(
            id = "samsung",
            displayName = "Samsung",
            shortBadge = "SAM",
            accentHex = "#60A5FA",
            irBrandId = "samsung",
            defaultWifiProtocol = WifiTvProtocol.SAMSUNG_TIZEN,
            isOsPlatform = false,
            keywords = listOf("samsung", "tizen", "qled")
        ),
        MajorBrandEntry(
            id = "tcl",
            displayName = "TCL",
            shortBadge = "TCL",
            accentHex = "#F87171",
            irBrandId = "tcl",
            defaultWifiProtocol = WifiTvProtocol.ANDROID_TV_REMOTE,
            isOsPlatform = false,
            keywords = listOf("tcl", "iffalcon", "ffalcon")
        ),
        // Hàng 3: Haier | LG | Sony
        MajorBrandEntry(
            id = "haier",
            displayName = "Haier",
            shortBadge = "HAI",
            accentHex = "#38BDF8",
            irBrandId = "haier",
            defaultWifiProtocol = WifiTvProtocol.ANDROID_TV_REMOTE,
            isOsPlatform = false,
            keywords = listOf("haier", "aqua")
        ),
        MajorBrandEntry(
            id = "lg",
            displayName = "LG",
            shortBadge = "LG",
            accentHex = "#F472B6",
            irBrandId = "lg",
            defaultWifiProtocol = WifiTvProtocol.LG_WEBOS,
            isOsPlatform = false,
            keywords = listOf("lg", "webos", "lge")
        ),
        MajorBrandEntry(
            id = "sony",
            displayName = "Sony",
            shortBadge = "SONY",
            accentHex = "#93C5FD",
            irBrandId = "sony",
            defaultWifiProtocol = WifiTvProtocol.ANDROID_TV_REMOTE,
            isOsPlatform = false,
            keywords = listOf("sony", "bravia")
        ),
        // Hàng 4: Sharp | Panasonic | Philips
        MajorBrandEntry(
            id = "sharp",
            displayName = "Sharp",
            shortBadge = "SHP",
            accentHex = "#FB7185",
            irBrandId = "sharp",
            defaultWifiProtocol = WifiTvProtocol.ANDROID_TV_REMOTE,
            isOsPlatform = false,
            keywords = listOf("sharp", "aquos")
        ),
        MajorBrandEntry(
            id = "panasonic",
            displayName = "Panasonic",
            shortBadge = "PANA",
            accentHex = "#38BDF8",
            irBrandId = "panasonic",
            defaultWifiProtocol = WifiTvProtocol.PANASONIC_VIERA,
            isOsPlatform = false,
            keywords = listOf("panasonic", "viera", "matsushita")
        ),
        MajorBrandEntry(
            id = "philips",
            displayName = "Philips",
            shortBadge = "PHI",
            accentHex = "#60A5FA",
            irBrandId = "philips",
            defaultWifiProtocol = WifiTvProtocol.PHILIPS_JOINTSPACE,
            isOsPlatform = false,
            keywords = listOf("philips", "tpvision", "tp vision", "ambilight")
        ),
        // Hàng 5: Vizio | Toshiba | Acer
        MajorBrandEntry(
            id = "vizio",
            displayName = "Vizio",
            shortBadge = "VIZ",
            accentHex = "#A78BFA",
            irBrandId = "vizio",
            defaultWifiProtocol = WifiTvProtocol.VIZIO_SMARTCAST,
            isOsPlatform = false,
            keywords = listOf("vizio", "smartcast")
        ),
        MajorBrandEntry(
            id = "toshiba",
            displayName = "Toshiba",
            shortBadge = "TOSH",
            accentHex = "#F87171",
            irBrandId = "toshiba",
            defaultWifiProtocol = WifiTvProtocol.ANDROID_TV_REMOTE,
            isOsPlatform = false,
            keywords = listOf("toshiba", "regza")
        ),
        MajorBrandEntry(
            id = "acer",
            displayName = "Acer",
            shortBadge = "ACER",
            accentHex = "#84CC16",
            irBrandId = "acer",
            defaultWifiProtocol = WifiTvProtocol.ANDROID_TV_REMOTE,
            isOsPlatform = false,
            keywords = listOf("acer", "indkal")
        ),
        // Hàng 6 mở rộng phổ biến tại VN: Xiaomi | Casper | Hisense
        MajorBrandEntry(
            id = "xiaomi",
            displayName = "Xiaomi",
            shortBadge = "MI",
            accentHex = "#FB923C",
            irBrandId = "xiaomi",
            defaultWifiProtocol = WifiTvProtocol.ANDROID_TV_REMOTE,
            isOsPlatform = false,
            keywords = listOf("xiaomi", "mi tv", "mitv", "redmi", "mibox", "mi box")
        ),
        MajorBrandEntry(
            id = "casper",
            displayName = "Casper",
            shortBadge = "CAS",
            accentHex = "#38BDF8",
            irBrandId = "casper",
            defaultWifiProtocol = WifiTvProtocol.ANDROID_TV_REMOTE,
            isOsPlatform = false,
            keywords = listOf("casper")
        ),
        MajorBrandEntry(
            id = "hisense",
            displayName = "Hisense",
            shortBadge = "HIS",
            accentHex = "#34D399",
            irBrandId = "hisense",
            defaultWifiProtocol = WifiTvProtocol.ANDROID_TV_REMOTE,
            isOsPlatform = false,
            keywords = listOf("hisense", "vidaa")
        )
    )

    fun findById(id: String): MajorBrandEntry? =
        featuredEntries.firstOrNull { it.id == id }

    fun matchHubIds(tv: DiscoveredWifiTv): Set<String> {
        val hay = "${tv.friendlyName} ${tv.manufacturer} ${tv.modelName}"
            .lowercase(Locale.US)
        val matched = LinkedHashSet<String>()

        for (entry in featuredEntries) {
            if (entry.keywords.any { kw -> containsWordOrPhrase(hay, kw) }) {
                matched.add(entry.id)
            }
        }

        when (tv.protocol) {
            WifiTvProtocol.ANDROID_TV_REMOTE -> {
                if ("google_tv" !in matched) matched.add("android")
                if (hay.contains("google tv") || hay.contains("googletv")) matched.add("google_tv")
            }
            WifiTvProtocol.SAMSUNG_TIZEN -> matched.add("samsung")
            WifiTvProtocol.LG_WEBOS -> matched.add("lg")
            WifiTvProtocol.ROKU_ECP -> matched.add("roku")
            WifiTvProtocol.SONY_BRAVIA_IRCC -> matched.add("sony")
            WifiTvProtocol.PANASONIC_VIERA -> matched.add("panasonic")
            WifiTvProtocol.PHILIPS_JOINTSPACE -> matched.add("philips")
            WifiTvProtocol.VIZIO_SMARTCAST -> matched.add("vizio")
            WifiTvProtocol.XIAOMI_MITV_HTTP -> matched.add("xiaomi")
            WifiTvProtocol.FIRE_TV_ADB -> matched.add("fire_tv")
            WifiTvProtocol.DLNA_UPNP -> Unit
        }
        return matched
    }

    /**
     * Ưu tiên chọn mã IR theo hãng phần cứng thực tế (VD: TCL, Sony, Toshiba...) trước khi
     * fallback sang nền tảng hệ điều hành (Roku, Fire TV, Google TV, Android TV).
     */
    fun resolvePrimaryIrBrandId(tv: DiscoveredWifiTv): String {
        val hubMatches = matchHubIds(tv)
        val hardwareMatch = featuredEntries.firstOrNull { !it.isOsPlatform && it.id in hubMatches }
        if (hardwareMatch != null) return hardwareMatch.irBrandId

        val osMatch = featuredEntries.firstOrNull { it.isOsPlatform && it.id in hubMatches }
        if (osMatch != null) return osMatch.irBrandId

        val manufSlug = tv.manufacturer.trim().lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
        return manufSlug.ifEmpty { "samsung" }
    }

    private fun containsWordOrPhrase(haystack: String, keyword: String): Boolean {
        val escaped = Regex.escape(keyword.lowercase(Locale.US))
        return Regex("(^|[^a-z0-9])$escaped($|[^a-z0-9])").containsMatchIn(haystack)
    }
}
