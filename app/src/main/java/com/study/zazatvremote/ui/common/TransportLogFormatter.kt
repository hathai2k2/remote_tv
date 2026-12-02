package com.study.zazatvremote.ui.common

import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey

object TransportLogFormatter {

    fun format(key: TvKey, result: TransportResult): String = when (result) {
        is TransportResult.Success ->
            "[OK] Phím '${key.labelVi}' -> ${result.detail}"
        is TransportResult.PairingRequired ->
            "[CẦN GHÉP ĐÔI] '${key.labelVi}': ${result.instruction}"
        is TransportResult.PairingPinRequired ->
            "[NHẬP MÃ PIN] '${key.labelVi}': ${result.instruction}"
        is TransportResult.HardwareUnavailable ->
            "[THIẾU PHẦN CỨNG] '${key.labelVi}': ${result.reason}"
        is TransportResult.NetworkError ->
            "[LỖI MẠNG] '${key.labelVi}': ${result.reason}"
        is TransportResult.UnsupportedKey ->
            "[KHÔNG HỖ TRỢ] '${key.labelVi}': ${result.reason}"
    }
}
