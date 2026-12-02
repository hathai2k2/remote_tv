package com.study.zazatvremote.core.wifi.driver

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Driver điều khiển Vizio SmartCast TV qua giao thức HTTPS cục bộ (:7345 hoặc :9000):
 * - Lần đầu hoặc khi bị thu hồi quyền (URI_DENIED): PUT /pairing/start -> TV hiện PIN 4 số -> PUT /pairing/pair -> lưu AUTH_TOKEN.
 * - Gửi phím: PUT /key_command/ kèm header AUTH.
 */
class VizioSmartCastDriver(
    private val host: String,
    private val port: Int = 7345,
    initialToken: String?,
    baseClient: OkHttpClient,
    private val onTokenReceived: (String) -> Unit,
    private val forcePlainHttp: Boolean = false
) : WifiTvDriver {

    private val client: OkHttpClient = (if (forcePlainHttp) {
        baseClient.newBuilder()
    } else {
        LanTlsHelper.buildLanClient(baseClient, host).newBuilder()
    })
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .build()

    private val mutex = Mutex()

    @Volatile
    private var authToken: String? = initialToken?.trim()?.takeIf { isValidAsciiToken(it) }

    @Volatile
    private var pendingPairingReqToken: Int? = null

    private val baseUrl: String
        get() = "${if (forcePlainHttp) "http" else "https"}://$host:$port"

    override suspend fun sendKey(key: TvKey): TransportResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val token = authToken
            if (token.isNullOrBlank()) {
                return@withLock startPinPairingLocked()
            }

            val (codeset, code) = mapCodesetAndCode(key)
            val body = """{"KEYLIST":[{"CODESET":$codeset,"CODE":$code,"ACTION":"KEYPRESS"}]}"""

            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/key_command/")
                    .header("AUTH", token)
                    .put(body.toRequestBody(JSON_MEDIA_TYPE))
                    .build()

                client.newCall(req).execute().use { resp ->
                    val respText = resp.body?.string().orEmpty()
                    val statusResult = extractVizioStatusResult(respText)
                    when {
                        resp.code == 401 || resp.code == 403 ||
                            statusResult in AUTH_REJECTED_STATUSES -> {
                            authToken = null
                            onTokenReceived("")
                            startPinPairingLocked()
                        }
                        resp.isSuccessful && (statusResult == null || statusResult == "SUCCESS") ->
                            TransportResult.Success("HTTPS Vizio SmartCast [$host:$port] -> ($codeset,$code)")
                        else ->
                            TransportResult.NetworkError("Vizio SmartCast trả lỗi HTTP ${resp.code} (${statusResult ?: "unknown"})")
                    }
                }
            }.getOrElse { e ->
                TransportResult.NetworkError("Không kết nối được Vizio SmartCast ($host:$port): ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    override suspend fun submitPairingPin(pin: String): TransportResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val reqTok = pendingPairingReqToken
                ?: return@withLock TransportResult.PairingPinRequired(
                    instruction = "Chưa có phiên ghép đôi Vizio, hãy bấm lại một phím để hiện mã PIN 4 số.",
                    pinHint = "Nhập mã PIN 4 số trên TV Vizio"
                )
            val cleanPin = pin.trim()
            if (cleanPin.isEmpty() || !cleanPin.all { it.isDigit() }) {
                return@withLock TransportResult.PairingPinRequired(
                    instruction = "Mã PIN trên TV Vizio gồm các chữ số (0-9).",
                    pinHint = "Nhập mã PIN 4 số"
                )
            }

            val payloadObj = JsonObject().apply {
                addProperty("DEVICE_ID", DEVICE_ID)
                addProperty("CHALLENGE_TYPE", 1)
                addProperty("RESPONSE_VALUE", cleanPin)
                addProperty("PAIRING_REQ_TOKEN", reqTok)
            }

            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/pairing/pair")
                    .put(payloadObj.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()

                client.newCall(req).execute().use { resp ->
                    val respText = resp.body?.string().orEmpty()
                    val newToken = runCatching {
                        JsonParser.parseString(respText).asJsonObject
                            .getAsJsonObject("ITEM")
                            ?.get("AUTH_TOKEN")?.asString
                    }.getOrNull()

                    if (resp.isSuccessful && !newToken.isNullOrBlank() && isValidAsciiToken(newToken)) {
                        pendingPairingReqToken = null
                        authToken = newToken
                        onTokenReceived(newToken)
                        TransportResult.Success("Ghép đôi Vizio SmartCast thành công")
                    } else {
                        TransportResult.PairingPinRequired(
                            instruction = "Mã PIN Vizio chưa đúng hoặc đã hết hạn. Hãy thử nhập lại.",
                            pinHint = "Nhập mã PIN 4 số trên TV Vizio"
                        )
                    }
                }
            }.getOrElse { e ->
                TransportResult.NetworkError("Lỗi xác nhận PIN Vizio: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun startPinPairingLocked(): TransportResult {
        val payload = """{"DEVICE_ID":"$DEVICE_ID","DEVICE_NAME":"Zaza TV Remote"}"""
        return runCatching {
            val req = Request.Builder()
                .url("$baseUrl/pairing/start")
                .put(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val reqTok = runCatching {
                    JsonParser.parseString(text).asJsonObject
                        .getAsJsonObject("ITEM")
                        ?.get("PAIRING_REQ_TOKEN")?.asInt
                }.getOrNull()

                if (reqTok != null) {
                    pendingPairingReqToken = reqTok
                    TransportResult.PairingPinRequired(
                        instruction = "Nhìn lên phía trên màn hình TV Vizio ($host) và nhập mã PIN 4 chữ số.",
                        pinHint = "VD: 1234 (4 chữ số)"
                    )
                } else {
                    TransportResult.NetworkError("Vizio SmartCast không trả về mã phiên ghép đôi (HTTP ${resp.code})")
                }
            }
        }.getOrElse { e ->
            TransportResult.NetworkError("Không gửi được yêu cầu ghép đôi Vizio ($host:$port): ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override fun close() = Unit

    companion object {
        private const val DEVICE_ID = "zaza_study_tv_remote"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val AUTH_REJECTED_STATUSES = setOf("URI_DENIED", "REQUIRES_PAIRING", "BLOCKED", "INVALID_PARAMETER")

        private fun isValidAsciiToken(value: String): Boolean =
            value.isNotBlank() && value.length <= 128 && value.all { it.code in 0x20..0x7E }

        fun extractVizioStatusResult(json: String): String? = runCatching {
            JsonParser.parseString(json).asJsonObject
                .getAsJsonObject("STATUS")
                ?.get("RESULT")?.asString
                ?.uppercase()
        }.getOrNull()

        fun mapCodesetAndCode(key: TvKey): Pair<Int, Int> = when (key) {
            TvKey.POWER -> 11 to 2
            TvKey.SOURCE -> 7 to 1
            TvKey.MUTE -> 5 to 4
            TvKey.VOL_UP -> 5 to 1
            TvKey.VOL_DOWN -> 5 to 0
            TvKey.CH_UP -> 8 to 1
            TvKey.CH_DOWN -> 8 to 0
            TvKey.DPAD_UP -> 3 to 8
            TvKey.DPAD_DOWN -> 3 to 0
            TvKey.DPAD_LEFT -> 3 to 1
            TvKey.DPAD_RIGHT -> 3 to 7
            TvKey.DPAD_CENTER -> 3 to 2
            TvKey.BACK -> 4 to 0
            TvKey.EXIT -> 4 to 1
            TvKey.HOME -> 4 to 3
            TvKey.MENU -> 4 to 8
            TvKey.NUM_0 -> 0 to 48
            TvKey.NUM_1 -> 0 to 49
            TvKey.NUM_2 -> 0 to 50
            TvKey.NUM_3 -> 0 to 51
            TvKey.NUM_4 -> 0 to 52
            TvKey.NUM_5 -> 0 to 53
            TvKey.NUM_6 -> 0 to 54
            TvKey.NUM_7 -> 0 to 55
            TvKey.NUM_8 -> 0 to 56
            TvKey.NUM_9 -> 0 to 57
        }
    }
}
