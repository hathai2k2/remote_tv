package com.study.zazatvremote.core.ir.database

import com.study.zazatvremote.core.ir.IrHardwareTransmitter
import com.study.zazatvremote.core.ir.IrTvTransport
import com.study.zazatvremote.core.ir.protocol.Rc5Encoder
import com.study.zazatvremote.core.ir.protocol.Rc6Encoder
import com.study.zazatvremote.core.wifi.discovery.DiscoveredWifiTv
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

    @Volatile
    var currentIndex: Int = 0
        private set

    val totalCandidates: Int
        get() = brand.codeSets.size

    val currentCandidate: IrCodeSet
        @Synchronized get() = brand.codeSets[currentIndex]

    val recommendedTestKeys: List<TvKey> = listOf(TvKey.POWER, TvKey.VOL_UP, TvKey.VOL_DOWN, TvKey.MUTE)

    @Synchronized
    fun transmitTestKey(key: TvKey, transmitter: IrHardwareTransmitter): TransportResult {
        val chosen = currentCandidate
        val spec = chosen.keys[key]
            ?: return TransportResult.UnsupportedKey("Bộ mã ${chosen.label} chưa có phím ${key.labelVi}")
        val previewTransport = IrTvTransport(previewStubRemote, transmitter, rc5Encoder, rc6Encoder)
        return previewTransport.transmitSpec(spec)
    }

    @Synchronized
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

    @Synchronized
    fun nextCandidate(): Boolean {
        if (currentIndex + 1 < totalCandidates) {
            currentIndex++
            return true
        }
        return false
    }

    @Synchronized
    fun previousCandidate(): Boolean {
        if (currentIndex > 0) {
            currentIndex--
            return true
        }
        return false
    }

    @Synchronized
    fun markCurrentRejected(): Boolean = nextCandidate()

    @Synchronized
    fun resetToStart() {
        currentIndex = 0
    }

    @Synchronized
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

    fun buildHybridSavedRemote(customName: String, discoveredTv: DiscoveredWifiTv): SavedTvRemote {
        val chosen = currentCandidate
        val finalName = customName.trim().ifEmpty { discoveredTv.friendlyName.ifBlank { "TV ${brand.brandName}" } }
        return SavedTvRemote(
            id = "hybrid_${brand.brandId}_${UUID.randomUUID().toString().take(8)}",
            name = finalName,
            brand = brand.brandName,
            mode = RemoteMode.HYBRID,
            irKeys = chosen.keys,
            wifiHost = discoveredTv.host,
            wifiPort = discoveredTv.port,
            wifiProtocol = discoveredTv.protocol,
            controlUrl = discoveredTv.renderingControlUrl
        )
    }

    companion object {
        private val NON_ALNUM_REGEX = "[^a-z0-9]".toRegex()
        private val STOP_TOKENS = setOf(
            "tv", "smart", "led", "lcd", "oled", "qled", "uhd", "4k", "8k", "hdr",
            "series", "phong", "khach", "ngu", "living", "room", "bedroom"
        )

        fun createWithModelHint(brand: IrTvBrand, modelHint: String?): SmartMatchSession {
            if (modelHint.isNullOrBlank() || brand.codeSets.size <= 1) {
                return SmartMatchSession(brand)
            }
            val normBrand = IrBrandRepository.normalizeForSearch(brand.brandName)
            val tokens = IrBrandRepository.normalizeForSearch(modelHint)
                .split(' ')
                .map { it.replace(NON_ALNUM_REGEX, "") }
                .filter { it.length >= 3 && it !in STOP_TOKENS && it != normBrand }
                .distinct()

            if (tokens.isEmpty()) return SmartMatchSession(brand)

            val scored = brand.codeSets.mapIndexed { origIdx, cs ->
                val target = IrBrandRepository.normalizeForSearch(cs.label).replace(NON_ALNUM_REGEX, " ")
                val compact = target.replace(" ", "")
                val matchScore = tokens.count { tok ->
                    target.contains(tok) || compact.contains(tok)
                }
                Triple(matchScore, origIdx, cs)
            }
            if (scored.all { it.first == 0 }) return SmartMatchSession(brand)

            val reordered = scored
                .sortedWith(compareByDescending<Triple<Int, Int, IrCodeSet>> { it.first }.thenBy { it.second })
                .map { it.third }
            return SmartMatchSession(brand.copy(codeSets = reordered))
        }
    }
}
