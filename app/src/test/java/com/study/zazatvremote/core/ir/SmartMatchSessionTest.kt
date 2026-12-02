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
    fun shardedIrDatabase_containsOver200BrandsOver1500CodeSetsAndDeepMajorBrands() {
        val repo = createAssetRepo()
        val summaries = repo.getBrandSummaries()
        assertTrue("Expected >= 700 brands, got ${repo.totalBrandCount}", repo.totalBrandCount >= 700)
        assertTrue("Expected >= 2100 codeSets, got ${repo.totalCodeSetCount}", repo.totalCodeSetCount >= 2100)
        assertEquals(summaries.size, repo.totalBrandCount)

        val samsung = repo.getBrandById("samsung")!!
        val sony = repo.getBrandById("sony")!!
        val lg = repo.getBrandById("lg")!!
        val panasonic = repo.getBrandById("panasonic")!!
        val philips = repo.getBrandById("philips")!!

        assertTrue(samsung.codeSets.size >= 40)
        assertTrue(sony.codeSets.size >= 40)
        assertTrue(lg.codeSets.size >= 30)
        assertTrue(panasonic.codeSets.size >= 30)
        assertTrue(philips.codeSets.size >= 40)

        // Verify Tier-1 ordering on both Samsung and LG: first 3 candidates must have distinct (POWER, VOL_UP) waveforms,
        // and no early Tier-1 set without VOL_UP may duplicate index 0's POWER waveform ahead of full 26-key sets
        for (majorBrand in listOf(samsung, lg)) {
            val top3 = majorBrand.codeSets.take(3)
            val pvSigs = top3.map { cs ->
                val p = cs.keys[TvKey.POWER]
                val v = cs.keys[TvKey.VOL_UP]
                listOf(p?.protocol, p?.address, p?.subdevice, p?.command, v?.command, p?.rawPattern, p?.prontoHex)
            }.toSet()
            assertEquals("First 3 ${majorBrand.brandName} sets must have distinct Power/Vol waveforms", 3, pvSigs.size)

            val firstFullTier2Idx = majorBrand.codeSets.indexOfFirst { it.keys.size == 26 && it != majorBrand.codeSets.first() }
            if (firstFullTier2Idx > 1) {
                val p0 = majorBrand.codeSets.first().keys[TvKey.POWER]
                val beforeTier2 = majorBrand.codeSets.subList(1, firstFullTier2Idx)
                assertTrue(
                    "No VOL_UP-less subset duplicating p0 POWER should precede 26-key sets in ${majorBrand.brandName}",
                    beforeTier2.none { TvKey.VOL_UP !in it.keys && it.keys[TvKey.POWER] == p0 }
                )
            }
        }

        // Verify RC5X extended commands (command >= 64 -> s2 = 0) exist in compiled database
        val hasRc5x = philips.codeSets.any { cs ->
            cs.keys.values.any { it.protocol == IrProtocolType.RC5 && it.command >= 64 }
        } || summaries.any { s ->
            repo.getBrandById(s.brandId)!!.codeSets.any { cs ->
                cs.keys.values.any { it.protocol == IrProtocolType.RC5 && it.command >= 64 }
            }
        }
        assertTrue("Expected RC5X (command >= 64) keys in compiled database", hasRc5x)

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

    @Test
    fun compiledDatabase_excludesLegacyAssetNonTvDevicesBitReversedRcaAndCollidingKeys() {
        val irDir = resolveIrAssetsDir()
        assertFalse("Legacy ir_tv_brands.json must be removed", File(irDir.parentFile, "ir_tv_brands.json").exists())

        val repo = createAssetRepo()
        val brandIds = repo.getBrandSummaries().map { it.brandId }.toSet()
        for (nonTv in listOf("canalsat", "azbox", "starsat", "yamaha", "bose", "streamzap")) {
            assertFalse("Non-TV brand $nonTv leaked into TV index", nonTv in brandIds)
        }

        val sonyLabels = repo.getBrandById("sony")!!.codeSets.map { it.label.lowercase() }
        assertFalse(sonyLabels.any { "dvd" in it || "vcr" in it })

        // TCL RCA code sets must use standard MSB-first command 0x2A for POWER, never Flipper bit-reversed 0x54
        val tclRcaSets = repo.getBrandById("tcl")!!.codeSets.filter { it.protocol == IrProtocolType.RCA }
        assertTrue(tclRcaSets.isNotEmpty())
        assertTrue(tclRcaSets.none { it.keys[TvKey.POWER]?.command == 0x54 })

        // Regional chassis tables must not collide MUTE with DPAD_LEFT or MENU with NUM_9
        for (bid in listOf("casper", "asanzo", "aqua", "darling")) {
            for (cs in repo.getBrandById(bid)!!.codeSets) {
                val muteCmd = cs.keys[TvKey.MUTE]?.command
                val leftCmd = cs.keys[TvKey.DPAD_LEFT]?.command
                if (muteCmd != null && leftCmd != null) {
                    assertFalse("Collision MUTE==DPAD_LEFT in ${cs.codeSetId}", muteCmd == leftCmd)
                }
                val menuCmd = cs.keys[TvKey.MENU]?.command
                val num9Cmd = cs.keys[TvKey.NUM_9]?.command
                if (menuCmd != null && num9Cmd != null) {
                    assertFalse("Collision MENU==NUM_9 in ${cs.codeSetId}", menuCmd == num9Cmd)
                }
            }
        }
    }

    @Test
    fun smartMatchSession_jumpToAndSearchCandidates_handlesBoundsAndModelCodes() {
        val customBrand = IrTvBrand(
            brandId = "samsung",
            brandName = "Samsung",
            codeSets = listOf(
                IrCodeSet("s1", "Samsung Smart TV (Samsung32)", IrProtocolType.SAMSUNG32, mapOf(TvKey.POWER to IrKeySpec(IrProtocolType.SAMSUNG32, 7, command = 2))),
                IrCodeSet("s2", "Samsung BN59-01175N UHD (SAMSUNG32)", IrProtocolType.SAMSUNG32, mapOf(TvKey.POWER to IrKeySpec(IrProtocolType.SAMSUNG32, 7, command = 2))),
                IrCodeSet("s3", "Samsung AA59-00582A Plasma (NECX)", IrProtocolType.NECX, mapOf(TvKey.POWER to IrKeySpec(IrProtocolType.NECX, 7, subdevice = 7, command = 2)))
            )
        )
        val session = SmartMatchSession(customBrand)
        assertFalse(session.jumpTo(-1))
        assertFalse(session.jumpTo(3))
        assertEquals(0, session.currentIndex)

        assertTrue(session.jumpTo(2))
        assertEquals(2, session.currentIndex)

        // Match stripped alphanumeric model queries ("bn59 01175" -> "BN59-01175N")
        val hits = session.searchCandidates("  bn59 01175 ")
        assertEquals(1, hits.size)
        assertEquals(1, hits.first().index)
        assertEquals("s2", hits.first().codeSet.codeSetId)

        assertEquals(3, session.searchCandidates("").size)
    }

    @Test
    fun all15FeaturedBrandsFromHub_existWithRichDeduplicatedIrCodeSets() {
        val repo = createAssetRepo()
        val requiredMinCounts = mapOf(
            "android" to 4,
            "google_tv" to 4,
            "fire_tv" to 3,
            "roku" to 5,
            "samsung" to 40,
            "tcl" to 15,
            "haier" to 8,
            "lg" to 30,
            "sony" to 40,
            "sharp" to 20,
            "panasonic" to 30,
            "philips" to 40,
            "vizio" to 10,
            "toshiba" to 30,
            "acer" to 4
        )
        for ((brandId, minSets) in requiredMinCounts) {
            val brand = repo.getBrandById(brandId)
            assertNotNull("Expected featured brand '$brandId' in IR database", brand)
            assertTrue(
                "Expected '$brandId' >= $minSets codeSets, got ${brand!!.codeSets.size}",
                brand.codeSets.size >= minSets
            )
        }
    }

    @Test
    fun tclAndXiaomiDeepExpansion_containsNativeXiaomi20BitTclRca38AndOver30TclOver12XiaomiSets() {
        val repo = createAssetRepo()
        val tcl = repo.getBrandById("tcl")!!
        val xiaomi = repo.getBrandById("xiaomi")!!

        assertTrue("Expected TCL >= 30 codeSets, got ${tcl.codeSets.size}", tcl.codeSets.size >= 30)
        assertTrue("Expected Xiaomi >= 12 codeSets, got ${xiaomi.codeSets.size}", xiaomi.codeSets.size >= 12)

        // TCL must include both 38kHz RCA_38 (modern Google/Android TV RC802V/RC902V) and 56kHz RCA + NEC/NEC_EXT/SAMSUNG32
        val tclProtos = tcl.codeSets.map { it.protocol }.toSet()
        assertTrue(IrProtocolType.RCA_38 in tclProtos)
        assertTrue(IrProtocolType.RCA in tclProtos)
        assertTrue(IrProtocolType.NEC in tclProtos)
        assertTrue(IrProtocolType.NEC_EXT in tclProtos)
        assertTrue(IrProtocolType.SAMSUNG32 in tclProtos)

        // Xiaomi must include native 26-key XIAOMI 20-bit protocol + NEC/NEC_EXT/NECX/RCA_38
        val xmNative26 = xiaomi.codeSets.firstOrNull { it.protocol == IrProtocolType.XIAOMI && it.keys.size == 26 }
        assertNotNull("Expected full 26-key native XIAOMI 20-bit codeSet", xmNative26)
        assertEquals(0x3C, xmNative26!!.keys[TvKey.POWER]?.address)
        assertEquals(0xCC, xmNative26.keys[TvKey.POWER]?.command)
        assertEquals(0x86, xmNative26.keys[TvKey.VOL_UP]?.address)
        assertEquals(0x0E, xmNative26.keys[TvKey.VOL_UP]?.command)
    }
}
