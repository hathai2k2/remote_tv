package com.study.zazatvremote.core.wifi

import com.study.zazatvremote.core.wifi.driver.DlnaUpnpDriver
import com.study.zazatvremote.core.wifi.driver.FireTvAdbDriver
import com.study.zazatvremote.core.wifi.driver.LgWebOsDriver
import com.study.zazatvremote.core.wifi.driver.PanasonicVieraDriver
import com.study.zazatvremote.core.wifi.driver.PhilipsJointSpaceDriver
import com.study.zazatvremote.core.wifi.driver.RokuEcpDriver
import com.study.zazatvremote.core.wifi.driver.SamsungTizenDriver
import com.study.zazatvremote.core.wifi.driver.SonyBraviaIrccDriver
import com.study.zazatvremote.core.wifi.driver.VizioSmartCastDriver
import com.study.zazatvremote.core.wifi.driver.WifiTvDriver
import com.study.zazatvremote.core.wifi.driver.XiaomiMiTvDriver
import com.study.zazatvremote.core.wifi.driver.androidtv.AndroidTvRemoteDriver
import com.study.zazatvremote.core.wifi.driver.androidtv.AndroidTvSelfSignedCert
import com.study.zazatvremote.domain.model.SavedTvRemote
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import com.study.zazatvremote.domain.model.WifiTvProtocol
import com.study.zazatvremote.domain.transport.TvTransport
import okhttp3.OkHttpClient
import java.io.File

class WifiTvTransport(
    remote: SavedTvRemote,
    httpClient: OkHttpClient,
    onTokenUpdated: (String) -> Unit,
    certDir: File? = null
) : TvTransport {

    private val driver: WifiTvDriver? = run {
        val host = remote.wifiHost?.trim().orEmpty()
        val proto = remote.wifiProtocol
        if (host.isEmpty() || proto == null) {
            null
        } else {
            val port = remote.wifiPort ?: proto.defaultPort
            when (proto) {
                WifiTvProtocol.ANDROID_TV_REMOTE -> AndroidTvRemoteDriver(
                    host = host,
                    port = port,
                    initialToken = remote.authToken,
                    identityProvider = { AndroidTvSelfSignedCert.loadOrCreate(certDir) },
                    onTokenReceived = onTokenUpdated
                )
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
                WifiTvProtocol.SONY_BRAVIA_IRCC -> SonyBraviaIrccDriver(
                    host = host,
                    port = port,
                    initialPsk = remote.authToken,
                    client = httpClient,
                    onPskSaved = onTokenUpdated
                )
                WifiTvProtocol.PANASONIC_VIERA -> PanasonicVieraDriver(
                    host = host,
                    port = port,
                    client = httpClient
                )
                WifiTvProtocol.PHILIPS_JOINTSPACE -> PhilipsJointSpaceDriver(
                    host = host,
                    port = port,
                    client = httpClient
                )
                WifiTvProtocol.VIZIO_SMARTCAST -> VizioSmartCastDriver(
                    host = host,
                    port = port,
                    initialToken = remote.authToken,
                    baseClient = httpClient,
                    onTokenReceived = onTokenUpdated
                )
                WifiTvProtocol.XIAOMI_MITV_HTTP -> XiaomiMiTvDriver(
                    host = host,
                    port = port,
                    client = httpClient
                )
                WifiTvProtocol.FIRE_TV_ADB -> FireTvAdbDriver(
                    host = host,
                    port = port,
                    initialToken = remote.authToken,
                    identityProvider = { AndroidTvSelfSignedCert.loadOrCreate(certDir) },
                    onPaired = onTokenUpdated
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

    override suspend fun submitPairingPin(pin: String): TransportResult {
        val activeDriver = driver
            ?: return TransportResult.NetworkError("Chưa khởi tạo kết nối TV Wi-Fi")
        return activeDriver.submitPairingPin(pin)
    }

    override fun close() {
        driver?.close()
    }
}
