package me.rerere.rikkahub.utils

import androidx.core.content.edit
import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Debug
import me.rerere.rikkahub.startup.WarmStartTiming
import android.os.StatFs
import android.os.SystemClock
import android.view.Display
import android.view.WindowManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.startup.FirstContentDrawTiming
import me.rerere.telemetry.Telemetry
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * 诊断日志：把设备与性能指标打包上报，供真机基线使用。
 *
 * 只收技术数据——机型、系统版本、ABI、核心数、内存、存储、首帧耗时、进程运行时长；
 * 不收聊天内容、不收账号、不收文件、不读剪贴板。默认开启，开发者选项里可随时关闭或手动上传。
 */
object Diagnostics {
    private const val PREFS = "diagnostics"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LAST_DAY = "last_upload_day"
    private const val KEY_LAST_RESULT = "last_result"
    private const val KEY_LAST_AT = "last_upload_at"
    // 「上次尝试」与「上次成功」分开记：两者合成一个键时，一次失败会把上一次的成功时间
    // 覆盖掉，用户只看到「上次上传 失败」，无法判断上一次真正落库是什么时候（RM-821）。
    private const val KEY_LAST_OK_AT = "last_success_at"
    private const val KEY_SAMPLES = "startup_samples"
    private const val KEY_PENDING_CRASH_PREFIX = "pending_crash_"
    private const val MAX_SAMPLES = 10
    private const val MAX_PENDING_CRASHES = 50L

    private const val ENDPOINT = "https://8.133.167.195/telemetry/v1/diagnostics"
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val firstContentDrawTiming = FirstContentDrawTiming()
    private var automaticCall: Call? = null

    @Volatile
    private var settingsRevision = 0L

    /**
     * #638：崩溃不能在上传里被算到，因为进程马上就结束了。这里只把**固定分类码**写进
     * commit 的 prefs，下次启动随第一批诊断补报 `crash_count` 与错误码，然后清空。
     *
     * 只写枚举码与次数：不写堆栈、线程名、异常 message、文件路径或任何正文。
     */
    fun recordPendingCrash(context: Context, code: DiagnosticsMetrics.ErrorCode) {
        // 用户关掉诊断或关掉匿名统计后都不再落任何新数据：连本机的崩溃计数也不写，
        // 否则关闭期间攒下的计数会在重新打开时被当成「刚发生」上传。
        if (!shouldRecordCrash(isEnabled(context), Telemetry.isCollectionAllowed(context))) return
        val store = prefs(context)
        val key = pendingCrashKey(code)
        val next = (store.getLong(key, 0L) + 1L).coerceAtMost(MAX_PENDING_CRASHES)
        store.edit(commit = true) { putLong(key, next) }
    }

    private fun drainPendingCrashes(context: Context) {
        val store = prefs(context)
        var dirty = false
        for (code in DiagnosticsMetrics.ErrorCode.entries) {
            val key = pendingCrashKey(code)
            val count = store.getLong(key, 0L)
            if (count <= 0L) continue
            dirty = true
            DiagnosticsMetrics.recordError(code, count)
            if (code in CRASH_COUNTED_CODES) {
                DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.CRASH_COUNT, count)
            }
        }
        if (dirty) clearPendingCrashes(store)
    }

    /** 关闭诊断时连本地待补报的崩溃计数一起删，兑现「关闭即清」。 */
    private fun clearPendingCrashes(store: SharedPreferences) {
        store.edit {
            for (code in DiagnosticsMetrics.ErrorCode.entries) {
                remove(pendingCrashKey(code))
            }
        }
    }

    private val CRASH_COUNTED_CODES = setOf(
        DiagnosticsMetrics.ErrorCode.CRASH_JAVA,
        DiagnosticsMetrics.ErrorCode.CRASH_NATIVE,
        DiagnosticsMetrics.ErrorCode.OOM,
        DiagnosticsMetrics.ErrorCode.ANR,
    )

    private fun pendingCrashKey(code: DiagnosticsMetrics.ErrorCode) =
        KEY_PENDING_CRASH_PREFIX + code.wire

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 「删除已上报的统计数据」时由 app 层调用：连本地待补报的崩溃计数一起清，
     * 兑现「删除即清」。telemetry 模块看不到 diagnostics prefs，只能由这一侧提供入口。
     */
    internal fun clearPendingCrashes(context: Context) = clearPendingCrashes(prefs(context))

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean) {
        settingsRevision++
        prefs(context).edit { putBoolean(KEY_ENABLED, enabled) }
        refreshCollection(context)
    }

    @Synchronized
    fun setStatisticsEnabled(context: Context, enabled: Boolean) {
        settingsRevision++
        Telemetry.setEnabled(context, enabled)
        refreshCollection(context)
    }

    @Synchronized
    private fun refreshCollection(context: Context): Boolean {
        val enabled = isEnabled(context) && Telemetry.isCollectionAllowed(context)
        DiagnosticsMetrics.setCollectionEnabled(enabled)
        if (!enabled) {
            automaticCall?.cancel()
            prefs(context).edit { remove(KEY_SAMPLES) }
            clearPendingCrashes(prefs(context))
        }
        return enabled
    }

    fun markApplicationStart(uptimeMillis: Long) = firstContentDrawTiming.markApplicationStart(uptimeMillis)

    /**
     * #638 `STARTUP_WARM_MS`：进程已画过首屏时，Activity 重建到首帧可见的耗时。
     *
     * @return true 表示这次启动会单独产出一次热启动采样，调用方要在首帧回调里调 [recordWarmFrame]
     */
    fun beginWarmStart(uptimeMillis: Long): Boolean = warmStartTiming.beginWarmStart(uptimeMillis)

    fun recordWarmFrame(drawnAtUptimeMillis: Long) {
        val context = appContext ?: return
        val cost = warmStartTiming.takeSample(drawnAtUptimeMillis) ?: return
        val revision = settingsRevision
        scope.launch {
            if (revision != settingsRevision || !refreshCollection(context)) return@launch
            DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.STARTUP_WARM_MS, cost)
        }
    }

    fun isAwaitingFirstContentDraw(): Boolean = firstContentDrawTiming.isAwaitingDraw()

    /**
     * Measures Application.onCreate entry to the first route content draw on the uptime clock.
     * Store on IO after the draw; retain the existing collection eligibility check.
     */
    fun recordFirstFrame(drawnAtUptimeMillis: Long) {
        val context = appContext ?: return
        val revision = settingsRevision
        val cost = firstContentDrawTiming.takeSample(drawnAtUptimeMillis) ?: return
        scope.launch { recordStartupSample(context, cost, revision) }
    }

    @Synchronized
    private fun recordStartupSample(context: Context, cost: Long, revision: Long) {
        if (revision != settingsRevision || !refreshCollection(context)) return
        DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.STARTUP_FIRST_FRAME_MS, cost)
        DiagnosticsMetrics.record(DiagnosticsMetrics.MetricId.STARTUP_COLD_MS, cost)
        // 冷启动采样落地后，后续 Activity 重建才算热启动。
        warmStartTiming.markProcessDrewContent()
        val store = prefs(context)
        val samples = (store.getString(KEY_SAMPLES, "").orEmpty())
            .split(',')
            .mapNotNull { it.trim().toLongOrNull() }
            .takeLast(MAX_SAMPLES - 1) + cost
        store.edit { putString(KEY_SAMPLES, samples.joinToString(",")) }
    }

    private val warmStartTiming = WarmStartTiming()

    @Volatile
    private var appContext: Context? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    /** 冷启动后调用，一天最多自动上传一次；失败不重试，不打扰使用。 */
    fun uploadIfDue(context: Context, appVersion: String, versionCode: Int, sdk: Int) {
        // #817：技术诊断同样只允许正式构建自动上报，debug/仪器测试跑出来的包一律不发。
        if (!BuildConfig.TELEMETRY_ALLOWED) return
        val app = context.applicationContext
        attach(app)
        if (!refreshCollection(app)) return
        val store = prefs(app)
        val day = utcDay()
        // 诊断开关和匿名统计主开关任一关闭都不自动上传；关闭后不再产生后台请求。
        if (!shouldAutoUpload(
                enabled = isEnabled(app),
                statisticsEnabled = Telemetry.isCollectionAllowed(app),
                lastUploadDay = store.getString(KEY_LAST_DAY, null),
                today = day,
            )
        ) return
        scope.launch {
            runCatching { send(app, appVersion, versionCode, sdk, automatic = true) }
                .onSuccess { store.edit { putString(KEY_LAST_DAY, day) } }
        }
    }

    /**
     * 手动上传：忽略每日节流，但必须由当前用户操作显式确认。
     * 统计关闭后仍允许手动上传，只是绝不能在后台静默发生；未完成隐私选择时直接拒绝。
     */
    suspend fun uploadNow(
        context: Context,
        appVersion: String,
        versionCode: Int,
        sdk: Int,
        explicitlyConfirmed: Boolean = false,
    ): String {
        if (!canUploadManually(explicitlyConfirmed, Telemetry.isCollectionAllowed(context))) {
            return if (!explicitlyConfirmed) "需要明确确认后才能上传诊断日志"
            else "请先在开发者选项打开匿名统计"
        }
        return withContext(Dispatchers.IO) {
            attach(context)
            runCatching { send(context.applicationContext, appVersion, versionCode, sdk) }
                .getOrElse { "上传失败：${it.message ?: "网络不可用"}" }
        }
    }

    /** 开发者页展示用：上次尝试 / 上次成功 / 已有首帧采样数，三件事分开说。 */
    /** 上次成功上传的短时间戳；从未成功返回 null。用于开发者选项的一行摘要。 */
    fun lastSuccessStamp(context: Context): String? {
        val at = prefs(context).getLong(KEY_LAST_OK_AT, 0L)
        return if (at > 0L) formatStamp(at) else null
    }

    /** 上次尝试的时间戳（无论成功失败），用于详情弹窗。 */
    fun lastAttemptStamp(context: Context): String? {
        val at = prefs(context).getLong(KEY_LAST_AT, 0L)
        return if (at > 0L) formatStamp(at) else null
    }

    fun summary(context: Context): String {
        val store = prefs(context)
        val lastAt = store.getLong(KEY_LAST_AT, 0L)
        val lastOkAt = store.getLong(KEY_LAST_OK_AT, 0L)
        val samples = store.getString(KEY_SAMPLES, "").orEmpty()
            .split(',')
            .count { it.trim().toLongOrNull() != null }
        val attempt = if (lastAt > 0L) {
            val time = formatStamp(lastAt)
            "上次尝试 $time · ${store.getString(KEY_LAST_RESULT, "成功").orEmpty()}"
        } else {
            "还没有上传过"
        }
        val success = if (lastOkAt > 0L) "上次成功 ${formatStamp(lastOkAt)}" else "还没有成功过"
        return "$attempt · $success · 待上报 $samples 次首帧采样"
    }

    private fun formatStamp(millis: Long): String {
        // 当天只显示时分（例如 10:49），跨天补月日，避免「上次成功」看起来像今天
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = millis }
        val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
        val pattern = if (sameDay) "HH:mm" else "MM-dd HH:mm"
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
    }

    /** 安全模式里手动上传崩溃栈：和诊断日志同一条通道，payload 多一个 crash 字段。 */
    suspend fun uploadCrash(
        context: Context,
        stackTrace: String,
        appVersion: String,
        versionCode: Int,
        sdk: Int,
        explicitlyConfirmed: Boolean = true,
    ): String = withContext(Dispatchers.IO) {
        // 与 uploadNow 同一道门禁：安全模式点按钮算显式确认，但匿名统计主开关关掉后
        // 仍然不允许上传——否则「关掉即停」只是后台停了，手动入口还在漏版本/ABI/崩溃指纹。
        if (!canUploadManually(explicitlyConfirmed, Telemetry.isCollectionAllowed(context))) {
            return@withContext if (!explicitlyConfirmed) "需要明确确认后才能上传诊断日志"
            else "请先在开发者选项打开匿名统计"
        }
        runCatching {
            // #638 隐私红线：原始堆栈是自由文本，可能夹带路径/内容，一律不上传。
            // 只留应用内部符号归一化后的指纹 + 固定分类码，足以做聚合去重与排行。
            sendPayload(context.applicationContext) {
                buildPayload(context.applicationContext, appVersion, versionCode, sdk)
                    .put("crash", crashFingerprint(stackTrace))
                    .put("crash_code", classifyCrash(stackTrace).wire)
            }
        }.getOrElse { "上传失败：${it.message ?: "网络不可用"}" }
    }

    /**
     * 同一时刻只允许一个上传在飞：手动上传与自动上传撞在一起时，两边都会取走同一批数据，
     * 服务端按批次累加就直接翻倍。Mutex 把「取走 → 发送 → 提交/回滚」整段串起来。
     */
    private val uploadMutex = Mutex()

    private suspend fun send(context: Context, appVersion: String, versionCode: Int, sdk: Int, automatic: Boolean = false): String =
        uploadMutex.withLock {
            if (automatic) check(refreshCollection(context) && automaticCall == null)
            val payload = buildPayload(context, appVersion, versionCode, sdk)
            val call = synchronized(this) {
                newUploadCall(payload).also { if (automatic) automaticCall = it }
            }
            try {
                readUploadResult(context, call)
            } finally {
                if (automatic) synchronized(this) { automaticCall = null }
            }
        }

    /** 在持锁期间构造并发送：崩溃上报也要走同一条串行通道，避免与普通上传同时取走数据。 */
    private suspend fun sendPayload(context: Context, build: () -> JSONObject): String =
        uploadMutex.withLock { readUploadResult(context, newUploadCall(build())) }

    private fun newUploadCall(payloadJson: JSONObject): Call {
        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(ENDPOINT)
            .post(payloadJson.toString().toRequestBody(JSON_TYPE))
            .header("Accept", "application/json")
            .build()
        return client.newCall(request)
    }

    private fun readUploadResult(context: Context, call: Call): String =
        call.execute().use { response ->
            val store = prefs(context)
            val ok = response.code in 200..299
            val text = when {
                ok -> "成功"
                response.code == 400 -> "失败：服务端不接受这份报告，已保留本地崩溃信息，可复制后反馈（400）"
                response.code == 413 -> "失败：数据过大"
                response.code == 429 -> "失败：请求过频，请稍后再试"
                response.code in 500..599 -> "失败：服务端暂时不可用，请稍后重试（${response.code}）"
                else -> "失败：HTTP ${response.code}"
            }
            store.edit {
                putLong(KEY_LAST_AT, System.currentTimeMillis())
                putString(KEY_LAST_RESULT, text)
                if (ok) putLong(KEY_LAST_OK_AT, System.currentTimeMillis())
            }
            if (!ok) {
                // 失败把这一批原样并回聚合器：上传期间新产生的采样不受影响，下次一起带。
                DiagnosticsMetrics.rollbackDrain()
                throw IllegalStateException(text.removePrefix("失败："))
            }
            // 成功只提交「这次真正发出去的那批」，上传期间新攒的采样留在聚合器里等下一批，
            // 不会被一起清掉（旧实现是 clear()，那段窗口里的采样直接丢）。
            DiagnosticsMetrics.commitDrain()
            store.edit { remove(KEY_SAMPLES) }
            "诊断日志已上传"
        }

    /**
     * #638：诊断负载只允许“版本 + SDK + ABI + 性能档位 + 固定指标/错误码”。
     * 机型、语言、时区、屏幕、存储、install_id 全部移除——这些组合起来足以形成设备指纹。
     */
    private fun buildPayload(context: Context, appVersion: String, versionCode: Int, sdk: Int): JSONObject {
        // 崩溃补报必须先进入聚合器，否则这一批永远带不上。
        drainPendingCrashes(context)
        return DiagnosticsMetrics.drain(
            appVersion = appVersion,
            sdkMajor = sdk,
            abi = DiagnosticsMetrics.primaryAbi(),
            deviceTier = DiagnosticsMetrics.deviceTier(context),
        )
    }

    private const val MB = 1024L * 1024L

    private fun utcDay(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date())
}


/**
 * 崩溃指纹：只保留 `类名.方法名` 的顶层帧，去掉行号、文件路径与异常文本后取 sha256 前 16 位。
 * 同一缺陷在不同设备/目录下得到同一指纹，可以直接做排行；无法反推用户内容。
 */
/**
 * #638：崩溃码只区分「内存耗尽」与其它 Java 崩溃。
 *
 * 不做 native/ANR 细分：应用层拿不到可靠的 native 崩溃回调，靠堆栈文本猜
 * `CRASH_NATIVE` 会把普通异常误分类；宁可比服务端少一个维度，也不要假精度。
 */
internal fun pendingCrashCode(error: Throwable): DiagnosticsMetrics.ErrorCode =
    if (error is OutOfMemoryError) DiagnosticsMetrics.ErrorCode.OOM
    else DiagnosticsMetrics.ErrorCode.CRASH_JAVA

internal fun crashFingerprint(stackTrace: String): String {
    val frames = stackTrace.lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("at ") }
        .take(8)
        .map { line ->
            line.removePrefix("at ")
                .substringBefore("(")
                .replace(Regex("\\$[^.]*"), "") // 去掉匿名类后缀
                .trim()
        }
        .filter { it.isNotBlank() && !it.startsWith("java.") && !it.startsWith("android.") }
        .take(5)
        .joinToString("|")
    if (frames.isBlank()) return "none"
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest(frames.toByteArray(Charsets.UTF_8))
    return digest.take(8).joinToString("") { "%02x".format(it) }
}

/** 崩溃只做固定分类，不保留任何异常原文。 */
internal fun classifyCrash(stackTrace: String): DiagnosticsMetrics.ErrorCode = when {
    stackTrace.contains("OutOfMemoryError") -> DiagnosticsMetrics.ErrorCode.OOM
    stackTrace.contains("ANR in ") || stackTrace.contains("Application Not Responding") -> DiagnosticsMetrics.ErrorCode.ANR
    stackTrace.contains("native") || stackTrace.contains("SIGSEGV") -> DiagnosticsMetrics.ErrorCode.CRASH_NATIVE
    else -> DiagnosticsMetrics.ErrorCode.CRASH_JAVA
}

/** 手动诊断上传必须同时具备用户明确操作和打开的统计开关。 */
internal fun canUploadManually(explicitlyConfirmed: Boolean, statisticsAllowed: Boolean): Boolean =
    explicitlyConfirmed && statisticsAllowed

/**
 * 崩溃计数是否该落本地：诊断开关与匿名统计主开关必须同时打开。
 *
 * 与 [shouldAutoUpload] 同一个口径，区别只在于一个决定「写不写本地」，
 * 一个决定「发不发网络」——两者都不能只看其中一个开关。
 */
internal fun shouldRecordCrash(diagnosticsEnabled: Boolean, statisticsEnabled: Boolean): Boolean =
    diagnosticsEnabled && statisticsEnabled

/** 自动诊断上传的纯策略，供 JVM 测试；手动“立即上传”不走这里。 */
internal fun shouldAutoUpload(
    enabled: Boolean,
    statisticsEnabled: Boolean,
    lastUploadDay: String?,
    today: String,
): Boolean = enabled && statisticsEnabled && lastUploadDay != today
