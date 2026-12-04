package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import me.rerere.rikkahub.data.model.Conversation

/**
 * RM-014：删除整段对话的二次确认闸门。
 *
 * 抽屉里点「删除」只登记待删除项，真正调用 `ChatService.deleteConversation`
 * 必须经过 [takeConfirmed]；[dismiss] 清空登记且不产生删除。
 *
 * 抽成独立状态对象是为了让「未确认不删除」这条契约能在 JVM 用例里断言，
 * 而不是只靠真机点一遍（#514 合入时缺的就是这类证据）。
 */
class ConversationDeleteGate {
    var pending: Conversation? by mutableStateOf(null)
        private set

    /** 点删除：只登记，不删除。 */
    fun request(conversation: Conversation) {
        pending = conversation
    }

    /** 确认删除：取出待删除项并清空；返回 null 表示没有可删除项。 */
    fun takeConfirmed(): Conversation? {
        val target = pending
        pending = null
        return target
    }

    /** 取消/点遮罩：清空登记，不删除。 */
    fun dismiss() {
        pending = null
    }
}
