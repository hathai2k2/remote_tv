package com.study.zazatvremote.core.hybrid

import com.study.zazatvremote.core.ir.IrHardwareTransmitter
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import com.study.zazatvremote.domain.transport.TvTransport

/**
 * Kết hợp thông minh giữa Wi-Fi LAN và Hồng ngoại (IR):
 * - Ưu tiên gửi qua Wi-Fi để điều khiển mượt không cần chĩa điện thoại.
 * - Khi TV đang tắt sâu (mất kết nối Wi-Fi) hoặc giao thức Wi-Fi không hỗ trợ phím (VD: DLNA chỉ có Volume/Mute),
 *   tự động chuyển sang phát sóng Hồng ngoại (IR) nếu máy có cổng IR.
 */
class HybridTvTransport(
    private val wifiTransport: TvTransport,
    private val irTransport: TvTransport,
    private val irTransmitter: IrHardwareTransmitter
) : TvTransport {

    override suspend fun sendKey(key: TvKey): TransportResult {
        val wifiRes = wifiTransport.sendKey(key)
        return when (wifiRes) {
            is TransportResult.Success,
            is TransportResult.PairingRequired,
            is TransportResult.PairingPinRequired -> wifiRes

            is TransportResult.NetworkError,
            is TransportResult.UnsupportedKey,
            is TransportResult.HardwareUnavailable -> {
                if (!irTransmitter.hasHardwareIr) {
                    return wifiRes
                }
                val irRes = irTransport.sendKey(key)
                if (irRes is TransportResult.Success) {
                    TransportResult.Success("Hybrid (dự phòng IR) -> ${irRes.detail}")
                } else {
                    wifiRes
                }
            }
        }
    }

    override suspend fun submitPairingPin(pin: String): TransportResult =
        wifiTransport.submitPairingPin(pin)

    override fun close() {
        wifiTransport.close()
        irTransport.close()
    }
}
