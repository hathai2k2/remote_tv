package com.study.zazatvremote.core.wifi.discovery

import com.study.zazatvremote.domain.model.WifiTvProtocol
import java.util.Locale

object MdnsServiceClassifier {

    private val AUDIO_ONLY_CAST_REGEX = Regex(
        "\\b(nest\\s*mini|home\\s*mini|nest\\s*audio|google\\s*home|nest\\s*hub|chromecast\\s*audio|jbl\\s*link)\\b",
        RegexOption.IGNORE_CASE
    )
    private val LG_WORD_REGEX = Regex("(^|[^a-z0-9])(lg|lge)($|[^a-z0-9])")

    fun classify(
        serviceType: String,
        serviceName: String,
        host: String,
        port: Int,
        txtAttributes: Map<String, String> = emptyMap()
    ): DiscoveredWifiTv? {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) return null

        val normType = serviceType.trim().lowercase(Locale.US).trimEnd('.')
        val txtLower = txtAttributes.entries.associate { (k, v) -> k.lowercase(Locale.US) to v.trim() }
        val fn = txtLower["fn"]?.takeIf { it.isNotBlank() }
            ?: txtLower["name"]?.takeIf { it.isNotBlank() }
            ?: txtLower["n"]?.takeIf { it.isNotBlank() }
            ?: serviceName.trim().ifEmpty { "Smart TV ($cleanHost)" }
        val md = txtLower["md"].orEmpty()
        val combined = "$serviceName $fn $md".lowercase(Locale.US)

        return when {
            normType.contains("_androidtvremote2._tcp") || normType.contains("_androidtvremote._tcp") -> {
                val ctlPort = if (port > 0 && port != 6467) port else 6466
                val manuf = inferManufacturer(combined).ifEmpty {
                    if (combined.contains("google tv") || combined.contains("chromecast")) "Google TV" else "Android TV"
                }
                DiscoveredWifiTv(
                    usn = "mdns:$cleanHost:androidtvremote2",
                    host = cleanHost,
                    port = ctlPort,
                    friendlyName = fn,
                    manufacturer = manuf,
                    modelName = md,
                    protocol = WifiTvProtocol.ANDROID_TV_REMOTE,
                    locationUrl = null,
                    renderingControlUrl = null
                )
            }

            normType.contains("_viziocast._tcp") -> {
                DiscoveredWifiTv(
                    usn = "mdns:$cleanHost:viziocast",
                    host = cleanHost,
                    port = if (port > 0) port else 7345,
                    friendlyName = fn,
                    manufacturer = "Vizio",
                    modelName = md.ifEmpty { serviceName },
                    protocol = WifiTvProtocol.VIZIO_SMARTCAST,
                    locationUrl = null,
                    renderingControlUrl = null
                )
            }

            normType.contains("_amzn-wplay._tcp") -> {
                val manuf = inferManufacturer(combined).ifEmpty { "Amazon" }
                DiscoveredWifiTv(
                    usn = "mdns:$cleanHost:firetv",
                    host = cleanHost,
                    port = 5555,
                    friendlyName = fn,
                    manufacturer = manuf,
                    modelName = md.ifEmpty { "Fire TV" },
                    protocol = WifiTvProtocol.FIRE_TV_ADB,
                    locationUrl = null,
                    renderingControlUrl = null
                )
            }

            normType.contains("_googlecast._tcp") -> {
                if (AUDIO_ONLY_CAST_REGEX.containsMatchIn(combined)) return null
                val proto = if (combined.contains("vizio") || combined.contains("smartcast")) {
                    WifiTvProtocol.VIZIO_SMARTCAST
                } else {
                    WifiTvProtocol.ANDROID_TV_REMOTE
                }
                val ctlPort = if (proto == WifiTvProtocol.VIZIO_SMARTCAST) 7345 else 6466
                val manuf = inferManufacturer(combined).ifEmpty {
                    if (combined.contains("google") || combined.contains("chromecast")) "Google TV" else "Android TV"
                }
                DiscoveredWifiTv(
                    usn = "mdns:$cleanHost:googlecast",
                    host = cleanHost,
                    port = ctlPort,
                    friendlyName = fn,
                    manufacturer = manuf,
                    modelName = md,
                    protocol = proto,
                    locationUrl = null,
                    renderingControlUrl = null
                )
            }

            else -> null
        }
    }

    private fun inferManufacturer(combinedLower: String): String = when {
        combinedLower.contains("samsung") -> "Samsung"
        combinedLower.contains("sony") || combinedLower.contains("bravia") -> "Sony"
        combinedLower.contains("tcl") || combinedLower.contains("iffalcon") -> "TCL"
        combinedLower.contains("haier") || combinedLower.contains("aqua") -> "Haier"
        combinedLower.contains("webos") || LG_WORD_REGEX.containsMatchIn(combinedLower) -> "LG"
        combinedLower.contains("sharp") || combinedLower.contains("aquos") -> "Sharp"
        combinedLower.contains("panasonic") || combinedLower.contains("viera") -> "Panasonic"
        combinedLower.contains("philips") || combinedLower.contains("ambilight") -> "Philips"
        combinedLower.contains("vizio") -> "Vizio"
        combinedLower.contains("toshiba") || combinedLower.contains("regza") -> "Toshiba"
        combinedLower.contains("acer") -> "Acer"
        combinedLower.contains("hisense") -> "Hisense"
        combinedLower.contains("xiaomi") || combinedLower.contains("mi tv") || combinedLower.contains("mibox") -> "Xiaomi"
        combinedLower.contains("casper") -> "Casper"
        combinedLower.contains("coocaa") || combinedLower.contains("skyworth") -> "Skyworth"
        else -> ""
    }
}
