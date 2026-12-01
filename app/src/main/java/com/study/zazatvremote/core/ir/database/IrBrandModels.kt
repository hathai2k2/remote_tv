package com.study.zazatvremote.core.ir.database

import com.study.zazatvremote.domain.model.IrKeySpec
import com.study.zazatvremote.domain.model.IrProtocolType
import com.study.zazatvremote.domain.model.TvKey

data class IrCodeSet(
    val codeSetId: String,
    val label: String,
    val protocol: IrProtocolType,
    val keys: Map<TvKey, IrKeySpec>
)

data class IrTvBrand(
    val brandId: String,
    val brandName: String,
    val codeSets: List<IrCodeSet>
)

data class IrTvBrandSummary(
    val brandId: String,
    val brandName: String,
    val aliases: List<String> = emptyList(),
    val codeSetCount: Int,
    val popularRank: Int = 999
)
