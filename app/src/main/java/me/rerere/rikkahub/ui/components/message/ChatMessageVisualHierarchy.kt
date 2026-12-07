package me.rerere.rikkahub.ui.components.message

import androidx.compose.ui.Alignment
import me.rerere.ai.core.MessageRole
import me.rerere.rikkahub.ui.a11y.AccessibilityPolicy
import me.rerere.rikkahub.ui.theme.RmChatTokens
import me.rerere.rikkahub.ui.theme.RmSpace

/**
 * RM-013：聊天消息区的视觉层级。
 *
 * 之前「层级」分散在三个地方：气泡的 `padding(start = 24.dp)` 写死在 ChatMessage 里，
 * 操作行和气泡各自对齐，时间戳和图标按钮挤在同一行 FlowRow 里抢同一个视觉带。
 * 同一块界面的三层信息（内容 / 操作 / 元信息）没有一个共同的对齐依据，改一处就会歪一处。
 *
 * 这里把它收敛成一个纯数据规格：谁能算出来的都写在这里，Composable 只负责把规格铺出来。
 * 纯 Kotlin（没有 @Composable、没有 dp 转换），JVM 单测可以直接断言层级关系。
 */
enum class ChatContentAlignment { Start, End }

/**
 * 消息区里从强到弱的三个层。列表顺序是强度顺序，不再等于垂直堆叠顺序：
 * 元信息（时间戳）已经并进操作行，见 [ChatMetaPlacement]。
 */
enum class ChatMessageLayer {
    /** 正文、气泡、代码块、引用——消息的主体。 */
    Content,

    /** 可点击的操作按钮（复制/重新生成/更多/分支）。 */
    Actions,

    /** 时间戳这类只读元信息：仍是最弱的一层，但和操作行同排。 */
    Meta,
}

/**
 * 时间戳相对操作行的位置。
 *
 * 2.3.1 之前它单独占一层：图标行下面再挂一行小字，一条短消息下面是「图标 + 时间」两层，
 * 视觉上很碎。现在并到操作行里，只保留「外侧端」一种排法，不再提供第二种可选项——
 * 左右两侧消息的对称由 [ChatMessageVisualSpec.contentAlignment] 推出。
 */
enum class ChatMetaPlacement {
    /** 与操作按钮同一行，贴在该行的外侧端：用户消息在右、助手消息在左（RTL 自动镜像）。 */
    InlineWithActionsAtOutwardEdge,
}

data class ChatMessageVisualSpec(
    /** 内容块与操作区的水平对齐：用户消息靠右，其余靠左。 */
    val contentAlignment: ChatContentAlignment,
    /** 内容块起始侧留白：用户消息要和助手回复错开。 */
    val contentStartInset: RmSpace,
    /** 同一角色被拆成多个气泡时的段间距。 */
    val paragraphGap: RmSpace,
    /** 强度顺序（强 → 弱）；元信息并进操作行后，这里不再是垂直堆叠顺序。 */
    val layerOrder: List<ChatMessageLayer>,
    /** 时间戳放在操作行的外侧端还是内侧端。 */
    val metaPlacement: ChatMetaPlacement,
    /**
     * 正文→操作行、操作行→用量行共用的结构间距（2.3.2）。
     *
     * 两段同值，用户消息与助手消息也同值：同一条消息下面那两行的节奏要么一致，
     * 要么就是一处「看起来断开」的排版缺陷。
     */
    val metaGap: RmSpace,
    /**
     * 操作行每枚图标按钮的命中框边长（2.3.2 从 40dp 提到 48dp，见 AccessibilityPolicy）。
     *
     * 图标本身仍是 18dp，所以 48dp 框内有 (48 - 18) / 2 = 15dp 的对称内缩；
     * 这段内缩就是「正文底 → 图标顶」那 15dp 的视觉留白，不靠额外的 padding 撑。
     */
    val metaActionTargetDp: Int,
    /**
     * 用量行的命中框最小高度（2.3.2）。
     *
     * 48dp 的方框套在 16dp 的小字上，会让文字上下各多出 16dp 空白——那正是实机里
     * 「操作行到用量行」看着比上一条空一截的来源。这里把命中框改成「文字顶对齐、
     * 富余留白全部落在文字下方」的 40dp：上沿不再产生额外空白，两段结构间距因此相等。
     */
    val metaUsageTargetDp: Int,
    /**
     * 正文块内部的段间距（2.3.3）：思考条 / 正文 / 工具卡片 / 附件这些兄弟节点之间。
     *
     * 这条比 [metaGap] 重要得多：正文块必须是**按顺序竖排的 Column**，兄弟节点不能叠在同一个
     * Box 槽里——2.3.2 就是这么被压出「思考条盖住正文第一行」的。间距可以调到 0（[metaGap]），
     * 但这里的「先保证不重叠」不可协商：宁可多一段 4dp，也不让两段文字同 y 起画。
     */
    val contentBlockGap: RmSpace,
    /** 正文块是否按顺序竖排（false 表示被当成单槽容器叠放，属于缺陷）。 */
    val contentBlocksFlowVertically: Boolean,
    /**
     * 时间戳的行数上限（2.3.4）：**永远 1**。
     *
     * 2.3.2 允许两行，实机上跨天的完整年月日直接折成「2026年12月7日 / 14:56:07」，
     * 操作行从单行高变成两行高，三个 48dp 图标被挤得上下不齐。宽度不足时的正确做法是
     * 降级文案（跨年 → 同年月日 → 只留 HH:mm），不是换行；这条写进规格，免得下次再为了
     * 「更完整」把 maxLines 调回 2。
     */
    val timeStampMaxLines: Int,
    /** 时间戳的降级顺序：年份 → 日期 → 只留时刻，最后一步必须能放下（`HH:mm`）。 */
    val timeStampTruncationOrder: List<String>,
) {
    /** Compose 侧的对齐值；放在这里是为了让「对齐」只有一份判断。 */
    val horizontalAlignment: Alignment.Horizontal
        get() = when (contentAlignment) {
            ChatContentAlignment.Start -> Alignment.Start
            ChatContentAlignment.End -> Alignment.End
        }

    /** 操作区是否跟随内容的对齐边（用户消息的操作区也靠右）。 */
    val actionsFollowContentEdge: Boolean
        get() = contentAlignment == ChatContentAlignment.End

    /**
     * 时间戳是否排在图标按钮之后。
     *
     * 用户消息（内容靠右）时间贴最右，所以排在按钮后面；助手消息（内容靠左）时间贴最左，
     * 排在按钮前面。两条规则合起来就是「时间永远在操作行的外侧端」，左右两边互为镜像。
     */
    val metaTrailsActions: Boolean
        get() = metaPlacement == ChatMetaPlacement.InlineWithActionsAtOutwardEdge &&
            contentAlignment == ChatContentAlignment.End
}

/** 用量行命中框的最小高度：比 48dp 少一档，避免在 16dp 小字上下各撑出 16dp 空白。 */
internal const val META_USAGE_TARGET_DP = 40

object ChatMessageVisualHierarchy {

    /**
     * 强度顺序：正文 → 操作 → 元信息。
     *
     * 元信息排在最后是因为它只是「参考」，不是「可做」，弱化手段是 labelSmall + onSurfaceVariant
     * 的低对比色，而不是把它推到另一层；物理位置上它和操作行同一行（见 [ChatMetaPlacement]）。
     */
    val layerOrder: List<ChatMessageLayer> = listOf(
        ChatMessageLayer.Content,
        ChatMessageLayer.Actions,
        ChatMessageLayer.Meta,
    )

    fun specFor(
        role: MessageRole,
        chat: RmChatTokens = RmChatTokens(),
    ): ChatMessageVisualSpec = ChatMessageVisualSpec(
        contentAlignment = when (role) {
            MessageRole.USER -> ChatContentAlignment.End
            else -> ChatContentAlignment.Start
        },
        contentStartInset = when (role) {
            MessageRole.USER -> chat.userContentStartInset
            else -> RmSpace.None
        },
        paragraphGap = chat.bubbleParagraphGap,
        layerOrder = layerOrder,
        metaPlacement = ChatMetaPlacement.InlineWithActionsAtOutwardEdge,
        metaGap = chat.messageMetaGap,
        contentBlockGap = chat.contentBlockGap,
        contentBlocksFlowVertically = true,
        timeStampMaxLines = 1,
        timeStampTruncationOrder = listOf("year", "date", "time"),
        metaActionTargetDp = AccessibilityPolicy.MIN_TOUCH_TARGET_DP.toInt(),
        metaUsageTargetDp = META_USAGE_TARGET_DP,
    )

    /** 某一层的下标，供断言与「谁在谁上面」的判断使用。 */
    fun indexOf(layer: ChatMessageLayer): Int = layerOrder.indexOf(layer)
}
