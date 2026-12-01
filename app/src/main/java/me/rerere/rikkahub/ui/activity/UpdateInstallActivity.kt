package me.rerere.rikkahub.ui.activity

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.app.NotificationManagerCompat
import me.rerere.common.util.runCatchingCancellable
import me.rerere.rikkahub.utils.InstallPermissionRequiredException
import me.rerere.rikkahub.utils.UpdateChecker
import me.rerere.rikkahub.utils.UpdateDownloadService
import me.rerere.rikkahub.utils.UpdateInstaller

/**
 * 下载完成通知点「立即安装」时的中转页：没有界面，只负责把系统安装器拉起来。
 *
 * 为什么不在广播里直接 startActivity：Android 10 起后台启动 Activity 受限，广播里拉起安装器
 * 会被拦掉。通知的 PendingIntent 属于用户主动点击，允许启动 Activity，所以走这个透明页。
 *
 * 用户还没开「安装未知应用」时，这里先跳授权页（不 finish），回来时窗口重新获得焦点再自动装，
 * 不用再绕回「关于」页点一次。
 */
class UpdateInstallActivity : ComponentActivity() {
    private var awaitingPermission = false
    private var askedPermissionOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tryInstall()
    }

    /**
     * 用窗口焦点判断「从授权页回来了」，而不是 onResume：
     * onCreate 里刚拉起授权页就调用 onResume，会立刻再判断一次，形成反复跳设置页的循环。
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && awaitingPermission) {
            awaitingPermission = false
            tryInstall()
        }
    }

    private fun tryInstall() {
        val apk = UpdateInstaller.pendingUpdateApk(this)
        if (!apk.isFile) {
            toast("安装包已不存在，请重新下载")
            // 残留的就绪通知点进来只会反复提示，两条都撤掉
            NotificationManagerCompat.from(this).apply {
                cancel(UpdateChecker.UPDATE_NOTIFICATION_ID)
                cancel(UpdateDownloadService.NOTIFICATION_ID)
            }
            finish()
            return
        }
        val result = runCatchingCancellable { UpdateInstaller.startSystemInstall(this, apk) }
        val error = result.exceptionOrNull()
        when {
            error == null -> {
                NotificationManagerCompat.from(this).cancel(UpdateChecker.UPDATE_NOTIFICATION_ID)
                awaitingPermission = false
                finish()
            }
            error is InstallPermissionRequiredException -> {
                if (askedPermissionOnce) {
                    // 已经从授权页回来一次仍然没有权限：提示后结束，避免反复弹设置页
                    awaitingPermission = false
                    toast("还没有允许安装应用，请在设置里打开后重试")
                    finish()
                } else {
                    askedPermissionOnce = true
                    awaitingPermission = true
                    UpdateInstaller.openInstallPermissionSettings(this)
                }
            }
            else -> {
                toast(error.message ?: "无法打开系统安装器")
                finish()
            }
        }
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }
}
