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
        // 第一行：复制全部 / 选择复制 / 引用；第二行：编辑 / 重新生成 / 创建分支。
        // 重新生成与分支从「更多」上移，避免下方重复出现同一入口。
        MessageActionId.CopyText,
        MessageActionId.SelectAndCopy,
        MessageActionId.Quote,
        MessageActionId.Edit,
        MessageActionId.Regenerate,
        MessageActionId.Fork -> MessageActionGroup.Common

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
    // 没有文本时「复制全部」和「选择复制」都是空操作，直接不展示
    MessageActionId.CopyText -> availability.hasTextContent
    MessageActionId.SelectAndCopy -> availability.hasTextContent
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

/**
 * 菜单的渲染分组（RM-014）。
 *
 * 旧菜单把十几个动作做成等高的大卡片纵向排开，一屏放不下，删除还带一整块错误色背景。
 * 现在按「高频 → 次高频 → 危险」分成三段：高频动作进顶部宫格，其余走紧凑列表，
 * 删除单独落在最底部一条，只保留警示色图标与文字。
 *
 * 分组只决定渲染位置，不合并语义、不丢动作：三项列表由 plan 原样覆盖
 * [messageMenuActions] 的全部输出，顺序保持稳定。
 */
internal data class MessageMenuPlan(
    /** 顶部宫格：复制全部、选择复制、引用、编辑这些高频动作。 */
    val quickActions: List<MessageActionId>,
    /** 紧凑列表：重新生成、分享、分支、收藏、语音、翻译、网页视图、失败重试。 */
    val moreActions: List<MessageActionId>,
    /**
     * 底部独立的危险动作。
     *
     * 用列表而不是单个 `MessageActionId?`：只保留第一个会让「以后再加一个危险动作」时
     * 菜单静默少一项（`allActions` 也不再等于输入）。今天只有删除一项，列表同样只有一项。
     */
    val destructive: List<MessageActionId>,
) {
    /** 菜单里出现的全部动作，顺序与输入一致，用于断言「没有漏项、没有重复」。 */
    val allActions: List<MessageActionId>
        get() = quickActions + moreActions + destructive
}

internal fun planMessageMenu(actions: List<MessageActionId>): MessageMenuPlan = MessageMenuPlan(
    quickActions = actions.filter { it.group == MessageActionGroup.Common },
    moreActions = actions.filter { it.group == MessageActionGroup.More },
    destructive = actions.filter { it.group == MessageActionGroup.Dangerous },
)
