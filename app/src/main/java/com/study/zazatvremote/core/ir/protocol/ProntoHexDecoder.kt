package com.study.zazatvremote.core.ir.protocol

import com.study.zazatvremote.core.ir.IrSignal
import kotlin.math.roundToInt

/**
 * Bộ giải mã chuỗi Pronto Hex dạng Raw Modulated ("0000 <freqCode> <seq1Pairs> <seq2Pairs> ..."):
 * - Tần số sóng mang (Hz) = 1_000_000 / (freqCode * 0.241246)
 * - Mỗi đơn vị độ dài xung = số chu kỳ sóng mang -> micro-giây = cycles * 1_000_000 / carrierHz
 */
object ProntoHexDecoder {
    private const val PRONTO_CLOCK_FACTOR = 0.241246

    fun decode(prontoHex: String): Result<IrSignal> = runCatching {
        val tokens = prontoHex.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.size < 6) {
            throw IllegalArgumentException("Chuỗi Pronto Hex quá ngắn (cần tối thiểu 6 word 16-bit)")
        }
        val formatCode = parseWord16(tokens[0], "Mã định dạng Pronto")
        if (formatCode != 0x0000) {
            throw IllegalArgumentException("Chỉ hỗ trợ Pronto Hex dạng Raw Modulated (0000), nhận được: ${tokens[0]}")
        }

        val freqCode = parseWord16(tokens[1], "Mã tần số Pronto")
        if (freqCode <= 0) {
            throw IllegalArgumentException("Mã tần số Pronto phải > 0")
        }

        val seq1Pairs = parseWord16(tokens[2], "Độ dài chuỗi xung 1")
        val seq2Pairs = parseWord16(tokens[3], "Độ dài chuỗi xung 2")

        val totalPairs = seq1Pairs + seq2Pairs
        if (totalPairs <= 0) {
            throw IllegalArgumentException("Chuỗi Pronto Hex không chứa cặp xung nào")
        }
        val expectedTokens = 4 + totalPairs * 2
        if (tokens.size != expectedTokens) {
            throw IllegalArgumentException("Số word Pronto Hex (${tokens.size}) không khớp khai báo ($expectedTokens)")
        }

        val carrierHz = (1_000_000.0 / (freqCode * PRONTO_CLOCK_FACTOR)).roundToInt()
        if (carrierHz !in 15_000..100_000) {
            throw IllegalArgumentException("Tần số sóng mang ngoài ngưỡng vật lý IR: $carrierHz Hz")
        }

        val microsPerCycle = 1_000_000.0 / carrierHz.toDouble()
        val pulses = IntArray(totalPairs * 2)
        for (i in 0 until totalPairs * 2) {
            val cycles = parseWord16(tokens[4 + i], "Giá trị xung hex")
            if (cycles <= 0) {
                throw IllegalArgumentException("Độ rộng xung phải > 0 chu kỳ")
            }
            pulses[i] = (cycles * microsPerCycle).roundToInt().coerceAtLeast(1)
        }

        IrSignal(
            frequencyHz = carrierHz,
            patternMicros = pulses,
            summary = "IR ProntoHex ${carrierHz}Hz [${pulses.size} xung]"
        )
    }

    private fun parseWord16(token: String, fieldLabel: String): Int {
        if (token.length !in 1..4 || !token.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            throw IllegalArgumentException("$fieldLabel phải là số hex 16-bit không dấu (0000..FFFF): '$token'")
        }
        return token.toInt(16)
    }
}
