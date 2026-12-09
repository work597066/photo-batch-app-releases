package com.yuanchu.modules

/**
 * 建置時勾選要不要裝各個模組。司機手機上看不到這些開關。
 * licenseEnabled = true：授權開啟（付費／試用，須驗證授權碼）。
 * licenseEnabled = false：授權關閉（免授權建置，isAllowed 一律為 true）。
 */
data class ModuleFlags @JvmOverloads constructor(
    val licenseEnabled: Boolean = false,
    val themeEnabled: Boolean = false,
    val deepLinkEnabled: Boolean = false,
) {
    companion object {
        /** 免授權建置。 */
        @JvmField
        val LICENSE_OFF: ModuleFlags = ModuleFlags(licenseEnabled = false)

        /** 授權開啟（付費／試用）。 */
        @JvmField
        val LICENSE_ON: ModuleFlags = ModuleFlags(licenseEnabled = true)
    }
}
