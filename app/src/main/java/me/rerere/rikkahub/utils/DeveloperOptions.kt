package me.rerere.rikkahub.utils

import android.content.Context
import androidx.core.content.edit

/**
 * 开发者选项的本地状态。
 *
 * 安装后默认隐藏，只有在关于页连点图标 6 次才会打开；管理员令牌单独存放，
 * 输过一次就复用，不再每次弹窗。令牌自 2.1.0 起放 [SecureTokenStore]（Keystore 加密），
 * 旧版本明文 prefs 会在首次读取时迁移并删除。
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

    fun adminToken(context: Context): String? {
        SecureTokenStore.get(context, KEY_ADMIN_TOKEN)?.takeIf { it.isNotBlank() }?.let { return it }
        // 老版本明文令牌：迁移成功后立刻删除；迁移失败只在本进程内继续用旧值，不再写回明文。
        val legacy = prefs(context).getString(KEY_ADMIN_TOKEN, null)?.takeIf { it.isNotBlank() } ?: return null
        val migrated = runCatching { SecureTokenStore.put(context, KEY_ADMIN_TOKEN, legacy) }.isSuccess
        if (migrated) prefs(context).edit { remove(KEY_ADMIN_TOKEN) }
        return legacy
    }

    /** Keystore 不可用时抛出 [SecureTokenStore.UnavailableException]，由界面提示，不静默降级。 */
    fun setAdminToken(context: Context, token: String) {
        SecureTokenStore.put(context, KEY_ADMIN_TOKEN, token.trim())
        prefs(context).edit { remove(KEY_ADMIN_TOKEN) }
    }

    fun clearAdminToken(context: Context) {
        SecureTokenStore.remove(context, KEY_ADMIN_TOKEN)
        prefs(context).edit { remove(KEY_ADMIN_TOKEN) }
    }
}
