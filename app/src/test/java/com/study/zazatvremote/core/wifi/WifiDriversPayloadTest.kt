package com.study.zazatvremote.core.wifi

import com.study.zazatvremote.core.wifi.driver.DlnaUpnpDriver
import com.study.zazatvremote.core.wifi.driver.LgWebOsDriver
import com.study.zazatvremote.core.wifi.driver.RokuEcpDriver
import com.study.zazatvremote.core.wifi.driver.SamsungTizenDriver
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okio.ByteString.Companion.toByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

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

    @Test
    fun dlnaUpnpDriver_queriesGetMuteBeforeTogglingMute() = runBlocking {
        val actions = CopyOnWriteArrayList<String>()
        val bodies = CopyOnWriteArrayList<String>()
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
            val t = thread {
                repeat(2) {
                    server.accept().use { sock ->
                        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                        var contentLen = 0
                        var soapAction = ""
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("SOAPACTION:", true)) soapAction = line
                            if (line.startsWith("Content-Length:", true)) {
                                contentLen = line.substringAfter(":").trim().toInt()
                            }
                        }
                        val buf = CharArray(contentLen)
                        var read = 0
                        while (read < contentLen) {
                            val n = reader.read(buf, read, contentLen - read)
                            if (n <= 0) break
                            read += n
                        }
                        val body = String(buf, 0, read)
                        actions.add(soapAction)
                        bodies.add(body)
                        val respXml = if (soapAction.contains("GetMute")) {
                            "<s:Envelope><s:Body><CurrentMute>1</CurrentMute></s:Body></s:Envelope>"
                        } else {
                            "<s:Envelope><s:Body><u:SetMuteResponse/></s:Body></s:Envelope>"
                        }
                        val respBytes = respXml.toByteArray()
                        val http = "HTTP/1.1 200 OK\r\nContent-Length: ${respBytes.size}\r\nConnection: close\r\n\r\n"
                        sock.getOutputStream().write(http.toByteArray() + respBytes)
                        sock.getOutputStream().flush()
                    }
                }
            }

            val dlna = DlnaUpnpDriver("http://127.0.0.1:${server.localPort}/render", OkHttpClient())
            val res = dlna.sendKey(TvKey.MUTE)
            t.join(3000)
            assertTrue(res is TransportResult.Success)
            assertEquals(2, actions.size)
            assertTrue(actions[0].contains("GetMute"))
            assertTrue("Expected unmuting DesiredMute=0 when TV already muted", bodies[1].contains("<DesiredMute>0</DesiredMute>"))
        }
    }

    @Test
    fun samsungTizenDriver_clearsRevokedTokenAndRetriesCleanlyOnUnauthorized() = runBlocking {
        val observedTokens = CopyOnWriteArrayList<String>()
        val requestPaths = CopyOnWriteArrayList<String>()
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
            val connIdx = AtomicInteger(0)
            val serverThread = thread {
                repeat(2) {
                    server.accept().use { sock ->
                        val path = performWsServerHandshake(sock)
                        requestPaths.add(path)
                        if (connIdx.getAndIncrement() == 0) {
                            writeWsTextFrame(sock.getOutputStream(), """{"event":"ms.channel.unauthorized"}""")
                        } else {
                            writeWsTextFrame(sock.getOutputStream(), """{"event":"ms.channel.connect","data":{"token":"fresh_tok"}}""")
                            readWsClientFrame(sock.getInputStream())
                        }
                    }
                }
            }

            val driver = SamsungTizenDriver(
                host = "127.0.0.1",
                port = server.localPort,
                initialToken = "revoked_tok",
                baseClient = OkHttpClient(),
                onTokenReceived = { observedTokens.add(it) },
                forcePlainWs = true
            )
            // First tap with revoked token -> PairingRequired + clears token
            val first = driver.sendKey(TvKey.VOL_UP)
            assertTrue(first is TransportResult.PairingRequired)
            assertTrue("Expected empty string callback clearing revoked token", observedTokens.contains(""))

            // Second tap connects without revoked_tok and receives fresh_tok
            val second = driver.sendKey(TvKey.VOL_UP)
            driver.close()
            serverThread.join(3000)
            assertTrue(second is TransportResult.Success)
            assertFalse("Second request must not include revoked_tok", requestPaths[1].contains("revoked_tok"))
            assertTrue(observedTokens.contains("fresh_tok"))
        }
    }

    @Test
    fun lgWebOsDriver_recoversAfterCleanServerCloseAndClearsRejectedClientKey() = runBlocking {
        val observedKeys = CopyOnWriteArrayList<String>()
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
            val connCount = AtomicInteger(0)
            val serverThread = thread {
                repeat(3) {
                    server.accept().use { sock ->
                        performWsServerHandshake(sock)
                        val c = connCount.getAndIncrement()
                        val regFrame = readWsClientFrame(sock.getInputStream())
                        if (c == 0) {
                            // Reject stale client-key
                            writeWsTextFrame(sock.getOutputStream(), """{"type":"error","id":"reg_1","error":"401 unauthorized"}""")
                        } else if (c == 1) {
                            assertFalse("Stale client-key must be cleared", regFrame.contains("stale_key"))
                            writeWsTextFrame(sock.getOutputStream(), """{"type":"registered","id":"reg_1","payload":{"client-key":"good_key"}}""")
                            readWsClientFrame(sock.getInputStream()) // VOL_UP command
                            // Server sends clean WebSocket close frame (0x88)
                            sock.getOutputStream().write(byteArrayOf(0x88.toByte(), 0x00))
                            sock.getOutputStream().flush()
                        } else {
                            writeWsTextFrame(sock.getOutputStream(), """{"type":"registered","id":"reg_1","payload":{"client-key":"good_key"}}""")
                            // Expect getPointerInputSocket request on reconnect for DPAD_UP, fail fast with error so test stays fast
                            val nextReq = readWsClientFrame(sock.getInputStream())
                            if (nextReq.contains("getPointerInputSocket")) {
                                writeWsTextFrame(sock.getOutputStream(), """{"type":"response","id":"ptr_1","payload":{}}""")
                            }
                        }
                    }
                }
            }

            val driver = LgWebOsDriver(
                host = "127.0.0.1",
                port = server.localPort,
                initialClientKey = "stale_key",
                baseClient = OkHttpClient(),
                onClientKeyReceived = { observedKeys.add(it) }
            )
            // Tap 1: stale key rejected -> cleared
            assertTrue(driver.sendKey(TvKey.VOL_UP) is TransportResult.PairingRequired)
            assertTrue(observedKeys.contains(""))

            // Tap 2: reconnects without stale_key, registers good_key, sends VOL_UP, then server cleanly closes socket
            assertTrue(driver.sendKey(TvKey.VOL_UP) is TransportResult.Success)
            Thread.sleep(150) // allow clean close frame to arrive

            // Tap 3: must detect closed mainSocket immediately (no 4s hang on dead socket) and open connection #3
            val tap3Start = System.currentTimeMillis()
            driver.sendKey(TvKey.DPAD_UP)
            val elapsed = System.currentTimeMillis() - tap3Start
            driver.close()
            serverThread.join(3000)
            assertEquals("Must have opened 3rd connection after clean close", 3, connCount.get())
            assertTrue("Must not hang 4s on dead socket (took ${elapsed}ms)", elapsed < 2500L)
        }
    }

    private fun performWsServerHandshake(sock: Socket): String {
        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
        val reqLine = reader.readLine().orEmpty()
        var wsKey = ""
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Sec-WebSocket-Key:", ignoreCase = true)) {
                wsKey = line.substringAfter(":").trim()
            }
        }
        val accept = MessageDigest.getInstance("SHA-1")
            .digest((wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray())
            .toByteString()
            .base64()
        val resp = "HTTP/1.1 101 Switching Protocols\r\n" +
            "Upgrade: websocket\r\n" +
            "Connection: Upgrade\r\n" +
            "Sec-WebSocket-Accept: $accept\r\n\r\n"
        sock.getOutputStream().write(resp.toByteArray())
        sock.getOutputStream().flush()
        return reqLine
    }

    private fun writeWsTextFrame(out: OutputStream, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        out.write(0x81)
        if (bytes.size < 126) {
            out.write(bytes.size)
        } else {
            out.write(126)
            out.write((bytes.size ushr 8) and 0xFF)
            out.write(bytes.size and 0xFF)
        }
        out.write(bytes)
        out.flush()
    }

    private fun readWsClientFrame(inp: InputStream): String {
        val b0 = inp.read()
        if (b0 < 0) return ""
        val b1 = inp.read()
        if (b1 < 0) return ""
        val masked = (b1 and 0x80) != 0
        var len = b1 and 0x7F
        if (len == 126) {
            len = ((inp.read() and 0xFF) shl 8) or (inp.read() and 0xFF)
        }
        val mask = ByteArray(4)
        if (masked) {
            var r = 0
            while (r < 4) r += inp.read(mask, r, 4 - r)
        }
        val payload = ByteArray(len)
        var read = 0
        while (read < len) {
            val n = inp.read(payload, read, len - read)
            if (n <= 0) break
            read += n
        }
        if (masked) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            }
        }
        return String(payload, Charsets.UTF_8)
    }
}
