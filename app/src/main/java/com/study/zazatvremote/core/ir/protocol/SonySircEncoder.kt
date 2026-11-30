package com.study.zazatvremote.core.ir.protocol

import com.study.zazatvremote.core.ir.IrSignal

/**
 * Chuẩn Sony SIRC (40 kHz, 12/15/20-bit LSB-first, phát lặp 3 khung chuẩn TV Sony):
 * - Header: 2400µs mark + 600µs space
 * - Bit 0: 600µs mark + 600µs space
 * - Bit 1: 1200µs mark + 600µs space
 */
object SonySircEncoder {
    private const val CARRIER_HZ = 40000
    private const val HEADER_MARK = 2400
    private const val SPACE = 600
    private const val ZERO_MARK = 600
    private const val ONE_MARK = 1200
    private const val INTER_FRAME_GAP = 25000
    private const val REPEAT_FRAMES = 3

    fun encode(address: Int, command: Int, bitCount: Int = 12): IrSignal {
        val normalizedBits = when (bitCount) {
            15, 20 -> bitCount
            else -> 12
        }
        val addrBits = normalizedBits - 7
        val cmdMask = 0x7F
        val addrMask = (1 shl addrBits) - 1
        val payload = (command and cmdMask) or ((address and addrMask) shl 7)

        val pulsesPerFrame = 2 + normalizedBits * 2
        val pulses = IntArray(pulsesPerFrame * REPEAT_FRAMES)
        var idx = 0

        repeat(REPEAT_FRAMES) {
            pulses[idx++] = HEADER_MARK
            pulses[idx++] = SPACE
            for (bit in 0 until normalizedBits) {
                val isOne = ((payload ushr bit) and 1) == 1
                pulses[idx++] = if (isOne) ONE_MARK else ZERO_MARK
                pulses[idx++] = if (bit == normalizedBits - 1) INTER_FRAME_GAP else SPACE
            }
        }

        val summary = "IR Sony SIRC-$normalizedBits 40kHz [addr=0x${address.toString(16).uppercase()}, cmd=0x${(command and cmdMask).toString(16).uppercase()}, ${pulses.size} xung]"
        return IrSignal(CARRIER_HZ, pulses, summary)
    }
}
