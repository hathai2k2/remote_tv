package com.study.zazatvremote.core.ir

import com.study.zazatvremote.core.ir.protocol.FlipperIrFileParser
import com.study.zazatvremote.domain.model.IrProtocolType
import com.study.zazatvremote.domain.model.TvKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipperIrFileParserTest {

    @Test
    fun parse_validFlipperIrWithMixedProtocols_mapsTvKeysAccurately() {
        val sampleIr = """
            Filetype: IR signals file
            Version: 1
            # Brand: Panasonic
            # Device Model: Viera TX-55
            #
            name: Power
            type: parsed
            protocol: Kaseikyo
            address: 80 02 20 00
            command: D0 03 00 00
            #
            name: Vol_up_r
            type: parsed
            protocol: RC5X
            address: 00 00 00 00
            command: 10 00 00 00
            #
            name: Vol_dn
            type: parsed
            protocol: RCA
            address: 0F 00 00 00
            command: 54 00 00 00
            #
            name: Mute
            type: parsed
            protocol: NEC42
            address: 1F 01 00 00
            command: 16 00 00 00
            #
            name: Ch_next
            type: raw
            frequency: 38000
            duty_cycle: 0.330000
            data: 9000 4500 560 560 560
        """.trimIndent()

        val remote = FlipperIrFileParser.parse("Panasonic_Viera.ir", sampleIr).getOrThrow()
        assertEquals("Panasonic", remote.brand)
        assertTrue(remote.name.contains("Viera"))
        assertEquals(5, remote.irKeys.size)

        val power = remote.irKeys.getValue(TvKey.POWER)
        assertEquals(IrProtocolType.KASEIKYO, power.protocol)
        assertEquals(0x08, power.address)
        assertEquals(0x00, power.subdevice)
        assertEquals(0x3D, power.command)

        val volUp = remote.irKeys.getValue(TvKey.VOL_UP)
        assertEquals(IrProtocolType.RC5, volUp.protocol)
        assertEquals(0x50, volUp.command)

        val volDown = remote.irKeys.getValue(TvKey.VOL_DOWN)
        assertEquals(IrProtocolType.RCA, volDown.protocol)
        assertEquals(0x2A, volDown.command)

        val mute = remote.irKeys.getValue(TvKey.MUTE)
        assertEquals(IrProtocolType.NEC42, mute.protocol)
        assertEquals(0x011F, mute.address)

        val chUp = remote.irKeys.getValue(TvKey.CH_UP)
        assertEquals(IrProtocolType.RAW, chUp.protocol)
        assertEquals(6, chUp.rawPattern!!.size)
    }

    @Test
    fun parse_emptyOrNonTvIrContent_returnsFailure() {
        assertTrue(FlipperIrFileParser.parse("bad.txt", "hello world").isFailure)
        val acOnlyIr = """
            Filetype: IR signals file
            Version: 1
            #
            name: Cool_24C_Auto
            type: raw
            frequency: 38000
            data: 3000 1500 500 500 500 1500
        """.trimIndent()
        assertTrue(FlipperIrFileParser.parse("Daikin_AC.ir", acOnlyIr).isFailure)
    }
}
