package com.study.zazatvremote.core.wifi

import com.study.zazatvremote.core.wifi.driver.AdbWireProtocol
import com.study.zazatvremote.core.wifi.driver.FireTvAdbDriver
import com.study.zazatvremote.core.wifi.driver.PanasonicVieraDriver
import com.study.zazatvremote.core.wifi.driver.PhilipsJointSpaceDriver
import com.study.zazatvremote.core.wifi.driver.SonyBraviaIrccDriver
import com.study.zazatvremote.core.wifi.driver.VizioSmartCastDriver
import com.study.zazatvremote.core.wifi.driver.androidtv.AndroidTvRemoteDriver
import com.study.zazatvremote.core.wifi.driver.androidtv.AndroidTvSelfSignedCert
import com.study.zazatvremote.core.wifi.driver.androidtv.AndroidTvWireCodec
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

class NewWifiDriversTest {

    @Test
    fun androidTvSelfSignedCertAndWireCodec_generatesValidX509AndVerifiesPinSecretHash() {
        val clientId = AndroidTvSelfSignedCert.loadOrCreate(certDir = null, commonName = "ZazaClient")
        val serverId = AndroidTvSelfSignedCert.loadOrCreate(certDir = null, commonName = "SonyGoogleTV")
        assertEquals("RSA", clientId.privateKey.algorithm)
        clientId.certificate.checkValidity()
        serverId.certificate.checkValidity()

        // Compute real 6-hex-char PIN as an Android TV server does: last 4 hex chars = random nonce,
        // first 2 hex chars = SHA256(clientMod + clientExp + serverMod + serverExp + nonce)[0]
        // Note: on the TV server, "server" is TV and "client" is phone:
        val cPub = clientId.certificate.publicKey as RSAPublicKey
        val sPub = serverId.certificate.publicKey as RSAPublicKey
        val nonce = byteArrayOf(0xAB.toByte(), 0xCD.toByte())
        val md = MessageDigest.getInstance("SHA-256")
        md.update(unsignedBytes(cPub.modulus))
        md.update(unsignedBytes(cPub.publicExponent))
        md.update(unsignedBytes(sPub.modulus))
        md.update(unsignedBytes(sPub.publicExponent))
        md.update(nonce)
        val expectedDigest = md.digest()
        val firstHex = "%02X".format(expectedDigest[0].toInt() and 0xFF)
        val validPin = "${firstHex}ABCD"
        val wrongPin = "%02XABCD".format((expectedDigest[0].toInt() xor 0xFF) and 0xFF)

        val okSecret = AndroidTvWireCodec.computePairingSecretHash(clientId.certificate, serverId.certificate, validPin)
        assertTrue(okSecret.isSuccess)
        assertTrue(expectedDigest.contentEquals(okSecret.getOrThrow()))

        val badSecret = AndroidTvWireCodec.computePairingSecretHash(clientId.certificate, serverId.certificate, wrongPin)
        assertTrue("Expected checksum rejection on mistyped PIN", badSecret.isFailure)
    }

    @Test
    fun androidTvRemoteDriver_completesPoloTlsPairingAndSendsKeyInjectWithPingKeepalive() = runBlocking {
        val clientIdentity = AndroidTvSelfSignedCert.loadOrCreate(null, "PhoneClient")
        val tvIdentity = AndroidTvSelfSignedCert.loadOrCreate(null, "TclGoogleTv")

        val serverSsl = buildMutualTlsServerContext(tvIdentity)
        val pairServer = (serverSsl.serverSocketFactory.createServerSocket(0, 5, InetAddress.getByName("127.0.0.1")) as SSLServerSocket).apply {
            needClientAuth = true
        }
        val remoteServer = (serverSsl.serverSocketFactory.createServerSocket(0, 5, InetAddress.getByName("127.0.0.1")) as SSLServerSocket).apply {
            needClientAuth = true
        }

        val expectedPinRef = AtomicReference<String>()
        val injectedKeyCode = AtomicReference<Int>(-1)
        val pingResponded = AtomicReference<Int>(-1)
        val savedTokens = CopyOnWriteArrayList<String>()

        // Compute valid PIN for clientIdentity <-> tvIdentity with nonce 1234
        val cPub = clientIdentity.certificate.publicKey as RSAPublicKey
        val sPub = tvIdentity.certificate.publicKey as RSAPublicKey
        val md = MessageDigest.getInstance("SHA-256")
        md.update(unsignedBytes(cPub.modulus))
        md.update(unsignedBytes(cPub.publicExponent))
        md.update(unsignedBytes(sPub.modulus))
        md.update(unsignedBytes(sPub.publicExponent))
        md.update(byteArrayOf(0x12, 0x34))
        val digest = md.digest()
        expectedPinRef.set("%02X1234".format(digest[0].toInt() and 0xFF))

        val pairThread = thread {
            pairServer.use { srv ->
                srv.accept().use { sock ->
                    val inp = sock.getInputStream()
                    val out = sock.getOutputStream()
                    // 1. Read PairingRequest -> send PairingRequestAck (tag 11)
                    AndroidTvWireCodec.readVarintFrame(inp)
                    AndroidTvWireCodec.writeVarintFrame(out, AndroidTvWireCodec.buildServerAckForTest(fieldTag = 11))
                    // 2. Read PairingOption -> send PairingOption (tag 20)
                    AndroidTvWireCodec.readVarintFrame(inp)
                    AndroidTvWireCodec.writeVarintFrame(out, AndroidTvWireCodec.buildPairingOption())
                    // 3. Read PairingConfiguration -> send PairingConfigurationAck (tag 31)
                    AndroidTvWireCodec.readVarintFrame(inp)
                    AndroidTvWireCodec.writeVarintFrame(out, AndroidTvWireCodec.buildServerAckForTest(fieldTag = 31))
                    // 4. Read PairingSecret -> send PairingSecretAck (tag 41)
                    val secretFrame = AndroidTvWireCodec.readVarintFrame(inp)
                    assertNotNull(secretFrame)
                    AndroidTvWireCodec.writeVarintFrame(out, AndroidTvWireCodec.buildServerAckForTest(fieldTag = 41))
                }
            }
        }

        val remoteThread = thread {
            remoteServer.use { srv ->
                srv.accept().use { sock ->
                    val inp = sock.getInputStream()
                    val out = sock.getOutputStream()
                    // Send server RemoteConfigure + RemoteSetActive + RemotePingRequest(77)
                    AndroidTvWireCodec.writeVarintFrame(out, AndroidTvWireCodec.buildRemoteConfigure("TCL", "TCL", "tv", "1"))
                    AndroidTvWireCodec.readVarintFrame(inp) // client configure
                    AndroidTvWireCodec.writeVarintFrame(out, AndroidTvWireCodec.buildRemoteSetActive(622))
                    AndroidTvWireCodec.readVarintFrame(inp) // client set_active
                    AndroidTvWireCodec.writeVarintFrame(out, AndroidTvWireCodec.buildServerPingRequestForTest(77))

                    repeat(2) {
                        val frame = AndroidTvWireCodec.readVarintFrame(inp) ?: return@repeat
                        val parsed = AndroidTvWireCodec.parseRemoteMessage(frame)
                        if (parsed.pingResponseVal != null) pingResponded.set(parsed.pingResponseVal)
                        if (parsed.injectedKeyCode != null) injectedKeyCode.set(parsed.injectedKeyCode)
                    }
                }
            }
        }

        val driver = AndroidTvRemoteDriver(
            host = "127.0.0.1",
            port = remoteServer.localPort,
            pairingPort = pairServer.localPort,
            initialToken = null,
            identity = clientIdentity,
            onTokenReceived = { savedTokens.add(it) }
        )

        // Tap 1 (unpaired) -> opens pairing on pairServer and requests 6-char PIN
        val firstTap = driver.sendKey(TvKey.VOL_UP)
        assertTrue("Expected PairingPinRequired, got $firstTap", firstTap is TransportResult.PairingPinRequired)

        // Submit PIN -> completes Polo handshake
        val pinRes = driver.submitPairingPin(expectedPinRef.get())
        assertTrue("Expected PIN pairing success, got $pinRes", pinRes is TransportResult.Success)
        assertTrue(savedTokens.isNotEmpty())

        // Tap 2 -> connects to remoteServer, answers ping 77, and injects KEYCODE_VOLUME_UP (24)
        val secondTap = driver.sendKey(TvKey.VOL_UP)
        assertTrue("Expected key send success, got $secondTap", secondTap is TransportResult.Success)
        Thread.sleep(120)
        driver.close()
        pairThread.join(3000)
        remoteThread.join(3000)

        assertEquals(77, pingResponded.get())
        assertEquals(24, injectedKeyCode.get())
    }

    @Test
    fun sonyPanasonicPhilipsAndVizioDrivers_executeHttpHandshakesAndPinPairing() = runBlocking {
        // 1. Sony Bravia IRCC: 403 -> PairingPinRequired -> submit PSK -> 200 OK
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { srv ->
            val pskHeaders = CopyOnWriteArrayList<String>()
            val t = thread {
                repeat(2) { idx ->
                    srv.accept().use { s ->
                        val req = readHttpRequest(s)
                        pskHeaders.add(req.headers["x-auth-psk"].orEmpty())
                        val status = if (idx == 0) "403 Forbidden" else "200 OK"
                        s.getOutputStream().write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    }
                }
            }
            val sony = SonyBraviaIrccDriver("127.0.0.1", srv.localPort, initialPsk = null, client = OkHttpClient(), onPskSaved = {})
            assertTrue(sony.sendKey(TvKey.POWER) is TransportResult.PairingPinRequired)
            assertTrue(sony.submitPairingPin("1234") is TransportResult.Success)
            assertTrue(sony.sendKey(TvKey.POWER) is TransportResult.Success)
            t.join(2000)
            assertEquals(listOf("0000", "1234"), pskHeaders)
        }

        // 2. Panasonic Viera SOAP NRC_VOLUP-ONOFF
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { srv ->
            val bodyRef = AtomicReference("")
            val t = thread {
                srv.accept().use { s ->
                    bodyRef.set(readHttpRequest(s).body)
                    s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                }
            }
            val pana = PanasonicVieraDriver("127.0.0.1", srv.localPort, OkHttpClient())
            assertTrue(pana.sendKey(TvKey.VOL_UP) is TransportResult.Success)
            t.join(2000)
            assertTrue(bodyRef.get().contains("NRC_VOLUP-ONOFF"))
        }

        // 3. Philips JointSpace: 404 on /6/input/key -> automatic fallback to /1/input/key
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { srv ->
            val paths = CopyOnWriteArrayList<String>()
            val t = thread {
                repeat(2) { idx ->
                    srv.accept().use { s ->
                        val req = readHttpRequest(s)
                        paths.add(req.path)
                        val status = if (idx == 0) "404 Not Found" else "200 OK"
                        s.getOutputStream().write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    }
                }
            }
            val philips = PhilipsJointSpaceDriver("127.0.0.1", srv.localPort, OkHttpClient())
            assertTrue(philips.sendKey(TvKey.DPAD_UP) is TransportResult.Success)
            t.join(2000)
            assertEquals(listOf("/6/input/key", "/1/input/key"), paths)
        }

        // 4. Vizio SmartCast: /pairing/start -> PairingPinRequired -> /pairing/pair -> /key_command/
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { srv ->
            val paths = CopyOnWriteArrayList<String>()
            val t = thread {
                repeat(3) { idx ->
                    srv.accept().use { s ->
                        val req = readHttpRequest(s)
                        paths.add(req.path)
                        val json = when (idx) {
                            0 -> """{"STATUS":{"RESULT":"SUCCESS"},"ITEM":{"PAIRING_REQ_TOKEN":445566}}"""
                            1 -> """{"STATUS":{"RESULT":"SUCCESS"},"ITEM":{"AUTH_TOKEN":"vizio_tok_99"}}"""
                            else -> """{"STATUS":{"RESULT":"SUCCESS"}}"""
                        }
                        val bytes = json.toByteArray()
                        s.getOutputStream().write(
                            ("HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray() + bytes
                        )
                    }
                }
            }
            val vizio = VizioSmartCastDriver(
                host = "127.0.0.1",
                port = srv.localPort,
                initialToken = null,
                baseClient = OkHttpClient(),
                onTokenReceived = {},
                forcePlainHttp = true
            )
            assertTrue(vizio.sendKey(TvKey.MUTE) is TransportResult.PairingPinRequired)
            assertTrue(vizio.submitPairingPin("8899") is TransportResult.Success)
            assertTrue(vizio.sendKey(TvKey.MUTE) is TransportResult.Success)
            t.join(2000)
            assertEquals(listOf("/pairing/start", "/pairing/pair", "/key_command/"), paths)
        }
    }

    @Test
    fun fireTvAdbDriver_executesCnxnAuthAndShellKeyevent() = runBlocking {
        val identity = AndroidTvSelfSignedCert.loadOrCreate(null, "AdbClient")
        val openedShellCmd = AtomicReference("")

        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { srv ->
            val t = thread {
                srv.accept().use { s ->
                    val inp = s.getInputStream()
                    val out = s.getOutputStream()
                    // 1. Read A_CNXN
                    val cnxn = AdbWireProtocol.readPacket(inp)
                    assertEquals(AdbWireProtocol.A_CNXN, cnxn.command)
                    // 2. Send A_AUTH(1 TOKEN)
                    AdbWireProtocol.writePacket(out, AdbWireProtocol.A_AUTH, 1, 0, ByteArray(20) { 7 })
                    // 3. Read A_AUTH(2 SIGNATURE) -> accept & reply A_CNXN
                    val sigPkt = AdbWireProtocol.readPacket(inp)
                    assertEquals(AdbWireProtocol.A_AUTH, sigPkt.command)
                    assertEquals(2, sigPkt.arg0)
                    AdbWireProtocol.writePacket(out, AdbWireProtocol.A_CNXN, 0x01000000, 4096, "device::\u0000".toByteArray())
                    // 4. Read A_OPEN("shell:input keyevent 3\u0000") -> reply A_OKAY + A_CLSE
                    val openPkt = AdbWireProtocol.readPacket(inp)
                    assertEquals(AdbWireProtocol.A_OPEN, openPkt.command)
                    openedShellCmd.set(String(openPkt.payload, Charsets.UTF_8).trimEnd('\u0000'))
                    AdbWireProtocol.writePacket(out, AdbWireProtocol.A_OKAY, 99, openPkt.arg0, ByteArray(0))
                    AdbWireProtocol.writePacket(out, AdbWireProtocol.A_CLSE, 99, openPkt.arg0, ByteArray(0))
                }
            }

            val fireDriver = FireTvAdbDriver(
                host = "127.0.0.1",
                port = srv.localPort,
                identity = identity,
                onPaired = {}
            )
            val res = fireDriver.sendKey(TvKey.HOME)
            fireDriver.close()
            t.join(2000)
            assertTrue("Expected FireTV ADB success, got $res", res is TransportResult.Success)
            assertEquals("shell:input keyevent 3", openedShellCmd.get())
        }
    }

    @Test
    fun androidTvDriver_preservesPairingTokenWhenTvOfflineAndCodecHandlesNegative10ByteVarint() = runBlocking {
        // 1. Negative int32 ping value (-42) uses 10-byte Protobuf varint
        val negPingFrame = AndroidTvWireCodec.buildServerPingRequestForTest(-42)
        val parsedNeg = AndroidTvWireCodec.parseRemoteMessage(negPingFrame)
        assertEquals(-42, parsedNeg.pingRequestVal)

        val negRespFrame = AndroidTvWireCodec.buildRemotePingResponse(-42)
        assertEquals(-42, AndroidTvWireCodec.parseRemoteMessage(negRespFrame).pingResponseVal)

        // 2. Closed port (TV asleep in standby) must NOT wipe paired token or try pairing port
        val deadPort = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).let { s ->
            val p = s.localPort
            s.close()
            p
        }
        val tokenCallbacks = CopyOnWriteArrayList<String>()
        val identity = AndroidTvSelfSignedCert.loadOrCreate(null, "StandbyCheck")
        val driver = AndroidTvRemoteDriver(
            host = "127.0.0.1",
            port = deadPort,
            pairingPort = deadPort,
            initialToken = "atv_v2_paired",
            identityProvider = { identity },
            onTokenReceived = { tokenCallbacks.add(it) }
        )
        val res = driver.sendKey(TvKey.POWER)
        driver.close()
        assertTrue("Expected NetworkError when TV asleep, got $res", res is TransportResult.NetworkError)
        assertTrue("Paired token must NOT be cleared on transient offline error", tokenCallbacks.isEmpty())
    }

    @Test
    fun sonyVizioAndPhilips_rejectNonAsciiPskHandleUriDeniedAndReportFallbackStatus() = runBlocking {
        // 1. Non-ASCII Sony PSK rejected cleanly without crashing OkHttp headers
        val sony = SonyBraviaIrccDriver("127.0.0.1", 80, initialPsk = "0000", client = OkHttpClient(), onPskSaved = {})
        val badPskRes = sony.submitPairingPin("mã_có_dấu")
        assertTrue(badPskRes is TransportResult.PairingPinRequired)

        // 2. Vizio HTTP 200 with URI_DENIED triggers re-pairing instead of false Success
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { srv ->
            val t = thread {
                repeat(2) { idx ->
                    srv.accept().use { s ->
                        readHttpRequest(s)
                        val body = if (idx == 0) {
                            """{"STATUS":{"RESULT":"URI_DENIED","DETAIL":"Revoked"}}"""
                        } else {
                            """{"STATUS":{"RESULT":"SUCCESS"},"ITEM":{"PAIRING_REQ_TOKEN":9911}}"""
                        }
                        val b = body.toByteArray()
                        s.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n").toByteArray() + b)
                    }
                }
            }
            val vizio = VizioSmartCastDriver(
                host = "127.0.0.1",
                port = srv.localPort,
                initialToken = "stale_vizio_tok",
                baseClient = OkHttpClient(),
                onTokenReceived = {},
                forcePlainHttp = true
            )
            val vRes = vizio.sendKey(TvKey.VOL_UP)
            t.join(2000)
            assertTrue("Expected PairingPinRequired on URI_DENIED, got $vRes", vRes is TransportResult.PairingPinRequired)
        }

        // 3. Philips /6/input/key -> 404, /1/input/key -> 503 reports 503
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { srv ->
            val t = thread {
                repeat(2) { idx ->
                    srv.accept().use { s ->
                        readHttpRequest(s)
                        val st = if (idx == 0) "404 Not Found" else "503 Service Unavailable"
                        s.getOutputStream().write("HTTP/1.1 $st\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    }
                }
            }
            val philips = PhilipsJointSpaceDriver("127.0.0.1", srv.localPort, OkHttpClient())
            val pRes = philips.sendKey(TvKey.MUTE)
            t.join(2000)
            assertTrue(pRes is TransportResult.NetworkError && pRes.reason.contains("503"))
        }
    }

    @Test
    fun xiaomiMiTvHttpDriver_sendsPatchWallKeyeventAndRejectsUnsupportedDigitsCleanly() = runBlocking {
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { srv ->
            val paths = CopyOnWriteArrayList<String>()
            val t = thread {
                repeat(2) {
                    srv.accept().use { s ->
                        val req = readHttpRequest(s)
                        paths.add(req.path)
                        val json = """{"status":0,"msg":"success"}""".toByteArray()
                        s.getOutputStream().write(
                            ("HTTP/1.1 200 OK\r\nContent-Length: ${json.size}\r\nConnection: close\r\n\r\n").toByteArray() + json
                        )
                    }
                }
            }
            val xm = com.study.zazatvremote.core.wifi.driver.XiaomiMiTvDriver("127.0.0.1", srv.localPort, OkHttpClient())
            assertTrue(xm.sendKey(TvKey.VOL_UP) is TransportResult.Success)
            assertTrue(xm.sendKey(TvKey.DPAD_CENTER) is TransportResult.Success)
            assertTrue(xm.sendKey(TvKey.NUM_5) is TransportResult.UnsupportedKey)
            t.join(2000)
            assertEquals(
                listOf(
                    "/controller?action=keyevent&keycode=volumeup",
                    "/controller?action=keyevent&keycode=enter"
                ),
                paths
            )
        }
    }

    private data class RawHttpReq(val path: String, val headers: Map<String, String>, val body: String)

    private fun readHttpRequest(sock: java.net.Socket): RawHttpReq {
        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
        val reqLine = reader.readLine().orEmpty()
        val path = reqLine.split(" ").getOrElse(1) { "/" }
        val headers = HashMap<String, String>()
        var contentLen = 0
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) {
                val k = line.substring(0, idx).trim().lowercase()
                val v = line.substring(idx + 1).trim()
                headers[k] = v
                if (k == "content-length") contentLen = v.toIntOrNull() ?: 0
            }
        }
        val buf = CharArray(contentLen)
        var r = 0
        while (r < contentLen) {
            val n = reader.read(buf, r, contentLen - r)
            if (n <= 0) break
            r += n
        }
        return RawHttpReq(path, headers, String(buf, 0, r))
    }

    private fun buildMutualTlsServerContext(identity: AndroidTvSelfSignedCert.Identity): SSLContext {
        val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("srv", identity.privateKey, charArrayOf(), arrayOf(identity.certificate))
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(ks, charArrayOf())
        }
        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
        })
        return SSLContext.getInstance("TLS").apply {
            init(kmf.keyManagers, trustAll, SecureRandom())
        }
    }

    private fun unsignedBytes(bi: BigInteger): ByteArray {
        val raw = bi.toByteArray()
        return if (raw.size > 1 && raw[0] == 0.toByte()) raw.copyOfRange(1, raw.size) else raw
    }
}
