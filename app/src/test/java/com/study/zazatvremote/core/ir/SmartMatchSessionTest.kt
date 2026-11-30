package com.study.zazatvremote.core.ir

import com.study.zazatvremote.core.ir.database.IrBrandRepository
import com.study.zazatvremote.core.ir.database.SmartMatchSession
import com.study.zazatvremote.domain.model.TvKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SmartMatchSessionTest {

    private fun loadAssetsJson(): String {
        val f1 = File("src/main/assets/ir_tv_brands.json")
        if (f1.exists()) return f1.readText()
        return File("app/src/main/assets/ir_tv_brands.json").readText()
    }

    @Test
    fun irBrandRepository_loadsAllTenMajorBrandsAndAllTwentySixKeys() {
        val repo = IrBrandRepository { loadAssetsJson() }
        val brands = repo.getBrands()
        assertTrue(brands.size >= 10)
        brands.forEach { brand ->
            assertTrue(brand.codeSets.isNotEmpty())
            brand.codeSets.forEach { set ->
                assertEquals("Brand ${brand.brandName} set ${set.codeSetId} must define all 26 keys", 26, set.keys.size)
                assertTrue(set.keys.containsKey(TvKey.POWER))
                assertTrue(set.keys.containsKey(TvKey.VOL_UP))
                assertTrue(set.keys.containsKey(TvKey.MUTE))
            }
        }
    }

    @Test
    fun smartMatchSession_advancesCandidatesStopsAtEndAndBuildsSavedRemote() {
        val samsung = IrBrandRepository { loadAssetsJson() }
            .getBrands()
            .first { it.brandName.equals("Samsung", ignoreCase = true) }
        val session = SmartMatchSession(samsung)
        assertEquals(0, session.currentIndex)
        assertTrue(session.totalCandidates >= 2)
        assertTrue(session.markCurrentRejected())
        assertEquals(1, session.currentIndex)

        while (session.currentIndex < session.totalCandidates - 1) {
            assertTrue(session.markCurrentRejected())
        }
        assertFalse(session.markCurrentRejected())

        val saved = session.buildSavedRemote("Samsung Phòng ngủ")
        assertEquals("Samsung Phòng ngủ", saved.name)
        assertEquals("Samsung", saved.brand)
        assertTrue(saved.irKeys.containsKey(TvKey.POWER))
    }
}
