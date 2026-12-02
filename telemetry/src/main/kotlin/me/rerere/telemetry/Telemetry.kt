package me.rerere.telemetry

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 应用侧唯一入口。
 *
 * 调用点只要在 Application.onCreate 里 `Telemetry.initialize(this, BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT)`，
 * 剩下的在 IO 线程异步跑：拉配置 → 判断是否该上报 → 最多一天一次。冷启动主线程不碰网络。
 */
object Telemetry {
    @Volatile
    private var cachedStore: TelemetryStore? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun store(context: Context): TelemetryStore =
        cachedStore ?: SharedPreferencesTelemetryStore(context).also { cachedStore = it }

    fun isEnabled(context: Context): Boolean = store(context).enabled

    /** 真正允许采集/上报：只看统计开关。默认开启，关掉即停。 */
    fun isCollectionAllowed(context: Context): Boolean = store(context).enabled

    fun setEnabled(context: Context, enabled: Boolean) {
        val target = store(context)
        target.enabled = enabled
        if (enabled) {
            // 重新打开时清掉旧的退避状态，但保留已有身份，避免无谓地造一条新记录
            target.failureCount = 0
            target.nextAttemptAt = 0L
        }
    }

    /** 诊断日志上报复用同一个假名 install_id，便于和聚合数据对齐；不含任何账号信息。 */
    fun installId(context: Context): String = store(context).ensureIdentity().first

    /** 冷启动调用一次，立即返回。 */
    fun initialize(context: Context, appVersion: String, sdkMajor: Int) {
        val applicationContext = context.applicationContext
        scope.launch {
            runCatching {
                val prefs = store(applicationContext)
                // 用户关掉开关就彻底停止；默认开启时按配置与节流决定是否上报。
                if (!prefs.enabled) return@runCatching
                val transport = OkHttpTelemetryTransport()
                val updater = TelemetryConfigUpdater(prefs, transport)
                updater.refresh()
                TelemetryReporter(prefs, transport).reportIfDue(appVersion, sdkMajor)
            }
        }
    }

    /** 重新打开而且配置需要立刻校验时用；同样在后台跑。 */
    fun reportNow(context: Context, appVersion: String, sdkMajor: Int) = initialize(context, appVersion, sdkMajor)

    suspend fun deleteAll(context: Context): DeleteResult {
        val prefs = store(context)
        val transport = OkHttpTelemetryTransport()
        // 删除前先刷新一次配置：换过服务器也能删到正确的地址
        runCatching { TelemetryConfigUpdater(prefs, transport).refresh() }
        return TelemetryReporter(prefs, transport).deleteData()
    }
}
