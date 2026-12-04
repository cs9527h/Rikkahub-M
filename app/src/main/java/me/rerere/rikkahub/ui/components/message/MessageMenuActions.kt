package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.core.MessageRole
import me.rerere.rikkahub.ui.a11y.AccessibilityPolicy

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

/**
 * 菜单在屏幕上的三段排版：主操作直接可见，其余折叠进「更多」，删除单独一行。
 *
 * 用户反馈「消息操作菜单占满屏幕」的根因不是动作多，而是所有动作一律铺开。
 * 这里只负责把 [messageMenuActions] 的结果切成三段，渲染层不重新排序。
 */
internal data class MessageMenuLayout(
    val primary: List<MessageActionId>,
    val overflow: List<MessageActionId>,
    val danger: List<MessageActionId>,
) {
    /** 三段拼回去必须还是原来那份菜单，一项不多一项不少。 */
    val all: List<MessageActionId> get() = primary + overflow + danger
}

/**
 * 主操作最多几项。
 *
 * 4 项是紧凑动作行在 320dp 窄屏上仍然「一行两个、两行四个」的上限；
 * 再多就只能靠省略号压标签，属于截断。
 */
internal const val PRIMARY_ACTION_LIMIT = 4

/**
 * 主操作按这个偏好挑选：真正常用的在最前，剩下的按可用性往后补。
 *
 * 复制/重新生成是每次看完回复都会用到的；编辑只对用户消息有意义，朗读只对助手消息有意义，
 * 引用需要先选文本——它们排在后面，可用时补进主操作行。
 */
private val PRIMARY_PREFERENCE = listOf(
    MessageActionId.CopyText,
    MessageActionId.Regenerate,
    MessageActionId.Edit,
    MessageActionId.Speak,
    MessageActionId.Quote,
    MessageActionId.Translate,
    MessageActionId.SelectAndCopy,
)

/**
 * 把菜单切成「主操作 / 更多 / 删除」三段。
 *
 * 折叠段的顺序沿用 [CANONICAL_ORDER]，展开后仍然是从高频到低频；
 * 删除永远单独成段，不和普通动作混在同一组圆形缺口里。
 */
internal fun messageMenuLayout(
    availability: MessageMenuAvailability,
): MessageMenuLayout {
    val actions = messageMenuActions(availability)
    val danger = actions.filter { it.group == MessageActionGroup.Dangerous }
    val candidates = actions.filter { it.group != MessageActionGroup.Dangerous }
    val primary = PRIMARY_PREFERENCE
        .filter { it in candidates }
        .take(PRIMARY_ACTION_LIMIT)
    val overflow = candidates.filter { it !in primary }
    return MessageMenuLayout(primary = primary, overflow = overflow, danger = danger)
}

/**
 * 主操作行改成整宽排列的宽度阈值。
 *
 * 320dp 是最窄的常见手机宽度，360dp 是「四个图标+标签还排得下」的下限：
 * 再窄就必须竖排，否则 FlowRow 会给同一行后续子项只剩几十 dp，标签被省略号吃掉
 * （模拟器用例 `menuOffersFrequentActionsBeforeDangerousOnes` 抓到的就是这个）。
 */
internal const val PRIMARY_ACTION_STACK_WIDTH_DP = 360f

/**
 * 主操作行是否该从「并排紧凑按钮」改成「整宽纵向排列」。
 *
 * 判断依据只有两条：可用宽度放不下，或字号放大到横排开始吃紧
 * （[AccessibilityPolicy.STACKED_CHOICE_FONT_SCALE]，与其他横排选项组共用同一个阈值）。
 * 纯函数，JVM 用例直接断言，不需要为了一个布局判断跑模拟器。
 */
internal fun shouldStackPrimaryActions(
    fontScale: Float,
    availableWidthDp: Float,
    actionCount: Int,
): Boolean {
    if (actionCount <= 1) return false
    // 拿不到宽度时按最保守的「放不下」处理：宁可竖排，也不要出现被截断的标签
    if (availableWidthDp.isNaN() || availableWidthDp < PRIMARY_ACTION_STACK_WIDTH_DP) return true
    return AccessibilityPolicy.shouldStackChoiceGroup(fontScale, actionCount)
}
