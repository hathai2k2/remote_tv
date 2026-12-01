package com.study.zazatvremote.core.ir

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.ConsumerIrManager
import com.study.zazatvremote.domain.model.TransportResult
import kotlin.math.abs

sealed class IrAvailabilityStatus(val isSupported: Boolean) {
    data class Available(val carrierRanges: List<IntRange>) : IrAvailabilityStatus(true)
    data object MissingHardware : IrAvailabilityStatus(false)
    data object DriverUnavailable : IrAvailabilityStatus(false)
}

interface ConsumerIrGateway {
    val hasIrEmitter: Boolean
    val hasSystemIrFeature: Boolean
        get() = hasIrEmitter
    fun getCarrierRanges(): List<IntRange>
    fun transmit(carrierFrequency: Int, pattern: IntArray)
}

class AndroidConsumerIrGateway(context: Context) : ConsumerIrGateway {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager

    override val hasSystemIrFeature: Boolean
        get() = runCatching {
            appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_CONSUMER_IR)
        }.getOrDefault(false)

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
        get() = checkAvailability().isSupported

    fun checkAvailability(): IrAvailabilityStatus = when {
        gateway.hasIrEmitter -> IrAvailabilityStatus.Available(gateway.getCarrierRanges())
        gateway.hasSystemIrFeature -> IrAvailabilityStatus.DriverUnavailable
        else -> IrAvailabilityStatus.MissingHardware
    }

    fun describeHardwareStatus(): String = when (val status = checkAvailability()) {
        is IrAvailabilityStatus.Available -> {
            val rangeText = if (status.carrierRanges.isEmpty()) {
                "mặc định 38kHz"
            } else {
                status.carrierRanges.joinToString(", ") { "${it.first / 1000}–${it.last / 1000} kHz" }
            }
            "Đã sẵn sàng phát IR phần cứng ($rangeText)"
        }
        IrAvailabilityStatus.DriverUnavailable ->
            "Có khai báo phần cứng IR nhưng driver chưa sẵn sàng (hasIrEmitter = false)"
        IrAvailabilityStatus.MissingHardware ->
            "Máy không có mắt hồng ngoại tích hợp (ConsumerIrManager)"
    }

    fun transmit(signal: IrSignal): TransportResult {
        when (checkAvailability()) {
            IrAvailabilityStatus.MissingHardware ->
                return TransportResult.HardwareUnavailable(
                    "Thiết bị này không có mắt hồng ngoại tích hợp (ConsumerIrManager)"
                )
            IrAvailabilityStatus.DriverUnavailable ->
                return TransportResult.HardwareUnavailable(
                    "Driver mắt hồng ngoại trên thiết bị hiện không phản hồi (hasIrEmitter = false)"
                )
            is IrAvailabilityStatus.Available -> Unit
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
