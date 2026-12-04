package me.rerere.rikkahub.utils

import android.content.Context
import androidx.core.content.edit

/**
 * 开发者选项的本地状态。
 *
 * 安装后默认隐藏，只有在关于页连点图标 6 次才会打开；管理员令牌单独存放，
 * 输过一次就复用，不再每次弹窗。
 */
object DeveloperOptions {
    private const val PREFS = "developer_options"
    private const val KEY_VISIBLE = "visible"
    private const val KEY_ADMIN_TOKEN = "telemetry_admin_token"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isVisible(context: Context): Boolean = prefs(context).getBoolean(KEY_VISIBLE, false)

    fun setVisible(context: Context, visible: Boolean) {
        prefs(context).edit { putBoolean(KEY_VISIBLE, visible) }
    }

    fun adminToken(context: Context): String? =
        prefs(context).getString(KEY_ADMIN_TOKEN, null)?.takeIf { it.isNotBlank() }

    fun setAdminToken(context: Context, token: String) {
        prefs(context).edit { putString(KEY_ADMIN_TOKEN, token.trim()) }
    }

    /** 主动退出管理：只清令牌，不影响开发者选项入口本身。 */
    fun clearAdminToken(context: Context) {
        prefs(context).edit { remove(KEY_ADMIN_TOKEN) }
    }
}
