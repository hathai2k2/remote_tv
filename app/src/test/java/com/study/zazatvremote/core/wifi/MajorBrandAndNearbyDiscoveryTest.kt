package com.study.zazatvremote.core.wifi

import com.study.zazatvremote.core.wifi.discovery.DiscoveredWifiTv
import com.study.zazatvremote.core.wifi.discovery.MdnsServiceClassifier
import com.study.zazatvremote.core.wifi.discovery.NearbyTvMerger
import com.study.zazatvremote.core.wifi.discovery.UpnpDeviceXmlParser
import com.study.zazatvremote.domain.model.MajorBrandCatalog
import com.study.zazatvremote.domain.model.WifiTvProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MajorBrandAndNearbyDiscoveryTest {

    @Test
    fun majorBrandCatalog_hasExact15FeaturedEntriesIn3x5Order() {
        val entries = MajorBrandCatalog.featuredEntries
        assertEquals(18, entries.size)
        assertEquals(
            listOf(
                "android", "google_tv", "fire_tv",
                "roku", "samsung", "tcl",
                "haier", "lg", "sony",
                "sharp", "panasonic", "philips",
                "vizio", "toshiba", "acer",
                "xiaomi", "casper", "hisense"
            ),
            entries.map { it.id }
        )

        val miTv = DiscoveredWifiTv(
            usn = "mdns:mitv",
            host = "192.168.1.85",
            port = 6466,
            friendlyName = "Xiaomi Mi TV P1 55",
            manufacturer = "Xiaomi",
            modelName = "MiTV-MOSS0",
            protocol = WifiTvProtocol.ANDROID_TV_REMOTE,
            locationUrl = null
        )
        assertEquals("xiaomi", MajorBrandCatalog.resolvePrimaryIrBrandId(miTv))
        assertTrue("xiaomi" in MajorBrandCatalog.matchHubIds(miTv))
    }

    @Test
    fun mdnsClassifierAndMerger_combinesAndroidTvGoogleCastAndDlnaKeepingRenderingControlUrl() {
        val castTv = MdnsServiceClassifier.classify(
            serviceType = "_googlecast._tcp.",
            serviceName = "TCL-Google-TV-55C645",
            host = "192.168.1.77",
            port = 8009,
            txtAttributes = mapOf(
                "fn" to "Phòng khách TCL",
                "md" to "TCL 55C645 Google TV"
            )
        )
        assertNotNull(castTv)
        assertEquals(WifiTvProtocol.ANDROID_TV_REMOTE, castTv!!.protocol)
        assertEquals(6466, castTv.port)

        val dlnaTv = DiscoveredWifiTv(
            usn = "uuid:tcl-dlna",
            host = "192.168.1.77",
            port = 49152,
            friendlyName = "TCL MediaRenderer",
            manufacturer = "TCL",
            modelName = "55C645",
            protocol = WifiTvProtocol.DLNA_UPNP,
            locationUrl = "http://192.168.1.77:49152/desc.xml",
            renderingControlUrl = "http://192.168.1.77:49152/upnp/control/render"
        )

        val merger = NearbyTvMerger()
        merger.upsert(dlnaTv)
        val merged = merger.upsert(castTv)

        assertEquals(1, merger.snapshot().size)
        assertEquals(WifiTvProtocol.ANDROID_TV_REMOTE, merged.protocol)
        assertEquals(6466, merged.port)
        assertEquals("Phòng khách TCL", merged.friendlyName)
        assertEquals("http://192.168.1.77:49152/upnp/control/render", merged.renderingControlUrl)

        // Hardware brand "tcl" must win for IR lookup while matching both "tcl" and "google_tv" hub cards
        assertEquals("tcl", MajorBrandCatalog.resolvePrimaryIrBrandId(merged))
        val matchedCards = MajorBrandCatalog.matchHubIds(merged)
        assertTrue("tcl" in matchedCards)
        assertTrue("google_tv" in matchedCards)
    }

    @Test
    fun mdnsClassifier_filtersOutAudioOnlyGoogleHomeSpeakersAndDetectsVizioAndFireTv() {
        val nestMini = MdnsServiceClassifier.classify(
            serviceType = "_googlecast._tcp.",
            serviceName = "Google-Nest-Mini",
            host = "192.168.1.90",
            port = 8009,
            txtAttributes = mapOf("fn" to "Loa phòng ngủ", "md" to "Google Nest Mini")
        )
        assertNull(nestMini)

        val vizio = MdnsServiceClassifier.classify(
            serviceType = "_viziocast._tcp.",
            serviceName = "Vizio M55Q7",
            host = "192.168.1.91",
            port = 7345,
            txtAttributes = mapOf("name" to "Vizio SmartCast 55")
        )
        assertNotNull(vizio)
        assertEquals(WifiTvProtocol.VIZIO_SMARTCAST, vizio!!.protocol)
        assertEquals("vizio", MajorBrandCatalog.resolvePrimaryIrBrandId(vizio))

        val fireTv = MdnsServiceClassifier.classify(
            serviceType = "_amzn-wplay._tcp.",
            serviceName = "amzn.dmgr:FireTV",
            host = "192.168.1.92",
            port = 40317,
            txtAttributes = mapOf("n" to "Fire TV Omni Phòng ngủ")
        )
        assertNotNull(fireTv)
        assertEquals(WifiTvProtocol.FIRE_TV_ADB, fireTv!!.protocol)
        assertEquals(5555, fireTv.port)
        assertEquals("fire_tv", MajorBrandCatalog.resolvePrimaryIrBrandId(fireTv))
    }

    @Test
    fun upnpParser_detectsSonyBraviaIrccPanasonicVieraAndFireTvDial() {
        val sonyIrccXml = """
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <friendlyName>BRAVIA XR-55X90K</friendlyName>
                <manufacturer>Sony Corporation</manufacturer>
                <modelName>XR-55X90K</modelName>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-sony-com:service:IRCC:1</serviceType>
                    <controlURL>http://192.168.1.61/sony/IRCC</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()
        val sony = UpnpDeviceXmlParser.parse(sonyIrccXml, "http://192.168.1.61:52323/dmr.xml")
        assertEquals(WifiTvProtocol.SONY_BRAVIA_IRCC, sony.detectedProtocol)
        assertEquals(80, sony.controlPort)

        val vieraXml = """
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <friendlyName>VIERA TH-55LX800V</friendlyName>
                <manufacturer>Panasonic</manufacturer>
                <serviceList>
                  <service>
                    <serviceType>urn:panasonic-com:service:p00NetworkControl:1</serviceType>
                    <controlURL>/nrc/control_0</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()
        val viera = UpnpDeviceXmlParser.parse(vieraXml, "http://192.168.1.62:55000/nrc/ddd.xml")
        assertEquals(WifiTvProtocol.PANASONIC_VIERA, viera.detectedProtocol)
        assertEquals(55000, viera.controlPort)

        val fireDialXml = """
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <friendlyName>Toshiba Fire TV</friendlyName>
                <manufacturer>Amazon</manufacturer>
                <modelName>AFTKRT</modelName>
              </device>
            </root>
        """.trimIndent()
        val fire = UpnpDeviceXmlParser.parse(fireDialXml, "http://192.168.1.63:8008/ssdp/device-desc.xml")
        assertEquals(WifiTvProtocol.FIRE_TV_ADB, fire.detectedProtocol)
        assertEquals(5555, fire.controlPort)
    }

    @Test
    fun ssrfGuardsWordBoundariesAndRepositoryNullSafety_blockCrossHostControlUrlElgatoAndMissingIrKeys() {
        // Cross-host <controlURL> must be rejected to prevent SSRF to router/metadata endpoints
        val maliciousXml = """
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <friendlyName>Fake TV</friendlyName>
                <manufacturer>Generic</manufacturer>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                    <controlURL>http://192.168.1.1:1900/igd/wan</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()
        val parsedMalicious = UpnpDeviceXmlParser.parse(maliciousXml, "http://192.168.1.88:49152/desc.xml")
        assertNull("Cross-host controlURL must be rejected", parsedMalicious.renderingControlUrl)

        // "Elgato" must NOT falsely match "LG"
        val elgato = MdnsServiceClassifier.classify(
            serviceType = "_googlecast._tcp.",
            serviceName = "Elgato-Capture",
            host = "192.168.1.95",
            port = 8009,
            txtAttributes = mapOf("fn" to "Elgato Living Room", "md" to "Elgato 4K")
        )
        assertNotNull(elgato)
        org.junit.Assert.assertNotEquals("LG", elgato!!.manufacturer)

        // Legacy JSON missing "irKeys" field must deserialize with non-null emptyMap()
        val legacyJson = """[{"id":"w1","name":"My TV","brand":"Sony","mode":"WIFI","wifiHost":"192.168.1.10","wifiPort":6466,"wifiProtocol":"ANDROID_TV_REMOTE"}]"""
        val memStore = object : com.study.zazatvremote.data.repository.KeyValueStore {
            override fun getString(key: String): String = legacyJson
            override fun putString(key: String, value: String) = Unit
        }
        val repo = com.study.zazatvremote.data.repository.SavedRemoteRepository(memStore)
        val loaded = repo.getAll()
        assertEquals(1, loaded.size)
        assertNotNull(loaded.first().irKeys)
        assertTrue(loaded.first().irKeys.isEmpty())
    }
}
