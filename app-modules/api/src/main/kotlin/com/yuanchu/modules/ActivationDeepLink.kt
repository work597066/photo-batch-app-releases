package com.yuanchu.modules

/**
 * 一鍵開通連結佔位介面（第 1 版草案）。
 * 格式：<appCode>://activate?code=
 * 只負責解析；驗證仍由司機按「驗證」，不自動送出。
 */
data class ActivationRequest(
    val appCode: String,
    val code: String,
)

interface ActivationDeepLink {
    /** 不是開通連結時回傳 null。 */
    fun parse(uriString: String): ActivationRequest?
}

object ActivationLinks {
    const val HOST_ACTIVATE = "activate"
    const val PARAM_CODE = "code"

    @JvmStatic
    fun scheme(appCode: String): String = appCode

    @JvmStatic
    fun pattern(appCode: String): String = "$appCode://$HOST_ACTIVATE?$PARAM_CODE="
}
