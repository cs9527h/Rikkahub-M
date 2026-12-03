package me.rerere.rikkahub.ui.pages.chat

import me.rerere.ai.core.MessageRole
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmSpacingTokens

/**
 * 消息的「说话方」，只用于决定纵向间距。
 *
 * 单独定义而不是直接用 [MessageRole]：布局只关心「是不是同一个人接着说的话」，
 * 不该因为多一个角色枚举值就改动节奏规则。
 */
enum class ChatMessageActor { User, Assistant, System, Tool }

fun MessageRole.toChatMessageActor(): ChatMessageActor = when (this) {
    MessageRole.USER -> ChatMessageActor.User
    MessageRole.ASSISTANT -> ChatMessageActor.Assistant
    MessageRole.SYSTEM -> ChatMessageActor.System
    MessageRole.TOOL -> ChatMessageActor.Tool
}

/**
 * RM-013：聊天消息的纵向节奏。
 *
 * 视觉层级靠间距差表达：同一个人连续说的话贴在一起（一组），换人说话拉开距离，
 * 让「一轮对话」在滚动时一眼能分出来。纯函数，JVM 单测直接断言映射关系，
 * 不依赖 LazyColumn 的实际布局，也不会影响 RM-002/004 的滚动锚点逻辑。
 */
object ChatLayoutRhythm {
    /**
     * 某个消息节点上方应该留多少间距。
     *
     * @param previous 上一条可见消息的说话方；null 表示这是列表第一项（顶部留白由 contentPadding 负责）
     */
    fun gapAbove(
        previous: ChatMessageActor?,
        current: ChatMessageActor,
        spacing: RmSpacingTokens = RmSpacingTokens(),
    ): RmSpace = when {
        previous == null -> RmSpace.None
        previous == current -> spacing.messageSameRoleGap
        else -> spacing.messageRoleChangeGap
    }
}
