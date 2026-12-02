package com.study.zazatvremote.data.repository

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.study.zazatvremote.domain.model.SavedTvRemote

interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

class SharedPrefsKeyValueStore(context: Context) : KeyValueStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    companion object {
        private const val PREFS_NAME = "zaza_tv_remotes_prefs"
    }
}

class SavedRemoteRepository(private val store: KeyValueStore) {

    constructor(context: Context) : this(SharedPrefsKeyValueStore(context))

    private val gson = Gson()
    private val listType = object : TypeToken<List<SavedTvRemote>>() {}.type

    @Synchronized
    fun getAll(): List<SavedTvRemote> {
        val raw = store.getString(KEY_REMOTES) ?: return emptyList()
        return runCatching {
            val parsed = gson.fromJson<List<SavedTvRemote?>>(raw, listType) ?: emptyList()
            parsed.mapNotNull { item -> normalizeDeserializedRemote(item) }
        }.getOrDefault(emptyList())
    }

    @Suppress("SENSELESS_COMPARISON")
    private fun normalizeDeserializedRemote(item: SavedTvRemote?): SavedTvRemote? {
        if (item == null || item.id == null || item.mode == null) return null
        val safeName = if (item.name == null) "Smart TV" else item.name
        val safeBrand = if (item.brand == null) "TV" else item.brand
        val safeIrKeys = if (item.irKeys == null) emptyMap() else item.irKeys
        return item.copy(name = safeName, brand = safeBrand, irKeys = safeIrKeys)
    }

    @Synchronized
    fun getById(id: String): SavedTvRemote? = getAll().firstOrNull { it.id == id }

    @Synchronized
    fun save(remote: SavedTvRemote) {
        val current = getAll().toMutableList()
        val index = current.indexOfFirst { it.id == remote.id }
        if (index >= 0) {
            current[index] = remote
        } else {
            current.add(remote)
        }
        persist(current)
    }

    @Synchronized
    fun updateAuthToken(id: String, token: String) {
        val existing = getById(id) ?: return
        save(existing.copy(authToken = token))
    }

    @Synchronized
    fun delete(id: String) {
        val filtered = getAll().filterNot { it.id == id }
        persist(filtered)
    }

    private fun persist(remotes: List<SavedTvRemote>) {
        store.putString(KEY_REMOTES, gson.toJson(remotes, listType))
    }

    companion object {
        private const val KEY_REMOTES = "saved_tv_remotes_v1"
    }
}
