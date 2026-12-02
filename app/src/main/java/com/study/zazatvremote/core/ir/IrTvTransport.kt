package com.study.zazatvremote.core.ir

import com.study.zazatvremote.core.ir.protocol.JvcEncoder
import com.study.zazatvremote.core.ir.protocol.KaseikyoEncoder
import com.study.zazatvremote.core.ir.protocol.NecEncoder
import com.study.zazatvremote.core.ir.protocol.ProntoHexDecoder
import com.study.zazatvremote.core.ir.protocol.RawSignalBuilder
import com.study.zazatvremote.core.ir.protocol.Rc5Encoder
import com.study.zazatvremote.core.ir.protocol.Rc6Encoder
import com.study.zazatvremote.core.ir.protocol.RcaEncoder
import com.study.zazatvremote.core.ir.protocol.Samsung32Encoder
import com.study.zazatvremote.core.ir.protocol.SharpEncoder
import com.study.zazatvremote.core.ir.protocol.SonySircEncoder
import com.study.zazatvremote.core.ir.protocol.XiaomiEncoder
import com.study.zazatvremote.domain.model.IrKeySpec
import com.study.zazatvremote.domain.model.IrProtocolType
import com.study.zazatvremote.domain.model.SavedTvRemote
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import com.study.zazatvremote.domain.transport.TvTransport

class IrTvTransport(
    private val remote: SavedTvRemote,
    private val transmitter: IrHardwareTransmitter,
    private val rc5Encoder: Rc5Encoder = Rc5Encoder(),
    private val rc6Encoder: Rc6Encoder = Rc6Encoder()
) : TvTransport {

    override suspend fun sendKey(key: TvKey): TransportResult {
        val spec = remote.irKeys[key]
            ?: return TransportResult.UnsupportedKey("Bộ mã ${remote.brand} chưa định nghĩa phím ${key.labelVi}")
        return transmitSpec(spec)
    }

    fun transmitSpec(spec: IrKeySpec): TransportResult {
        val sircBits = if (spec.effectiveBitCount in listOf(12, 15, 20)) spec.effectiveBitCount else 12
        val signalResult = when (spec.protocol) {
            IrProtocolType.NEC -> Result.success(
                NecEncoder.encode(spec.address, spec.command, subdevice = spec.subdevice)
            )
            IrProtocolType.NEC_EXT -> Result.success(
                NecEncoder.encode(
                    address = spec.address,
                    command = spec.command,
                    subdevice = spec.subdevice ?: ((spec.address ushr 8) and 0xFF),
                    leaderMarkMicros = 9000
                )
            )
            IrProtocolType.NECX -> Result.success(
                NecEncoder.encode(
                    address = spec.address,
                    command = spec.command,
                    subdevice = spec.subdevice,
                    leaderMarkMicros = 4500
                )
            )
            IrProtocolType.NEC42 -> Result.success(
                NecEncoder.encode42(spec.address, spec.command, extended = false)
            )
            IrProtocolType.NEC42_EXT -> Result.success(
                NecEncoder.encode42(spec.address, spec.command, extended = true)
            )
            IrProtocolType.SAMSUNG32 -> Result.success(
                Samsung32Encoder.encode(spec.address, spec.command)
            )
            IrProtocolType.SONY_SIRC -> Result.success(
                SonySircEncoder.encode(spec.address, spec.command, sircBits)
            )
            IrProtocolType.RC5 -> Result.success(
                rc5Encoder.encode(spec.address, spec.command)
            )
            IrProtocolType.RC6 -> Result.success(
                rc6Encoder.encode(spec.address, spec.command)
            )
            IrProtocolType.KASEIKYO -> Result.success(
                KaseikyoEncoder.encode(
                    address = spec.address,
                    subdevice = spec.subdevice ?: 0,
                    command = spec.command,
                    oemId = spec.effectiveOemId
                )
            )
            IrProtocolType.JVC -> Result.success(
                JvcEncoder.encode(spec.address, spec.command)
            )
            IrProtocolType.SHARP -> Result.success(
                SharpEncoder.encode(spec.address, spec.command)
            )
            IrProtocolType.RCA -> Result.success(
                RcaEncoder.encode(spec.address, spec.command)
            )
            IrProtocolType.RCA_38 -> Result.success(
                RcaEncoder.encode(spec.address, spec.command, carrierHz = 38000, repeatFrames = 2)
            )
            IrProtocolType.XIAOMI -> Result.success(
                XiaomiEncoder.encode(spec.address, spec.command)
            )
            IrProtocolType.PRONTO_HEX -> ProntoHexDecoder.decode(spec.prontoHex.orEmpty())
            IrProtocolType.RAW -> RawSignalBuilder.build(spec.effectiveFrequencyHz, spec.rawPattern)
        }
        return signalResult.fold(
            onSuccess = { transmitter.transmit(it) },
            onFailure = { TransportResult.UnsupportedKey(it.message ?: "Mã hồng ngoại không hợp lệ") }
        )
    }

    override fun close() = Unit
}
