package com.study.zazatvremote.core.wifi.discovery

import android.content.Context
import android.net.wifi.WifiManager
import com.study.zazatvremote.domain.model.WifiTvProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.util.Collections
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Quét Smart TV trong mạng LAN qua UDP Multicast SSDP (239.255.255.250:1900),
 * tương tự cơ chế searchBySsdp + WifiManager.MulticastLock của ZaZa Remote.
 */
class SsdpDiscoveryScanner(
    private val context: Context,
    httpClient: OkHttpClient
) {
    private val xmlClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(1200, TimeUnit.MILLISECONDS)
        .readTimeout(1200, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .build()

    fun scanLan(timeoutMs: Long = 3500L): Flow<DiscoveredWifiTv> = channelFlow {
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = wifiManager?.createMulticastLock("zaza_ssdp_lock")?.apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }

        val seenHostsAndProtocol = Collections.synchronizedSet(HashSet<String>())
        val seenLocations = Collections.synchronizedSet(HashSet<String>())

        try {
            coroutineScope {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    socket.soTimeout = 350

                    val group = InetAddress.getByName(SSDP_ADDRESS)
                    for (searchTarget in SEARCH_TARGETS) {
                        val payload = buildMSearchPayload(searchTarget).toByteArray(Charsets.UTF_8)
                        val packet = DatagramPacket(payload, payload.size, group, SSDP_PORT)
                        runCatching { socket.send(packet) }
                    }

                    val deadline = System.currentTimeMillis() + timeoutMs
                    val buffer = ByteArray(4096)

                    while (System.currentTimeMillis() < deadline) {
                        val recv = DatagramPacket(buffer, buffer.size)
                        try {
                            socket.receive(recv)
                        } catch (_: SocketTimeoutException) {
                            continue
                        }

                        val senderIp = recv.address?.hostAddress ?: continue
                        val text = String(recv.data, recv.offset, recv.length, Charsets.UTF_8)
                        val headers = SsdpResponseParser.parse(text, senderIp) ?: continue
                        val loc = headers.location

                        if (loc != null && !seenLocations.add(loc)) continue

                        launch(Dispatchers.IO) {
                            val discovered = inspectEndpoint(senderIp, headers) ?: return@launch
                            val dedupKey = "${discovered.host}:${discovered.protocol.name}"
                            if (seenHostsAndProtocol.add(dedupKey)) {
                                send(discovered)
                            }
                        }
                    }
                }
            }
        } finally {
            runCatching {
                if (multicastLock?.isHeld == true) multicastLock.release()
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun inspectEndpoint(senderIp: String, headers: SsdpHeaders): DiscoveredWifiTv? {
        val loc = headers.location
        val hostFromLoc = loc?.let { runCatching { URI(it).host }.getOrNull() } ?: senderIp

        if (loc != null && isSafeLanHttpUrl(loc)) {
            val xml = fetchBoundedXml(loc)
            if (xml != null) {
                val parsed = runCatching {
                    UpnpDeviceXmlParser.parse(xml, loc, headers.st, headers.server)
                }.getOrNull()
                if (parsed != null) {
                    if (!isControllableTvCandidate(parsed)) return null
                    return DiscoveredWifiTv(
                        usn = headers.usn ?: loc,
                        host = hostFromLoc,
                        port = parsed.controlPort,
                        friendlyName = parsed.friendlyName,
                        manufacturer = parsed.manufacturer,
                        modelName = parsed.modelName,
                        protocol = parsed.detectedProtocol,
                        locationUrl = loc,
                        renderingControlUrl = parsed.renderingControlUrl
                    )
                }
            }
        }

        if (!isSafeLanHost(hostFromLoc)) return null

        val meta = "${headers.st.orEmpty()} ${headers.server.orEmpty()} ${headers.usn.orEmpty()}"
        val fallbackProto = when {
            meta.contains("roku", ignoreCase = true) -> WifiTvProtocol.ROKU_ECP
            meta.contains("webos", ignoreCase = true) -> WifiTvProtocol.LG_WEBOS
            meta.contains("samsung", ignoreCase = true) || meta.contains("tizen", ignoreCase = true) -> WifiTvProtocol.SAMSUNG_TIZEN
            else -> return null
        }

        return DiscoveredWifiTv(
            usn = headers.usn ?: "$hostFromLoc:${fallbackProto.name}",
            host = hostFromLoc,
            port = fallbackProto.defaultPort,
            friendlyName = "${fallbackProto.displayName} ($hostFromLoc)",
            manufacturer = fallbackProto.displayName.substringBefore(" "),
            modelName = "",
            protocol = fallbackProto,
            locationUrl = loc,
            renderingControlUrl = null
        )
    }

    private fun fetchBoundedXml(url: String): String? = runCatching {
        val req = Request.Builder().url(url).get().build()
        xmlClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val source = resp.body?.source() ?: return null
            source.request(MAX_XML_BYTES + 1L)
            if (source.buffer.size > MAX_XML_BYTES) return null
            source.buffer.readUtf8()
        }
    }.getOrNull()

    companion object {
        const val SSDP_ADDRESS = "239.255.255.250"
        const val SSDP_PORT = 1900
        private const val MAX_XML_BYTES = 262_144L

        private val SEARCH_TARGETS = listOf(
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "urn:dial-multiscreen-org:service:dial:1",
            "urn:schemas-sony-com:service:IRCC:1",
            "urn:panasonic-com:service:p00NetworkControl:1",
            "roku:ecp",
            "ssdp:all"
        )

        fun isControllableTvCandidate(details: UpnpDeviceDetails): Boolean =
            !(details.detectedProtocol == WifiTvProtocol.DLNA_UPNP && details.renderingControlUrl == null)

        fun isSafeLanHost(host: String): Boolean = runCatching {
            val clean = host.trim()
            if (clean.isEmpty()) return false
            val addr = InetAddress.getByName(clean)
            !addr.isLoopbackAddress && (addr.isSiteLocalAddress || addr.isLinkLocalAddress)
        }.getOrDefault(false)

        fun isSafeLanHttpUrl(url: String): Boolean = runCatching {
            val uri = URI(url.trim())
            val scheme = uri.scheme?.lowercase(Locale.US)
            if (scheme != "http" && scheme != "https") return false
            val host = uri.host?.takeIf { it.isNotBlank() } ?: return false
            isSafeLanHost(host)
        }.getOrDefault(false)

        fun buildMSearchPayload(searchTarget: String): String =
            "M-SEARCH * HTTP/1.1\r\n" +
                "HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n" +
                "MAN: \"ssdp:discover\"\r\n" +
                "MX: 2\r\n" +
                "ST: $searchTarget\r\n\r\n"
    }
}
