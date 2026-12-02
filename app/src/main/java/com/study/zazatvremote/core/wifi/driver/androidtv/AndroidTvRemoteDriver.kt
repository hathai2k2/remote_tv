package com.study.zazatvremote.core.wifi.driver.androidtv

import android.annotation.SuppressLint
import com.study.zazatvremote.core.wifi.driver.WifiTvDriver
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.EOFException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

/**
 * Driver điều khiển chuẩn Android TV / Google TV Remote Protocol v2:
 * - Ghép đôi mTLS :6467 (Polo Pairing PIN 6 ký tự hex + lưu SHA-256 fingerprint chứng chỉ TV để pin TOFU).
 * - Điều khiển mTLS :6466 (RemoteKeyInject + tự động trả lời RemotePingRequest và RemoteSetActive).
 * - Phân biệt lỗi mất mạng / TV tắt nguồn (giữ nguyên khóa ghép đôi để Hybrid IR bật nguồn ngay) với lỗi bị thu hồi quyền.
 */
class AndroidTvRemoteDriver(
    private val host: String,
    private val port: Int = 6466,
    private val pairingPort: Int = if (port == 6466) 6467 else port + 1,
    initialToken: String?,
    private val identityProvider: () -> AndroidTvSelfSignedCert.Identity,
    private val onTokenReceived: (String) -> Unit
) : WifiTvDriver {

    constructor(
        host: String,
        port: Int = 6466,
        pairingPort: Int = if (port == 6466) 6467 else port + 1,
        initialToken: String?,
        identity: AndroidTvSelfSignedCert.Identity,
        onTokenReceived: (String) -> Unit
    ) : this(host, port, pairingPort, initialToken, { identity }, onTokenReceived)

    private val lazyIdentity: AndroidTvSelfSignedCert.Identity by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        identityProvider()
    }
    private val mutex = Mutex()

    @Volatile
    private var pairedMarker: String? = initialToken

    @Volatile
    private var controlSocket: SSLSocket? = null

    @Volatile
    private var pairingSocket: SSLSocket? = null

    @Volatile
    private var pairingServerCert: X509Certificate? = null

    private sealed class ControlConnectOutcome {
        data object Connected : ControlConnectOutcome()
        data class Unreachable(val reason: String) : ControlConnectOutcome()
        data class AuthRejected(val reason: String) : ControlConnectOutcome()
    }

    override suspend fun sendKey(key: TvKey): TransportResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (pairedMarker.isNullOrBlank()) {
                return@withLock openPairingSessionLocked()
            }

            when (val connectOutcome = ensureControlConnectedLocked()) {
                ControlConnectOutcome.Connected -> Unit
                is ControlConnectOutcome.Unreachable -> {
                    // Giữ nguyên pairedMarker để khi TV bật lại không phải nhập lại mã PIN, và Hybrid IR chạy tức thì!
                    return@withLock TransportResult.NetworkError(
                        "Không kết nối được Android TV ($host:$port — TV đang tắt hoặc khác mạng): ${connectOutcome.reason}"
                    )
                }
                is ControlConnectOutcome.AuthRejected -> {
                    pairedMarker = null
                    onTokenReceived("")
                    return@withLock openPairingSessionLocked()
                }
            }

            val sock = controlSocket
                ?: return@withLock TransportResult.NetworkError("Chưa mở được kênh điều khiển Android TV ($host:$port)")

            val writeOk = runCatching {
                synchronized(sock) {
                    AndroidTvWireCodec.writeVarintFrame(
                        sock.outputStream,
                        AndroidTvWireCodec.buildRemoteKeyInject(key)
                    )
                }
                true
            }.getOrDefault(false)

            if (!writeOk) {
                closeControlLocked()
                return@withLock TransportResult.NetworkError("Mất kết nối tới Android TV / Google TV ($host:$port), hãy bấm lại phím")
            }

            TransportResult.Success(
                "TLS AndroidTV v2 [$host:$port] -> KEYCODE_${AndroidTvWireCodec.mapAndroidKeyCode(key)}"
            )
        }
    }

    override suspend fun submitPairingPin(pin: String): TransportResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val sock = pairingSocket
            val srvCert = pairingServerCert
            if (sock == null || sock.isClosed || srvCert == null) {
                return@withLock TransportResult.PairingPinRequired(
                    instruction = "Phiên ghép đôi trên TV đã hết hạn, hãy bấm lại một phím để hiện mã PIN mới trên TV.",
                    pinHint = "Nhập mã 6 ký tự (0-9, A-F)"
                )
            }

            val secretResult = AndroidTvWireCodec.computePairingSecretHash(
                clientCert = lazyIdentity.certificate,
                serverCert = srvCert,
                pinCode = pin
            )
            if (secretResult.isFailure) {
                return@withLock TransportResult.PairingPinRequired(
                    instruction = secretResult.exceptionOrNull()?.message ?: "Mã PIN không hợp lệ",
                    pinHint = "Nhập lại mã 6 ký tự (0-9, A-F) trên TV"
                )
            }

            return@withLock runCatching {
                AndroidTvWireCodec.writeVarintFrame(
                    sock.outputStream,
                    AndroidTvWireCodec.buildPairingSecret(secretResult.getOrThrow())
                )
                val ackBytes = AndroidTvWireCodec.readVarintFrame(sock.inputStream)
                    ?: throw IllegalStateException("TV đóng kết nối trước khi xác nhận PIN")
                val ack = AndroidTvWireCodec.parsePairingMessage(ackBytes)
                closePairingLocked()
                if (ack.status == AndroidTvWireCodec.STATUS_OK && ack.hasSecretAck) {
                    val pinnedToken = "atv_v2:${AndroidTvWireCodec.certFingerprintSha256(srvCert)}"
                    pairedMarker = pinnedToken
                    onTokenReceived(pinnedToken)
                    TransportResult.Success("Ghép đôi thành công với Android TV / Google TV ($host)")
                } else {
                    TransportResult.PairingPinRequired(
                        instruction = "TV từ chối mã PIN (status=${ack.status}). Hãy bấm lại phím để lấy mã mới.",
                        pinHint = "Nhập mã 6 ký tự (0-9, A-F)"
                    )
                }
            }.getOrElse { e ->
                closePairingLocked()
                TransportResult.NetworkError("Lỗi xác thực PIN Android TV: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun openPairingSessionLocked(): TransportResult {
        closePairingLocked()
        return runCatching {
            val (sslCtx, certHolder) = buildClientSslContext(expectedPinnedFingerprint = null)
            val sock = sslCtx.socketFactory.createSocket() as SSLSocket
            sock.soTimeout = 10_000
            sock.connect(InetSocketAddress(host, pairingPort), 3_500)
            sock.startHandshake()

            val peerCert = certHolder[0]
                ?: (sock.session.peerCertificates.firstOrNull() as? X509Certificate)
                ?: throw IllegalStateException("Không đọc được chứng chỉ TLS của TV")

            val inp = sock.inputStream
            val out = sock.outputStream

            AndroidTvWireCodec.writeVarintFrame(out, AndroidTvWireCodec.buildPairingRequest())
            val reqAck = AndroidTvWireCodec.parsePairingMessage(
                AndroidTvWireCodec.readVarintFrame(inp) ?: throw IllegalStateException("Không nhận được PairingRequestAck")
            )
            if (reqAck.status != AndroidTvWireCodec.STATUS_OK) {
                throw IllegalStateException("TV từ chối PairingRequest (${reqAck.status})")
            }

            AndroidTvWireCodec.writeVarintFrame(out, AndroidTvWireCodec.buildPairingOption())
            val optBytes = AndroidTvWireCodec.readVarintFrame(inp)
                ?: throw IllegalStateException("TV đóng kết nối ở bước PairingOption")
            val optMsg = AndroidTvWireCodec.parsePairingMessage(optBytes)
            if (optMsg.status != 0 && optMsg.status != AndroidTvWireCodec.STATUS_OK) {
                throw IllegalStateException("TV từ chối PairingOption (${optMsg.status})")
            }

            AndroidTvWireCodec.writeVarintFrame(out, AndroidTvWireCodec.buildPairingConfiguration())
            val cfgAck = AndroidTvWireCodec.parsePairingMessage(
                AndroidTvWireCodec.readVarintFrame(inp) ?: throw IllegalStateException("Không nhận được PairingConfigurationAck")
            )
            if (cfgAck.status != AndroidTvWireCodec.STATUS_OK) {
                throw IllegalStateException("TV từ chối cấu hình mã PIN (${cfgAck.status})")
            }

            sock.soTimeout = 60_000
            pairingSocket = sock
            pairingServerCert = peerCert
            TransportResult.PairingPinRequired(
                instruction = "Nhìn lên màn hình TV ($host) và nhập mã ghép đôi 6 ký tự (0-9, A-F).",
                pinHint = "VD: A1B2C3 (6 ký tự trên TV)"
            )
        }.getOrElse { e ->
            closePairingLocked()
            TransportResult.NetworkError(
                "Không mở được cổng ghép đôi Android TV ($host:$pairingPort): ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }

    private fun ensureControlConnectedLocked(): ControlConnectOutcome {
        val current = controlSocket
        if (current != null && current.isConnected && !current.isClosed) return ControlConnectOutcome.Connected
        closeControlLocked()

        val pinnedFp = pairedMarker?.takeIf { it.startsWith("atv_v2:") }?.removePrefix("atv_v2:")?.takeIf { it.isNotBlank() }

        return try {
            val (sslCtx, _) = buildClientSslContext(expectedPinnedFingerprint = pinnedFp)
            val sock = sslCtx.socketFactory.createSocket() as SSLSocket
            sock.soTimeout = 3_500
            try {
                sock.connect(InetSocketAddress(host, port), 2_800)
            } catch (reachErr: Exception) {
                runCatching { sock.close() }
                return ControlConnectOutcome.Unreachable(reachErr.message ?: reachErr.javaClass.simpleName)
            }

            try {
                sock.startHandshake()
                val inp = sock.inputStream
                val out = sock.outputStream

                val firstBytes = AndroidTvWireCodec.readVarintFrame(inp)
                    ?: throw EOFException("TV đóng kênh điều khiển ngay sau handshake")
                val firstMsg = AndroidTvWireCodec.parseRemoteMessage(firstBytes)
                if (firstMsg.hasError) {
                    runCatching { sock.close() }
                    return ControlConnectOutcome.AuthRejected("TV báo lỗi xác thực kênh điều khiển")
                }

                synchronized(sock) {
                    AndroidTvWireCodec.writeVarintFrame(out, AndroidTvWireCodec.buildRemoteConfigure())
                }
                if (!firstMsg.hasSetActive) {
                    val secondBytes = AndroidTvWireCodec.readVarintFrame(inp)
                        ?: throw EOFException("TV đóng kết nối trước khi gửi RemoteSetActive")
                    val secondMsg = AndroidTvWireCodec.parseRemoteMessage(secondBytes)
                    if (secondMsg.hasError) {
                        runCatching { sock.close() }
                        return ControlConnectOutcome.AuthRejected("TV từ chối kích hoạt phiên điều khiển")
                    }
                }
                synchronized(sock) {
                    AndroidTvWireCodec.writeVarintFrame(out, AndroidTvWireCodec.buildRemoteSetActive())
                }

                sock.soTimeout = 0
                controlSocket = sock
                startPingKeepaliveReader(sock)
                ControlConnectOutcome.Connected
            } catch (authOrIo: Exception) {
                runCatching { sock.close() }
                when (authOrIo) {
                    is SSLException, is EOFException ->
                        ControlConnectOutcome.AuthRejected(authOrIo.message ?: authOrIo.javaClass.simpleName)
                    is SocketTimeoutException, is ConnectException, is NoRouteToHostException, is UnknownHostException ->
                        ControlConnectOutcome.Unreachable(authOrIo.message ?: authOrIo.javaClass.simpleName)
                    else ->
                        ControlConnectOutcome.Unreachable(authOrIo.message ?: authOrIo.javaClass.simpleName)
                }
            }
        } catch (e: Exception) {
            ControlConnectOutcome.Unreachable(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun startPingKeepaliveReader(sock: SSLSocket) {
        thread(isDaemon = true, name = "atv-ping-$host") {
            runCatching {
                val inp = sock.inputStream
                while (!sock.isClosed) {
                    val frame = AndroidTvWireCodec.readVarintFrame(inp) ?: break
                    val msg = AndroidTvWireCodec.parseRemoteMessage(frame)
                    if (msg.hasError) {
                        if (controlSocket === sock) closeControlLocked()
                        break
                    }
                    if (msg.hasSetActive) {
                        synchronized(sock) {
                            AndroidTvWireCodec.writeVarintFrame(
                                sock.outputStream,
                                AndroidTvWireCodec.buildRemoteSetActive()
                            )
                        }
                    }
                    val pingVal = msg.pingRequestVal
                    if (pingVal != null) {
                        synchronized(sock) {
                            AndroidTvWireCodec.writeVarintFrame(
                                sock.outputStream,
                                AndroidTvWireCodec.buildRemotePingResponse(pingVal)
                            )
                        }
                    }
                }
            }
            if (controlSocket === sock) {
                controlSocket = null
            }
        }
    }

    private fun buildClientSslContext(expectedPinnedFingerprint: String?): Pair<SSLContext, Array<X509Certificate?>> {
        val id = lazyIdentity
        val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("client", id.privateKey, charArrayOf(), arrayOf(id.certificate))
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(ks, charArrayOf())
        }
        val capturedPeer = arrayOfNulls<X509Certificate>(1)

        @SuppressLint("CustomX509TrustManager")
        val trustManager = object : X509TrustManager {
            @SuppressLint("TrustAllX509TrustManager")
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

            @SuppressLint("TrustAllX509TrustManager")
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                if (chain.isNullOrEmpty()) {
                    throw CertificateException("Android TV không gửi chứng chỉ TLS")
                }
                val leaf = chain[0]
                if (!expectedPinnedFingerprint.isNullOrBlank()) {
                    val actualFp = AndroidTvWireCodec.certFingerprintSha256(leaf)
                    if (!actualFp.equals(expectedPinnedFingerprint, ignoreCase = true)) {
                        throw CertificateException("Chứng chỉ TLS của TV không khớp khóa đã ghép đôi (TOFU mismatch)")
                    }
                }
                capturedPeer[0] = leaf
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val ctx = SSLContext.getInstance("TLS").apply {
            init(kmf.keyManagers, arrayOf<TrustManager>(trustManager), SecureRandom())
        }
        return ctx to capturedPeer
    }

    private fun closePairingLocked() {
        val s = pairingSocket
        pairingSocket = null
        pairingServerCert = null
        if (s != null) closeSocketAsync(s)
    }

    private fun closeControlLocked() {
        val s = controlSocket
        controlSocket = null
        if (s != null) closeSocketAsync(s)
    }

    private fun closeSocketAsync(sock: SSLSocket) {
        thread(isDaemon = true, name = "atv-close") {
            runCatching { sock.close() }
        }
    }

    override fun close() {
        closePairingLocked()
        closeControlLocked()
    }
}
