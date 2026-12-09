package com.yuanchu.modules

/**
 * 外觀／品牌佔位介面（第 1 版草案，尚未使用）。
 * 欄位尚未定案：tsai 正在與設計確認「主畫面主題」與「色系」是否為同一件事。
 * 請勿依這份欄位實作換色。等確認後才凍結。
 */
data class BrandColors @JvmOverloads constructor(
    val brand: Int,
    val brandDark: Int = brand,
    val page: Int = -0x1,          // #FFFFFFFF
    val text: Int = -0x1000000,    // #FF000000
)

/** 主畫面品牌廣告欄位。enabled = false 表示本版不顯示。 */
data class BrandAdSlot @JvmOverloads constructor(
    val enabled: Boolean = false,
    val caption: String = "",
)

data class BrandConfig @JvmOverloads constructor(
    val brandName: String,
    val colors: BrandColors,
    val logoResName: String = "",
    val homeAdSlot: BrandAdSlot = BrandAdSlot(),
)

interface BrandModule {
    fun brand(): BrandConfig
}
