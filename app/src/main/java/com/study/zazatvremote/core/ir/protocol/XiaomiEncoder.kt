package com.study.zazatvremote.core.ir.protocol

import com.study.zazatvremote.core.ir.IrSignal

/**
 * Bộ mã hóa giao thức hồng ngoại riêng của Xiaomi Mi TV / Redmi Smart TV / Mi Box (biến thể 4-ary RC-MM):
 * - Tần số sóng mang: ~37.9 kHz
 * - Khung 20 bit truyền MSB-first dưới dạng 10 dibit (2 bit/ký hiệu):
 *   [8-bit Device Code] + [8-bit Function Code] + [4-bit Nibble XOR Checksum]
 * - Mỗi dibit gồm xung mark 580 µs kèm khoảng lặng: 00 -> 580 µs, 01 -> 868 µs, 10 -> 1147 µs, 11 -> 1430 µs.
 * - Phát lặp 3 khung liên tiếp (72 xung) giống điều khiển gốc Xiaomi.
 */
object XiaomiEncoder {
    private const val CARRIER_HZ = 37900
    private const val HEADER_MARK = 1000
    private const val HEADER_SPACE = 580
    private const val SYMBOL_MARK = 580
    private val DIBIT_SPACES = intArrayOf(580, 868, 1147, 1430)
    private const val INTER_FRAME_SPACE = 13000

    fun computeNibbleChecksum(device8: Int, command8: Int): Int {
        val d = device8 and 0xFF
        val c = command8 and 0xFF
        return ((d ushr 4) xor (d and 0x0F) xor (c ushr 4) xor (c and 0x0F)) and 0x0F
    }

    fun encode(address: Int, command: Int, repeatFrames: Int = 3): IrSignal {
        val dev8 = address and 0xFF
        val cmd8 = command and 0xFF
        val chk4 = computeNibbleChecksum(dev8, cmd8)
        val word20 = (dev8 shl 12) or (cmd8 shl 4) or chk4

        val frames = repeatFrames.coerceIn(1, 5)
        val pulses = IntArray(24 * frames)
        var idx = 0
        repeat(frames) {
            pulses[idx++] = HEADER_MARK
            pulses[idx++] = HEADER_SPACE
            for (dibitIdx in 9 downTo 0) {
                val shift = dibitIdx * 2
                val dibit = (word20 ushr shift) and 0x03
                pulses[idx++] = SYMBOL_MARK
                pulses[idx++] = DIBIT_SPACES[dibit]
            }
            pulses[idx++] = SYMBOL_MARK
            pulses[idx++] = INTER_FRAME_SPACE
        }

        return IrSignal(
            CARRIER_HZ,
            pulses,
            "IR Xiaomi 37.9kHz [dev=0x${dev8.toString(16).uppercase()}, cmd=0x${cmd8.toString(16).uppercase()}, chk=0x${chk4.toString(16).uppercase()}, ${pulses.size} xung]"
        )
    }
}
