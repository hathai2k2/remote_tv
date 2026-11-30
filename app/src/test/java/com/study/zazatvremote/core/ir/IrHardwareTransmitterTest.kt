package com.study.zazatvremote.core.ir

import com.study.zazatvremote.domain.model.IrKeySpec
import com.study.zazatvremote.domain.model.IrProtocolType
import com.study.zazatvremote.domain.model.RemoteMode
import com.study.zazatvremote.domain.model.SavedTvRemote
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IrHardwareTransmitterTest {

    private class FakeIrGateway(
        override val hasIrEmitter: Boolean,
        private val ranges: List<IntRange> = listOf(30000..60000)
    ) : ConsumerIrGateway {
        var lastFrequency: Int = 0
        var lastPattern: IntArray? = null

        override fun getCarrierRanges(): List<IntRange> = ranges

        override fun transmit(carrierFrequency: Int, pattern: IntArray) {
            lastFrequency = carrierFrequency
            lastPattern = pattern
        }
    }

    @Test
    fun irHardwareTransmitter_clampsOutOfRangeFrequencyAndRejectsMissingIr() {
        val noIr = IrHardwareTransmitter(FakeIrGateway(hasIrEmitter = false))
        assertTrue(
            noIr.transmit(IrSignal(38000, intArrayOf(9000, 4500), "NEC"))
                is TransportResult.HardwareUnavailable
        )

        val fake = FakeIrGateway(hasIrEmitter = true, ranges = listOf(38000..38000))
        val tx = IrHardwareTransmitter(fake)
        val res = tx.transmit(IrSignal(40000, intArrayOf(2400, 600), "SIRC12"))
        assertTrue(res is TransportResult.Success)
        assertEquals(38000, fake.lastFrequency)
    }

    @Test
    fun irTvTransport_sendsMappedKeyAndReportsUnsupportedMissingKey() = runBlocking {
        val fake = FakeIrGateway(hasIrEmitter = true)
        val remote = SavedTvRemote(
            id = "ir-tv",
            name = "LG TV",
            brand = "LG",
            mode = RemoteMode.IR,
            irKeys = mapOf(TvKey.POWER to IrKeySpec(IrProtocolType.NEC, address = 0x04, command = 0x08))
        )
        val transport = IrTvTransport(remote, IrHardwareTransmitter(fake))
        assertTrue(transport.sendKey(TvKey.POWER) is TransportResult.Success)
        assertEquals(38000, fake.lastFrequency)
        assertTrue(transport.sendKey(TvKey.MENU) is TransportResult.UnsupportedKey)
    }
}
