package me.rerere.telemetry

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

/**
 * 本地状态。刻意做成接口：JVM 单测用内存实现，Android 用 SharedPreferences。
 *
 * 里面只有假名化标识、开关、计数与已接受的配置原文——没有任何聊天/记忆内容。
 */
interface TelemetryStore {
    /**
     * 用户是否允许统计。
     *
     * 新安装默认打开：只上报随机安装标识、版本号与活跃日期这类匿名计数，不含任何内容；
     * 关于页里有开关和完整说明，关掉后立刻停止。用户显式关过的状态必须原样保留。
     */
    var enabled: Boolean

    /**
     * 用户是否已经就匿名统计做过明确选择。
     * 未选择前即使 [enabled] 默认 true 也不得自动上报，避免首次启动在弹窗出现前先发请求。
     */
    var consentDecided: Boolean

    /** 随机 UUIDv4，安装时生成。删除数据后清空，下次上报重新生成。 */
    var installId: String?

    /** 删除凭证，客户端生成并保管；服务端只留 sha256。 */
    var deleteToken: String?

    /** 最近一次成功上报的 UTC 日期（yyyy-MM-dd），用于"每天最多一次"。 */
    var lastReportedDay: String?

    /** 已接受配置的最高版本，用于拒绝回滚。 */
    var acceptedConfigVersion: Int

    /** 已接受配置的原文与签名，重启后复用，避免每次冷启动都拉配置。 */
    var acceptedConfigJson: String?
    var acceptedConfigSignature: String?

    /** 连续失败次数与下次允许尝试的时间（epoch millis）。 */
    var failureCount: Int
    var nextAttemptAt: Long
}

class InMemoryTelemetryStore(
    override var enabled: Boolean = false,
    override var consentDecided: Boolean = true,
    override var installId: String? = null,
    override var deleteToken: String? = null,
    override var lastReportedDay: String? = null,
    override var acceptedConfigVersion: Int = 0,
    override var acceptedConfigJson: String? = null,
    override var acceptedConfigSignature: String? = null,
    override var failureCount: Int = 0,
    override var nextAttemptAt: Long = 0L,
) : TelemetryStore

class SharedPreferencesTelemetryStore(context: Context) : TelemetryStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("telemetry", Context.MODE_PRIVATE)

    override var enabled: Boolean
        // 键不存在 = 从未表态（新安装）→ 默认 true，但 initialize 还要等 consentDecided。
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    override var consentDecided: Boolean
        get() = prefs.getBoolean(KEY_CONSENT_DECIDED, false)
        set(value) = prefs.edit().putBoolean(KEY_CONSENT_DECIDED, value).apply()

    override var installId: String?
        get() = prefs.getString(KEY_INSTALL_ID, null)
        set(value) = prefs.edit().putString(KEY_INSTALL_ID, value).apply()

    override var deleteToken: String?
        get() = prefs.getString(KEY_DELETE_TOKEN, null)
        set(value) = prefs.edit().putString(KEY_DELETE_TOKEN, value).apply()

    override var lastReportedDay: String?
        get() = prefs.getString(KEY_LAST_DAY, null)
        set(value) = prefs.edit().putString(KEY_LAST_DAY, value).apply()

    override var acceptedConfigVersion: Int
        get() = prefs.getInt(KEY_CONFIG_VERSION, 0)
        set(value) = prefs.edit().putInt(KEY_CONFIG_VERSION, value).apply()

    override var acceptedConfigJson: String?
        get() = prefs.getString(KEY_CONFIG_JSON, null)
        set(value) = prefs.edit().putString(KEY_CONFIG_JSON, value).apply()

    override var acceptedConfigSignature: String?
        get() = prefs.getString(KEY_CONFIG_SIGNATURE, null)
        set(value) = prefs.edit().putString(KEY_CONFIG_SIGNATURE, value).apply()

    override var failureCount: Int
        get() = prefs.getInt(KEY_FAILURES, 0)
        set(value) = prefs.edit().putInt(KEY_FAILURES, value).apply()

    override var nextAttemptAt: Long
        get() = prefs.getLong(KEY_NEXT_ATTEMPT, 0L)
        set(value) = prefs.edit().putLong(KEY_NEXT_ATTEMPT, value).apply()

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_CONSENT_DECIDED = "consent_decided"
        const val KEY_INSTALL_ID = "install_id"
        const val KEY_DELETE_TOKEN = "delete_token"
        const val KEY_LAST_DAY = "last_reported_day"
        const val KEY_CONFIG_VERSION = "config_version"
        const val KEY_CONFIG_JSON = "config_json"
        const val KEY_CONFIG_SIGNATURE = "config_signature"
        const val KEY_FAILURES = "failures"
        const val KEY_NEXT_ATTEMPT = "next_attempt_at"
    }
}

/** 身份按需生成；删除后清空，保证"删了就是删了"。 */
internal fun TelemetryStore.ensureIdentity(random: () -> UUID = { UUID.randomUUID() }): Pair<String, String> {
    val id = installId ?: random().toString().also { installId = it }
    val token = deleteToken ?: buildString {
        repeat(32) { append("0123456789abcdef"[kotlin.random.Random.nextInt(16)]) }
    }.also { deleteToken = it }
    return id to token
}

internal fun TelemetryStore.clearIdentity() {
    installId = null
    deleteToken = null
    lastReportedDay = null
}
