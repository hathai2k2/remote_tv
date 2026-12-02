package com.study.zazatvremote.domain.model

sealed class TransportResult {
    data class Success(val detail: String) : TransportResult()
    data class HardwareUnavailable(val reason: String) : TransportResult()
    data class PairingRequired(val instruction: String) : TransportResult()
    data class PairingPinRequired(
        val instruction: String,
        val pinHint: String = "Nhập mã hiển thị trên màn hình TV"
    ) : TransportResult()
    data class NetworkError(val reason: String) : TransportResult()
    data class UnsupportedKey(val reason: String) : TransportResult()
}
