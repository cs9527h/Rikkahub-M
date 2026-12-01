package me.rerere.rikkahub.utils

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * 更新包下载的前台服务：只负责保活进程与刷新通知栏进度。
 * 真正的下载在 [UpdateChecker] 的 AppScope 里、Dispatchers.IO 上跑，服务观察同一份状态，
 * 因此界面、通知栏不会出现两套进度，取消也只作用一次。
 *
 * 线程约定：Service 的 onCreate/onStartCommand/collect 全在主线程，这里**只允许**
 * binder 调用（startForeground、NotificationManager、PackageManager）与状态渲染，
 * 不许出现网络、文件读写或大对象哈希；那些一律留在 UpdateChecker 的 IO 段。
 * 这条约定由 UpdateMainThreadSourceGuardTest 检查。
 *
 * 通知权限被拒绝、startForeground 被系统拒绝等失败一律记录并回报界面，
 * 不再用 runCatching 静默吞掉，也不会继续提示「请在状态栏查看进度」。
 */
class UpdateDownloadService : Service(), KoinComponent {

    private val checker: UpdateChecker by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observer: Job? = null
    private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(UpdateDownloadState.Preparing("")),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
            foregroundStarted = true
        } catch (e: Exception) {
            // 常见原因：Android 14+ 前台服务类型权限缺失、系统限制后台启动、通知被完全关闭
            Log.w(TAG, "startForeground 失败，改为仅应用内显示进度", e)
            checker.reportNotificationProblem("系统拒绝显示下载通知（${e.javaClass.simpleName}），进度仅在应用内显示")
            stopSelf()
            return
        }
        if (!notificationsEnabled()) {
            checker.reportNotificationProblem("通知权限未开启，下载进度仅在应用内显示")
        }
        observer = scope.launch {
            checker.download.collect { state -> render(state) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            checker.cancelDownload()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        observer?.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun render(state: UpdateDownloadState) {
        if (!foregroundStarted) return
        when (state) {
            is UpdateDownloadState.Idle -> finish(getString(R.string.update_notification_paused_title), getString(R.string.update_notification_paused_text), ongoing = false)
            is UpdateDownloadState.Failed -> finish("更新下载失败", state.message, ongoing = false)
            is UpdateDownloadState.Ready -> finishReady()
            else -> post(buildNotification(state))
        }
    }

    /** 结束后保留一条可点开的通知（持续的进度通知换成结果通知），再停止前台。 */
    private fun finish(title: String, text: String, ongoing: Boolean) {
        post(
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_rikkahub)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(!ongoing)
                .setOngoing(ongoing)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(launchIntent())
                .build()
        )
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        foregroundStarted = false
        stopSelf()
    }

    /**
     * 下载校验完成：通知本身就是安装入口。点正文或「立即安装」都会打开透明中转页
     * [me.rerere.rikkahub.ui.activity.UpdateInstallActivity]，由它拉起系统安装器；
     * 未授权「安装未知应用」时先跳授权页，回来自动继续装。
     */
    private fun finishReady() {
        // 前台已经自动拉起安装页时不再发通知：全屏 Intent 会再弹一次安装器。
        if (checker.installerLaunchedForReady) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
            foregroundStarted = false
            stopSelf()
            return
        }
        val installIntent = PendingIntent.getActivity(
            this,
            3,
            Intent(this, me.rerere.rikkahub.ui.activity.UpdateInstallActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        post(
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_rikkahub)
                .setContentTitle(getString(R.string.update_notification_ready_title))
                .setContentText(getString(R.string.update_notification_ready_text))
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText(getString(R.string.update_notification_ready_text))
                )
                // 不自动收起：没给安装权限时用户去授权再回来，这条通知还能再点一次
                .setAutoCancel(false)
                .setOngoing(false)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                // 应用在后台时系统禁止普通 startActivity，用全屏 Intent 把安装页顶出来；
                // Android 14+ 对非闹钟/通话应用会降级成横幅，仍比静默通知强。
                .setFullScreenIntent(installIntent, true)
                .setContentIntent(installIntent)
                .addAction(0, getString(R.string.update_notification_install), installIntent)
                .build()
        )
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        foregroundStarted = false
        stopSelf()
    }

    @SuppressLint("MissingPermission") // 调用前已检查 areNotificationsEnabled 与 POST_NOTIFICATIONS
    private fun post(notification: android.app.Notification): Boolean = try {
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
        true
    } catch (e: SecurityException) {
        Log.w(TAG, "通知发布被拒绝（缺少 POST_NOTIFICATIONS）", e)
        checker.reportNotificationProblem("通知权限未开启，下载进度仅在应用内显示")
        false
    }

    private fun buildNotification(state: UpdateDownloadState): android.app.Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_rikkahub)
            .setContentTitle(titleFor(state))
            .setContentText(textFor(state))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(launchIntent())

        when (state) {
            is UpdateDownloadState.Running -> {
                val fraction = state.fraction
                if (fraction == null) {
                    builder.setProgress(0, 0, true)
                } else {
                    builder.setProgress(1000, (fraction * 1000).toInt(), false)
                    builder.setSubText("${(fraction * 100).toInt()}%")
                }
            }
            else -> builder.setProgress(0, 0, true)
        }

        // 走广播而不是 startService：应用在后台时 startService 可能被系统拦掉，
        // 用户点了「暂停下载」却没反应。广播同样作用于 UpdateChecker 单例，并保留断点续传。
        builder.addAction(
            0,
            getString(R.string.update_notification_pause),
            PendingIntent.getBroadcast(
                this,
                ACTION_CANCEL_REQUEST,
                Intent(this, UpdateNotificationReceiver::class.java)
                    .setAction(UpdateNotificationReceiver.ACTION_CANCEL_DOWNLOAD),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        return builder.build()
    }

    private fun titleFor(state: UpdateDownloadState): String = when (state) {
        is UpdateDownloadState.Preparing -> "正在准备更新包"
        is UpdateDownloadState.Running -> "正在下载 Rikkahub-M ${state.version}"
        is UpdateDownloadState.Verifying -> "正在校验更新包"
        is UpdateDownloadState.Ready -> getString(R.string.update_notification_ready_title)
        is UpdateDownloadState.Failed -> "更新下载失败"
        UpdateDownloadState.Idle -> "更新下载"
    }

    private fun textFor(state: UpdateDownloadState): String = when (state) {
        is UpdateDownloadState.Preparing -> "正在连接下载源"
        is UpdateDownloadState.Running -> {
            if (state.fraction == null) {
                "已下载 ${formatByteSize(state.read)}"
            } else {
                "已下载 ${formatByteSize(state.read)} / ${formatByteSize(state.total)}"
            }
        }
        is UpdateDownloadState.Verifying -> "正在校验 SHA-256、包名、版本号与签名"
        is UpdateDownloadState.Ready -> "校验完成"
        is UpdateDownloadState.Failed -> state.message
        UpdateDownloadState.Idle -> ""
    }

    private fun launchIntent(): PendingIntent? = launchIntent(this)

    private fun createChannel() {
        val manager = NotificationManagerCompat.from(this)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.update_channel_download),
            // 用 DEFAULT 而不是 LOW：下载完成的通知要能弹出来并直接点安装，LOW 只会在通知栏底部静默排队。
            // 进度通知自己设了 silent + onlyAlertOnce，下载途中不会反复响。
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = getString(R.string.update_channel_download_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
        // 旧通道创建后无法升级重要级；v2 是 DEFAULT，v3 用 HIGH 让「下载完成」能横幅弹出
        runCatching {
            getSystemService(NotificationManager::class.java)?.apply {
                deleteNotificationChannel("update_download")
                deleteNotificationChannel("update_download_v2")
            }
        }
    }

    private fun notificationsEnabled(): Boolean =
        NotificationManagerCompat.from(this).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED)

    companion object {
        private const val TAG = "UpdateDownloadService"
        private const val CHANNEL_ID = "update_download_v3"
        const val NOTIFICATION_ID = 0x0A51
        private const val ACTION_CANCEL_REQUEST = 1
        const val ACTION_CANCEL = "me.rerere.rikkahub.action.CANCEL_UPDATE_DOWNLOAD"

        /**
         * 启动前台下载服务。返回 false 表示通知/前台服务不可用（权限被拒、系统限制等），
         * 此时下载仍在应用内继续，界面必须显示进度并如实提示通知不可用。
         */
        fun start(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                // 不再往 SharedPreferences 里写标记：这个值没有读取方，而 SharedPreferences
                // 的加载/写入是主线程磁盘 IO 风险点。调用方已经通过返回值处理「通知不可用」。
                Log.w(TAG, "缺少 POST_NOTIFICATIONS，跳过前台通知服务")
                return false
            }
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                Log.w(TAG, "系统通知被关闭，跳过前台通知服务")
                return false
            }
            return try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, UpdateDownloadService::class.java),
                )
                true
            } catch (e: Exception) {
                Log.w(TAG, "startForegroundService 失败", e)
                false
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, UpdateDownloadService::class.java)) }
        }

        /**
         * 暂停下载的收尾：先把「已暂停」发出去，再停服务。
         *
         * [stop] 是异步销毁，服务里的 Idle 渲染经常来不及跑，进度通知就会永久停在
         * 「正在下载 xx%」上，看起来像点了没反应。
         */
        @SuppressLint("MissingPermission") // 下面已显式检查通知开关与 POST_NOTIFICATIONS
        fun finishCancelled(context: Context) {
            runCatching {
                if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return@runCatching
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    return@runCatching
                }
                val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_rikkahub)
                    .setContentTitle(context.getString(R.string.update_notification_paused_title))
                    .setContentText(context.getString(R.string.update_notification_paused_text))
                    .setAutoCancel(true)
                    .setCategory(NotificationCompat.CATEGORY_STATUS)
                    .setContentIntent(launchIntent(context))
                    .build()
                NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            }.onFailure { Log.w(TAG, "取消通知发布失败", it) }
            stop(context)
        }

        private fun launchIntent(context: Context): PendingIntent? {
            val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}
