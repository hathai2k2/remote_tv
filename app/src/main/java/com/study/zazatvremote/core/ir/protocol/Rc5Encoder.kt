package com.study.zazatvremote.core.ir.protocol

import com.study.zazatvremote.core.ir.IrSignal

/**
 * Chuẩn Philips RC5 (36 kHz, 14-bit Manchester bi-phase):
 * - Nửa chu kỳ bit = 889µs
 * - Bit逻辑 1: Space(889µs) -> Mark(889µs)
 * - Bit逻辑 0: Mark(889µs) -> Space(889µs)
 * - Toggle bit đảo 0/1 sau mỗi lần nhấn nút để TV phân biệt nhấn mới và giữ phím.
 */
class Rc5Encoder {
    private var toggleBit: Int = 0

    @Synchronized
    fun encode(address: Int, command: Int): IrSignal {
        val currentToggle = toggleBit
        toggleBit = toggleBit xor 1

        val s1 = 1
        val s2 = if ((command and 0x40) == 0) 1 else 0
        val addr5 = address and 0x1F
        val cmd6 = command and 0x3F

        val bits = IntArray(14)
        bits[0] = s1
        bits[1] = s2
        bits[2] = currentToggle
        for (i in 0 until 5) {
            bits[3 + i] = (addr5 ushr (4 - i)) and 1
        }
        for (i in 0 until 6) {
            bits[8 + i] = (cmd6 ushr (5 - i)) and 1
        }

        // Biểu diễn mỗi bit thành 2 nửa chu kỳ (true = Mark, false = Space)
        val halfBits = BooleanArray(28)
        for (i in bits.indices) {
            if (bits[i] == 1) {
                halfBits[i * 2] = false
                halfBits[i * 2 + 1] = true
            } else {
                halfBits[i * 2] = true
                halfBits[i * 2 + 1] = false
            }
        }

        val firstMark = halfBits.indexOfFirst { it }
        val runs = ArrayList<Int>(28)
        var currentState = true
        var currentDuration = 0

        for (i in firstMark until halfBits.size) {
            if (halfBits[i] == currentState) {
                currentDuration += HALF_BIT_MICROS
            } else {
                runs.add(currentDuration)
                currentState = halfBits[i]
                currentDuration = HALF_BIT_MICROS
            }
        }
        runs.add(currentDuration)

        // ConsumerIrManager yêu cầu số lượng phần tử chẵn (Mark/Space xen kẽ, kết thúc bằng Space)
        if (runs.size % 2 != 0) {
            runs.add(TRAILING_SPACE_MICROS)
        } else {
            runs[runs.lastIndex] = runs.last() + TRAILING_SPACE_MICROS
        }

        val pulses = runs.toIntArray()
        val summary = "IR RC5 36kHz [addr=0x${addr5.toString(16).uppercase()}, cmd=0x${(command and 0x7F).toString(16).uppercase()}, toggle=$currentToggle, ${pulses.size} xung]"
        return IrSignal(CARRIER_HZ, pulses, summary)
    }

    companion object {
        private const val CARRIER_HZ = 36000
        private const val HALF_BIT_MICROS = 889
        private const val TRAILING_SPACE_MICROS = 89000
    }
}
