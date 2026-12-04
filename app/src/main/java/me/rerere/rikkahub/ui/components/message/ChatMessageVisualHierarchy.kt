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

/** 消息区里从强到弱的三个层。列表顺序就是渲染顺序。 */
enum class ChatMessageLayer {
    /** 正文、气泡、代码块、引用——消息的主体。 */
    Content,

    /** 可点击的操作按钮（复制/重新生成/更多/分支）。 */
    Actions,

    /** 时间戳这类只读元信息。 */
    Meta,
}

data class ChatMessageVisualSpec(
    /** 内容块与操作区的水平对齐：用户消息靠右，其余靠左。 */
    val contentAlignment: ChatContentAlignment,
    /** 内容块起始侧留白：用户消息要和助手回复错开。 */
    val contentStartInset: RmSpace,
    /** 同一角色被拆成多个气泡时的段间距。 */
    val paragraphGap: RmSpace,
    /** 渲染顺序（强 → 弱）。 */
    val layerOrder: List<ChatMessageLayer>,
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
}

object ChatMessageVisualHierarchy {

    /**
     * 三层信息的固定顺序：正文 → 操作 → 元信息。
     *
     * 时间戳从操作行里拿出来单独一层，是因为它和按钮抢同一行时既看不出层级、
     * 又会让右侧操作区在有无时间戳时宽度跳变。元信息放最后：它是「参考」，不是「可做」。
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
    )

    /** 某一层的下标，供断言与「谁在谁上面」的判断使用。 */
    fun indexOf(layer: ChatMessageLayer): Int = layerOrder.indexOf(layer)
}
