package me.rerere.rikkahub.data.chat

/**
 * 一个会话的草稿读写策略：什么时候可以写、什么时候不该覆盖。
 *
 * 抽出来是因为这些判断以前散在 ViewModel 里，编辑历史消息、页面重建、切换会话时
 * 很容易写反，而且没法脱离 Android 单独测。
 */
class ChatDraftSession(
    private val conversationId: String,
    private val store: ChatDraftStore,
) {
    /**
     * 进页面时该显示的文字；返回 null 表示什么都不用做。
     *
     * - 正在编辑历史消息：不覆盖编辑内容，编辑取消后会由输入框自己把草稿放回去；
     * - 输入框里已经有字（比如页面重建但输入状态还在）：以现场为准，不被旧草稿盖掉。
     */
    fun restoreInto(currentText: String, editing: Boolean): String? {
        if (editing) return null
        if (currentText.isNotBlank()) return null
        return store.read(conversationId)
    }

    /** 边打字边存；编辑历史消息时输入框里是别人的原文，不能写进草稿 */
    fun persist(text: String, editing: Boolean) {
        if (editing) return
        store.write(conversationId, text)
    }

    /** Persist the resolved new-message text before the background lifecycle callback returns. */
    fun persistBeforeStop(text: String) {
        if (sanitizeDraft(text) == store.read(conversationId)) return
        store.writeNow(conversationId, text)
    }

    /** 发送成功或会话被删除后，草稿不该再留着 */
    fun clear() = store.clear(conversationId)
}
