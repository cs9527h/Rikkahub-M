package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.core.MessageRole

/**
 * 消息菜单里的一项动作。
 *
 * 长按菜单和「更多」菜单渲染的是同一份动作列表：顺序、分组和是否需要二次确认都在这里定义，
 * 两个入口不会各写一套。
 */
internal enum class MessageActionId {
    /** 复制整条消息的可见文本 */
    CopyText,

    /** 进入选择并复制的面板 */
    SelectAndCopy,

    /** 引用长按时按下的那一段 */
    Quote,

    Edit,
    Regenerate,
    Share,
    Fork,
    Favorite,
    Speak,
    Translate,
    RetryStep,
    WebPreview,

    /** 删除整条消息，不可撤销 */
    Delete,
}

/** 从高频到低频再到危险，菜单按这个分组顺序渲染 */
internal enum class MessageActionGroup {
    Common,
    More,
    Dangerous,
}

/** 决定某一项动作要不要显示的依据 */
internal data class MessageMenuAvailability(
    val isAssistantMessage: Boolean,
    val hasTextContent: Boolean,
    val ttsAvailable: Boolean,
    val canTranslate: Boolean,
    val canQuote: Boolean,
    val canToggleFavorite: Boolean,
    val canRetryStep: Boolean,
    /** 有重新生成入口（含失败重试）时才把这一项放进菜单 */
    val canRegenerate: Boolean,
)

/**
 * 动作的规范顺序：常用 → 次常用 → 危险。
 * 分组内的相对顺序也由这个表决定，[messageMenuActions] 只做过滤和稳定分组。
 */
private val CANONICAL_ORDER = listOf(
    MessageActionId.CopyText,
    MessageActionId.SelectAndCopy,
    MessageActionId.Quote,
    MessageActionId.Edit,
    MessageActionId.Regenerate,
    MessageActionId.Share,
    MessageActionId.Fork,
    MessageActionId.Favorite,
    MessageActionId.Speak,
    MessageActionId.Translate,
    MessageActionId.RetryStep,
    MessageActionId.WebPreview,
    MessageActionId.Delete,
)

internal val MessageActionId.group: MessageActionGroup
    get() = when (this) {
        MessageActionId.CopyText,
        MessageActionId.SelectAndCopy,
        MessageActionId.Quote,
        MessageActionId.Edit -> MessageActionGroup.Common

        MessageActionId.Delete -> MessageActionGroup.Dangerous

        else -> MessageActionGroup.More
    }

/**
 * 需要二次确认的动作。
 *
 * 删除会真的删掉消息，任何角色都要问；重新生成只在用户消息上会丢弃它后面的对话，
 * 助手消息的重新生成只是多一个分支，不打扰用户。
 */
internal fun MessageActionId.requiresConfirmation(role: MessageRole): Boolean = when (this) {
    MessageActionId.Delete -> true
    MessageActionId.Regenerate -> role == MessageRole.USER
    else -> false
}

internal val MessageActionId.isDestructive: Boolean
    get() = this == MessageActionId.Delete

private fun MessageActionId.isAvailable(
    availability: MessageMenuAvailability,
): Boolean = when (this) {
    MessageActionId.CopyText -> availability.hasTextContent
    MessageActionId.WebPreview -> availability.hasTextContent
    MessageActionId.Quote -> availability.canQuote
    MessageActionId.Favorite -> availability.canToggleFavorite
    MessageActionId.Speak -> availability.isAssistantMessage && availability.ttsAvailable
    MessageActionId.Translate -> availability.isAssistantMessage && availability.canTranslate
    MessageActionId.RetryStep -> availability.canRetryStep
    MessageActionId.Regenerate -> availability.canRegenerate
    else -> true
}

/** 按可用性和分组顺序算出菜单动作，删除永远在最后 */
internal fun messageMenuActions(
    availability: MessageMenuAvailability,
): List<MessageActionId> = CANONICAL_ORDER
    .filter { it.isAvailable(availability) }
    .sortedBy { it.group.ordinal }
