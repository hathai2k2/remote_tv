package com.study.zazatvremote.core.ir

import android.content.Context
import android.hardware.ConsumerIrManager
import com.study.zazatvremote.domain.model.TransportResult
import kotlin.math.abs

interface ConsumerIrGateway {
    val hasIrEmitter: Boolean
    fun getCarrierRanges(): List<IntRange>
    fun transmit(carrierFrequency: Int, pattern: IntArray)
}

class AndroidConsumerIrGateway(context: Context) : ConsumerIrGateway {
    private val manager = context.applicationContext.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager

    override val hasIrEmitter: Boolean
        get() = runCatching { manager?.hasIrEmitter() == true }.getOrDefault(false)

    override fun getCarrierRanges(): List<IntRange> {
        val freqs = runCatching { manager?.carrierFrequencies }.getOrNull() ?: return emptyList()
        return freqs.map { it.minFrequency..it.maxFrequency }
    }

    override fun transmit(carrierFrequency: Int, pattern: IntArray) {
        val ir = manager ?: throw IllegalStateException("ConsumerIrManager không khả dụng")
        ir.transmit(carrierFrequency, pattern)
    }
}

class IrHardwareTransmitter(private val gateway: ConsumerIrGateway) {

    constructor(context: Context) : this(AndroidConsumerIrGateway(context))

    val hasHardwareIr: Boolean
        get() = gateway.hasIrEmitter

    fun describeHardwareStatus(): String {
        if (!gateway.hasIrEmitter) {
            return "Không phát hiện mắt hồng ngoại (ConsumerIrManager.hasIrEmitter = false)"
        }
        val ranges = gateway.getCarrierRanges()
        val rangeText = if (ranges.isEmpty()) {
            "mặc định 38kHz"
        } else {
            ranges.joinToString(", ") { "${it.first / 1000}–${it.last / 1000} kHz" }
        }
        return "Đã sẵn sàng phát IR phần cứng ($rangeText)"
    }

    fun transmit(signal: IrSignal): TransportResult {
        if (!gateway.hasIrEmitter) {
            return TransportResult.HardwareUnavailable(
                "Thiết bị này không có mắt hồng ngoại tích hợp (ConsumerIrManager)"
            )
        }
        val actualFreq = resolveSupportedFrequency(signal.frequencyHz, gateway.getCarrierRanges())
        return try {
            gateway.transmit(actualFreq, signal.patternMicros)
            val freqNote = if (actualFreq != signal.frequencyHz) {
                " (đã kẹp tần số ${signal.frequencyHz}Hz -> ${actualFreq}Hz theo phần cứng)"
            } else {
                ""
            }
            TransportResult.Success("${signal.summary}$freqNote")
        } catch (t: Throwable) {
            TransportResult.HardwareUnavailable("Lỗi phát xung ConsumerIrManager: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun resolveSupportedFrequency(requestedHz: Int, ranges: List<IntRange>): Int {
        if (ranges.isEmpty()) return requestedHz
        if (ranges.any { requestedHz in it }) return requestedHz

        var bestFreq = requestedHz
        var bestDistance = Int.MAX_VALUE
        for (range in ranges) {
            val clamped = requestedHz.coerceIn(range.first, range.last)
            val dist = abs(clamped - requestedHz)
            if (dist < bestDistance) {
                bestDistance = dist
                bestFreq = clamped
            }
        }
        return bestFreq
    }
}
