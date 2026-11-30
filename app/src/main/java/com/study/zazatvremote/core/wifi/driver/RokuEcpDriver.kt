package com.study.zazatvremote.core.wifi.driver

import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Driver điều khiển Roku TV / Roku Streaming Stick qua giao thức External Control Protocol (ECP):
 * POST http://<host>:8060/keypress/<RokuKey> (body rỗng).
 */
class RokuEcpDriver(
    private val host: String,
    private val port: Int = 8060,
    private val client: OkHttpClient
) : WifiTvDriver {

    override suspend fun sendKey(key: TvKey): TransportResult = withContext(Dispatchers.IO) {
        val url = buildKeyUrl(host, port, key)
        val req = Request.Builder()
            .url(url)
            .post(ByteArray(0).toRequestBody(null))
            .build()

        runCatching {
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    TransportResult.Success("HTTP Roku ECP [$host:$port] -> POST /keypress/${mapRokuKey(key)}")
                } else {
                    TransportResult.NetworkError("Roku TV trả mã HTTP ${resp.code} cho phím ${key.labelVi}")
                }
            }
        }.getOrElse { e ->
            TransportResult.NetworkError("Không kết nối được Roku TV ($host:$port): ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override fun close() = Unit

    companion object {
        fun buildKeyUrl(host: String, port: Int, key: TvKey): String =
            "http://$host:$port/keypress/${mapRokuKey(key)}"

        fun mapRokuKey(key: TvKey): String = when (key) {
            TvKey.POWER -> "Power"
            TvKey.SOURCE -> "InputTuner"
            TvKey.MUTE -> "VolumeMute"
            TvKey.VOL_UP -> "VolumeUp"
            TvKey.VOL_DOWN -> "VolumeDown"
            TvKey.CH_UP -> "ChannelUp"
            TvKey.CH_DOWN -> "ChannelDown"
            TvKey.DPAD_UP -> "Up"
            TvKey.DPAD_DOWN -> "Down"
            TvKey.DPAD_LEFT -> "Left"
            TvKey.DPAD_RIGHT -> "Right"
            TvKey.DPAD_CENTER -> "Select"
            TvKey.BACK -> "Back"
            TvKey.HOME -> "Home"
            TvKey.MENU -> "Info"
            TvKey.EXIT -> "Home"
            TvKey.NUM_0 -> "Lit_0"
            TvKey.NUM_1 -> "Lit_1"
            TvKey.NUM_2 -> "Lit_2"
            TvKey.NUM_3 -> "Lit_3"
            TvKey.NUM_4 -> "Lit_4"
            TvKey.NUM_5 -> "Lit_5"
            TvKey.NUM_6 -> "Lit_6"
            TvKey.NUM_7 -> "Lit_7"
            TvKey.NUM_8 -> "Lit_8"
            TvKey.NUM_9 -> "Lit_9"
        }
    }
}
