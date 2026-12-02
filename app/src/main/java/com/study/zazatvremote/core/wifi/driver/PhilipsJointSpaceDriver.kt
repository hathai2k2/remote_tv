package com.study.zazatvremote.core.wifi.driver

import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Driver điều khiển Philips Smart TV qua giao thức HTTP JointSpace (:1925/6/input/key, tự fallback sang /1/input/key).
 */
class PhilipsJointSpaceDriver(
    private val host: String,
    private val port: Int = 1925,
    private val client: OkHttpClient
) : WifiTvDriver {

    @Volatile
    private var apiVersion: Int = 6

    override suspend fun sendKey(key: TvKey): TransportResult = withContext(Dispatchers.IO) {
        val philipsKey = mapKey(key)
        val payload = """{"key":"$philipsKey"}"""

        runCatching {
            val firstCode = postKey(apiVersion, payload)
            if (firstCode in 200..299) {
                return@runCatching TransportResult.Success(
                    "HTTP Philips JointSpace v$apiVersion [$host:$port] -> $philipsKey"
                )
            }
            var finalCode = firstCode
            if (firstCode == 404 && apiVersion == 6) {
                val fallbackCode = postKey(1, payload)
                finalCode = fallbackCode
                if (fallbackCode in 200..299) {
                    apiVersion = 1
                    return@runCatching TransportResult.Success(
                        "HTTP Philips JointSpace v1 [$host:$port] -> $philipsKey"
                    )
                }
            }
            TransportResult.NetworkError("Philips JointSpace trả mã HTTP $finalCode")
        }.getOrElse { e ->
            TransportResult.NetworkError("Không kết nối được Philips TV ($host:$port): ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun postKey(version: Int, jsonBody: String): Int {
        val req = Request.Builder()
            .url("http://$host:$port/$version/input/key")
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return client.newCall(req).execute().use { it.code }
    }

    override fun close() = Unit

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun mapKey(key: TvKey): String = when (key) {
            TvKey.POWER -> "Standby"
            TvKey.SOURCE -> "Source"
            TvKey.MUTE -> "Mute"
            TvKey.VOL_UP -> "VolumeUp"
            TvKey.VOL_DOWN -> "VolumeDown"
            TvKey.CH_UP -> "ChannelStepUp"
            TvKey.CH_DOWN -> "ChannelStepDown"
            TvKey.DPAD_UP -> "CursorUp"
            TvKey.DPAD_DOWN -> "CursorDown"
            TvKey.DPAD_LEFT -> "CursorLeft"
            TvKey.DPAD_RIGHT -> "CursorRight"
            TvKey.DPAD_CENTER -> "Confirm"
            TvKey.BACK -> "Back"
            TvKey.HOME -> "Home"
            TvKey.MENU -> "Options"
            TvKey.EXIT -> "WatchTV"
            TvKey.NUM_0 -> "Digit0"
            TvKey.NUM_1 -> "Digit1"
            TvKey.NUM_2 -> "Digit2"
            TvKey.NUM_3 -> "Digit3"
            TvKey.NUM_4 -> "Digit4"
            TvKey.NUM_5 -> "Digit5"
            TvKey.NUM_6 -> "Digit6"
            TvKey.NUM_7 -> "Digit7"
            TvKey.NUM_8 -> "Digit8"
            TvKey.NUM_9 -> "Digit9"
        }
    }
}
