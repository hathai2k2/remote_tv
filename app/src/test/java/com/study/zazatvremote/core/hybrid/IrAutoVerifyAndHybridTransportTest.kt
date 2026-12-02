package com.study.zazatvremote.core.hybrid

import com.study.zazatvremote.core.ir.ConsumerIrGateway
import com.study.zazatvremote.core.ir.IrHardwareTransmitter
import com.study.zazatvremote.core.ir.IrTvTransport
import com.study.zazatvremote.core.ir.database.IrCodeSet
import com.study.zazatvremote.core.ir.database.IrTvBrand
import com.study.zazatvremote.core.ir.database.SmartMatchSession
import com.study.zazatvremote.core.ir.verification.IrAutoVerifyOutcome
import com.study.zazatvremote.core.ir.verification.IrLanVerifier
import com.study.zazatvremote.core.wifi.discovery.DiscoveredWifiTv
import com.study.zazatvremote.domain.model.IrKeySpec
import com.study.zazatvremote.domain.model.IrProtocolType
import com.study.zazatvremote.domain.model.RemoteMode
import com.study.zazatvremote.domain.model.SavedTvRemote
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import com.study.zazatvremote.domain.model.WifiTvProtocol
import com.study.zazatvremote.domain.transport.TvTransport
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class IrAutoVerifyAndHybridTransportTest {

    @Test
    fun smartMatchSession_createWithModelHint_promotesMatchingModelCodeSetFirst() {
        val brand = IrTvBrand(
            brandId = "tcl",
            brandName = "TCL",
            codeSets = listOf(
                IrCodeSet("tcl_1", "TCL Generic RCA (RCA)", IrProtocolType.RCA, mapOf(TvKey.POWER to IrKeySpec(IrProtocolType.RCA, 15, command = 42))),
                IrCodeSet("tcl_2", "TCL Roku TV 55S405 (NEC_EXT)", IrProtocolType.NEC_EXT, mapOf(TvKey.POWER to IrKeySpec(IrProtocolType.NEC_EXT, 0xEA, subdevice = 0xC7, command = 0x17))),
                IrCodeSet("tcl_3", "TCL Android TV 0x80 (NEC)", IrProtocolType.NEC, mapOf(TvKey.POWER to IrKeySpec(IrProtocolType.NEC, 0x80, command = 0x12)))
            )
        )
        val session = SmartMatchSession.createWithModelHint(brand, "Phòng khách 55S405 Roku")
        assertEquals(3, session.totalCandidates)
        assertEquals("tcl_2", session.currentCandidate.codeSetId)
    }

    @Test
    fun irLanVerifier_autoScanStepsCandidatesAndStopsWhenTvLanMuteFlips() = runBlocking {
        val brand = IrTvBrand(
            brandId = "sony",
            brandName = "Sony",
            codeSets = listOf(
                IrCodeSet(
                    "s_wrong",
                    "Wrong Set",
                    IrProtocolType.NEC,
                    mapOf(
                        TvKey.POWER to IrKeySpec(IrProtocolType.NEC, 1, command = 1),
                        TvKey.MUTE to IrKeySpec(IrProtocolType.NEC, 1, command = 2)
                    )
                ),
                IrCodeSet(
                    "s_right",
                    "Sony Bravia Match",
                    IrProtocolType.SONY_SIRC,
                    mapOf(
                        TvKey.POWER to IrKeySpec(IrProtocolType.SONY_SIRC, 1, command = 21, bitCount = 12),
                        TvKey.MUTE to IrKeySpec(IrProtocolType.SONY_SIRC, 1, command = 20, bitCount = 12)
                    )
                )
            )
        )
        val session = SmartMatchSession(brand)
        val irFires = AtomicInteger(0)
        val fakeIr = IrHardwareTransmitter(object : ConsumerIrGateway {
            override val hasIrEmitter: Boolean = true
            override fun getCarrierRanges(): List<IntRange> = listOf(30000..60000)
            override fun transmit(carrierFrequency: Int, pattern: IntArray) {
                irFires.incrementAndGet()
            }
        })

        // Fake TV UPnP RenderingControl server:
        // Candidate 0 (irFires==1) -> CurrentMute stays 0 (no reaction)
        // Candidate 1 (irFires==2) -> CurrentMute flips 0 -> 1 (TV reacted to IR!), then receives SetMute(0) restore
        ServerSocket(0, 10, InetAddress.getByName("127.0.0.1")).use { srv ->
            val restoreCalled = AtomicInteger(0)
            val t = thread {
                repeat(5) {
                    val sock = runCatching { srv.accept() }.getOrNull() ?: return@repeat
                    sock.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                        var soapAction = ""
                        var contentLen = 0
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("SOAPACTION:", true)) soapAction = line
                            if (line.startsWith("Content-Length:", true)) {
                                contentLen = line.substringAfter(":").trim().toIntOrNull() ?: 0
                            }
                        }
                        if (contentLen > 0) {
                            val buf = CharArray(contentLen)
                            var r = 0
                            while (r < contentLen) {
                                val n = reader.read(buf, r, contentLen - r)
                                if (n <= 0) break
                                r += n
                            }
                        }
                        val respXml = if (soapAction.contains("SetMute")) {
                            restoreCalled.incrementAndGet()
                            "<s:Envelope><s:Body><u:SetMuteResponse/></s:Body></s:Envelope>"
                        } else {
                            val muted = if (irFires.get() >= 2) 1 else 0
                            "<s:Envelope><s:Body><CurrentMute>$muted</CurrentMute></s:Body></s:Envelope>"
                        }
                        val bytes = respXml.toByteArray()
                        s.getOutputStream().write(
                            ("HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray() + bytes
                        )
                    }
                }
            }

            val discoveredTv = DiscoveredWifiTv(
                usn = "uuid:sony-1",
                host = "127.0.0.1",
                port = srv.localPort,
                friendlyName = "Sony BRAVIA",
                manufacturer = "Sony",
                modelName = "XR-55X90K",
                protocol = WifiTvProtocol.SONY_BRAVIA_IRCC,
                locationUrl = null,
                renderingControlUrl = "http://127.0.0.1:${srv.localPort}/upnp/render"
            )

            val verifier = IrLanVerifier(OkHttpClient())
            val outcome = verifier.autoScanUntilMatch(
                session = session,
                transmitter = fakeIr,
                tv = discoveredTv,
                maxAttempts = 4,
                settleDelayMs = 20L
            )
            t.join(2000)

            assertTrue("Expected ConfirmedMatch, got $outcome", outcome is IrAutoVerifyOutcome.ConfirmedMatch)
            assertEquals("Must land on candidate index 1 (s_right)", 1, session.currentIndex)
            assertEquals("Must restore mute state after IR test", 1, restoreCalled.get())
        }
    }

    @Test
    fun hybridTvTransport_usesWifiWhenOnlineAndFallsBackToIrForOfflinePowerOrUnsupportedDlnaKeys() = runBlocking {
        var wifiOnline = false
        val fakeWifi = object : TvTransport {
            override suspend fun sendKey(key: TvKey): TransportResult {
                if (!wifiOnline) return TransportResult.NetworkError("TV đang tắt nguồn sâu")
                return if (key == TvKey.VOL_UP) {
                    TransportResult.Success("Wi-Fi VOL_UP")
                } else {
                    TransportResult.UnsupportedKey("DLNA không hỗ trợ D-Pad")
                }
            }
            override fun close() = Unit
        }

        val irCount = AtomicInteger(0)
        val fakeIrTx = IrHardwareTransmitter(object : ConsumerIrGateway {
            override val hasIrEmitter: Boolean = true
            override fun getCarrierRanges(): List<IntRange> = listOf(30000..60000)
            override fun transmit(carrierFrequency: Int, pattern: IntArray) {
                irCount.incrementAndGet()
            }
        })
        val remote = SavedTvRemote(
            id = "hyb_1",
            name = "TCL Phòng khách",
            brand = "TCL",
            mode = RemoteMode.HYBRID,
            wifiHost = "192.168.1.77",
            wifiPort = 6466,
            wifiProtocol = WifiTvProtocol.ANDROID_TV_REMOTE,
            irKeys = mapOf(
                TvKey.POWER to IrKeySpec(IrProtocolType.NEC, 0x80, command = 0x12),
                TvKey.DPAD_UP to IrKeySpec(IrProtocolType.NEC, 0x80, command = 0x05),
                TvKey.VOL_UP to IrKeySpec(IrProtocolType.NEC, 0x80, command = 0x1A)
            )
        )
        val hybrid = HybridTvTransport(
            wifiTransport = fakeWifi,
            irTransport = IrTvTransport(remote, fakeIrTx),
            irTransmitter = fakeIrTx
        )

        // 1. TV offline (deep standby) -> POWER automatically falls back to IR!
        val powerRes = hybrid.sendKey(TvKey.POWER)
        assertTrue(powerRes is TransportResult.Success)
        assertEquals(1, irCount.get())

        // 2. TV now online -> VOL_UP uses Wi-Fi (irCount stays 1)
        wifiOnline = true
        val volRes = hybrid.sendKey(TvKey.VOL_UP)
        assertTrue(volRes is TransportResult.Success)
        assertEquals(1, irCount.get())

        // 3. Unsupported Wi-Fi key (e.g. DLNA D-Pad) -> seamlessly falls back to IR!
        val dpadRes = hybrid.sendKey(TvKey.DPAD_UP)
        assertTrue(dpadRes is TransportResult.Success)
        assertEquals(2, irCount.get())
    }
}
