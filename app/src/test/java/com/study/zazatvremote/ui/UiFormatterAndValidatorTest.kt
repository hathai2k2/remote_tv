package com.study.zazatvremote.ui

import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import com.study.zazatvremote.domain.model.WifiTvProtocol
import com.study.zazatvremote.ui.common.ManualWifiInputValidator
import com.study.zazatvremote.ui.common.TransportLogFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiFormatterAndValidatorTest {

    @Test
    fun manualWifiInputValidator_acceptsValidIpv4AndPortAndRejectsInvalid() {
        val valid = ManualWifiInputValidator.validate(
            name = "TV Phòng Khách",
            host = "192.168.1.55",
            portText = "",
            protocol = WifiTvProtocol.SAMSUNG_TIZEN
        )
        assertTrue(valid.isSuccess)
        assertEquals(8002, valid.getOrThrow().wifiPort)

        assertFalse(ManualWifiInputValidator.validate("TV", "", "8002", WifiTvProtocol.SAMSUNG_TIZEN).isSuccess)
        assertFalse(ManualWifiInputValidator.validate("TV", "192.168.1.55", "99999", WifiTvProtocol.SAMSUNG_TIZEN).isSuccess)
    }

    @Test
    fun transportLogFormatter_formatsAllTransportStatesClearly() {
        val ok = TransportLogFormatter.format(TvKey.POWER, TransportResult.Success("IR NEC 38kHz"))
        assertTrue(ok.contains("Nguồn"))
        assertTrue(ok.contains("IR NEC 38kHz"))

        val pair = TransportLogFormatter.format(TvKey.VOL_UP, TransportResult.PairingRequired("Bấm Allow"))
        assertTrue(pair.contains("CẦN GHÉP ĐÔI"))
    }

    @Test
    fun dialogSubmissionPolicy_neverDismissesOnPreviewOrInvalidSave() {
        assertFalse(com.study.zazatvremote.ui.common.DialogSubmissionPolicy.shouldDismissOnPreview())
        assertFalse(com.study.zazatvremote.ui.common.DialogSubmissionPolicy.shouldDismissOnSave(Result.failure<Unit>(IllegalArgumentException("bad"))))
        assertTrue(com.study.zazatvremote.ui.common.DialogSubmissionPolicy.shouldDismissOnSave(Result.success(Unit)))
    }
}
