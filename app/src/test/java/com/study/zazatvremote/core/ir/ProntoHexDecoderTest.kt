package com.study.zazatvremote.core.ir

import com.study.zazatvremote.core.ir.protocol.ProntoHexDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProntoHexDecoderTest {

    @Test
    fun prontoHexDecoder_validRawFrame_convertsCarrierAndPulses() {
        // 006D -> ~38028 Hz, 2 burst pairs in seq1, 0 in seq2
        val raw = "0000 006D 0002 0000 0156 00AB 0016 0016"
        val result = ProntoHexDecoder.decode(raw)
        assertTrue(result.isSuccess)
        val signal = result.getOrThrow()
        assertTrue(signal.frequencyHz in 37900..38200)
        assertEquals(4, signal.patternMicros.size)
        assertTrue(signal.patternMicros[0] in 8900..9100)
    }

    @Test
    fun prontoHexDecoder_zeroFreqOrNonRawOrTruncated_returnsFailure() {
        assertTrue(ProntoHexDecoder.decode("0000 0000 0001 0000 0010 0020").isFailure)
        assertTrue(ProntoHexDecoder.decode("0100 006D 0001 0000 0010 0020").isFailure)
        assertTrue(ProntoHexDecoder.decode("0000 006D 0002 0000 0010 0020").isFailure)
        assertTrue(ProntoHexDecoder.decode("   ").isFailure)
    }

    @Test
    fun prontoHexDecoder_rejectsSignedAndWideHexWords() {
        val signed = ProntoHexDecoder.decode("0000 006D 0002 -0001 0010 0020")
        assertTrue(signed.isFailure)
        assertTrue(signed.exceptionOrNull() is IllegalArgumentException)

        val wide = ProntoHexDecoder.decode("0000 006D 0001 0000 10000 0020")
        assertTrue(wide.isFailure)
        assertTrue(wide.exceptionOrNull() is IllegalArgumentException)
    }
}
