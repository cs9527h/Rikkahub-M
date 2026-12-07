package me.rerere.rikkahub.ui.components.message

import androidx.compose.ui.Alignment
import me.rerere.ai.core.MessageRole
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
    )

    /** 某一层的下标，供断言与「谁在谁上面」的判断使用。 */
    fun indexOf(layer: ChatMessageLayer): Int = layerOrder.indexOf(layer)
}
