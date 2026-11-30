package me.rerere.rikkahub.utils

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * 更新通知上的动作统一走广播，而不是直接 startService。
 *
 * 原因：从通知栏点「暂停下载」时应用通常已在后台，`PendingIntent.getService` 在部分 ROM /
 * Android 12+ 的后台限制下会被拦掉，表现为“点了没反应”。广播不受该限制，收到后直接操作
 * 同一个 UpdateChecker 单例（进程还活着时），取消与续传逻辑完全复用主流程。
 */
class UpdateNotificationReceiver : BroadcastReceiver(), KoinComponent {
    // 进程可能只是被广播拉起：Koin 尚未启动时取不到实例，按无操作处理，
    // 不能让一次通知点击变成崩溃。
    private val checkerDelegate: Lazy<UpdateChecker> = inject()
    private val checker: UpdateChecker?
        get() = runCatching { checkerDelegate.value }.getOrNull()

    override fun onReceive(context: Context, intent: Intent) {
        val checker = checker ?: return
        when (intent.action) {
            ACTION_CANCEL_DOWNLOAD -> {
                checker.cancelDownload()
            }
            ACTION_MUTE_VERSION -> {
                val version = intent.getStringExtra(EXTRA_VERSION).orEmpty()
                if (version.isNotBlank()) checker.ignoreVersion(version)
                UpdateChecker.dismissUpdateNotification(context)
            }
        }
    }

    companion object {
        const val ACTION_CANCEL_DOWNLOAD = "me.rerere.rikkahub.action.CANCEL_UPDATE_DOWNLOAD"
        const val ACTION_MUTE_VERSION = "me.rerere.rikkahub.action.MUTE_UPDATE_VERSION"
        const val EXTRA_VERSION = "version"
    }
}
