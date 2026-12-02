package com.study.zazatvremote.core.ir.verification

import com.study.zazatvremote.core.ir.IrHardwareTransmitter
import com.study.zazatvremote.core.ir.database.SmartMatchSession
import com.study.zazatvremote.core.wifi.discovery.DiscoveredWifiTv
import com.study.zazatvremote.core.wifi.driver.DlnaUpnpDriver
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import com.study.zazatvremote.domain.model.WifiTvProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

sealed class IrAutoVerifyOutcome {
    data class ConfirmedMatch(val candidateIndex: Int, val detail: String) : IrAutoVerifyOutcome()
    data class NoStateChange(val detail: String) : IrAutoVerifyOutcome()
    data class ManualConfirmationNeeded(val detail: String) : IrAutoVerifyOutcome()
    data class IrHardwareMissing(val reason: String) : IrAutoVerifyOutcome()
}

/**
 * Kết hợp phát sóng hồng ngoại (IR) với đọc trạng thái phản hồi của TV qua mạng LAN
 * (UPnP RenderingControl Mute/Volume hoặc Roku ECP Device-Info) để tự động phát hiện bộ mã IR trúng đích.
 */
class IrLanVerifier(httpClient: OkHttpClient) {

    private val probeClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(1500, TimeUnit.MILLISECONDS)
        .readTimeout(1500, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun verifyCurrentCandidate(
        session: SmartMatchSession,
        transmitter: IrHardwareTransmitter,
        tv: DiscoveredWifiTv,
        settleDelayMs: Long = 850L
    ): IrAutoVerifyOutcome = withContext(Dispatchers.IO) {
        if (!transmitter.hasHardwareIr) {
            return@withContext IrAutoVerifyOutcome.IrHardwareMissing(
                "Điện thoại không có mắt hồng ngoại (IR) — hãy kết nối điều khiển trực tiếp qua Wi-Fi."
            )
        }

        val renderUrl = tv.renderingControlUrl?.takeIf { isSameHostHttpUrl(it, tv.host) }
        if (renderUrl != null) {
            val muteBefore = queryUpnpMute(renderUrl)
            if (muteBefore != null && session.currentCandidate.keys.containsKey(TvKey.MUTE)) {
                val txRes = session.transmitTestKey(TvKey.MUTE, transmitter)
                if (txRes !is TransportResult.Success) {
                    return@withContext IrAutoVerifyOutcome.IrHardwareMissing("Không phát được tia IR thử")
                }
                delay(settleDelayMs)
                val muteAfter = queryUpnpMute(renderUrl)
                if (muteAfter != null && muteAfter != muteBefore) {
                    setUpnpMute(renderUrl, muteBefore)
                    return@withContext IrAutoVerifyOutcome.ConfirmedMatch(
                        candidateIndex = session.currentIndex,
                        detail = "ĐÃ KHỚP TỰ ĐỘNG: Bộ mã #${session.currentIndex + 1} (${session.currentCandidate.label}) làm TV '${tv.friendlyName}' đổi trạng thái Mute qua LAN!"
                    )
                }
                return@withContext IrAutoVerifyOutcome.NoStateChange(
                    "Bộ mã #${session.currentIndex + 1}/${session.totalCandidates} chưa làm đổi trạng thái âm thanh của '${tv.friendlyName}'."
                )
            }

            val volBefore = queryUpnpVolume(renderUrl)
            if (volBefore != null && session.currentCandidate.keys.containsKey(TvKey.VOL_UP)) {
                val txRes = session.transmitTestKey(TvKey.VOL_UP, transmitter)
                if (txRes !is TransportResult.Success) {
                    return@withContext IrAutoVerifyOutcome.IrHardwareMissing("Không phát được tia IR thử")
                }
                delay(settleDelayMs)
                val volAfter = queryUpnpVolume(renderUrl)
                if (volAfter != null && volAfter != volBefore) {
                    return@withContext IrAutoVerifyOutcome.ConfirmedMatch(
                        candidateIndex = session.currentIndex,
                        detail = "ĐÃ KHỚP TỰ ĐỘNG: Bộ mã #${session.currentIndex + 1} (${session.currentCandidate.label}) đổi âm lượng TV từ $volBefore -> $volAfter!"
                    )
                }
                return@withContext IrAutoVerifyOutcome.NoStateChange(
                    "Bộ mã #${session.currentIndex + 1}/${session.totalCandidates} chưa làm thay đổi âm lượng '${tv.friendlyName}'."
                )
            }
        }

        if (tv.protocol == WifiTvProtocol.ROKU_ECP && session.currentCandidate.keys.containsKey(TvKey.POWER)) {
            val modeBefore = queryRokuPowerMode(tv.host, tv.port)
            if (modeBefore != null) {
                val txRes = session.transmitTestKey(TvKey.POWER, transmitter)
                if (txRes !is TransportResult.Success) {
                    return@withContext IrAutoVerifyOutcome.IrHardwareMissing("Không phát được tia IR thử")
                }
                delay(settleDelayMs.coerceAtLeast(1000L))
                val modeAfter = queryRokuPowerMode(tv.host, tv.port)
                if (modeAfter != null && modeAfter != modeBefore) {
                    // Bật lại màn hình Roku qua ECP nếu thử phím nguồn vừa tắt màn hình
                    if (modeBefore.equals("PowerOn", ignoreCase = true)) {
                        wakeRokuViaEcp(tv.host, tv.port)
                    }
                    return@withContext IrAutoVerifyOutcome.ConfirmedMatch(
                        candidateIndex = session.currentIndex,
                        detail = "ĐÃ KHỚP TỰ ĐỘNG: Bộ mã #${session.currentIndex + 1} đổi trạng thái nguồn Roku TV ($modeBefore -> $modeAfter)!"
                    )
                }
                return@withContext IrAutoVerifyOutcome.NoStateChange(
                    "Bộ mã #${session.currentIndex + 1} chưa làm đổi trạng thái nguồn Roku TV."
                )
            }
        }

        if (tv.protocol == WifiTvProtocol.XIAOMI_MITV_HTTP && session.currentCandidate.keys.containsKey(TvKey.VOL_UP)) {
            val volBefore = queryXiaomiVolume(tv.host, tv.port)
            if (volBefore != null) {
                val txRes = session.transmitTestKey(TvKey.VOL_UP, transmitter)
                if (txRes !is TransportResult.Success) {
                    return@withContext IrAutoVerifyOutcome.IrHardwareMissing("Không phát được tia IR thử")
                }
                delay(settleDelayMs)
                val volAfter = queryXiaomiVolume(tv.host, tv.port)
                if (volAfter != null && volAfter != volBefore) {
                    return@withContext IrAutoVerifyOutcome.ConfirmedMatch(
                        candidateIndex = session.currentIndex,
                        detail = "ĐÃ KHỚP TỰ ĐỘNG: Bộ mã #${session.currentIndex + 1} đổi âm lượng Xiaomi TV ($volBefore -> $volAfter)!"
                    )
                }
                return@withContext IrAutoVerifyOutcome.NoStateChange(
                    "Bộ mã #${session.currentIndex + 1} chưa làm đổi âm lượng Xiaomi TV."
                )
            }
        }

        val fallbackKey = listOf(TvKey.VOL_UP, TvKey.MUTE, TvKey.POWER)
            .firstOrNull { session.currentCandidate.keys.containsKey(it) }
            ?: TvKey.POWER
        val fbRes = session.transmitTestKey(fallbackKey, transmitter)
        if (fbRes !is TransportResult.Success) {
            return@withContext IrAutoVerifyOutcome.IrHardwareMissing(
                (fbRes as? TransportResult.HardwareUnavailable)?.reason ?: "Không phát được tia IR thử"
            )
        }
        IrAutoVerifyOutcome.ManualConfirmationNeeded(
            "Đã bắn sóng IR '${fallbackKey.labelVi}' (bộ #${session.currentIndex + 1}). TV '${tv.friendlyName}' không mở cảm biến âm lượng DLNA công khai — hãy nhìn TV xem có phản hồi không."
        )
    }

    suspend fun autoScanUntilMatch(
        session: SmartMatchSession,
        transmitter: IrHardwareTransmitter,
        tv: DiscoveredWifiTv,
        maxAttempts: Int = 6,
        settleDelayMs: Long = 850L
    ): IrAutoVerifyOutcome {
        val attempts = maxAttempts.coerceAtLeast(1).coerceAtMost(session.totalCandidates)
        var lastOutcome: IrAutoVerifyOutcome = IrAutoVerifyOutcome.NoStateChange("Chưa thử bộ mã nào")

        for (step in 0 until attempts) {
            val outcome = verifyCurrentCandidate(session, transmitter, tv, settleDelayMs)
            lastOutcome = outcome
            when (outcome) {
                is IrAutoVerifyOutcome.ConfirmedMatch,
                is IrAutoVerifyOutcome.IrHardwareMissing,
                is IrAutoVerifyOutcome.ManualConfirmationNeeded -> return outcome
                is IrAutoVerifyOutcome.NoStateChange -> {
                    if (step + 1 < attempts) {
                        if (!session.nextCandidate()) break
                    }
                }
            }
        }
        return lastOutcome
    }

    private fun queryUpnpMute(controlUrl: String): Boolean? = runCatching {
        val req = Request.Builder()
            .url(controlUrl)
            .header("SOAPACTION", "\"$RENDERING_SERVICE#GetMute\"")
            .post(DlnaUpnpDriver.buildGetMuteSoap().toRequestBody(XML_MEDIA_TYPE))
            .build()
        probeClient.newCall(req).execute().use { resp ->
            val xml = readBoundedUtf8(resp) ?: return null
            DlnaUpnpDriver.parseCurrentMute(xml)
        }
    }.getOrNull()

    private fun setUpnpMute(controlUrl: String, desiredMute: Boolean) {
        runCatching {
            val req = Request.Builder()
                .url(controlUrl)
                .header("SOAPACTION", "\"$RENDERING_SERVICE#SetMute\"")
                .post(DlnaUpnpDriver.buildSetMuteSoap(desiredMute).toRequestBody(XML_MEDIA_TYPE))
                .build()
            probeClient.newCall(req).execute().close()
        }
    }

    private fun queryUpnpVolume(controlUrl: String): Int? = runCatching {
        val req = Request.Builder()
            .url(controlUrl)
            .header("SOAPACTION", "\"$RENDERING_SERVICE#GetVolume\"")
            .post(DlnaUpnpDriver.buildGetVolumeSoap().toRequestBody(XML_MEDIA_TYPE))
            .build()
        probeClient.newCall(req).execute().use { resp ->
            val xml = readBoundedUtf8(resp) ?: return null
            DlnaUpnpDriver.parseCurrentVolume(xml)
        }
    }.getOrNull()

    private fun queryRokuPowerMode(host: String, port: Int): String? = runCatching {
        val req = Request.Builder()
            .url("http://$host:$port/query/device-info")
            .get()
            .build()
        probeClient.newCall(req).execute().use { resp ->
            val xml = readBoundedUtf8(resp) ?: return null
            ROKU_POWER_REGEX.find(xml)?.groupValues?.getOrNull(1)?.trim()
        }
    }.getOrNull()

    private fun wakeRokuViaEcp(host: String, port: Int) {
        runCatching {
            val req = Request.Builder()
                .url("http://$host:$port/keypress/PowerOn")
                .post(ByteArray(0).toRequestBody(null))
                .build()
            probeClient.newCall(req).execute().close()
        }
    }

    private fun queryXiaomiVolume(host: String, port: Int): Int? = runCatching {
        val req = Request.Builder()
            .url("http://$host:$port/general?action=getVolume")
            .get()
            .build()
        probeClient.newCall(req).execute().use { resp ->
            val body = readBoundedUtf8(resp) ?: return null
            XIAOMI_VOL_REGEX.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }
    }.getOrNull()

    private fun readBoundedUtf8(resp: Response): String? {
        if (!resp.isSuccessful) return null
        val source = resp.body?.source() ?: return null
        source.request(MAX_PROBE_BYTES + 1L)
        if (source.buffer.size > MAX_PROBE_BYTES) return null
        return source.buffer.readUtf8()
    }

    private fun isSameHostHttpUrl(url: String, expectedHost: String): Boolean = runCatching {
        val uri = URI(url.trim())
        val scheme = uri.scheme?.lowercase(Locale.US)
        (scheme == "http" || scheme == "https") && uri.host.equals(expectedHost.trim(), ignoreCase = true)
    }.getOrDefault(false)

    companion object {
        private const val RENDERING_SERVICE = "urn:schemas-upnp-org:service:RenderingControl:1"
        private const val MAX_PROBE_BYTES = 65_536L
        private val XML_MEDIA_TYPE = "text/xml; charset=\"utf-8\"".toMediaType()
        private val ROKU_POWER_REGEX = Regex("<power-mode>([^<]+)</power-mode>", RegexOption.IGNORE_CASE)
        private val XIAOMI_VOL_REGEX = Regex("\"(?:volumeline|volume)\"\\s*:\\s*(\\d+)", RegexOption.IGNORE_CASE)
    }
}
