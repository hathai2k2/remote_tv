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
 * Driver điều khiển Panasonic Viera Smart TV qua giao thức HTTP SOAP Network Remote Control (:55000/nrc/control_0).
 */
class PanasonicVieraDriver(
    private val host: String,
    private val port: Int = 55000,
    private val client: OkHttpClient
) : WifiTvDriver {

    override suspend fun sendKey(key: TvKey): TransportResult = withContext(Dispatchers.IO) {
        val nrcEvent = mapKeyEvent(key)
        val req = Request.Builder()
            .url("http://$host:$port/nrc/control_0")
            .header("SOAPACTION", "\"urn:panasonic-com:service:p00NetworkControl:1#X_SendKey\"")
            .post(buildSoap(nrcEvent).toRequestBody(XML_MEDIA_TYPE))
            .build()

        runCatching {
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    TransportResult.Success("SOAP Panasonic Viera [$host:$port] -> $nrcEvent")
                } else {
                    TransportResult.NetworkError("Panasonic Viera trả mã HTTP ${resp.code} (hãy bật 'TV Remote App' trong Cài đặt mạng TV)")
                }
            }
        }.getOrElse { e ->
            TransportResult.NetworkError("Không kết nối được Panasonic Viera ($host:$port): ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override fun close() = Unit

    companion object {
        private val XML_MEDIA_TYPE = "text/xml; charset=\"utf-8\"".toMediaType()

        fun buildSoap(keyEvent: String): String =
            """<?xml version="1.0" encoding="utf-8"?>""" +
                """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""" +
                """<s:Body><u:X_SendKey xmlns:u="urn:panasonic-com:service:p00NetworkControl:1"><X_KeyEvent>$keyEvent</X_KeyEvent></u:X_SendKey></s:Body>""" +
                """</s:Envelope>"""

        fun mapKeyEvent(key: TvKey): String = when (key) {
            TvKey.POWER -> "NRC_POWER-ONOFF"
            TvKey.SOURCE -> "NRC_CHG_INPUT-ONOFF"
            TvKey.MUTE -> "NRC_MUTE-ONOFF"
            TvKey.VOL_UP -> "NRC_VOLUP-ONOFF"
            TvKey.VOL_DOWN -> "NRC_VOLDOWN-ONOFF"
            TvKey.CH_UP -> "NRC_CH_UP-ONOFF"
            TvKey.CH_DOWN -> "NRC_CH_DOWN-ONOFF"
            TvKey.DPAD_UP -> "NRC_UP-ONOFF"
            TvKey.DPAD_DOWN -> "NRC_DOWN-ONOFF"
            TvKey.DPAD_LEFT -> "NRC_LEFT-ONOFF"
            TvKey.DPAD_RIGHT -> "NRC_RIGHT-ONOFF"
            TvKey.DPAD_CENTER -> "NRC_ENTER-ONOFF"
            TvKey.BACK -> "NRC_RETURN-ONOFF"
            TvKey.HOME -> "NRC_HOME-ONOFF"
            TvKey.MENU -> "NRC_MENU-ONOFF"
            TvKey.EXIT -> "NRC_CANCEL-ONOFF"
            TvKey.NUM_0 -> "NRC_D0-ONOFF"
            TvKey.NUM_1 -> "NRC_D1-ONOFF"
            TvKey.NUM_2 -> "NRC_D2-ONOFF"
            TvKey.NUM_3 -> "NRC_D3-ONOFF"
            TvKey.NUM_4 -> "NRC_D4-ONOFF"
            TvKey.NUM_5 -> "NRC_D5-ONOFF"
            TvKey.NUM_6 -> "NRC_D6-ONOFF"
            TvKey.NUM_7 -> "NRC_D7-ONOFF"
            TvKey.NUM_8 -> "NRC_D8-ONOFF"
            TvKey.NUM_9 -> "NRC_D9-ONOFF"
        }
    }
}
