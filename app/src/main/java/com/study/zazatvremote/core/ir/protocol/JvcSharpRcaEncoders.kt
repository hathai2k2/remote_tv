package com.study.zazatvremote.core.ir.protocol

import com.study.zazatvremote.core.ir.IrSignal

object JvcEncoder {
    private const val CARRIER_HZ = 38000
    private const val HEADER_MARK = 8400
    private const val HEADER_SPACE = 4200
    private const val BIT_MARK = 525
    private const val ZERO_SPACE = 525
    private const val ONE_SPACE = 1575
    private const val TRAILER_SPACE = 40000

    fun encode(address: Int, command: Int): IrSignal {
        val addr8 = address and 0xFF
        val cmd8 = command and 0xFF
        val frame16 = addr8 or (cmd8 shl 8)
        val pulses = IntArray(36)
        pulses[0] = HEADER_MARK
        pulses[1] = HEADER_SPACE
        var idx = 2
        for (bit in 0 until 16) {
            pulses[idx++] = BIT_MARK
            pulses[idx++] = if (((frame16 ushr bit) and 1) == 1) ONE_SPACE else ZERO_SPACE
        }
        pulses[idx++] = BIT_MARK
        pulses[idx] = TRAILER_SPACE
        return IrSignal(
            CARRIER_HZ,
            pulses,
            "IR JVC 38kHz [addr=0x${addr8.toString(16).uppercase()}, cmd=0x${cmd8.toString(16).uppercase()}, 36 xung]"
        )
    }
}

object SharpEncoder {
    private const val CARRIER_HZ = 38000
    private const val BIT_MARK = 320
    private const val ZERO_SPACE = 680
    private const val ONE_SPACE = 1680
    private const val INTER_FRAME_SPACE = 40000

    fun encode(address: Int, command: Int): IrSignal {
        val addr5 = address and 0x1F
        val cmd8 = command and 0xFF
        // Frame 1: 5-bit address + 8-bit command + expansion(1) + check(0) (LSB-first)
        val frame1 = addr5 or (cmd8 shl 5) or (1 shl 13)
        // Frame 2: same 5-bit address + inverted 8-bit command + inverted exp & check bits (bits 5..14)
        val frame2 = frame1 xor 0x7FE0

        val pulses = IntArray(64)
        var idx = 0
        for (frame in intArrayOf(frame1, frame2)) {
            for (bit in 0 until 15) {
                pulses[idx++] = BIT_MARK
                pulses[idx++] = if (((frame ushr bit) and 1) == 1) ONE_SPACE else ZERO_SPACE
            }
            pulses[idx++] = BIT_MARK
            pulses[idx++] = INTER_FRAME_SPACE
        }
        return IrSignal(
            CARRIER_HZ,
            pulses,
            "IR Sharp 38kHz [addr=0x${addr5.toString(16).uppercase()}, cmd=0x${cmd8.toString(16).uppercase()}, 64 xung]"
        )
    }
}

object RcaEncoder {
    private const val DEFAULT_CARRIER_HZ = 56000
    private const val HEADER_MARK = 4000
    private const val HEADER_SPACE = 4000
    private const val BIT_MARK = 500
    private const val ZERO_SPACE = 1000
    private const val ONE_SPACE = 2000
    private const val TRAILER_SPACE = 8000

    fun encode(
        address: Int,
        command: Int,
        carrierHz: Int = DEFAULT_CARRIER_HZ,
        repeatFrames: Int = 1
    ): IrSignal {
        val addr4 = address and 0x0F
        val cmd8 = command and 0xFF
        val payload12 = (addr4 shl 8) or cmd8
        val inv12 = payload12.inv() and 0xFFF
        val frame24 = (payload12 shl 12) or inv12

        val frames = repeatFrames.coerceIn(1, 3)
        val pulses = IntArray(52 * frames)
        var idx = 0
        repeat(frames) {
            pulses[idx++] = HEADER_MARK
            pulses[idx++] = HEADER_SPACE
            for (bit in 23 downTo 0) {
                pulses[idx++] = BIT_MARK
                pulses[idx++] = if (((frame24 ushr bit) and 1) == 1) ONE_SPACE else ZERO_SPACE
            }
            pulses[idx++] = BIT_MARK
            pulses[idx++] = TRAILER_SPACE
        }
        return IrSignal(
            carrierHz,
            pulses,
            "IR RCA ${carrierHz / 1000}kHz [addr=0x${addr4.toString(16).uppercase()}, cmd=0x${cmd8.toString(16).uppercase()}, ${pulses.size} xung]"
        )
    }
}

object RawSignalBuilder {
    private const val DEFAULT_TRAILING_SPACE = 40000

    fun build(frequencyHz: Int, rawPattern: List<Int>?): Result<IrSignal> {
        if (rawPattern.isNullOrEmpty()) {
            return Result.failure(IllegalArgumentException("Mảng xung RAW rỗng"))
        }
        if (rawPattern.any { it <= 0 }) {
            return Result.failure(IllegalArgumentException("Mảng xung RAW chứa chu kỳ <= 0"))
        }
        val safeFreq = if (frequencyHz in 15000..65000) frequencyHz else 38000
        val pulses = if (rawPattern.size % 2 == 0) {
            rawPattern.toIntArray()
        } else {
            IntArray(rawPattern.size + 1).also { arr ->
                for (i in rawPattern.indices) arr[i] = rawPattern[i]
                arr[arr.lastIndex] = DEFAULT_TRAILING_SPACE
            }
        }
        return Result.success(
            IrSignal(safeFreq, pulses, "IR RAW ${safeFreq / 1000}kHz [${pulses.size} xung]")
        )
    }
}
