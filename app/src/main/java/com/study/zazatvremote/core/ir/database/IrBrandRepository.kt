package com.study.zazatvremote.core.ir.database

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class IrBrandRepository(private val jsonProvider: () -> String) {

    constructor(context: Context) : this({
        context.applicationContext.assets.open(ASSET_FILE_NAME).bufferedReader().use { it.readText() }
    })

    private val gson = Gson()
    private val listType = object : TypeToken<List<IrTvBrand>>() {}.type

    private val cachedBrands: List<IrTvBrand> by lazy {
        gson.fromJson<List<IrTvBrand>>(jsonProvider(), listType) ?: emptyList()
    }

    fun getBrands(): List<IrTvBrand> = cachedBrands

    fun getBrandById(id: String): IrTvBrand? =
        cachedBrands.firstOrNull { it.brandId.equals(id, ignoreCase = true) }

    companion object {
        private const val ASSET_FILE_NAME = "ir_tv_brands.json"
    }
}
