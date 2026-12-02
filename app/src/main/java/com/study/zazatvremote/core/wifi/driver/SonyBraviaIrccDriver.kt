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
 * Driver điều khiển Sony Bravia Smart TV qua giao thức HTTP SOAP IRCC-IP (/sony/IRCC) với khóa PSK (X-Auth-PSK).
 */
class SonyBraviaIrccDriver(
    private val host: String,
    private val port: Int = 80,
    initialPsk: String?,
    private val client: OkHttpClient,
    private val onPskSaved: (String) -> Unit
) : WifiTvDriver {

    @Volatile
    private var currentPsk: String = initialPsk
        ?.trim()
        ?.takeIf { it.isNotEmpty() && isValidAsciiPsk(it) }
        ?: "0000"

    override suspend fun sendKey(key: TvKey): TransportResult = withContext(Dispatchers.IO) {
        val ircc = mapIrccCode(key)
        val soap = buildIrccSoap(ircc)

        runCatching {
            val req = Request.Builder()
                .url("http://$host:$port/sony/IRCC")
                .header("SOAPACTION", "\"urn:schemas-sony-com:service:IRCC:1#X_SendIRCC\"")
                .header("X-Auth-PSK", currentPsk)
                .post(soap.toRequestBody(XML_MEDIA_TYPE))
                .build()

            client.newCall(req).execute().use { resp ->
                when {
                    resp.isSuccessful ->
                        TransportResult.Success("HTTP Sony IRCC [$host:$port] -> ${key.name}")
                    resp.code == 401 || resp.code == 403 ->
                        TransportResult.PairingPinRequired(
                            instruction = "TV Sony Bravia yêu cầu Khóa chia sẻ trước (Pre-Shared Key / PSK). Vào Cài đặt TV -> Mạng -> Điều khiển IP -> Khóa chia sẻ trước để xem hoặc đặt (VD: 0000 / 1234).",
                            pinHint = "Nhập khóa PSK không dấu (VD: 1234)"
                        )
                    else ->
                        TransportResult.NetworkError("Sony Bravia trả mã HTTP ${resp.code}")
                }
            }
        }.getOrElse { e ->
            TransportResult.NetworkError("Không kết nối được Sony Bravia ($host:$port): ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override suspend fun submitPairingPin(pin: String): TransportResult {
        val clean = pin.trim()
        if (clean.isEmpty() || !isValidAsciiPsk(clean)) {
            return TransportResult.PairingPinRequired(
                instruction = "Khóa PSK của TV Sony chỉ gồm chữ cái/chữ số ASCII không dấu (VD: 0000 hoặc 1234).",
                pinHint = "Nhập khóa PSK không dấu"
            )
        }
        currentPsk = clean
        onPskSaved(clean)
        return TransportResult.Success("Đã lưu khóa Sony Bravia PSK")
    }

    override fun close() = Unit

    companion object {
        private val XML_MEDIA_TYPE = "text/xml; charset=UTF-8".toMediaType()

        fun isValidAsciiPsk(value: String): Boolean =
            value.length <= 64 && value.all { it.code in 0x20..0x7E }

        fun buildIrccSoap(irccCode: String): String =
            """<?xml version="1.0" encoding="utf-8"?>""" +
                """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""" +
                """<s:Body><u:X_SendIRCC xmlns:u="urn:schemas-sony-com:service:IRCC:1"><IRCCCode>$irccCode</IRCCCode></u:X_SendIRCC></s:Body>""" +
                """</s:Envelope>"""

        fun mapIrccCode(key: TvKey): String = when (key) {
            TvKey.POWER -> "AAAAAQAAAAEAAAAVAw=="
            TvKey.SOURCE -> "AAAAAQAAAAEAAAAlAw=="
            TvKey.MUTE -> "AAAAAQAAAAEAAAAUAw=="
            TvKey.VOL_UP -> "AAAAAQAAAAEAAAASAw=="
            TvKey.VOL_DOWN -> "AAAAAQAAAAEAAAATAw=="
            TvKey.CH_UP -> "AAAAAQAAAAEAAAAQAw=="
            TvKey.CH_DOWN -> "AAAAAQAAAAEAAAARAw=="
            TvKey.DPAD_UP -> "AAAAAQAAAAEAAAB0Aw=="
            TvKey.DPAD_DOWN -> "AAAAAQAAAAEAAAB1Aw=="
            TvKey.DPAD_LEFT -> "AAAAAQAAAAEAAAA0Aw=="
            TvKey.DPAD_RIGHT -> "AAAAAQAAAAEAAAAzAw=="
            TvKey.DPAD_CENTER -> "AAAAAQAAAAEAAABlAw=="
            TvKey.BACK -> "AAAAAgAAAJcAAAAjAw=="
            TvKey.HOME -> "AAAAAQAAAAEAAABgAw=="
            TvKey.MENU -> "AAAAAgAAAJcAAAA2Aw=="
            TvKey.EXIT -> "AAAAAQAAAAEAAABjAw=="
            TvKey.NUM_1 -> "AAAAAQAAAAEAAAAAAw=="
            TvKey.NUM_2 -> "AAAAAQAAAAEAAAABAw=="
            TvKey.NUM_3 -> "AAAAAQAAAAEAAAACAw=="
            TvKey.NUM_4 -> "AAAAAQAAAAEAAAADAw=="
            TvKey.NUM_5 -> "AAAAAQAAAAEAAAAEAw=="
            TvKey.NUM_6 -> "AAAAAQAAAAEAAAAFAw=="
            TvKey.NUM_7 -> "AAAAAQAAAAEAAAAGAw=="
            TvKey.NUM_8 -> "AAAAAQAAAAEAAAAHAw=="
            TvKey.NUM_9 -> "AAAAAQAAAAEAAAAIAw=="
            TvKey.NUM_0 -> "AAAAAQAAAAEAAAAJAw=="
        }
    }
}
