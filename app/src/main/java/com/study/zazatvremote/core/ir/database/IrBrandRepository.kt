package com.study.zazatvremote.core.ir.database

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class IrBrandRepository(
    private val indexProvider: () -> String,
    private val brandShardProvider: (String) -> String?
) {

    constructor(context: Context) : this(
        indexProvider = {
            context.applicationContext.assets.open(INDEX_ASSET_PATH).bufferedReader().use { it.readText() }
        },
        brandShardProvider = { brandId ->
            kotlin.runCatching {
                context.applicationContext.assets.open("$BRANDS_ASSET_DIR/$brandId.json")
                    .bufferedReader()
                    .use { it.readText() }
            }.getOrNull()
        }
    )

    private val gson = Gson()
    private val summaryListType = object : TypeToken<List<IrTvBrandSummary>>() {}.type
    private val shardCache = ConcurrentHashMap<String, IrTvBrand>()

    private val cachedSummaries: List<IrTvBrandSummary> by lazy {
        val raw = gson.fromJson<List<IrTvBrandSummary>>(indexProvider(), summaryListType).orEmpty()
        raw.sortedWith(compareBy<IrTvBrandSummary> { it.popularRank }.thenBy { it.brandName.lowercase(Locale.ROOT) })
    }

    val totalBrandCount: Int
        get() = cachedSummaries.size

    val totalCodeSetCount: Int
        get() = cachedSummaries.sumOf { it.codeSetCount }

    fun getBrandSummaries(): List<IrTvBrandSummary> = cachedSummaries

    fun getPopularBrands(limit: Int = 10): List<IrTvBrandSummary> =
        cachedSummaries.filter { it.popularRank < 999 }.take(limit)

    fun searchBrands(query: String): List<IrTvBrandSummary> {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return cachedSummaries
        val compactQuery = normQuery.replace(" ", "")

        return cachedSummaries
            .mapNotNull { item ->
                val normName = normalizeForSearch(item.brandName)
                val compactName = normName.replace(" ", "")
                val normAliases = item.aliases.orEmpty().map { normalizeForSearch(it) }
                val score = when {
                    normName == normQuery || compactName == compactQuery -> 0
                    normName.startsWith(normQuery) || compactName.startsWith(compactQuery) -> 1
                    normAliases.any { it == normQuery || it.replace(" ", "") == compactQuery } -> 2
                    normAliases.any { it.startsWith(normQuery) || it.contains(normQuery) } -> 3
                    normName.contains(normQuery) || (compactQuery.isNotEmpty() && compactName.contains(compactQuery)) -> 4
                    else -> null
                }
                score?.let { it to item }
            }
            .sortedWith(
                compareBy<Pair<Int, IrTvBrandSummary>> { it.first }
                    .thenBy { it.second.popularRank }
                    .thenBy { it.second.brandName.lowercase(Locale.ROOT) }
            )
            .map { it.second }
    }

    fun getBrandById(id: String): IrTvBrand? {
        val cleanId = id.trim().lowercase(Locale.ROOT)
        if (cleanId.isEmpty()) return null
        shardCache[cleanId]?.let { return it }
        val json = brandShardProvider(cleanId) ?: return null
        val parsed = runCatching { gson.fromJson(json, IrTvBrand::class.java) }.getOrNull() ?: return null
        shardCache[cleanId] = parsed
        return parsed
    }

    fun getBrands(): List<IrTvBrand> =
        cachedSummaries.mapNotNull { getBrandById(it.brandId) }

    companion object {
        private const val INDEX_ASSET_PATH = "ir/tv_brands_index.json"
        private const val BRANDS_ASSET_DIR = "ir/brands"
        private val DIACRITICS_REGEX = "\\p{InCombiningDiacriticalMarks}+".toRegex()

        internal fun normalizeForSearch(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            val decomposed = Normalizer.normalize(trimmed, Normalizer.Form.NFD)
            return DIACRITICS_REGEX.replace(decomposed, "")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .lowercase(Locale.ROOT)
                .replace("\\s+".toRegex(), " ")
        }
    }
}
