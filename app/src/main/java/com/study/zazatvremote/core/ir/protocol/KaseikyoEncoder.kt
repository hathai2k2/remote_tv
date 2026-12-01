package com.study.zazatvremote.core.ir.protocol

import com.study.zazatvremote.core.ir.IrSignal

/**
 * Chuẩn Panasonic / Kaseikyo (37 kHz, 48-bit LSB-first):
 * - Header: 3456µs mark + 1728µs space
 * - 6 bytes: OEM1, OEM2, (device4 << 4 | parity4), subdevice8, function8, xorChecksum8
 * - Stop mark: 432µs + trailing gap 74000µs -> tổng 100 xung.
 */
object KaseikyoEncoder {
    private const val CARRIER_HZ = 37000
    private const val HEADER_MARK = 3456
    private const val HEADER_SPACE = 1728
    private const val BIT_MARK = 432
    private const val ZERO_SPACE = 432
    private const val ONE_SPACE = 1296
    private const val TRAILER_SPACE = 74000

    fun encode(
        address: Int,
        subdevice: Int,
        command: Int,
        oemId: Int = 0x2002
    ): IrSignal {
        val oemLow = oemId and 0xFF
        val oemHigh = (oemId ushr 8) and 0xFF
        val xorOem = oemLow xor oemHigh
        val parity4 = (xorOem and 0x0F) xor ((xorOem ushr 4) and 0x0F)
        val byte2 = parity4 or ((address and 0x0F) shl 4)
        val byte3 = subdevice and 0xFF
        val byte4 = command and 0xFF
        val byte5 = byte2 xor byte3 xor byte4

        val bytes = intArrayOf(oemLow, oemHigh, byte2, byte3, byte4, byte5)
        val pulses = IntArray(100)
        pulses[0] = HEADER_MARK
        pulses[1] = HEADER_SPACE

        var idx = 2
        for (b in bytes) {
            for (bit in 0 until 8) {
                pulses[idx++] = BIT_MARK
                val isOne = ((b ushr bit) and 1) == 1
                pulses[idx++] = if (isOne) ONE_SPACE else ZERO_SPACE
            }
        }
        pulses[idx++] = BIT_MARK
        pulses[idx] = TRAILER_SPACE

        val summary = "IR Kaseikyo 37kHz [dev=0x${(address and 0x0F).toString(16).uppercase()}, sub=0x${byte3.toString(16).uppercase()}, cmd=0x${byte4.toString(16).uppercase()}, 100 xung]"
        return IrSignal(CARRIER_HZ, pulses, summary)
    }
}
