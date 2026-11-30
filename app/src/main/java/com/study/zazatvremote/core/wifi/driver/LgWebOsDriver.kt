package com.study.zazatvremote.core.wifi.driver

import com.google.gson.JsonArray
import com.google.gson.JsonObject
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
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Driver điều khiển LG webOS Smart TV qua giao thức SSAP WebSocket (:3000 hoặc :3001 TLS):
 * 1. Gửi gói "register" kèm manifest quyền điều khiển (lưu "client-key" khi TV phản hồi "registered").
 * 2. Với phím Âm lượng/Nguồn: gửi trực tiếp SSAP URI ("ssap://audio/volumeUp", "ssap://system/turnOff"...).
 * 3. Với phím D-Pad/Kênh/Số: lấy đường dẫn socket con từ "ssap://com.webos.service.networkinput/getPointerInputSocket"
 *    và gửi khung văn bản "type:button\nname:<KEY>\n\n".
 */
class LgWebOsDriver(
    private val host: String,
    private val port: Int = 3000,
    initialClientKey: String?,
    baseClient: OkHttpClient,
    private val onClientKeyReceived: (String) -> Unit
) : WifiTvDriver {

    private val client = LanTlsHelper.buildLanClient(baseClient, host)
    private val mutex = Mutex()
    private val reqCounter = AtomicInteger(1)
    private val pendingResponses = ConcurrentHashMap<String, CompletableDeferred<JsonObject>>()

    @Volatile
    private var clientKey: String? = initialClientKey

    @Volatile
    private var mainSocket: WebSocket? = null

    @Volatile
    private var buttonSocket: WebSocket? = null

    @Volatile
    private var registered: Boolean = false

    override suspend fun sendKey(key: TvKey): TransportResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val regErr = ensureRegisteredLocked()
            if (regErr != null) return@withLock regErr

            val ssapUri = mapDirectSsapUri(key)
            if (ssapUri != null) {
                val id = "cmd_${reqCounter.getAndIncrement()}"
                val req = JsonObject().apply {
                    addProperty("id", id)
                    addProperty("type", "request")
                    addProperty("uri", ssapUri)
                }
                val sent = mainSocket?.send(req.toString()) == true
                return@withLock if (sent) {
                    TransportResult.Success("WS LG SSAP [$host:$port] -> $ssapUri")
                } else {
                    resetLocked()
                    TransportResult.NetworkError("Mất kết nối SSAP tới TV LG ($host:$port)")
                }
            }

            val btnErr = ensureButtonSocketLocked()
            if (btnErr != null) return@withLock btnErr

            val frame = buildButtonSocketFrame(key)
            val sent = buttonSocket?.send(frame) == true
            if (!sent) {
                runCatching { buttonSocket?.close(1000, "reset") }
                buttonSocket = null
                return@withLock TransportResult.NetworkError("Không gửi được phím qua PointerInputSocket LG")
            }
            TransportResult.Success("WS LG Button [$host:$port] -> ${mapButtonName(key)}")
        }
    }

    private suspend fun ensureRegisteredLocked(): TransportResult? {
        if (mainSocket != null && registered) return null
        resetLocked()

        val regDeferred = CompletableDeferred<TransportResult?>()
        val scheme = if (port == 3001) "wss" else "ws"
        val ws = client.newWebSocket(
            Request.Builder().url("$scheme://$host:$port").build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(buildRegisterPayload(clientKey))
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val obj = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: return
                    val type = obj.get("type")?.asString.orEmpty()
                    val id = obj.get("id")?.asString.orEmpty()

                    when (type) {
                        "registered" -> {
                            val newKey = obj.getAsJsonObject("payload")?.get("client-key")?.asString
                            if (!newKey.isNullOrBlank() && newKey != clientKey) {
                                clientKey = newKey
                                onClientKeyReceived(newKey)
                            }
                            registered = true
                            regDeferred.complete(null)
                        }
                        "error" -> {
                            val errText = obj.get("error")?.asString ?: "TV LG từ chối yêu cầu"
                            if (!regDeferred.isCompleted) {
                                if (!clientKey.isNullOrBlank()) {
                                    clientKey = null
                                    onClientKeyReceived("")
                                }
                                regDeferred.complete(
                                    TransportResult.PairingRequired("LG webOS yêu cầu ghép đôi lại ($errText)")
                                )
                            }
                            pendingResponses.remove(id)?.complete(obj)
                        }
                        "response" -> {
                            pendingResponses.remove(id)?.complete(obj)
                        }
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    handleMainSocketDisconnect(webSocket, "TV LG đóng kết nối ($code)")
                    runCatching { webSocket.close(code, reason) }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    handleMainSocketDisconnect(webSocket, "TV LG đã ngắt kết nối ($code)")
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    handleMainSocketDisconnect(webSocket, t.message ?: t.javaClass.simpleName)
                    if (!regDeferred.isCompleted) {
                        regDeferred.complete(
                            TransportResult.NetworkError("Không kết nối được LG webOS ($host:$port): ${t.message ?: t.javaClass.simpleName}")
                        )
                    }
                }
            }
        )

        mainSocket = ws
        val outcome = withTimeoutOrNull(PAIRING_TIMEOUT_MS) { regDeferred.await() }
        if (outcome == null && !registered) {
            resetLocked()
            return TransportResult.PairingRequired(
                "Hãy nhìn lên màn hình TV LG ($host) và bấm 'Accept / Chấp nhận' yêu cầu kết nối điều khiển."
            )
        }
        if (outcome != null) resetLocked()
        return outcome
    }

    private fun handleMainSocketDisconnect(ws: WebSocket, reason: String) {
        if (mainSocket === ws || mainSocket == null) {
            registered = false
            mainSocket = null
            val ptr = buttonSocket
            buttonSocket = null
            runCatching { ptr?.close(1000, "main_closed") }
            val err = IOException(reason)
            for ((k, def) in pendingResponses) {
                pendingResponses.remove(k)
                def.completeExceptionally(err)
            }
        }
    }

    private suspend fun ensureButtonSocketLocked(): TransportResult? {
        if (buttonSocket != null) return null
        val ws = mainSocket ?: return TransportResult.NetworkError("Chưa mở kênh chính LG SSAP")

        val reqId = "ptr_${reqCounter.getAndIncrement()}"
        val deferred = CompletableDeferred<JsonObject>()
        pendingResponses[reqId] = deferred

        val req = JsonObject().apply {
            addProperty("id", reqId)
            addProperty("type", "request")
            addProperty("uri", "ssap://com.webos.service.networkinput/getPointerInputSocket")
        }
        if (!ws.send(req.toString())) {
            pendingResponses.remove(reqId)
            resetLocked()
            return TransportResult.NetworkError("Kênh SSAP LG đã đóng, hãy nhấn lại phím để kết nối lại")
        }

        val resp = runCatching { withTimeoutOrNull(4_000L) { deferred.await() } }.getOrNull()
        pendingResponses.remove(reqId)
        if (resp == null) {
            resetLocked()
            return TransportResult.NetworkError("Không nhận được phản hồi PointerInputSocket từ TV LG")
        }
        val socketPath = resp.getAsJsonObject("payload")?.get("socketPath")?.asString
        if (socketPath.isNullOrBlank()) {
            return TransportResult.NetworkError("TV LG không trả về đường dẫn PointerInputSocket")
        }

        val openSignal = CompletableDeferred<TransportResult?>()
        val ptrWs = client.newWebSocket(
            Request.Builder().url(socketPath).build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    openSignal.complete(null)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    if (buttonSocket === webSocket) buttonSocket = null
                    runCatching { webSocket.close(code, reason) }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (buttonSocket === webSocket) buttonSocket = null
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (buttonSocket === webSocket) buttonSocket = null
                    if (!openSignal.isCompleted) {
                        openSignal.complete(TransportResult.NetworkError("Lỗi mở PointerInputSocket LG: ${t.message}"))
                    }
                }
            }
        )

        val openOutcome = withTimeoutOrNull(4_000L) { openSignal.await() }
        return if (openOutcome == null && openSignal.isCompleted) {
            buttonSocket = ptrWs
            null
        } else {
            runCatching { ptrWs.close(1000, "open_failed") }
            openOutcome ?: TransportResult.NetworkError("Quá thời gian mở PointerInputSocket tới TV LG")
        }
    }

    private fun resetLocked() {
        registered = false
        for ((k, def) in pendingResponses) {
            pendingResponses.remove(k)
            def.cancel()
        }
        runCatching { buttonSocket?.close(1000, "close") }
        runCatching { mainSocket?.close(1000, "close") }
        buttonSocket = null
        mainSocket = null
    }

    override fun close() {
        resetLocked()
    }

    companion object {
        private const val PAIRING_TIMEOUT_MS = 15_000L

        private val PERMISSIONS = listOf(
            "LAUNCH",
            "CONTROL_AUDIO",
            "CONTROL_POWER",
            "CONTROL_INPUT_JOYSTICK",
            "CONTROL_INPUT_MEDIA_PLAYBACK",
            "CONTROL_INPUT_TV",
            "CONTROL_MOUSE_AND_KEYBOARD",
            "READ_CURRENT_CHANNEL"
        )

        fun buildRegisterPayload(clientKey: String?): String {
            val permissionsArr = JsonArray().apply { PERMISSIONS.forEach { add(it) } }
            val manifest = JsonObject().apply {
                addProperty("manifestVersion", 1)
                add("permissions", permissionsArr)
            }
            val payload = JsonObject().apply {
                addProperty("pairingType", "PROMPT")
                add("manifest", manifest)
                if (!clientKey.isNullOrBlank()) {
                    addProperty("client-key", clientKey.trim())
                }
            }
            return JsonObject().apply {
                addProperty("id", "reg_1")
                addProperty("type", "register")
                add("payload", payload)
            }.toString()
        }

        fun mapDirectSsapUri(key: TvKey): String? = when (key) {
            TvKey.POWER -> "ssap://system/turnOff"
            TvKey.VOL_UP -> "ssap://audio/volumeUp"
            TvKey.VOL_DOWN -> "ssap://audio/volumeDown"
            TvKey.CH_UP -> "ssap://tv/channelUp"
            TvKey.CH_DOWN -> "ssap://tv/channelDown"
            else -> null
        }

        fun mapButtonName(key: TvKey): String = when (key) {
            TvKey.POWER -> "POWER"
            TvKey.SOURCE -> "INPUT_HUB"
            TvKey.MUTE -> "MUTE"
            TvKey.VOL_UP -> "VOLUMEUP"
            TvKey.VOL_DOWN -> "VOLUMEDOWN"
            TvKey.CH_UP -> "CHANNELUP"
            TvKey.CH_DOWN -> "CHANNELDOWN"
            TvKey.DPAD_UP -> "UP"
            TvKey.DPAD_DOWN -> "DOWN"
            TvKey.DPAD_LEFT -> "LEFT"
            TvKey.DPAD_RIGHT -> "RIGHT"
            TvKey.DPAD_CENTER -> "ENTER"
            TvKey.BACK -> "BACK"
            TvKey.HOME -> "HOME"
            TvKey.MENU -> "MENU"
            TvKey.EXIT -> "EXIT"
            TvKey.NUM_0 -> "0"
            TvKey.NUM_1 -> "1"
            TvKey.NUM_2 -> "2"
            TvKey.NUM_3 -> "3"
            TvKey.NUM_4 -> "4"
            TvKey.NUM_5 -> "5"
            TvKey.NUM_6 -> "6"
            TvKey.NUM_7 -> "7"
            TvKey.NUM_8 -> "8"
            TvKey.NUM_9 -> "9"
        }

        fun buildButtonSocketFrame(key: TvKey): String =
            "type:button\nname:${mapButtonName(key)}\n\n"
    }
}
