package com.study.zazatvremote.core.wifi.driver

import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Driver điều khiển Xiaomi Mi TV / Redmi Smart TV (PatchWall / nội địa cổng :6095):
 * GET http://<host>:6095/controller?action=keyevent&keycode=<key>
 * (Các dòng Xiaomi Mi TV P1/Q1/A2/A Pro Quốc tế dùng song song giao thức ANDROID_TV_REMOTE :6466).
 */
class XiaomiMiTvDriver(
    private val host: String,
    private val port: Int = 6095,
    private val client: OkHttpClient
) : WifiTvDriver {

    override suspend fun sendKey(key: TvKey): TransportResult = withContext(Dispatchers.IO) {
        val path = buildEndpointPath(key)
            ?: return@withContext TransportResult.UnsupportedKey(
                "Cổng HTTP PatchWall Xiaomi (:6095) không có phím '${key.labelVi}' — hãy chọn giao thức Android TV (:6466) hoặc Hồng ngoại (IR)"
            )

        runCatching {
            val req = Request.Builder()
                .url("http://$host:$port$path")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    TransportResult.Success("HTTP Xiaomi MiTV [$host:$port] -> $path")
                } else {
                    TransportResult.NetworkError("Xiaomi Mi TV trả mã HTTP ${resp.code}")
                }
            }
        }.getOrElse { e ->
            TransportResult.NetworkError("Không kết nối được Xiaomi Mi TV ($host:$port): ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override fun close() = Unit

    companion object {
        fun buildEndpointPath(key: TvKey): String? = when (key) {
            TvKey.POWER -> "/controller?action=keyevent&keycode=power"
            TvKey.SOURCE -> "/controller?action=changesource&source=HDMI1"
            TvKey.MUTE -> "/controller?action=keyevent&keycode=mute"
            TvKey.VOL_UP -> "/controller?action=keyevent&keycode=volumeup"
            TvKey.VOL_DOWN -> "/controller?action=keyevent&keycode=volumedown"
            TvKey.DPAD_UP -> "/controller?action=keyevent&keycode=up"
            TvKey.DPAD_DOWN -> "/controller?action=keyevent&keycode=down"
            TvKey.DPAD_LEFT -> "/controller?action=keyevent&keycode=left"
            TvKey.DPAD_RIGHT -> "/controller?action=keyevent&keycode=right"
            TvKey.DPAD_CENTER -> "/controller?action=keyevent&keycode=enter"
            TvKey.BACK -> "/controller?action=keyevent&keycode=back"
            TvKey.HOME -> "/controller?action=keyevent&keycode=home"
            TvKey.MENU -> "/controller?action=keyevent&keycode=menu"
            TvKey.EXIT -> "/controller?action=keyevent&keycode=back"
            else -> null
        }
    }
}
