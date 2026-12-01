package com.study.zazatvremote.core.ir.database

import com.study.zazatvremote.core.ir.IrHardwareTransmitter
import com.study.zazatvremote.core.ir.IrTvTransport
import com.study.zazatvremote.core.ir.protocol.Rc5Encoder
import com.study.zazatvremote.core.ir.protocol.Rc6Encoder
import com.study.zazatvremote.domain.model.RemoteMode
import com.study.zazatvremote.domain.model.SavedTvRemote
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import java.util.UUID

data class IndexedCodeSet(
    val index: Int,
    val codeSet: IrCodeSet
)

/**
 * Phiên dò mã từng bước (Smart Match) mô phỏng luồng irdbGetTestKeys / irdbInitKeyMatch
 * của ZaZa Remote: thử lần lượt từng bộ mã của hãng đã chọn hoặc nhảy thẳng tới mã Model.
 */
class SmartMatchSession(val brand: IrTvBrand) {

    init {
        require(brand.codeSets.isNotEmpty()) { "Hãng ${brand.brandName} chưa có bộ mã nào" }
    }

    private val rc5Encoder = Rc5Encoder()
    private val rc6Encoder = Rc6Encoder()
    private val previewStubRemote = SavedTvRemote(
        id = "preview_${brand.brandId}",
        name = "Preview",
        brand = brand.brandName,
        mode = RemoteMode.IR
    )

    var currentIndex: Int = 0
        private set

    val totalCandidates: Int
        get() = brand.codeSets.size

    val currentCandidate: IrCodeSet
        get() = brand.codeSets[currentIndex]

    val recommendedTestKeys: List<TvKey> = listOf(TvKey.POWER, TvKey.VOL_UP, TvKey.VOL_DOWN, TvKey.MUTE)

    fun transmitTestKey(key: TvKey, transmitter: IrHardwareTransmitter): TransportResult {
        val spec = currentCandidate.keys[key]
            ?: return TransportResult.UnsupportedKey("Bộ mã ${currentCandidate.label} chưa có phím ${key.labelVi}")
        val previewTransport = IrTvTransport(previewStubRemote, transmitter, rc5Encoder, rc6Encoder)
        return previewTransport.transmitSpec(spec)
    }

    fun jumpTo(index: Int): Boolean {
        if (index !in 0 until totalCandidates) return false
        currentIndex = index
        return true
    }

    fun searchCandidates(query: String): List<IndexedCodeSet> {
        val allIndexed = brand.codeSets.mapIndexed { idx, cs -> IndexedCodeSet(idx, cs) }
        val normQuery = IrBrandRepository.normalizeForSearch(query)
        if (normQuery.isEmpty()) return allIndexed
        val alnumQuery = normQuery.replace(NON_ALNUM_REGEX, "")

        return allIndexed.filter { item ->
            val combined = "${item.index + 1} ${item.codeSet.label} ${item.codeSet.protocol.displayName}"
            val normTarget = IrBrandRepository.normalizeForSearch(combined)
            if (normTarget.contains(normQuery)) {
                true
            } else {
                alnumQuery.isNotEmpty() && normTarget.replace(NON_ALNUM_REGEX, "").contains(alnumQuery)
            }
        }
    }

    fun nextCandidate(): Boolean {
        if (currentIndex + 1 < totalCandidates) {
            currentIndex++
            return true
        }
        return false
    }

    fun previousCandidate(): Boolean {
        if (currentIndex > 0) {
            currentIndex--
            return true
        }
        return false
    }

    fun markCurrentRejected(): Boolean = nextCandidate()

    fun resetToStart() {
        currentIndex = 0
    }

    fun wrapToEnd() {
        currentIndex = totalCandidates - 1
    }

    fun buildSavedRemote(customName: String): SavedTvRemote {
        val chosen = currentCandidate
        val finalName = customName.trim().ifEmpty { "TV ${brand.brandName}" }
        return SavedTvRemote(
            id = "ir_${brand.brandId}_${UUID.randomUUID().toString().take(8)}",
            name = finalName,
            brand = brand.brandName,
            mode = RemoteMode.IR,
            irKeys = chosen.keys
        )
    }

    companion object {
        private val NON_ALNUM_REGEX = "[^a-z0-9]".toRegex()
    }
}
