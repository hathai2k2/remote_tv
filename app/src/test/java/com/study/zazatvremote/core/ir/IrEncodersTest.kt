package com.study.zazatvremote.core.ir

import com.study.zazatvremote.core.ir.protocol.NecEncoder
import com.study.zazatvremote.core.ir.protocol.Rc5Encoder
import com.study.zazatvremote.core.ir.protocol.Samsung32Encoder
import com.study.zazatvremote.core.ir.protocol.SonySircEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IrEncodersTest {

    @Test
    fun necEncoder_lgPower_generates38kHzAnd68Pulses() {
        val signal = NecEncoder.encode(address = 0x04, command = 0x08)
        assertEquals(38000, signal.frequencyHz)
        assertEquals(68, signal.patternMicros.size)
        assertEquals(9000, signal.patternMicros[0])
        assertEquals(4500, signal.patternMicros[1])
        // LSB of 0x04 is 0 -> 560 mark, 560 space
        assertEquals(560, signal.patternMicros[2])
        assertEquals(560, signal.patternMicros[3])
        // Bit 2 of 0x04 is 1 -> 560 mark, 1690 space
        assertEquals(560, signal.patternMicros[6])
        assertEquals(1690, signal.patternMicros[7])
    }

    @Test
    fun samsung32Encoder_power_generates4500LeaderAnd68Pulses() {
        val signal = Samsung32Encoder.encode(address = 0x07, command = 0x02)
        assertEquals(38000, signal.frequencyHz)
        assertEquals(68, signal.patternMicros.size)
        assertEquals(4500, signal.patternMicros[0])
        assertEquals(4500, signal.patternMicros[1])
    }

    @Test
    fun sonySircEncoder_12BitPower_generates40kHzAndThreeFrames() {
        val signal = SonySircEncoder.encode(address = 0x01, command = 0x15, bitCount = 12)
        assertEquals(40000, signal.frequencyHz)
        // Each 12-bit frame = 1 leader pair (2) + 12 bit pairs (24) = 26 pulses; 3 frames = 78 pulses
        assertEquals(78, signal.patternMicros.size)
        assertEquals(2400, signal.patternMicros[0])
        assertEquals(600, signal.patternMicros[1])
    }

    @Test
    fun rc5Encoder_consecutiveCalls_flipsToggleBitAndStartsWithMark() {
        val encoder = Rc5Encoder()
        val first = encoder.encode(address = 0, command = 12)
        val second = encoder.encode(address = 0, command = 12)
        assertEquals(36000, first.frequencyHz)
        assertTrue(first.patternMicros.all { it > 0 })
        assertTrue(first.patternMicros.size % 2 == 0)
        assertFalse(first.patternMicros.contentEquals(second.patternMicros))
    }
}
