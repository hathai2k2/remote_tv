package com.study.zazatvremote.core.wifi.discovery

import com.study.zazatvremote.domain.model.WifiTvProtocol
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URI
import java.util.Locale
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

data class UpnpDeviceDetails(
    val friendlyName: String,
    val manufacturer: String,
    val modelName: String,
    val renderingControlUrl: String?,
    val detectedProtocol: WifiTvProtocol,
    val controlPort: Int
)

object UpnpDeviceXmlParser {

    fun parse(xml: String, baseLocationUrl: String, stHeader: String? = null, serverHeader: String? = null): UpnpDeviceDetails {
        val upperSample = xml.uppercase(Locale.US)
        if (upperSample.contains("<!DOCTYPE") || upperSample.contains("<!ENTITY")) {
            throw SecurityException("Từ chối tài liệu XML UPnP chứa khai báo DOCTYPE/ENTITY không an toàn")
        }

        val dbf = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }

        val doc = dbf.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val root = doc.documentElement

        val friendlyName = firstTagText(root, "friendlyName").ifEmpty { "Smart TV" }
        val manufacturer = firstTagText(root, "manufacturer")
        val modelName = firstTagText(root, "modelName")

        var renderingControlUrl: String? = null
        var hasSonyIrcc = false
        var hasPanasonicNrc = false
        val services = root.getElementsByTagNameNS("*", "service")
        val serviceNodes = if (services.length > 0) services else root.getElementsByTagName("service")
        for (i in 0 until serviceNodes.length) {
            val serviceEl = serviceNodes.item(i) as? Element ?: continue
            val serviceType = firstTagText(serviceEl, "serviceType")
            if (serviceType.contains("RenderingControl", ignoreCase = true) && renderingControlUrl == null) {
                val rawControl = firstTagText(serviceEl, "controlURL")
                if (rawControl.isNotEmpty()) {
                    renderingControlUrl = resolveSameHostUrlOrNull(baseLocationUrl, rawControl)
                }
            }
            if (serviceType.contains("schemas-sony-com:service:IRCC", ignoreCase = true)) {
                hasSonyIrcc = true
            }
            if (serviceType.contains("p00NetworkControl", ignoreCase = true)) {
                hasPanasonicNrc = true
            }
        }

        val combinedMeta = listOfNotNull(friendlyName, manufacturer, modelName, stHeader, serverHeader, baseLocationUrl)
            .joinToString(" ")
            .lowercase(Locale.US)

        val baseUri = runCatching { URI(baseLocationUrl) }.getOrNull()
        val isRokuEcpTarget = stHeader?.contains("roku:ecp", ignoreCase = true) == true
        val detectedProtocol = when {
            combinedMeta.contains("roku") || isRokuEcpTarget ->
                WifiTvProtocol.ROKU_ECP
            combinedMeta.contains("webos") || combinedMeta.contains("lg electronics") ||
                LG_WORD_REGEX.containsMatchIn(combinedMeta) ->
                WifiTvProtocol.LG_WEBOS
            combinedMeta.contains("samsung") || combinedMeta.contains("tizen") ->
                WifiTvProtocol.SAMSUNG_TIZEN
            hasSonyIrcc || stHeader?.contains("schemas-sony-com:service:IRCC", ignoreCase = true) == true ->
                WifiTvProtocol.SONY_BRAVIA_IRCC
            hasPanasonicNrc || stHeader?.contains("p00NetworkControl", ignoreCase = true) == true ||
                (combinedMeta.contains("panasonic") && baseUri?.port == 55000) ->
                WifiTvProtocol.PANASONIC_VIERA
            manufacturer.contains("amazon", ignoreCase = true) ||
                combinedMeta.contains("fire tv") ||
                modelName.uppercase(Locale.US).startsWith("AFT") ->
                WifiTvProtocol.FIRE_TV_ADB
            combinedMeta.contains("jointspace") ->
                WifiTvProtocol.PHILIPS_JOINTSPACE
            combinedMeta.contains("vizio") && combinedMeta.contains("smartcast") ->
                WifiTvProtocol.VIZIO_SMARTCAST
            else -> WifiTvProtocol.DLNA_UPNP
        }

        val port = when (detectedProtocol) {
            WifiTvProtocol.ANDROID_TV_REMOTE -> 6466
            WifiTvProtocol.SAMSUNG_TIZEN -> 8002
            WifiTvProtocol.LG_WEBOS -> 3000
            WifiTvProtocol.ROKU_ECP -> if (isRokuEcpTarget && (baseUri?.port ?: -1) > 0) baseUri!!.port else 8060
            WifiTvProtocol.SONY_BRAVIA_IRCC -> 80
            WifiTvProtocol.PANASONIC_VIERA -> 55000
            WifiTvProtocol.PHILIPS_JOINTSPACE -> 1925
            WifiTvProtocol.VIZIO_SMARTCAST -> 7345
            WifiTvProtocol.XIAOMI_MITV_HTTP -> 6095
            WifiTvProtocol.FIRE_TV_ADB -> 5555
            WifiTvProtocol.DLNA_UPNP -> if ((baseUri?.port ?: -1) > 0) baseUri!!.port else 80
        }

        return UpnpDeviceDetails(
            friendlyName = friendlyName,
            manufacturer = manufacturer,
            modelName = modelName,
            renderingControlUrl = renderingControlUrl,
            detectedProtocol = detectedProtocol,
            controlPort = port
        )
    }

    private fun firstTagText(parent: Element, localName: String): String {
        val nsList = parent.getElementsByTagNameNS("*", localName)
        val node = if (nsList.length > 0) nsList.item(0) else parent.getElementsByTagName(localName).item(0)
        return node?.textContent?.trim().orEmpty()
    }

    fun resolveUrl(baseLocationUrl: String, controlUrl: String): String {
        val trimmed = controlUrl.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        val safeRelative = if (trimmed.startsWith("//")) {
            "/" + trimmed.trimStart('/')
        } else {
            trimmed
        }
        val base = URI(baseLocationUrl.trim())
        val normalizedBase = if (base.path.isNullOrEmpty()) {
            URI(base.scheme, base.userInfo, base.host, base.port, "/", base.query, base.fragment)
        } else {
            base
        }
        return normalizedBase.resolve(safeRelative).toString()
    }

    private fun resolveSameHostUrlOrNull(baseLocationUrl: String, controlUrl: String): String? = runCatching {
        val resolved = resolveUrl(baseLocationUrl, controlUrl)
        val baseUri = URI(baseLocationUrl.trim())
        val resolvedUri = URI(resolved)
        val scheme = resolvedUri.scheme?.lowercase(Locale.US)
        if (scheme != "http" && scheme != "https") return null
        if (!resolvedUri.host.equals(baseUri.host, ignoreCase = true)) return null
        resolved
    }.getOrNull()

    private val LG_WORD_REGEX = Regex("(^|[^a-z0-9])(lg|lge)($|[^a-z0-9])")
}
