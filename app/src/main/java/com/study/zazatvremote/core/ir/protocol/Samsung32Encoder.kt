package com.study.zazatvremote.core.ir.protocol

import com.study.zazatvremote.core.ir.IrSignal

/**
 * Chuẩn Samsung32 (38 kHz, 32-bit LSB-first):
 * - Header: 4500µs mark + 4500µs space
 * - Khung 32-bit: [address 8-bit] + [address 8-bit lặp lại] + [command 8-bit] + [~command 8-bit]
 */
object Samsung32Encoder {
    private const val CARRIER_HZ = 38000
    private const val HEADER_MARK = 4500
    private const val HEADER_SPACE = 4500
    private const val BIT_MARK = 560
    private const val ZERO_SPACE = 560
    private const val ONE_SPACE = 1690
    private const val TRAILER_SPACE = 40000

    fun encode(address: Int, command: Int): IrSignal {
        val a = address and 0xFF
        val c = command and 0xFF
        val addr16 = if (address > 0xFF) (address and 0xFFFF) else (a or (a shl 8))
        val cmd16 = c or ((c.inv() and 0xFF) shl 8)
        val frame32 = (addr16.toLong() and 0xFFFFL) or ((cmd16.toLong() and 0xFFFFL) shl 16)

        val pulses = IntArray(68)
        pulses[0] = HEADER_MARK
        pulses[1] = HEADER_SPACE

        var idx = 2
        for (bit in 0 until 32) {
            pulses[idx++] = BIT_MARK
            val isOne = ((frame32 ushr bit) and 1L) == 1L
            pulses[idx++] = if (isOne) ONE_SPACE else ZERO_SPACE
        }
        pulses[idx++] = BIT_MARK
        pulses[idx] = TRAILER_SPACE

        val summary = "IR Samsung32 38kHz [addr=0x${address.toString(16).uppercase()}, cmd=0x${c.toString(16).uppercase()}, 68 xung]"
        return IrSignal(CARRIER_HZ, pulses, summary)
    }
}
