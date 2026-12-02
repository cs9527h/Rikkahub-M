package me.rerere.rikkahub.data.chat

import android.content.Context

/**
 * 聊天输入框草稿。只用 SharedPreferences 存一段纯文本：附件带文件路径与生命周期，
 * 不在这里恢复，避免把已被清理的临时文件重新挂回发送队列。
 *
 * 进程被系统杀掉、切到别的会话再切回来、从桌面双击进来，都不应该丢掉「打了一半的话」。
 */
interface ChatDraftStore {
    fun read(conversationId: String): String?
    fun write(conversationId: String, text: String)
    fun clear(conversationId: String)
}

/** 草稿上限：按字符截断，够长；再长多半是误粘贴，存下来只会拖慢启动 */
const val MAX_DRAFT_LENGTH = 20_000

/**
 * 只保留真正有内容的草稿：纯空白等于没写；超长按上限截断（不丢前面的内容）。
 * 抽成纯函数，JVM 单测可以直接覆盖边界。
 */
fun sanitizeDraft(text: String): String? {
    if (text.isBlank()) return null
    return if (text.length <= MAX_DRAFT_LENGTH) text else text.take(MAX_DRAFT_LENGTH)
}

class SharedPreferencesChatDraftStore(context: Context) : ChatDraftStore {
    private val appContext = context.applicationContext

    override fun read(conversationId: String): String? {
        val raw = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(key(conversationId), null)
            ?: return null
        return sanitizeDraft(raw)
    }

    override fun write(conversationId: String, text: String) {
        val clean = sanitizeDraft(text)
        if (clean == null) {
            clear(conversationId)
            return
        }
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(key(conversationId), clean)
            .apply()
    }

    override fun clear(conversationId: String) {
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(key(conversationId))
            .apply()
    }

    private fun key(conversationId: String) = "draft_$conversationId"

    private companion object {
        const val PREFS = "chat_drafts"
    }
}
