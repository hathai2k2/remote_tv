package com.study.zazatvremote.core.wifi

import com.study.zazatvremote.core.wifi.driver.DlnaUpnpDriver
import com.study.zazatvremote.core.wifi.driver.LgWebOsDriver
import com.study.zazatvremote.core.wifi.driver.RokuEcpDriver
import com.study.zazatvremote.core.wifi.driver.SamsungTizenDriver
import com.study.zazatvremote.core.wifi.driver.WifiTvDriver
import com.study.zazatvremote.domain.model.SavedTvRemote
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import com.study.zazatvremote.domain.model.WifiTvProtocol
import com.study.zazatvremote.domain.transport.TvTransport
import okhttp3.OkHttpClient

class WifiTvTransport(
    remote: SavedTvRemote,
    httpClient: OkHttpClient,
    onTokenUpdated: (String) -> Unit
) : TvTransport {

    private val driver: WifiTvDriver? = run {
        val host = remote.wifiHost?.trim().orEmpty()
        val proto = remote.wifiProtocol
        if (host.isEmpty() || proto == null) {
            null
        } else {
            val port = remote.wifiPort ?: proto.defaultPort
            when (proto) {
                WifiTvProtocol.SAMSUNG_TIZEN -> SamsungTizenDriver(
                    host = host,
                    port = port,
                    initialToken = remote.authToken,
                    baseClient = httpClient,
                    onTokenReceived = onTokenUpdated
                )
                WifiTvProtocol.LG_WEBOS -> LgWebOsDriver(
                    host = host,
                    port = port,
                    initialClientKey = remote.authToken,
                    baseClient = httpClient,
                    onClientKeyReceived = onTokenUpdated
                )
                WifiTvProtocol.ROKU_ECP -> RokuEcpDriver(
                    host = host,
                    port = port,
                    client = httpClient
                )
                WifiTvProtocol.DLNA_UPNP -> DlnaUpnpDriver(
                    controlUrl = remote.controlUrl ?: "http://$host:$port/upnp/control/rendertransport1",
                    client = httpClient
                )
            }
        }
    }

    override suspend fun sendKey(key: TvKey): TransportResult {
        val activeDriver = driver
            ?: return TransportResult.NetworkError("Thiếu địa chỉ IP hoặc giao thức điều khiển cho TV Wi-Fi")
        return activeDriver.sendKey(key)
    }

    override fun close() {
        driver?.close()
    }
}
