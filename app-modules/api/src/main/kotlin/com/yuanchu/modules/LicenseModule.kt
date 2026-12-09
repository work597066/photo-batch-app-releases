package com.yuanchu.modules

/**
 * 授權模組固定介面（第 1 版草案）。等 tsai 確認後才凍結。
 * 碼只由試算表產生；App 只負責輸入與向伺服器驗證。
 * serverUrl 必須由各 App 的建置設定傳入，本程式庫不寫網址。
 */
data class LicenseConfig @JvmOverloads constructor(
    val appId: String,
    val serverUrl: String,
    val codePrefix: String,
    val recheckIntervalMs: Long = DEFAULT_RECHECK_INTERVAL_MS,
    val graceMs: Long = DEFAULT_GRACE_MS,
    val retryMinIntervalMs: Long = DEFAULT_RETRY_MIN_INTERVAL_MS,
    val clockSkewMs: Long = DEFAULT_CLOCK_SKEW_MS,
) {
    companion object {
        const val APP_ID_ZHUATU = "zhuatu"
        const val APP_ID_TUZHI = "tuzhi"
        const val PREFIX_ZHUATU = "ZT"
        const val PREFIX_TUZHI = "TZ"

        const val DEFAULT_RECHECK_INTERVAL_MS = 3L * 24 * 60 * 60 * 1000
        const val DEFAULT_GRACE_MS = 14L * 24 * 60 * 60 * 1000
        const val DEFAULT_RETRY_MIN_INTERVAL_MS = 6L * 60 * 60 * 1000
        const val DEFAULT_CLOCK_SKEW_MS = 60L * 60 * 1000
    }
}

interface LicenseModule {
    fun normalizeCode(raw: String?): String
    fun deviceId(): String
    fun activate(code: String, callback: LicenseCallback)
    fun status(): LicenseStatus
    fun isAllowed(): Boolean
    fun isAllowed(feature: String): Boolean
    fun refresh(force: Boolean, callback: LicenseCallback)
}

fun interface LicenseCallback {
    fun onResult(result: LicenseResult)
}

data class LicenseStatus @JvmOverloads constructor(
    val code: String,
    val state: String,
    val allowed: Boolean,
    val reason: String = REASON_NONE,
    val startsAt: Long? = null,
    val expiresAt: Long? = null,
    val daysLeft: Int? = null,
    /** 是否已通過授權碼驗證（與 isAllowed 不同：試用中 allowed 可為 true，licensed 仍為 false）。 */
    val licensed: Boolean = false,
) {
    companion object {
        const val STATE_ACTIVE = "active"
        const val STATE_TRIAL = "trial"
        const val STATE_INVALID = "invalid"
        const val STATE_DISABLED = "disabled"
        const val STATE_DEVICE_MISMATCH = "device_mismatch"
        const val STATE_UNKNOWN = "unknown"
        /** 授權模組關閉（免授權建置）。 */
        const val STATE_OFF = "off"

        const val REASON_NONE = "none"
        const val REASON_NO_CODE = "no_code"
        const val REASON_NOT_VERIFIED = "not_verified"
        const val REASON_INVALID = "invalid"
        const val REASON_DISABLED = "disabled"
        const val REASON_DEVICE_MISMATCH = "device_mismatch"
        const val REASON_GRACE_EXPIRED = "grace_expired"
        const val REASON_CLOCK = "clock"
        const val REASON_TRIAL_EXPIRED = "trial_expired"
        const val REASON_EXPIRED = "expired"
        const val REASON_NOT_STARTED = "not_started"

        const val FEATURE_SCREENSHOT = "screenshot"
        const val FEATURE_RECORDING = "recording"

        @JvmStatic
        fun allowedOff(): LicenseStatus = LicenseStatus(
            code = "",
            state = STATE_OFF,
            allowed = true,
            reason = REASON_NONE,
        )
    }
}

data class LicenseResult @JvmOverloads constructor(
    val ok: Boolean,
    val status: LicenseStatus,
    val offline: Boolean = false,
    val message: String? = null,
)
