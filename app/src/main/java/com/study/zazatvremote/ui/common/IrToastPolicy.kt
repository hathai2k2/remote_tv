package com.study.zazatvremote.ui.common

import com.study.zazatvremote.core.ir.IrAvailabilityStatus
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey

object IrToastPolicy {

    fun startupMessage(status: IrAvailabilityStatus, isFirstCreate: Boolean): String? {
        if (!isFirstCreate) return null
        return when (status) {
            is IrAvailabilityStatus.Available ->
                "Đã phát hiện mắt hồng ngoại (IR) — sẵn sàng điều khiển TV"
            IrAvailabilityStatus.DriverUnavailable ->
                "Phần cứng hồng ngoại (IR) trên máy hiện không phản hồi"
            IrAvailabilityStatus.MissingHardware ->
                "Máy không có mắt hồng ngoại (IR) — chỉ phát lệnh thật qua Wi-Fi"
        }
    }

    fun enterIrFlowMessage(status: IrAvailabilityStatus): String? = when (status) {
        is IrAvailabilityStatus.Available -> null
        IrAvailabilityStatus.DriverUnavailable ->
            "Driver mắt hồng ngoại (IR) không khả dụng — mở giao diện ở chế độ xem thử"
        IrAvailabilityStatus.MissingHardware ->
            "Máy không có mắt hồng ngoại (IR) — vẫn mở giao diện để bạn tham khảo"
    }

    fun transmitResultMessage(key: TvKey, result: TransportResult): String? = when (result) {
        is TransportResult.HardwareUnavailable ->
            "Không thể gửi phím '${key.labelVi}': ${result.reason}"
        is TransportResult.UnsupportedKey ->
            "Phím '${key.labelVi}' chưa có mã: ${result.reason}"
        is TransportResult.PairingRequired,
        is TransportResult.PairingPinRequired,
        is TransportResult.NetworkError,
        is TransportResult.Success -> null
    }
}
