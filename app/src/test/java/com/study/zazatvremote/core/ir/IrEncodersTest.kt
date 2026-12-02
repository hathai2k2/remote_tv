package com.study.zazatvremote.core.ir

import com.study.zazatvremote.core.ir.protocol.JvcEncoder
import com.study.zazatvremote.core.ir.protocol.KaseikyoEncoder
import com.study.zazatvremote.core.ir.protocol.NecEncoder
import com.study.zazatvremote.core.ir.protocol.RawSignalBuilder
import com.study.zazatvremote.core.ir.protocol.Rc5Encoder
import com.study.zazatvremote.core.ir.protocol.Rc6Encoder
import com.study.zazatvremote.core.ir.protocol.RcaEncoder
import com.study.zazatvremote.core.ir.protocol.Samsung32Encoder
import com.study.zazatvremote.core.ir.protocol.SharpEncoder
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
        val first = encoder.encode(address = 0, command = 0x10)
        val second = encoder.encode(address = 0, command = 0x10)
        assertEquals(36000, first.frequencyHz)
        assertEquals(889, first.patternMicros[0])
        assertTrue(first.patternMicros.all { it > 0 })
        assertTrue(first.patternMicros.size % 2 == 0)
        assertFalse(first.patternMicros.contentEquals(second.patternMicros))

        // RC5X (command >= 64 -> s2 = 0) merges s1=1 trailing mark (889us) + s2=0 leading mark (889us) = 1778us
        val rc5x = Rc5Encoder().encode(address = 0, command = 0x50)
        assertEquals(1778, rc5x.patternMicros[0])
    }

    @Test
    fun necExtendedAndNecx_encodeSubdeviceAndCustomLeaderMark() {
        val ext = NecEncoder.encode(address = 0x04, command = 0x08, subdevice = 0xAA, leaderMarkMicros = 9000)
        val necx = NecEncoder.encode(address = 0x07, command = 0x02, subdevice = 0x07, leaderMarkMicros = 4500)
        assertEquals(9000, ext.patternMicros[0])
        assertEquals(4500, necx.patternMicros[0])
        assertEquals(68, necx.patternMicros.size)
        // Subdevice bit 0 of 0xAA is 0 -> pulse index 2 + 8*2 = 18 is mark 560, index 19 is space 560
        assertEquals(560, ext.patternMicros[19])
        // Subdevice bit 1 of 0xAA is 1 -> pulse index 21 is space 1690
        assertEquals(1690, ext.patternMicros[21])
    }

    @Test
    fun kaseikyoEncoder_panasonicPower_generates37kHzAnd100PulsesWithValidXorChecksum() {
        val signal = KaseikyoEncoder.encode(address = 0x00, subdevice = 0x80, command = 0x3D)
        assertEquals(37000, signal.frequencyHz)
        assertEquals(100, signal.patternMicros.size)
        assertEquals(3456, signal.patternMicros[0])
        assertEquals(1728, signal.patternMicros[1])
        // Checksum = byte2(0x02) xor byte3(0x80) xor byte4(0x3D) = 0xBF -> bit 0 is 1 (1296us space at bit 40 -> idx 2 + 40*2 + 1 = 83)
        assertEquals(1296, signal.patternMicros[83])
        // Mandatory stop mark (432us) + trailing space (74000us)
        assertEquals(432, signal.patternMicros[98])
        assertEquals(74000, signal.patternMicros[99])
    }

    @Test
    fun rc6Encoder_consecutiveCalls_flipsTrailerToggleAndKeepsEvenPositivePulses() {
        val encoder = Rc6Encoder()
        val first = encoder.encode(address = 0x00, command = 0x0C)
        val second = encoder.encode(address = 0x00, command = 0x0C)
        assertEquals(36000, first.frequencyHz)
        assertEquals(2666, first.patternMicros[0])
        assertEquals(889, first.patternMicros[1])
        assertTrue(first.patternMicros.size % 2 == 0)
        assertTrue(first.patternMicros.all { it > 0 })
        assertFalse(first.patternMicros.contentEquals(second.patternMicros))
    }

    @Test
    fun jvcSharpRcaAndRaw_generateValidConsumerIrPatternsAndRejectMalformedRaw() {
        val jvc = JvcEncoder.encode(address = 0x03, command = 0x17)
        assertEquals(38000, jvc.frequencyHz)
        assertEquals(36, jvc.patternMicros.size)

        val sharp = SharpEncoder.encode(address = 0x01, command = 0x16)
        assertEquals(38000, sharp.frequencyHz)
        assertEquals(64, sharp.patternMicros.size)
        // Frame 1 bit 14 (check bit) is 0 -> space at index 29 is 680us;
        // Frame 2 bit 14 MUST be inverted to 1 -> space at index 32 + 29 = 61 MUST be 1680us
        assertEquals(680, sharp.patternMicros[29])
        assertEquals(1680, sharp.patternMicros[61])

        val rca = RcaEncoder.encode(address = 0x0F, command = 0x2A)
        assertEquals(56000, rca.frequencyHz)
        assertEquals(52, rca.patternMicros.size)
        // MSB-first: 4 address bits of 0x0F are all 1 -> spaces at indices 3,5,7,9 are 2000us;
        // bit 7 of command 0x2A (0010_1010) is 0 -> space at index 11 is 1000us; bit 5 is 1 -> space at index 15 is 2000us
        assertEquals(2000, rca.patternMicros[3])
        assertEquals(1000, rca.patternMicros[11])
        assertEquals(2000, rca.patternMicros[15])

        val paddedRaw = RawSignalBuilder.build(38000, listOf(9000, 4500, 560)).getOrThrow()
        assertEquals(4, paddedRaw.patternMicros.size)
        assertEquals(40000, paddedRaw.patternMicros[3])

        assertTrue(RawSignalBuilder.build(38000, emptyList()).isFailure)
        assertTrue(RawSignalBuilder.build(38000, listOf(9000, 0, 560, 560)).isFailure)
    }

    @Test
    fun irTvTransport_dispatchesAllNewProtocolsWithCorrectCarrierFrequencies() {
        val sentFreqs = mutableListOf<Int>()
        val fakeTx = IrHardwareTransmitter(object : ConsumerIrGateway {
            override val hasIrEmitter: Boolean = true
            override fun getCarrierRanges(): List<IntRange> = listOf(20000..65000)
            override fun transmit(carrierFrequency: Int, pattern: IntArray) {
                assertTrue(pattern.size % 2 == 0)
                assertTrue(pattern.all { it > 0 })
                sentFreqs.add(carrierFrequency)
            }
        })
        val dummy = com.study.zazatvremote.domain.model.SavedTvRemote(
            id = "t1", name = "TV", brand = "Test", mode = com.study.zazatvremote.domain.model.RemoteMode.IR
        )
        val transport = IrTvTransport(dummy, fakeTx)
        val specs = listOf(
            com.study.zazatvremote.domain.model.IrKeySpec(com.study.zazatvremote.domain.model.IrProtocolType.NEC_EXT, address = 0x04, subdevice = 0xAA, command = 0x08),
            com.study.zazatvremote.domain.model.IrKeySpec(com.study.zazatvremote.domain.model.IrProtocolType.NECX, address = 0x0E, subdevice = 0x0E, command = 0x0C),
            com.study.zazatvremote.domain.model.IrKeySpec(com.study.zazatvremote.domain.model.IrProtocolType.KASEIKYO, address = 0x08, subdevice = 0x00, command = 0x3D),
            com.study.zazatvremote.domain.model.IrKeySpec(com.study.zazatvremote.domain.model.IrProtocolType.RC6, address = 0x00, command = 0x0C),
            com.study.zazatvremote.domain.model.IrKeySpec(com.study.zazatvremote.domain.model.IrProtocolType.JVC, address = 0x03, command = 0x17),
            com.study.zazatvremote.domain.model.IrKeySpec(com.study.zazatvremote.domain.model.IrProtocolType.SHARP, address = 0x01, command = 0x16),
            com.study.zazatvremote.domain.model.IrKeySpec(com.study.zazatvremote.domain.model.IrProtocolType.RCA, address = 0x0F, command = 0x2A),
            com.study.zazatvremote.domain.model.IrKeySpec(com.study.zazatvremote.domain.model.IrProtocolType.RAW, frequencyHz = 40000, rawPattern = listOf(2400, 600, 1200, 600))
        )
        for (spec in specs) {
            assertTrue(transport.transmitSpec(spec) is com.study.zazatvremote.domain.model.TransportResult.Success)
        }
        assertEquals(listOf(38000, 38000, 37000, 36000, 38000, 38000, 56000, 40000), sentFreqs)
    }

    @Test
    fun nec42And16BitNecExtCommand_encodeAll42BitsOnLongWithoutOverflow() {
        val nec42 = NecEncoder.encode42(address = 0x011F, command = 0x16, extended = false)
        assertEquals(38000, nec42.frequencyHz)
        assertEquals(88, nec42.patternMicros.size)
        // ~0x16 & 0xFF = 0xE9 = 0b1110_1001 -> bit 34 is 1 (space at 2 + 34*2 + 1 = 71 is 1690), bit 35 is 0 (space at 73 is 560)
        assertEquals(1690, nec42.patternMicros[71])
        assertEquals(560, nec42.patternMicros[73])

        val nec42Ext = NecEncoder.encode42(address = 0x02A551F, command = 0x9966, extended = true)
        assertEquals(88, nec42Ext.patternMicros.size)
        // Bit 41 is MSB (bit 15) of 0x9966 = 1 -> space at 2 + 41*2 + 1 = 85 is 1690us
        assertEquals(1690, nec42Ext.patternMicros[85])

        // 16-bit NECext command (0x1234 -> high byte 0x12 != ~0x34)
        val ext16 = NecEncoder.encode(address = 0x04, command = 0x1234, subdevice = 0xAA)
        // Bit 24 is bit 0 of high command byte 0x12 (0b0001_0010 -> bit 0 is 0 -> space at 2 + 24*2 + 1 = 51 is 560; bit 1 is 1 -> space at 53 is 1690)
        assertEquals(560, ext16.patternMicros[51])
        assertEquals(1690, ext16.patternMicros[53])

        val fakeTx = IrHardwareTransmitter(object : ConsumerIrGateway {
            override val hasIrEmitter: Boolean = true
            override fun getCarrierRanges(): List<IntRange> = listOf(30000..60000)
            override fun transmit(carrierFrequency: Int, pattern: IntArray) {
                assertEquals(88, pattern.size)
            }
        })
        val dummy = com.study.zazatvremote.domain.model.SavedTvRemote(
            id = "t42", name = "Sanyo", brand = "Sanyo", mode = com.study.zazatvremote.domain.model.RemoteMode.IR
        )
        val transport = IrTvTransport(dummy, fakeTx)
        assertTrue(
            transport.transmitSpec(
                com.study.zazatvremote.domain.model.IrKeySpec(com.study.zazatvremote.domain.model.IrProtocolType.NEC42, address = 0x011F, command = 0x16)
            ) is com.study.zazatvremote.domain.model.TransportResult.Success
        )
        assertTrue(
            transport.transmitSpec(
                com.study.zazatvremote.domain.model.IrKeySpec(com.study.zazatvremote.domain.model.IrProtocolType.NEC42_EXT, address = 0x02A551F, command = 0x9966)
            ) is com.study.zazatvremote.domain.model.TransportResult.Success
        )
    }

    @Test
    fun xiaomi20BitAndTclRca38_encodeExact4AryNibbleXorAnd38kHzDualFrameRca() {
        // Xiaomi Mi TV Power: dev=0x3C (00_11_11_00), cmd=0xCC (11_00_11_00), nibbleXor = 3^C^C^C = 0xF (11_11)
        val xmPower = com.study.zazatvremote.core.ir.protocol.XiaomiEncoder.encode(address = 0x3C, command = 0xCC)
        assertEquals(37900, xmPower.frequencyHz)
        // 3 frames * (2 header + 20 dibit pulses + 2 stop/gap) = 72 pulses
        assertEquals(72, xmPower.patternMicros.size)
        assertEquals(1000, xmPower.patternMicros[0])
        assertEquals(580, xmPower.patternMicros[1])
        // First dibit of 0x3C is 00 -> 580us space at idx 3; second dibit is 11 -> 1430us space at idx 5; last checksum dibit (0xF -> 11) -> 1430us space at idx 21
        assertEquals(580, xmPower.patternMicros[3])
        assertEquals(1430, xmPower.patternMicros[5])
        assertEquals(1430, xmPower.patternMicros[21])

        // Xiaomi Vol+: dev=0x86, cmd=0x0E -> nibbleXor = 8^6^0^E = 0x0 -> last two dibits are 00, 00 (580us at idx 19 and 21)
        val xmVolUp = com.study.zazatvremote.core.ir.protocol.XiaomiEncoder.encode(address = 0x86, command = 0x0E)
        assertEquals(580, xmVolUp.patternMicros[19])
        assertEquals(580, xmVolUp.patternMicros[21])

        // TCL RCA-38: 38kHz carrier + 2 repeated frames (104 pulses)
        val tclRca38 = RcaEncoder.encode(address = 0x0F, command = 0x2A, carrierHz = 38000, repeatFrames = 2)
        assertEquals(38000, tclRca38.frequencyHz)
        assertEquals(104, tclRca38.patternMicros.size)
        assertEquals(4000, tclRca38.patternMicros[0])
        assertEquals(4000, tclRca38.patternMicros[52])

        // Dispatch both via IrTvTransport
        val capturedFreqs = mutableListOf<Int>()
        val fakeTx = IrHardwareTransmitter(object : ConsumerIrGateway {
            override val hasIrEmitter: Boolean = true
            override fun getCarrierRanges(): List<IntRange> = listOf(30000..60000)
            override fun transmit(carrierFrequency: Int, pattern: IntArray) {
                capturedFreqs.add(carrierFrequency)
            }
        })
        val dummy = com.study.zazatvremote.domain.model.SavedTvRemote(
            id = "xm_tcl", name = "TV", brand = "TCL", mode = com.study.zazatvremote.domain.model.RemoteMode.IR
        )
        val transport = IrTvTransport(dummy, fakeTx)
        assertTrue(
            transport.transmitSpec(
                com.study.zazatvremote.domain.model.IrKeySpec(com.study.zazatvremote.domain.model.IrProtocolType.XIAOMI, address = 0x3C, command = 0xCC)
            ) is com.study.zazatvremote.domain.model.TransportResult.Success
        )
        assertTrue(
            transport.transmitSpec(
                com.study.zazatvremote.domain.model.IrKeySpec(com.study.zazatvremote.domain.model.IrProtocolType.RCA_38, address = 0x0F, command = 0x2A)
            ) is com.study.zazatvremote.domain.model.TransportResult.Success
        )
        assertEquals(listOf(37900, 38000), capturedFreqs)
    }
}
