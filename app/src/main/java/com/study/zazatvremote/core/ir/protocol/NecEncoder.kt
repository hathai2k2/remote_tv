package com.study.zazatvremote.core.ir.protocol

import com.study.zazatvremote.core.ir.IrSignal

/**
 * Chuẩn NEC (38 kHz, 32-bit LSB-first):
 * - Header: 9000µs mark + 4500µs space
 * - Bit 0: 560µs mark + 560µs space
 * - Bit 1: 560µs mark + 1690µs space
 * - Stop bit: 560µs mark + 40000µs gap
 */
object NecEncoder {
    private const val CARRIER_HZ = 38000
    private const val HEADER_MARK = 9000
    private const val HEADER_SPACE = 4500
    private const val BIT_MARK = 560
    private const val ZERO_SPACE = 560
    private const val ONE_SPACE = 1690
    private const val TRAILER_SPACE = 40000

    fun encode(
        address: Int,
        command: Int,
        subdevice: Int? = null,
        leaderMarkMicros: Int = HEADER_MARK
    ): IrSignal {
        val addrWord = when {
            subdevice != null && subdevice >= 0 ->
                (address and 0xFF) or ((subdevice and 0xFF) shl 8)
            address > 0xFF ->
                address and 0xFFFF
            else -> {
                val a = address and 0xFF
                a or ((a.inv() and 0xFF) shl 8)
            }
        }
        val cmdWord = if (command > 0xFF) {
            command and 0xFFFF
        } else {
            val cmd = command and 0xFF
            cmd or ((cmd.inv() and 0xFF) shl 8)
        }
        val frame32 = (addrWord.toLong() and 0xFFFFL) or ((cmdWord.toLong() and 0xFFFFL) shl 16)

        val pulses = IntArray(68)
        pulses[0] = leaderMarkMicros
        pulses[1] = HEADER_SPACE

        var idx = 2
        for (bit in 0 until 32) {
            pulses[idx++] = BIT_MARK
            val isOne = ((frame32 ushr bit) and 1L) == 1L
            pulses[idx++] = if (isOne) ONE_SPACE else ZERO_SPACE
        }
        pulses[idx++] = BIT_MARK
        pulses[idx] = TRAILER_SPACE

        val protoTag = when {
            leaderMarkMicros < 6000 -> "NECx"
            subdevice != null && subdevice >= 0 -> "NECext"
            else -> "NEC"
        }
        val summary = "IR $protoTag 38kHz [addr=0x${addrWord.toString(16).uppercase()}, cmd=0x${cmdWord.toString(16).uppercase()}, 68 xung]"
        return IrSignal(CARRIER_HZ, pulses, summary)
    }

    fun encode42(address: Int, command: Int, extended: Boolean = false): IrSignal {
        val frame42: Long = if (extended) {
            val addr26 = address.toLong() and 0x3FFFFFFL
            val cmd16 = command.toLong() and 0xFFFFL
            addr26 or (cmd16 shl 26)
        } else {
            val addr13 = address.toLong() and 0x1FFFL
            val invAddr13 = addr13.inv() and 0x1FFFL
            val cmd8 = command.toLong() and 0xFFL
            val invCmd8 = cmd8.inv() and 0xFFL
            addr13 or (invAddr13 shl 13) or (cmd8 shl 26) or (invCmd8 shl 34)
        }

        val pulses = IntArray(88)
        pulses[0] = HEADER_MARK
        pulses[1] = HEADER_SPACE
        var idx = 2
        for (bit in 0 until 42) {
            pulses[idx++] = BIT_MARK
            val isOne = ((frame42 ushr bit) and 1L) == 1L
            pulses[idx++] = if (isOne) ONE_SPACE else ZERO_SPACE
        }
        pulses[idx++] = BIT_MARK
        pulses[idx] = TRAILER_SPACE

        val tag = if (extended) "NEC42ext" else "NEC42"
        return IrSignal(
            CARRIER_HZ,
            pulses,
            "IR $tag 38kHz [addr=0x${address.toString(16).uppercase()}, cmd=0x${command.toString(16).uppercase()}, 88 xung]"
        )
    }
}
