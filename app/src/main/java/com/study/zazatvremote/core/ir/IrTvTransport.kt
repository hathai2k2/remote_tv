package com.study.zazatvremote.core.ir

import com.study.zazatvremote.core.ir.protocol.NecEncoder
import com.study.zazatvremote.core.ir.protocol.ProntoHexDecoder
import com.study.zazatvremote.core.ir.protocol.Rc5Encoder
import com.study.zazatvremote.core.ir.protocol.Samsung32Encoder
import com.study.zazatvremote.core.ir.protocol.SonySircEncoder
import com.study.zazatvremote.domain.model.IrKeySpec
import com.study.zazatvremote.domain.model.IrProtocolType
import com.study.zazatvremote.domain.model.SavedTvRemote
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import com.study.zazatvremote.domain.transport.TvTransport

class IrTvTransport(
    private val remote: SavedTvRemote,
    private val transmitter: IrHardwareTransmitter,
    private val rc5Encoder: Rc5Encoder = Rc5Encoder()
) : TvTransport {

    override suspend fun sendKey(key: TvKey): TransportResult {
        val spec = remote.irKeys[key]
            ?: return TransportResult.UnsupportedKey("Bộ mã ${remote.brand} chưa định nghĩa phím ${key.labelVi}")
        return transmitSpec(spec)
    }

    fun transmitSpec(spec: IrKeySpec): TransportResult {
        val signalResult = when (spec.protocol) {
            IrProtocolType.NEC -> Result.success(NecEncoder.encode(spec.address, spec.command))
            IrProtocolType.SAMSUNG32 -> Result.success(Samsung32Encoder.encode(spec.address, spec.command))
            IrProtocolType.SONY_SIRC -> Result.success(SonySircEncoder.encode(spec.address, spec.command, spec.bitCount))
            IrProtocolType.RC5 -> Result.success(rc5Encoder.encode(spec.address, spec.command))
            IrProtocolType.PRONTO_HEX -> ProntoHexDecoder.decode(spec.prontoHex.orEmpty())
        }
        return signalResult.fold(
            onSuccess = { transmitter.transmit(it) },
            onFailure = { TransportResult.UnsupportedKey(it.message ?: "Mã hồng ngoại không hợp lệ") }
        )
    }

    override fun close() = Unit
}
