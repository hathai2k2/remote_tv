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

/**
 * Phiên dò mã từng bước (Smart Match) mô phỏng luồng irdbGetTestKeys / irdbInitKeyMatch
 * của ZaZa Remote: thử lần lượt từng bộ mã của hãng đã chọn với các phím kiểm tra nhanh.
 */
class SmartMatchSession(val brand: IrTvBrand) {

    init {
        require(brand.codeSets.isNotEmpty()) { "Hãng ${brand.brandName} chưa có bộ mã nào" }
    }

    private val rc5Encoder = Rc5Encoder()
    private val rc6Encoder = Rc6Encoder()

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
        val previewTransport = IrTvTransport(buildSavedRemote("Preview"), transmitter, rc5Encoder, rc6Encoder)
        return previewTransport.transmitSpec(spec)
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
}
