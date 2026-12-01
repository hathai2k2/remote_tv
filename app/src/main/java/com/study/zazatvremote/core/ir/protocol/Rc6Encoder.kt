package com.study.zazatvremote.core.ir.protocol

import com.study.zazatvremote.core.ir.IrSignal

/**
 * Chuẩn Philips RC6 Mode 0 (36 kHz, biphase Manchester):
 * - Leader: 2666µs mark + 889µs space
 * - Start bit (1) + 3 Mode bits (0, 0, 0): nửa chu kỳ 444µs (1 = Mark->Space, 0 = Space->Mark)
 * - Trailer/Toggle bit: nửa chu kỳ gấp đôi 889µs, đảo trạng thái sau mỗi lần nhấn
 * - 8-bit Address + 8-bit Command MSB-first: nửa chu kỳ 444µs
 */
class Rc6Encoder {
    private var toggleBit: Int = 0

    @Synchronized
    fun encode(address: Int, command: Int): IrSignal {
        val currentToggle = toggleBit
        toggleBit = toggleBit xor 1

        val addr8 = address and 0xFF
        val cmd8 = command and 0xFF

        val segments = ArrayList<Pair<Boolean, Int>>(48)
        segments.add(true to LEADER_MARK)
        segments.add(false to LEADER_SPACE)

        fun appendBit(bit: Int, halfMicros: Int) {
            if (bit == 1) {
                segments.add(true to halfMicros)
                segments.add(false to halfMicros)
            } else {
                segments.add(false to halfMicros)
                segments.add(true to halfMicros)
            }
        }

        // Start bit = 1, Mode 0 = 000
        appendBit(1, UNIT_MICROS)
        appendBit(0, UNIT_MICROS)
        appendBit(0, UNIT_MICROS)
        appendBit(0, UNIT_MICROS)
        // Trailer toggle bit (double width)
        appendBit(currentToggle, TRAILER_HALF_MICROS)

        val payload16 = (addr8 shl 8) or cmd8
        for (i in 15 downTo 0) {
            appendBit((payload16 ushr i) and 1, UNIT_MICROS)
        }

        val runs = ArrayList<Int>(48)
        var currentState = segments[0].first
        var currentDuration = 0
        for ((state, dur) in segments) {
            if (state == currentState) {
                currentDuration += dur
            } else {
                runs.add(currentDuration)
                currentState = state
                currentDuration = dur
            }
        }
        runs.add(currentDuration)

        if (runs.size % 2 != 0) {
            runs.add(SIGNAL_FREE_MICROS)
        } else {
            runs[runs.lastIndex] = runs.last() + SIGNAL_FREE_MICROS
        }

        val pulses = runs.toIntArray()
        val summary = "IR RC6 36kHz [addr=0x${addr8.toString(16).uppercase()}, cmd=0x${cmd8.toString(16).uppercase()}, toggle=$currentToggle, ${pulses.size} xung]"
        return IrSignal(CARRIER_HZ, pulses, summary)
    }

    companion object {
        private const val CARRIER_HZ = 36000
        private const val LEADER_MARK = 2666
        private const val LEADER_SPACE = 889
        private const val UNIT_MICROS = 444
        private const val TRAILER_HALF_MICROS = 889
        private const val SIGNAL_FREE_MICROS = 89000
    }
}
