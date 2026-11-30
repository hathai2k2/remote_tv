package com.study.zazatvremote.core.ir

data class IrSignal(
    val frequencyHz: Int,
    val patternMicros: IntArray,
    val summary: String
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is IrSignal) return false
        return frequencyHz == other.frequencyHz &&
            summary == other.summary &&
            patternMicros.contentEquals(other.patternMicros)
    }

    override fun hashCode(): Int {
        var result = frequencyHz
        result = 31 * result + patternMicros.contentHashCode()
        result = 31 * result + summary.hashCode()
        return result
    }
}
