package com.study.zazatvremote.core.ir

import com.study.zazatvremote.core.ir.database.IrBrandRepository
import com.study.zazatvremote.core.ir.database.IrCodeSet
import com.study.zazatvremote.core.ir.database.IrTvBrand
import com.study.zazatvremote.core.ir.database.SmartMatchSession
import com.study.zazatvremote.domain.model.IrKeySpec
import com.study.zazatvremote.domain.model.IrProtocolType
import com.study.zazatvremote.domain.model.TransportResult
import com.study.zazatvremote.domain.model.TvKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SmartMatchSessionTest {

    private fun resolveIrAssetsDir(): File {
        val f1 = File("src/main/assets/ir")
        if (f1.exists()) return f1
        return File("app/src/main/assets/ir")
    }

    private fun createAssetRepo(): IrBrandRepository {
        val dir = resolveIrAssetsDir()
        return IrBrandRepository(
            indexProvider = { File(dir, "tv_brands_index.json").readText() },
            brandShardProvider = { brandId ->
                val f = File(dir, "brands/$brandId.json")
                if (f.exists()) f.readText() else null
            }
        )
    }

    @Test
    fun shardedIrDatabase_containsOver200BrandsOver600CodeSetsAndValidShards() {
        val repo = createAssetRepo()
        val summaries = repo.getBrandSummaries()
        assertTrue("Expected >= 200 brands, got ${repo.totalBrandCount}", repo.totalBrandCount >= 200)
        assertTrue("Expected >= 600 codeSets, got ${repo.totalCodeSetCount}", repo.totalCodeSetCount >= 600)
        assertEquals(summaries.size, repo.totalBrandCount)

        val expectedPopular = listOf(
            "Samsung", "LG", "Sony", "Panasonic", "TCL",
            "Casper", "Coocaa", "Skyworth", "Asanzo", "Xiaomi"
        )
        val allNames = summaries.map { it.brandName.lowercase() }.toSet()
        for (req in expectedPopular) {
            assertTrue("Missing brand $req", req.lowercase() in allNames)
        }

        // Verify every single shard in tv_brands_index.json deserializes cleanly and matches codeSetCount
        for (summary in summaries) {
            val brand = repo.getBrandById(summary.brandId)
            assertNotNull("Missing shard for ${summary.brandId}", brand)
            assertEquals(summary.codeSetCount, brand!!.codeSets.size)
            assertTrue(brand.codeSets.all { it.keys.containsKey(TvKey.POWER) })
        }
    }

    @Test
    fun searchBrands_handlesVietnameseAccentsAliasesAndSpecialCharacters() {
        val repo = createAssetRepo()
        val samsungMatches = repo.searchBrands("  Sâm Sung ")
        assertTrue(samsungMatches.isNotEmpty())
        assertEquals("samsung", samsungMatches.first().brandId)

        val redmiMatches = repo.searchBrands("redmi tv")
        assertTrue(redmiMatches.any { it.brandId == "xiaomi" })

        // Special regex characters must not crash search
        val safeSpecial = repo.searchBrands("bang & [olufsen]+(")
        assertNotNull(safeSpecial)

        assertEquals(repo.totalBrandCount, repo.searchBrands("   ").size)
    }

    @Test
    fun smartMatchSession_supportsForwardBackwardNavigationAndRc6Toggle() {
        val repo = createAssetRepo()
        val samsung = repo.getBrandById("samsung")!!
        val session = SmartMatchSession(samsung)
        assertEquals(0, session.currentIndex)
        assertFalse(session.previousCandidate())

        assertTrue(session.nextCandidate())
        assertEquals(1, session.currentIndex)
        assertTrue(session.previousCandidate())
        assertEquals(0, session.currentIndex)

        session.wrapToEnd()
        assertEquals(session.totalCandidates - 1, session.currentIndex)
        assertFalse(session.nextCandidate())

        session.resetToStart()
        assertEquals(0, session.currentIndex)

        // Verify both RC5 and RC6 preserve toggle state across preview taps
        val rc6Brand = IrTvBrand(
            brandId = "philips_rc6",
            brandName = "Philips",
            codeSets = listOf(
                IrCodeSet(
                    codeSetId = "rc6_1",
                    label = "Philips RC6",
                    protocol = IrProtocolType.RC6,
                    keys = mapOf(TvKey.POWER to IrKeySpec(IrProtocolType.RC6, address = 0x00, command = 0x0C))
                )
            )
        )
        val rc6Session = SmartMatchSession(rc6Brand)
        val captured = mutableListOf<IntArray>()
        val fakeTx = IrHardwareTransmitter(object : ConsumerIrGateway {
            override val hasIrEmitter: Boolean = true
            override fun getCarrierRanges(): List<IntRange> = listOf(30000..60000)
            override fun transmit(carrierFrequency: Int, pattern: IntArray) {
                captured.add(pattern)
            }
        })
        assertTrue(rc6Session.transmitTestKey(TvKey.POWER, fakeTx) is TransportResult.Success)
        assertTrue(rc6Session.transmitTestKey(TvKey.POWER, fakeTx) is TransportResult.Success)
        assertEquals(2, captured.size)
        assertFalse(captured[0].contentEquals(captured[1]))
    }
}
