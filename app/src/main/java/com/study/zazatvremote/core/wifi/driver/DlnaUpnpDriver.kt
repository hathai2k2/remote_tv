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
 * Driver điều khiển âm lượng/tắt tiếng cho các TV hỗ trợ chuẩn UPnP RenderingControl:1 cơ bản.
 * Chuẩn DLNA chỉ định nghĩa điều khiển âm thanh/phát media nên các phím điều hướng D-Pad/Số
 * sẽ trả về UnsupportedKey rõ ràng đúng với đặc tả giao thức.
 */
class DlnaUpnpDriver(
    private val controlUrl: String,
    private val client: OkHttpClient
) : WifiTvDriver {

    @Volatile
    private var lastMuteState: Boolean = false

    override suspend fun sendKey(key: TvKey): TransportResult {
        if (controlUrl.isBlank()) {
            return TransportResult.NetworkError("TV DLNA này chưa có địa chỉ dịch vụ RenderingControl")
        }
        return when (key) {
            TvKey.VOL_UP -> adjustVolume(delta = +2)
            TvKey.VOL_DOWN -> adjustVolume(delta = -2)
            TvKey.MUTE -> toggleMute()
            else -> TransportResult.UnsupportedKey(
                "Chuẩn UPnP RenderingControl chỉ hỗ trợ Âm lượng +/- và Tắt tiếng (không hỗ trợ phím '${key.labelVi}')"
            )
        }
    }

    private suspend fun adjustVolume(delta: Int): TransportResult = withContext(Dispatchers.IO) {
        val current = queryCurrentVolume() ?: 20
        val next = (current + delta).coerceIn(0, 100)
        val ok = postSoapAction("SetVolume", buildSetVolumeSoap(next))
        if (ok.isSuccess) {
            TransportResult.Success("SOAP UPnP RenderingControl -> SetVolume($next)")
        } else {
            TransportResult.NetworkError("Lỗi SOAP SetVolume: ${ok.exceptionOrNull()?.message}")
        }
    }

    private suspend fun toggleMute(): TransportResult = withContext(Dispatchers.IO) {
        val currentMute = queryCurrentMute() ?: lastMuteState
        val targetMute = !currentMute
        val ok = postSoapAction("SetMute", buildSetMuteSoap(targetMute))
        if (ok.isSuccess) {
            lastMuteState = targetMute
            TransportResult.Success("SOAP UPnP RenderingControl -> SetMute(${if (targetMute) 1 else 0})")
        } else {
            TransportResult.NetworkError("Lỗi SOAP SetMute: ${ok.exceptionOrNull()?.message}")
        }
    }

    private fun queryCurrentVolume(): Int? {
        val respXml = postSoapAction("GetVolume", buildGetVolumeSoap()).getOrNull() ?: return null
        return parseCurrentVolume(respXml)
    }

    private fun queryCurrentMute(): Boolean? {
        val respXml = postSoapAction("GetMute", buildGetMuteSoap()).getOrNull() ?: return null
        return parseCurrentMute(respXml)
    }

    private fun postSoapAction(action: String, soapXml: String): Result<String> = runCatching {
        val req = Request.Builder()
            .url(controlUrl)
            .header("SOAPACTION", "\"$SERVICE_TYPE#$action\"")
            .post(soapXml.toRequestBody(XML_MEDIA_TYPE))
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            body
        }
    }

    override fun close() = Unit

    companion object {
        private const val SERVICE_TYPE = "urn:schemas-upnp-org:service:RenderingControl:1"
        private val XML_MEDIA_TYPE = "text/xml; charset=\"utf-8\"".toMediaType()
        private val CURRENT_VOL_REGEX = Regex("<CurrentVolume>\\s*(\\d+)\\s*</CurrentVolume>", RegexOption.IGNORE_CASE)
        private val CURRENT_MUTE_REGEX = Regex("<CurrentMute>\\s*([^<\\s]+)\\s*</CurrentMute>", RegexOption.IGNORE_CASE)

        fun buildGetVolumeSoap(): String =
            """<?xml version="1.0" encoding="utf-8"?>""" +
                """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""" +
                """<s:Body><u:GetVolume xmlns:u="$SERVICE_TYPE"><InstanceID>0</InstanceID><Channel>Master</Channel></u:GetVolume></s:Body>""" +
                """</s:Envelope>"""

        fun buildSetVolumeSoap(desiredVolume: Int): String =
            """<?xml version="1.0" encoding="utf-8"?>""" +
                """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""" +
                """<s:Body><u:SetVolume xmlns:u="$SERVICE_TYPE"><InstanceID>0</InstanceID><Channel>Master</Channel><DesiredVolume>${desiredVolume.coerceIn(0, 100)}</DesiredVolume></u:SetVolume></s:Body>""" +
                """</s:Envelope>"""

        fun buildGetMuteSoap(): String =
            """<?xml version="1.0" encoding="utf-8"?>""" +
                """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""" +
                """<s:Body><u:GetMute xmlns:u="$SERVICE_TYPE"><InstanceID>0</InstanceID><Channel>Master</Channel></u:GetMute></s:Body>""" +
                """</s:Envelope>"""

        fun buildSetMuteSoap(mute: Boolean): String =
            """<?xml version="1.0" encoding="utf-8"?>""" +
                """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""" +
                """<s:Body><u:SetMute xmlns:u="$SERVICE_TYPE"><InstanceID>0</InstanceID><Channel>Master</Channel><DesiredMute>${if (mute) 1 else 0}</DesiredMute></u:SetMute></s:Body>""" +
                """</s:Envelope>"""

        fun parseCurrentVolume(xml: String): Int? =
            CURRENT_VOL_REGEX.find(xml)?.groupValues?.getOrNull(1)?.toIntOrNull()

        fun parseCurrentMute(xml: String): Boolean? {
            val raw = CURRENT_MUTE_REGEX.find(xml)?.groupValues?.getOrNull(1)?.lowercase() ?: return null
            return when (raw) {
                "1", "true", "yes" -> true
                "0", "false", "no" -> false
                else -> null
            }
        }
    }
}
