package me.rerere.rikkahub

import me.rerere.rikkahub.data.ai.memory.MemoryEmbeddingWiring
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.os.Trace
import androidx.core.os.TraceCompat
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.runtime.Composer
import androidx.compose.runtime.tooling.ComposeStackTraceMode
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.rerere.common.android.appTempFolder
import me.rerere.common.util.formatExceptionForLog
import me.rerere.common.util.runCatchingCancellable
import me.rerere.rikkahub.startup.StartupMaintenanceGate
import me.rerere.rikkahub.data.ai.MemoryConsolidationScheduler
import me.rerere.rikkahub.data.dailyquote.DailyQuoteWorker
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.data.ai.memory.HistoryMemoryManager
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.files.AvatarStorage
import me.rerere.rikkahub.data.files.FileFolders
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.remote.ModelsDevUpdater
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.data.sync.BackupManager
import me.rerere.rikkahub.data.sync.RestoreFailedException
import me.rerere.rikkahub.di.appModule
import me.rerere.rikkahub.di.dataSourceModule
import me.rerere.rikkahub.di.repositoryModule
import me.rerere.rikkahub.di.viewModelModule
import me.rerere.rikkahub.mate.MateAutoBackupWorker
import me.rerere.rikkahub.service.MediaCreationService
import me.rerere.rikkahub.service.WebServerService
import me.rerere.rikkahub.ui.hooks.warmUpRikahubPreferences
import me.rerere.rikkahub.utils.CrashHandler
import me.rerere.rikkahub.utils.DatabaseUtil
import me.rerere.rikkahub.utils.Diagnostics
import me.rerere.rikkahub.utils.DiagnosticsRuntimeMetrics
import me.rerere.rikkahub.utils.UpdateChecker
import me.rerere.telemetry.Telemetry
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.workspace.WorkspaceManager
import me.rerere.workspace.deleteTreeNoFollow
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.startKoin
import java.io.File

private const val TAG = "RikkaHubApp"

/** 首帧之后再开始清理类维护，避免冷启动时与首屏抢 IO。 */
private const val STARTUP_MAINTENANCE_DELAY_MS = 1_200L
private const val STARTUP_MAINTENANCE_FALLBACK_MS = 5_000L

const val CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID = "chat_completed"
const val CHAT_LIVE_UPDATE_NOTIFICATION_CHANNEL_ID = "chat_live_update"
const val WEB_SERVER_NOTIFICATION_CHANNEL_ID = "web_server"
const val MEDIA_CREATION_NOTIFICATION_CHANNEL_ID = "media_creation"
const val MEMORY_DREAM_NOTIFICATION_CHANNEL_ID = "memory_dream"

class RikkaHubApp : Application() {
    internal val startupMaintenanceGate = StartupMaintenanceGate(
        mainDispatcher = Dispatchers.Main.immediate,
        minimumDelayMillis = STARTUP_MAINTENANCE_DELAY_MS,
        fallbackMillis = STARTUP_MAINTENANCE_FALLBACK_MS,
    )

    override fun onCreate() {
        val applicationStartUptime = SystemClock.uptimeMillis()
        super.onCreate()
        // onCreate 里包含 runBlocking 恢复，同步 Trace 段不能跨挂起点；
        // 改用 async section，Perfetto 里仍能看到完整的冷启动区间，且不会产生未闭合的切片。
        TraceCompat.beginAsyncSection("RM.AppOnCreate", 0)
        // Restore files and settings before eager Koin singletons or workers can access them.
        // 没有 backup-restore 目录时（绝大多数启动）直接跳过：这里在主线程上 runBlocking，
        // 哪怕只是两次 stat，也会在冷启动阶段和白屏抢时间片。
        val restoreRoot = File(noBackupFilesDir, "backup-restore")
        if (restoreRoot.isDirectory) {
            TraceCompat.beginAsyncSection("RM.RestorePending", 0)
            try {
                val restored = runBlocking(Dispatchers.IO) {
                    BackupManager.applyPendingRestore(this@RikkaHubApp, JsonInstant)
                }
                if (restored) {
                    Toast.makeText(this, R.string.backup_page_restore_success, Toast.LENGTH_LONG).show()
                }
            } catch (e: RestoreFailedException) {
                Log.e(TAG, formatExceptionForLog("Startup.restoreBackup", e))
                Toast.makeText(this, "备份恢复失败，已保留原数据。请重新导入备份。", Toast.LENGTH_LONG).show()
            } finally {
                TraceCompat.endAsyncSection("RM.RestorePending", 0)
            }
        }
        Trace.beginSection("RM.Koin")
        try {
            startKoin {
                androidLogger()
                androidContext(this@RikkaHubApp)
                workManagerFactory()
                modules(appModule, viewModelModule, dataSourceModule, repositoryModule)
            }
        } finally {
            Trace.endSection()
        }
        Trace.beginSection("RM.NotificationChannels")
        try {
            this.createStartupNotificationChannels()
        } finally {
            Trace.endSection()
        }

        // Forward the earlier start time without initializing diagnostics before restore/Koin.
        Diagnostics.attach(this)
        Diagnostics.markApplicationStart(applicationStartUptime)

        // Retired Mate databases and prior local backups are user data, not dead code.
        // Do not open them for chat, but never delete them implicitly during an upgrade.

        // set cursor window size to 32MB
        DatabaseUtil.setCursorWindowSize(32 * 1024 * 1024)

        // install crash handler
        CrashHandler.install(this)

        // #638：帧耗时/掉帧、堆与 PSS、CPU 的生产采集点。首帧前只挂监听，不做任何采样。
        DiagnosticsRuntimeMetrics.install(this)
        DiagnosticsRuntimeMetrics.startProcessSampling(get<AppScope>())

        // 冷启动阶段只做必须抢在首帧之前的事；清理类任务统一推迟到首帧之后串行执行，
        // 否则十几个协程同时读写磁盘/数据库，会把白屏和首屏列表都拖慢。
        startDeferredMaintenance()

        // 匿名统计：新安装默认打开（开发者选项里可关），不再弹首次告知。始终推迟到首帧之后再拉配置/上报，
        // 冷启动不多一次线程切换，更不阻塞首屏。
        get<AppScope>().launch(Dispatchers.IO) {
            delay(STARTUP_MAINTENANCE_DELAY_MS)
            // #817：debug / 非正式渠道构建不参与生产统计，连配置都不拉。
            if (BuildConfig.TELEMETRY_ALLOWED) {
                runCatching {
                    Telemetry.initialize(this@RikkaHubApp, BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT)
                }
            }
        }

        // 官方预制扩展：首帧后补齐缺失项（用户删过的永远不会被补回来）。
        // 只有真的有变更才写 Settings，避免每次启动都触发一次全量重组。
        get<AppScope>().launch(Dispatchers.IO) {
            delay(STARTUP_MAINTENANCE_DELAY_MS)
            runCatching { get<me.rerere.rikkahub.data.presets.PresetInstaller>().sync() }
        }

        // 更新检查：以前要等用户第一次进聊天页才创建 UpdateChecker，冷启动后可能几个小时
        // 都看不到新版本提示。这里在首帧后主动创建一次（内部按 6 小时节流、请求跑在 IO 线程），
        // 保证每次冷启动都能及时提示新版本，又不额外增加首屏开销。
        get<AppScope>().launch(Dispatchers.IO) {
            delay(STARTUP_MAINTENANCE_DELAY_MS)
            runCatching { get<me.rerere.rikkahub.utils.UpdateChecker>() }
        }

        // 诊断日志：同样等首帧之后再上传，一天最多一次；关闭开关后一个请求都不发
        get<AppScope>().launch(Dispatchers.IO) {
            delay(STARTUP_MAINTENANCE_DELAY_MS)
            runCatching {
                Diagnostics.uploadIfDue(
                    this@RikkaHubApp,
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE.toIntOrNull() ?: 0,
                    Build.VERSION.SDK_INT,
                )
            }
        }

        // 预热 SharedPreferences，避免首屏读偏好时在主线程做第一次磁盘读
        get<AppScope>().launch(Dispatchers.IO) { warmUpRikahubPreferences() }

        // Load models.dev data for model capability matching, then refresh it in background
        updateModelsDev()

        // Start WebServer if enabled in settings
        startWebServerIfEnabled()

        // Resume media generations interrupted by the last process death
        resumeMediaCreations()
        resumeMemoryConsolidation()
        get<AppScope>().launch(Dispatchers.IO) {
            delay(STARTUP_MAINTENANCE_DELAY_MS)
            try {
                get<HistoryMemoryManager>().resumePending()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (error: Exception) {
                Log.w(TAG, formatExceptionForLog("Startup.resumeHistoryExtraction", error))
            }
        }
        observeMateAutoBackup()
        observeDailyQuote()

        // Composer.setDiagnosticStackTraceMode(ComposeStackTraceMode.Auto)
        TraceCompat.endAsyncSection("RM.AppOnCreate", 0)
    }

    /**
     * 每日一句：后台任务可能被系统延后，回到前台时补一次检查。
     * 服务层按「时段 + 已缓存文案」判断，命中缓存时不会发请求，也不会阻塞启动。
     */
    private fun observeDailyQuote() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_START) {
                    get<AppScope>().launch(Dispatchers.IO) {
                        val settings = get<SettingsStore>().awaitLoaded()
                        if (!settings.dailyQuoteEnabled) return@launch
                        DailyQuoteWorker.schedule(this@RikkaHubApp)
                        runCatchingCancellable {
                            get<ChatService>().refreshDailyQuote(force = false)
                        }.onFailure {
                            Log.w(TAG, formatExceptionForLog("Startup.dailyQuote", it))
                        }
                    }
                }
            }
        )
    }

    private fun resumeMediaCreations() {
        get<AppScope>().launch(Dispatchers.IO) {
            // 中断的生成任务不参与首屏；先让首帧和聊天列表拿到 IO。
            delay(STARTUP_MAINTENANCE_DELAY_MS)
            runCatchingCancellable {
                get<MediaCreationService>().resumePending()
            }.onFailure {
                Log.e(TAG, formatExceptionForLog("Startup.resumeMediaCreations", it))
            }
        }
    }

    private fun resumeMemoryConsolidation() {
        // 应用被切走后进程随时可能被冻结，等不到空闲计时结束，这时直接开始整理
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) get<MemoryConsolidationScheduler>().onAppHidden()
            }
        )
        get<AppScope>().launch(Dispatchers.IO) {
            delay(STARTUP_MAINTENANCE_DELAY_MS)
            runCatchingCancellable {
                get<MemoryConsolidationScheduler>().resumePending()
            }.onFailure {
                Log.e(TAG, formatExceptionForLog("Startup.resumeMemoryConsolidation", it))
            }
        }
    }

    /**
     * ON_STOP means the app goes to background (not necessarily a guaranteed process exit).
     * WorkManager persists pending work even if Android stops the app shortly afterward.
     */
    private fun observeMateAutoBackup() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_START || event == Lifecycle.Event.ON_STOP) {
                    // 冷启动时设置还没从磁盘读完，直接读 settingsFlow.value 会拿到默认值，
                    // 自动备份开关为 true 的用户在第一次前后台切换时会被漏掉；等加载完成再判断。
                    get<AppScope>().launch {
                        val settings = get<SettingsStore>().awaitLoaded()
                        if (settings.backupReminderConfig.autoBackupOnAppLifecycle) {
                            MateAutoBackupWorker.schedule(this@RikkaHubApp)
                        }
                    }
                }
            }
        )
    }


    /** 首帧之后串行执行的启动维护：清理临时文件、校准文件表、解压内置技能。 */
    private fun startDeferredMaintenance() {
        get<AppScope>().launch(Dispatchers.IO) {
            startupMaintenanceGate.awaitStart()
            runMaintenanceStep("incrementLaunchCount") { get<SettingsStore>().incrementLaunchCount() }
            // 头像清理/监听不参与首屏；放到维护队列里，避免设置流和首次磁盘读同时抢 IO。
            runMaintenanceStep("avatarWatcher") { get<AvatarStorage>().start(get<AppScope>()) }
            runMaintenanceStep("deleteTempFiles") { deleteTempFilesNow() }
            runMaintenanceStep("cleanupToolOutputs") { cleanupToolOutputsNow() }
            runMaintenanceStep("cleanupWorkspaceTempDirs") { get<WorkspaceManager>().cleanupAllTempDirs() }
            runMaintenanceStep("checkWorkspaceIntegrity") { get<WorkspaceRepository>().checkIntegrity() }
            runMaintenanceStep("syncManagedFiles") { get<FilesManager>().syncFolder() }
            runMaintenanceStep("extractBuiltinSkills") { get<SkillManager>().ensureBuiltinSkillsExtracted() }
            // RM-038：语义向量召回按设置装配；关闭或未配置时 provider 为 null，召回保持纯关键词。
            runMaintenanceStep("memoryEmbeddingWiring") { get<MemoryEmbeddingWiring>().start() }
        }
    }

    /** 单个维护步骤失败不影响后续步骤，也不应该把异常抛到 AppScope。 */
    private suspend fun runMaintenanceStep(name: String, block: suspend () -> Unit) {
        runCatchingCancellable { block() }.onFailure { Log.w(TAG, formatExceptionForLog("Startup.$name", it)) }
    }

    private fun deleteTempFilesNow() {
        val dir = appTempFolder
        if (dir.exists()) {
            deleteTreeNoFollow(dir)
        }
    }

    private fun cleanupToolOutputsNow() {
        val dir = File(filesDir, FileFolders.TOOL_OUTPUTS)
        if (dir.exists()) {
            // 工具输出目录里可能有指向私有数据的软链，递归删除不能跟随。
            deleteTreeNoFollow(dir)
        }
    }

    private fun updateModelsDev() {
        // 模型目录只影响能力匹配，首屏不需要；推迟到首帧之后，避免和数据库/首屏解码抢 IO。
        get<AppScope>().launch(Dispatchers.IO) {
            delay(STARTUP_MAINTENANCE_DELAY_MS)
            runCatchingCancellable { get<ModelsDevUpdater>().start() }
        }
    }

    private fun startWebServerIfEnabled() {
        get<AppScope>().launch {
            runCatchingCancellable {
                delay(500)
                val settings = get<SettingsStore>().awaitLoaded()
                if (settings.webServerEnabled) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            this@RikkaHubApp,
                            android.Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        Log.w(TAG, "startWebServerIfEnabled: notification permission not granted, skipping")
                        return@launch
                    }
                    if (Build.VERSION.SDK_INT >= 37 &&
                        !settings.webServerLocalhostOnly &&
                        ContextCompat.checkSelfPermission(
                            this@RikkaHubApp,
                            android.Manifest.permission.ACCESS_LOCAL_NETWORK
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        Log.w(TAG, "startWebServerIfEnabled: local network permission not granted, skipping")
                        return@launch
                    }
                    val intent = Intent(this@RikkaHubApp, WebServerService::class.java).apply {
                        action = WebServerService.ACTION_START
                        putExtra(WebServerService.EXTRA_PORT, settings.webServerPort)
                        putExtra(WebServerService.EXTRA_LOCALHOST_ONLY, settings.webServerLocalhostOnly)
                    }
                    startForegroundService(intent)
                }
            }.onFailure {
                Log.e(TAG, formatExceptionForLog("Startup.startWebServer", it))
            }
        }
    }

    private fun createStartupNotificationChannels() {
        val notificationManager = NotificationManagerCompat.from(this)
        val chatCompletedChannel = NotificationChannelCompat
            .Builder(
                CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID,
                NotificationManagerCompat.IMPORTANCE_HIGH
            )
            .setName(getString(R.string.notification_channel_chat_completed))
            .setVibrationEnabled(true)
            .build()

        val chatLiveUpdateChannel = NotificationChannelCompat
            .Builder(
                CHAT_LIVE_UPDATE_NOTIFICATION_CHANNEL_ID,
                NotificationManagerCompat.IMPORTANCE_LOW
            )
            .setName(getString(R.string.notification_channel_chat_live_update))
            .setVibrationEnabled(false)
            .build()

        val webServerChannel = NotificationChannelCompat
            .Builder(WEB_SERVER_NOTIFICATION_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(getString(R.string.notification_channel_web_server))
            .setVibrationEnabled(false)
            .setShowBadge(false)
            .build()

        val mediaCreationChannel = NotificationChannelCompat
            .Builder(MEDIA_CREATION_NOTIFICATION_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
            .setName(getString(R.string.media_creation_title))
            .build()

        val memoryDreamChannel = NotificationChannelCompat
            .Builder(MEMORY_DREAM_NOTIFICATION_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(getString(R.string.memory_dream_title))
            .setVibrationEnabled(false)
            .setShowBadge(false)
            .build()

        val appUpdatesChannel = NotificationChannelCompat
            .Builder(
                UpdateChecker.UPDATE_NOTIFICATION_CHANNEL_ID,
                NotificationManagerCompat.IMPORTANCE_DEFAULT
            )
            .setName(getString(R.string.update_channel_app_updates))
            .setDescription(getString(R.string.update_channel_app_updates_desc))
            .build()
        // Keep all channels available before any service posts, without six synchronous IPCs.
        notificationManager.createNotificationChannelsCompat(
            listOf(
                chatCompletedChannel,
                chatLiveUpdateChannel,
                webServerChannel,
                mediaCreationChannel,
                memoryDreamChannel,
                appUpdatesChannel,
            )
        )
    }

    override fun onTerminate() {
        super.onTerminate()
        get<AppScope>().cancel()
        stopService(Intent(this, WebServerService::class.java))
    }
}

class AppScope : CoroutineScope by CoroutineScope(
    SupervisorJob() +
        Dispatchers.Main +
        CoroutineName("AppScope") +
        CoroutineExceptionHandler { _, e ->
            Log.e(TAG, formatExceptionForLog("AppScope.uncaught", e))
        }
)
