package com.study.zazatvremote.data

import com.study.zazatvremote.data.repository.KeyValueStore
import com.study.zazatvremote.data.repository.SavedRemoteRepository
import com.study.zazatvremote.domain.model.IrKeySpec
import com.study.zazatvremote.domain.model.IrProtocolType
import com.study.zazatvremote.domain.model.RemoteMode
import com.study.zazatvremote.domain.model.SavedTvRemote
import com.study.zazatvremote.domain.model.TvKey
import com.study.zazatvremote.domain.model.WifiTvProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedRemoteRepositoryTest {

    private class InMemoryKeyValueStore : KeyValueStore {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
    }

    @Test
    fun save_and_updateAuthToken_persistsIrAndWifiRemotes() {
        val repo = SavedRemoteRepository(InMemoryKeyValueStore())
        val irRemote = SavedTvRemote(
            id = "ir-1",
            name = "TV Phòng khách",
            brand = "LG",
            mode = RemoteMode.IR,
            irKeys = mapOf(TvKey.POWER to IrKeySpec(IrProtocolType.NEC, address = 0x04, command = 0x08))
        )
        val wifiRemote = SavedTvRemote(
            id = "wifi-1",
            name = "Samsung QLED",
            brand = "Samsung",
            mode = RemoteMode.WIFI,
            wifiHost = "192.168.1.50",
            wifiPort = 8002,
            wifiProtocol = WifiTvProtocol.SAMSUNG_TIZEN
        )
        repo.save(irRemote)
        repo.save(wifiRemote)
        repo.updateAuthToken("wifi-1", "12345678")

        assertEquals(2, repo.getAll().size)
        assertEquals(0x08, repo.getById("ir-1")?.irKeys?.get(TvKey.POWER)?.command)
        assertEquals("12345678", repo.getById("wifi-1")?.authToken)

        repo.delete("ir-1")
        assertNull(repo.getById("ir-1"))
        assertEquals(1, repo.getAll().size)
    }

    @Test
    fun legacyJsonWithoutNewIrKeySpecFields_deserializesWithSafeDefaults() {
        val store = InMemoryKeyValueStore()
        store.putString(
            "saved_tv_remotes_v1",
            """[{"id":"old-1","name":"LG Cũ","brand":"LG","mode":"IR","irKeys":{"POWER":{"protocol":"NEC","address":4,"command":8}}}]"""
        )
        val repo = SavedRemoteRepository(store)
        val powerSpec = repo.getById("old-1")!!.irKeys.getValue(TvKey.POWER)
        assertNull(powerSpec.subdevice)
        assertNull(powerSpec.bitCount)
        assertEquals(32, powerSpec.effectiveBitCount)
        assertEquals(0x2002, powerSpec.effectiveOemId)
        assertEquals(38000, powerSpec.effectiveFrequencyHz)
    }
}
