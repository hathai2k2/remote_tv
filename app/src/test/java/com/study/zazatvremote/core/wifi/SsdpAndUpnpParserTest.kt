package com.study.zazatvremote.core.wifi

import com.study.zazatvremote.core.wifi.discovery.SsdpResponseParser
import com.study.zazatvremote.core.wifi.discovery.UpnpDeviceXmlParser
import com.study.zazatvremote.domain.model.WifiTvProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SsdpAndUpnpParserTest {

    @Test
    fun ssdpAndUpnpParser_resolvesCaseInsensitiveHeadersAndRelativeControlUrl() {
        val packet = "HTTP/1.1 200 OK\r\n" +
            "location: http://192.168.1.88:49152/sub/rootDesc.xml\r\n" +
            "usn: uuid:tv-1::upnp:rootdevice\r\n" +
            "st: upnp:rootdevice\r\n" +
            "server: Linux UPnP/1.0\r\n\r\n"
        val headers = SsdpResponseParser.parse(packet, "192.168.1.88")
        assertNotNull(headers)
        assertEquals("http://192.168.1.88:49152/sub/rootDesc.xml", headers?.location)

        val xmlNoLeadingSlash = """
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <friendlyName>Sony Bravia</friendlyName>
                <manufacturer>Sony Corporation</manufacturer>
                <modelName>KD-55X80K</modelName>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                    <controlURL>upnp/control/render</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()
        val details = UpnpDeviceXmlParser.parse(xmlNoLeadingSlash, "http://192.168.1.88:49152/rootDesc.xml")
        assertEquals("http://192.168.1.88:49152/upnp/control/render", details.renderingControlUrl)
        assertEquals(WifiTvProtocol.DLNA_UPNP, details.detectedProtocol)

        val xmlLeadingSlash = xmlNoLeadingSlash.replace("upnp/control/render", "/upnp/control/render")
        val details2 = UpnpDeviceXmlParser.parse(xmlLeadingSlash, "http://192.168.1.88:49152/sub/rootDesc.xml")
        assertEquals("http://192.168.1.88:49152/upnp/control/render", details2.renderingControlUrl)

        val xmlDoubleSlash = xmlNoLeadingSlash.replace("upnp/control/render", "//upnp/control/render")
        val detailsDouble = UpnpDeviceXmlParser.parse(xmlDoubleSlash, "http://192.168.1.88:49152/sub/rootDesc.xml")
        assertEquals("http://192.168.1.88:49152/upnp/control/render", detailsDouble.renderingControlUrl)

        val xmlFullUrl = xmlNoLeadingSlash.replace("upnp/control/render", "http://192.168.1.88:55000/ctl/render")
        val detailsFull = UpnpDeviceXmlParser.parse(xmlFullUrl, "http://192.168.1.88:49152/sub/rootDesc.xml")
        assertEquals("http://192.168.1.88:55000/ctl/render", detailsFull.renderingControlUrl)
    }

    @Test
    fun rokuNonEcpPortUses8060AndNonTvUpnpRouterIsFilteredAndLanUrlChecked() {
        val rokuDialXml = "<root><device><friendlyName>TCL Roku TV</friendlyName><manufacturer>Roku</manufacturer></device></root>"
        val rokuDetails = UpnpDeviceXmlParser.parse(rokuDialXml, "http://192.168.1.52:7000/dial.xml")
        assertEquals(WifiTvProtocol.ROKU_ECP, rokuDetails.detectedProtocol)
        assertEquals(8060, rokuDetails.controlPort)

        val routerXml = "<root><device><deviceType>urn:schemas-upnp-org:device:InternetGatewayDevice:1</deviceType><friendlyName>Home Router</friendlyName><manufacturer>TP-Link</manufacturer></device></root>"
        val routerDetails = UpnpDeviceXmlParser.parse(routerXml, "http://192.168.1.1:1900/igd.xml")
        org.junit.Assert.assertFalse(com.study.zazatvremote.core.wifi.discovery.SsdpDiscoveryScanner.isControllableTvCandidate(routerDetails))

        org.junit.Assert.assertTrue(com.study.zazatvremote.core.wifi.discovery.SsdpDiscoveryScanner.isSafeLanHttpUrl("http://192.168.1.50:49152/desc.xml"))
        org.junit.Assert.assertFalse(com.study.zazatvremote.core.wifi.discovery.SsdpDiscoveryScanner.isSafeLanHttpUrl("file:///etc/passwd"))
        org.junit.Assert.assertFalse(com.study.zazatvremote.core.wifi.discovery.SsdpDiscoveryScanner.isSafeLanHttpUrl("http://127.0.0.1:8080/desc.xml"))
        org.junit.Assert.assertFalse(com.study.zazatvremote.core.wifi.discovery.SsdpDiscoveryScanner.isSafeLanHttpUrl("http://8.8.8.8:80/desc.xml"))
    }

    @Test
    fun upnpDeviceXmlParser_detectsSamsungLgAndRokuProtocols() {
        val samsungXml = "<root><device><friendlyName>[TV] Samsung 7 Series</friendlyName><manufacturer>Samsung Electronics</manufacturer></device></root>"
        assertEquals(
            WifiTvProtocol.SAMSUNG_TIZEN,
            UpnpDeviceXmlParser.parse(samsungXml, "http://192.168.1.50:7678/nservice/").detectedProtocol
        )

        val lgXml = "<root><device><friendlyName>LG webOS TV OLED55C3</friendlyName><manufacturer>LG Electronics</manufacturer></device></root>"
        assertEquals(
            WifiTvProtocol.LG_WEBOS,
            UpnpDeviceXmlParser.parse(lgXml, "http://192.168.1.51:1560/desc.xml").detectedProtocol
        )

        val rokuXml = "<root><device><friendlyName>TCL Roku TV</friendlyName><manufacturer>Roku</manufacturer></device></root>"
        assertEquals(
            WifiTvProtocol.ROKU_ECP,
            UpnpDeviceXmlParser.parse(rokuXml, "http://192.168.1.52:8060/").detectedProtocol
        )
    }

    @Test
    fun upnpDeviceXmlParser_rejectsDoctypeXxePayloadSafely() {
        val xxeXml = """
            <?xml version="1.0"?>
            <!DOCTYPE lolz [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <root><device><friendlyName>&xxe;</friendlyName></device></root>
        """.trimIndent()
        assertThrows(Exception::class.java) {
            UpnpDeviceXmlParser.parse(xxeXml, "http://192.168.1.99:8080/desc.xml")
        }
    }
}
