package com.study.zazatvremote.core.wifi.driver

import com.study.zazatvremote.core.wifi.driver.androidtv.AndroidTvSelfSignedCert
import com.study.zazatvremote.core.wifi.driver.androidtv.AndroidTvWireCodec
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.toByteString
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import kotlin.concurrent.thread

/**
 * Giao thức khung nhị phân ADB TCP chuẩn (24-byte header Little-Endian) phục vụ điều khiển Amazon Fire TV (:5555).
 */
object AdbWireProtocol {

    const val A_CNXN = 0x4E584E43
    const val A_AUTH = 0x48545541
    const val A_OPEN = 0x4E45504F
    const val A_OKAY = 0x59414B4F
    const val A_CLSE = 0x45534C43
    const val A_WRTE = 0x45545257

    data class Packet(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val payload: ByteArray
    )

    fun writePacket(out: OutputStream, command: Int, arg0: Int, arg1: Int, payload: ByteArray) {
        var checksum = 0
        for (b in payload) {
            checksum += (b.toInt() and 0xFF)
        }
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(command)
            putInt(arg0)
            putInt(arg1)
            putInt(payload.size)
            putInt(checksum)
            putInt(command.inv())
        }.array()
        out.write(header)
        if (payload.isNotEmpty()) {
            out.write(payload)
        }
        out.flush()
    }

    fun readPacket(inp: InputStream, maxPayload: Int = 65_536): Packet {
        val headerBytes = readExact(inp, 24)
        val hdr = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = hdr.int
        val arg0 = hdr.int
        val arg1 = hdr.int
        val len = hdr.int
        hdr.int // checksum
        val magic = hdr.int
        if (magic != cmd.inv()) {
            throw IOException("Sai chữ ký khung ADB (magic mismatch)")
        }
        if (len < 0 || len > maxPayload) {
            throw IOException("Độ dài gói ADB vượt ngưỡng an toàn: $len")
        }
        val body = if (len > 0) readExact(inp, len) else ByteArray(0)
        return Packet(cmd, arg0, arg1, body)
    }

    private fun readExact(inp: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val r = inp.read(buf, offset, count - offset)
            if (r < 0) throw EOFException("Đóng kết nối ADB giữa chừng")
            offset += r
        }
        return buf
    }

    fun signAdbAuthToken(identity: AndroidTvSelfSignedCert.Identity, token20: ByteArray): ByteArray {
        val sha1DigestInfoPrefix = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2B, 0x0E,
            0x03, 0x02, 0x1A, 0x05, 0x00, 0x04, 0x14
        )
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, identity.privateKey)
        return cipher.doFinal(sha1DigestInfoPrefix + token20)
    }

    fun encodeAndroidRsaPublicKeyPayload(identity: AndroidTvSelfSignedCert.Identity): ByteArray {
        val pub = identity.certificate.publicKey as RSAPublicKey
        val n = pub.modulus
        val two32 = BigInteger.ONE.shiftLeft(32)
        val r = BigInteger.ONE.shiftLeft(2048)
        val rr = r.multiply(r).mod(n)
        val n0inv = n.modInverse(two32).negate().mod(two32).toLong()

        val buf = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(64)
        buf.putInt(n0inv.toInt())

        var remN = n
        repeat(64) {
            buf.putInt(remN.mod(two32).toLong().toInt())
            remN = remN.shiftRight(32)
        }
        var remRr = rr
        repeat(64) {
            buf.putInt(remRr.mod(two32).toLong().toInt())
            remRr = remRr.shiftRight(32)
        }
        buf.putInt(pub.publicExponent.toInt())

        val b64 = buf.array().toByteString().base64()
        return "$b64 zaza@tvremote\u0000".toByteArray(Charsets.US_ASCII)
    }
}

class FireTvAdbDriver(
    private val host: String,
    private val port: Int = 5555,
    initialToken: String? = null,
    private val identityProvider: () -> AndroidTvSelfSignedCert.Identity,
    private val onPaired: (String) -> Unit
) : WifiTvDriver {

    constructor(
        host: String,
        port: Int = 5555,
        identity: AndroidTvSelfSignedCert.Identity,
        onPaired: (String) -> Unit
    ) : this(host, port, null, { identity }, onPaired)

    private val lazyIdentity: AndroidTvSelfSignedCert.Identity by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        identityProvider()
    }
    private val mutex = Mutex()
    private val streamSeq = AtomicInteger(1)

    @Volatile
    private var pairedMarker: String? = initialToken

    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var connected: Boolean = false

    override suspend fun sendKey(key: TvKey): TransportResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val err = ensureConnectedLocked()
            if (err != null) return@withLock err

            val sock = socket ?: return@withLock TransportResult.NetworkError("Chưa kết nối Fire TV ($host:$port)")
            val keyCode = AndroidTvWireCodec.mapAndroidKeyCode(key)
            val localId = streamSeq.getAndIncrement()
            val cmdBytes = "shell:input keyevent $keyCode\u0000".toByteArray(Charsets.UTF_8)

            runCatching {
                val out = sock.getOutputStream()
                val inp = sock.getInputStream()
                AdbWireProtocol.writePacket(out, AdbWireProtocol.A_OPEN, localId, 0, cmdBytes)
                var gotAck = false
                for (step in 0 until 32) {
                    val pkt = AdbWireProtocol.readPacket(inp)
                    if (pkt.arg1 != localId) {
                        // Dọn gói trễ từ stream trước nếu còn sót
                        if (pkt.command == AdbWireProtocol.A_WRTE) {
                            AdbWireProtocol.writePacket(out, AdbWireProtocol.A_OKAY, pkt.arg1, pkt.arg0, ByteArray(0))
                        } else if (pkt.command == AdbWireProtocol.A_CLSE && pkt.arg0 != 0) {
                            AdbWireProtocol.writePacket(out, AdbWireProtocol.A_CLSE, pkt.arg1, pkt.arg0, ByteArray(0))
                        }
                        continue
                    }
                    when (pkt.command) {
                        AdbWireProtocol.A_OKAY -> gotAck = true
                        AdbWireProtocol.A_WRTE -> {
                            AdbWireProtocol.writePacket(out, AdbWireProtocol.A_OKAY, localId, pkt.arg0, ByteArray(0))
                        }
                        AdbWireProtocol.A_CLSE -> {
                            if (pkt.arg0 != 0) {
                                AdbWireProtocol.writePacket(out, AdbWireProtocol.A_CLSE, localId, pkt.arg0, ByteArray(0))
                            }
                            break
                        }
                    }
                }
                if (gotAck) {
                    TransportResult.Success("Fire TV ADB [$host:$port] -> keyevent $keyCode")
                } else {
                    resetLocked()
                    TransportResult.NetworkError("Fire TV không xác nhận lệnh phím")
                }
            }.getOrElse { e ->
                resetLocked()
                TransportResult.NetworkError("Mất kết nối Fire TV ($host:$port): ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun markPairedOnce() {
        if (pairedMarker != "fire_adb_trusted") {
            pairedMarker = "fire_adb_trusted"
            onPaired("fire_adb_trusted")
        }
    }

    private fun ensureConnectedLocked(): TransportResult? {
        val existing = socket
        if (existing != null && existing.isConnected && !existing.isClosed && connected) return null
        resetLocked()

        return runCatching {
            val sock = Socket()
            sock.soTimeout = 4_500
            sock.connect(InetSocketAddress(host, port), 3_500)
            val inp = sock.getInputStream()
            val out = sock.getOutputStream()

            val banner = "host::features=shell_v2,cmd\u0000".toByteArray(Charsets.UTF_8)
            AdbWireProtocol.writePacket(out, AdbWireProtocol.A_CNXN, 0x01000000, 4096, banner)

            val first = AdbWireProtocol.readPacket(inp)
            if (first.command == AdbWireProtocol.A_CNXN) {
                socket = sock
                connected = true
                markPairedOnce()
                return@runCatching null
            }

            if (first.command == AdbWireProtocol.A_AUTH && first.arg0 == 1) {
                val sig = AdbWireProtocol.signAdbAuthToken(lazyIdentity, first.payload)
                AdbWireProtocol.writePacket(out, AdbWireProtocol.A_AUTH, 2, 0, sig)
                val second = AdbWireProtocol.readPacket(inp)
                if (second.command == AdbWireProtocol.A_CNXN) {
                    socket = sock
                    connected = true
                    markPairedOnce()
                    return@runCatching null
                }
                if (second.command == AdbWireProtocol.A_AUTH && second.arg0 == 1) {
                    val pubPayload = AdbWireProtocol.encodeAndroidRsaPublicKeyPayload(lazyIdentity)
                    AdbWireProtocol.writePacket(out, AdbWireProtocol.A_AUTH, 3, 0, pubPayload)
                    sock.soTimeout = 12_000
                    val third = runCatching { AdbWireProtocol.readPacket(inp) }.getOrNull()
                    if (third != null && third.command == AdbWireProtocol.A_CNXN) {
                        sock.soTimeout = 4_500
                        socket = sock
                        connected = true
                        markPairedOnce()
                        return@runCatching null
                    }
                    sock.close()
                    return@runCatching TransportResult.PairingRequired(
                        "Nhìn lên màn hình Fire TV ($host), tích 'Always allow from this computer' và bấm 'OK / Allow'."
                    )
                }
            }

            sock.close()
            TransportResult.NetworkError("Fire TV từ chối kết nối ADB")
        }.getOrElse { e ->
            resetLocked()
            TransportResult.NetworkError(
                "Không kết nối được Fire TV ($host:$port — hãy bật Cài đặt -> My Fire TV -> Developer Options -> ADB Debugging): ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }

    private fun resetLocked() {
        connected = false
        val s = socket
        socket = null
        if (s != null) {
            thread(isDaemon = true, name = "adb-close") {
                runCatching { s.close() }
            }
        }
    }

    override fun close() {
        resetLocked()
    }
}
