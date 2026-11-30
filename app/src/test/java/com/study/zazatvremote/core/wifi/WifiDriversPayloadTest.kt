package com.study.zazatvremote.core.wifi

import com.study.zazatvremote.core.wifi.driver.DlnaUpnpDriver
import com.study.zazatvremote.core.wifi.driver.LgWebOsDriver
import com.study.zazatvremote.core.wifi.driver.RokuEcpDriver
import com.study.zazatvremote.core.wifi.driver.SamsungTizenDriver
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiDriversPayloadTest {

    @Test
    fun samsungTizen_buildsNoWrapBase64UrlKeyPayloadAndExtractsPairingToken() {
        val url = SamsungTizenDriver.buildEndpointUrl(
            host = "192.168.1.50",
            port = 8002,
            appName = "Zaza Tv Study Remote Long Name",
            token = "998877"
        )
        assertFalse(url.contains("\n"))
        assertFalse(url.contains(" "))
        assertTrue(url.startsWith("wss://192.168.1.50:8002/api/v2/channels/samsung.remote.control?name="))
        assertTrue(url.endsWith("&token=998877"))

        val wsPlain = SamsungTizenDriver.buildEndpointUrl("192.168.1.50", 8001, "Zaza", null)
        assertTrue(wsPlain.startsWith("ws://192.168.1.50:8001/"))

        val connectMsg = """{"event":"ms.channel.connect","data":{"id":"1","token":"55443322"}}"""
        assertEquals("55443322", SamsungTizenDriver.extractTokenIfPresent(connectMsg))

        val cmdJson = SamsungTizenDriver.buildKeyCommandJson(TvKey.VOL_UP)
        assertTrue(cmdJson.contains("\"KEY_VOLUP\""))
    }

    @Test
    fun lgWebOsAndRokuAndDlna_buildExactProtocolPayloadsAndRejectUnsupportedDlnaKeys() = runBlocking {
        assertEquals("type:button\nname:UP\n\n", LgWebOsDriver.buildButtonSocketFrame(TvKey.DPAD_UP))
        val lgReg = LgWebOsDriver.buildRegisterPayload(clientKey = "lg-secret-key")
        assertTrue(lgReg.contains("\"client-key\":\"lg-secret-key\""))
        assertTrue(lgReg.contains("\"type\":\"register\""))

        assertEquals(
            "http://192.168.1.60:8060/keypress/VolumeUp",
            RokuEcpDriver.buildKeyUrl("192.168.1.60", 8060, TvKey.VOL_UP)
        )

        val soap = DlnaUpnpDriver.buildSetVolumeSoap(desiredVolume = 24)
        assertTrue(soap.contains("<u:SetVolume xmlns:u=\"urn:schemas-upnp-org:service:RenderingControl:1\">"))
        assertTrue(soap.contains("<DesiredVolume>24</DesiredVolume>"))
        assertEquals(35, DlnaUpnpDriver.parseCurrentVolume("<s:Envelope><s:Body><CurrentVolume>35</CurrentVolume></s:Body></s:Envelope>"))

        val dlna = DlnaUpnpDriver("http://192.168.1.88:49152/upnp/control/render", OkHttpClient())
        assertTrue(dlna.sendKey(TvKey.DPAD_UP) is TransportResult.UnsupportedKey)
    }
}
