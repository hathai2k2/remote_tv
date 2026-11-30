package com.study.zazatvremote.core.wifi.driver

import com.google.gson.JsonParser
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.encodeUtf8

/**
 * Driver điều khiển Smart TV Samsung Tizen qua WebSocket (:8002 TLS hoặc :8001 WS).
 * Lần đầu kết nối, TV hiển thị hộp thoại "Allow / Cho phép thiết bị" trên màn hình;
 * khi người dùng đồng ý, TV trả về sự kiện ms.channel.connect chứa token để lưu cho các lần sau.
 */
class SamsungTizenDriver(
    private val host: String,
    private val port: Int = 8002,
    initialToken: String?,
    baseClient: OkHttpClient,
    private val onTokenReceived: (String) -> Unit,
    private val forcePlainWs: Boolean = false
) : WifiTvDriver {

    private val client = LanTlsHelper.buildLanClient(baseClient, host)
    private val mutex = Mutex()

    @Volatile
    private var currentToken: String? = initialToken

    @Volatile
    private var activeSocket: WebSocket? = null

    @Volatile
    private var isAuthorized: Boolean = false

    override suspend fun sendKey(key: TvKey): TransportResult = withContext(Dispatchers.IO) {
        val samsungKey = mapKey(key)
        mutex.withLock {
            val connectError = ensureConnectedLocked()
            if (connectError != null) return@withLock connectError

            val ws = activeSocket
                ?: return@withLock TransportResult.NetworkError("WebSocket Samsung chưa sẵn sàng")
            val payload = buildKeyCommandJson(key)
            val sent = ws.send(payload)
            if (!sent) {
                resetSocketLocked()
                return@withLock TransportResult.NetworkError("Không gửi được khung lệnh tới TV Samsung ($host:$port)")
            }
            TransportResult.Success("WS Samsung [$host:$port] -> $samsungKey")
        }
    }

    private suspend fun ensureConnectedLocked(): TransportResult? {
        if (activeSocket != null && isAuthorized) return null
        resetSocketLocked()

        val handshake = CompletableDeferred<TransportResult?>()
        val url = buildEndpointUrl(host, port, DEFAULT_APP_NAME, currentToken, forcePlainWs)
        val req = Request.Builder().url(url).build()

        val ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val event = extractEventName(text)
                when (event) {
                    "ms.channel.connect" -> {
                        val newToken = extractTokenIfPresent(text)
                        if (!newToken.isNullOrBlank() && newToken != currentToken) {
                            currentToken = newToken
                            onTokenReceived(newToken)
                        }
                        isAuthorized = true
                        handshake.complete(null)
                    }
                    "ms.channel.unauthorized" -> {
                        isAuthorized = false
                        if (!currentToken.isNullOrBlank()) {
                            currentToken = null
                            onTokenReceived("")
                        }
                        handshake.complete(
                            TransportResult.PairingRequired(
                                "TV Samsung từ chối khóa cũ hoặc chưa được cấp quyền. Hãy bấm lại phím và chọn 'Allow / Cho phép' trên màn hình TV."
                            )
                        )
                    }
                    "ms.channel.timeOut" -> {
                        isAuthorized = false
                        handshake.complete(
                            TransportResult.PairingRequired(
                                "Quá thời gian chờ xác nhận ghép đôi trên màn hình TV Samsung."
                            )
                        )
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                isAuthorized = false
                if (activeSocket === webSocket) activeSocket = null
                if (!handshake.isCompleted) {
                    handshake.complete(
                        TransportResult.NetworkError("Lỗi kết nối Samsung ($host:$port): ${t.message ?: t.javaClass.simpleName}")
                    )
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                isAuthorized = false
                if (activeSocket === webSocket) activeSocket = null
                runCatching { webSocket.close(code, reason) }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                isAuthorized = false
                if (activeSocket === webSocket) activeSocket = null
            }
        })

        activeSocket = ws
        val outcome = withTimeoutOrNull(PAIRING_TIMEOUT_MS) { handshake.await() }
        if (outcome == null && !isAuthorized) {
            resetSocketLocked()
            return TransportResult.PairingRequired(
                "Đang chờ xác nhận trên TV Samsung ($host). Hãy nhìn lên góc màn hình TV và bấm 'Cho phép (Allow)'."
            )
        }
        if (outcome != null) {
            resetSocketLocked()
        }
        return outcome
    }

    private fun resetSocketLocked() {
        isAuthorized = false
        runCatching { activeSocket?.close(1000, "reset") }
        activeSocket = null
    }

    override fun close() {
        resetSocketLocked()
    }

    companion object {
        private const val DEFAULT_APP_NAME = "ZazaTvRemote Study"
        private const val PAIRING_TIMEOUT_MS = 12_000L

        fun buildEndpointUrl(
            host: String,
            port: Int,
            appName: String,
            token: String?,
            forcePlainWs: Boolean = false
        ): String {
            val scheme = if (forcePlainWs || port == 8001) "ws" else "wss"
            val encodedName = appName.encodeUtf8().base64()
            val base = "$scheme://$host:$port/api/v2/channels/samsung.remote.control?name=$encodedName"
            return if (!token.isNullOrBlank()) "$base&token=${token.trim()}" else base
        }

        fun extractEventName(jsonText: String): String? = runCatching {
            JsonParser.parseString(jsonText).asJsonObject.get("event")?.asString
        }.getOrNull()

        fun extractTokenIfPresent(jsonText: String): String? = runCatching {
            val root = JsonParser.parseString(jsonText).asJsonObject
            root.getAsJsonObject("data")?.get("token")?.asString?.takeIf { it.isNotBlank() }
        }.getOrNull()

        fun buildKeyCommandJson(key: TvKey): String {
            val samsungKey = mapKey(key)
            return """{"method":"ms.remote.control","params":{"Cmd":"Click","DataOfCmd":"$samsungKey","Option":"false","TypeOfRemote":"SendRemoteKey"}}"""
        }

        fun mapKey(key: TvKey): String = when (key) {
            TvKey.POWER -> "KEY_POWER"
            TvKey.SOURCE -> "KEY_SOURCE"
            TvKey.MUTE -> "KEY_MUTE"
            TvKey.VOL_UP -> "KEY_VOLUP"
            TvKey.VOL_DOWN -> "KEY_VOLDOWN"
            TvKey.CH_UP -> "KEY_CHUP"
            TvKey.CH_DOWN -> "KEY_CHDOWN"
            TvKey.DPAD_UP -> "KEY_UP"
            TvKey.DPAD_DOWN -> "KEY_DOWN"
            TvKey.DPAD_LEFT -> "KEY_LEFT"
            TvKey.DPAD_RIGHT -> "KEY_RIGHT"
            TvKey.DPAD_CENTER -> "KEY_ENTER"
            TvKey.BACK -> "KEY_RETURN"
            TvKey.HOME -> "KEY_HOME"
            TvKey.MENU -> "KEY_MENU"
            TvKey.EXIT -> "KEY_EXIT"
            TvKey.NUM_0 -> "KEY_0"
            TvKey.NUM_1 -> "KEY_1"
            TvKey.NUM_2 -> "KEY_2"
            TvKey.NUM_3 -> "KEY_3"
            TvKey.NUM_4 -> "KEY_4"
            TvKey.NUM_5 -> "KEY_5"
            TvKey.NUM_6 -> "KEY_6"
            TvKey.NUM_7 -> "KEY_7"
            TvKey.NUM_8 -> "KEY_8"
            TvKey.NUM_9 -> "KEY_9"
        }
    }
}
