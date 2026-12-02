package com.study.zazatvremote.ui

import com.study.zazatvremote.core.ir.IrAvailabilityStatus
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import com.study.zazatvremote.domain.model.WifiTvProtocol
import com.study.zazatvremote.ui.common.IrToastPolicy
import com.study.zazatvremote.ui.common.ManualWifiInputValidator
import com.study.zazatvremote.ui.common.TransportLogFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun irToastPolicy_showsStartupToastOnlyOnFirstLaunch() {
        val available = IrAvailabilityStatus.Available(listOf(38000..38000))
        val missing = IrAvailabilityStatus.MissingHardware

        assertNull(IrToastPolicy.startupMessage(available, isFirstCreate = false))
        assertNull(IrToastPolicy.startupMessage(missing, isFirstCreate = false))

        val availableMsg = IrToastPolicy.startupMessage(available, isFirstCreate = true)
        val missingMsg = IrToastPolicy.startupMessage(missing, isFirstCreate = true)
        assertNotNull(availableMsg)
        assertNotNull(missingMsg)
        assertFalse(availableMsg == missingMsg)
    }

    @Test
    fun irToastPolicy_warnsOnMissingIrWithoutSpammingSupportedSuccess() {
        val available = IrAvailabilityStatus.Available(listOf(38000..38000))
        val missing = IrAvailabilityStatus.MissingHardware
        val driverBroken = IrAvailabilityStatus.DriverUnavailable

        assertNull(IrToastPolicy.enterIrFlowMessage(available))
        assertNotNull(IrToastPolicy.enterIrFlowMessage(missing))
        assertNotNull(IrToastPolicy.enterIrFlowMessage(driverBroken))

        assertNull(
            IrToastPolicy.transmitResultMessage(
                TvKey.POWER,
                TransportResult.Success("NEC 38kHz")
            )
        )
        val errToast = IrToastPolicy.transmitResultMessage(
            TvKey.VOL_UP,
            TransportResult.HardwareUnavailable("Không có mắt hồng ngoại")
        )
        assertNotNull(errToast)
        assertTrue(errToast!!.contains("Âm lượng +"))
        assertTrue(errToast.contains("Không có mắt hồng ngoại"))
    }

    @Test
    fun smartConnectActionBuilder_prioritizesNearbyWifiAndAutoIrVerifyForMatchedBrand() {
        val sonyEntry = com.study.zazatvremote.domain.model.MajorBrandCatalog.findById("sony")!!
        val nearbySony = com.study.zazatvremote.core.wifi.discovery.DiscoveredWifiTv(
            usn = "mdns:sony",
            host = "192.168.1.68",
            port = 6466,
            friendlyName = "BRAVIA XR-55X90K",
            manufacturer = "Sony",
            modelName = "XR-55X90K",
            protocol = WifiTvProtocol.ANDROID_TV_REMOTE,
            locationUrl = null,
            renderingControlUrl = "http://192.168.1.68:52323/upnp/control/render"
        )

        val badge = com.study.zazatvremote.ui.connect.SmartConnectActionBuilder.buildCardSubtitle(
            entry = sonyEntry,
            discoveredTvs = listOf(nearbySony),
            irCodeSetCount = 68
        )
        assertTrue(badge.contains("1 TV gần"))

        val optionsWithIr = com.study.zazatvremote.ui.connect.SmartConnectActionBuilder.buildOptionsForBrand(
            entry = sonyEntry,
            discoveredTvs = listOf(nearbySony),
            hasIrHardware = true,
            irCodeSetCount = 68
        )
        assertTrue(optionsWithIr.first() is com.study.zazatvremote.ui.connect.BrandConnectOption.ConnectNearbyWifi)
        assertTrue(optionsWithIr.any { it is com.study.zazatvremote.ui.connect.BrandConnectOption.VerifyIrWithNearbyTv })
        assertTrue(optionsWithIr.any { it is com.study.zazatvremote.ui.connect.BrandConnectOption.OpenBrandIrMatcher })
        assertTrue(optionsWithIr.any { it is com.study.zazatvremote.ui.connect.BrandConnectOption.ManualWifiByIp })

        val pinLog = TransportLogFormatter.format(
            TvKey.HOME,
            TransportResult.PairingPinRequired("Nhập mã 6 ký tự trên Android TV")
        )
        assertTrue(pinLog.contains("NHẬP MÃ PIN"))
    }
}
