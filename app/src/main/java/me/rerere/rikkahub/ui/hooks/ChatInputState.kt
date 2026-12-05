package me.rerere.rikkahub.ui.hooks

import android.net.Uri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import me.rerere.ai.ui.UIMessagePart
import kotlin.uuid.Uuid

class ChatInputState {
    val textContent = TextFieldState()
    var messageContent by mutableStateOf(listOf<UIMessagePart>())
    var editingMessage by mutableStateOf<Uuid?>(null)

    /** 引用回复：发送时作为 Markdown 引用块放在正文前面；编辑历史消息时不生效 */
    var quotedText by mutableStateOf<String?>(null)
        private set

    /** 编辑中的消息允许改思考内容时不为 null，见 [setContents] */
    var editingReasoning by mutableStateOf<TextFieldState?>(null)
        private set
    private var editingParts: List<UIMessagePart>? = null
    private var editingAttachmentUrls: Set<String> = emptySet()

    /** 进编辑态之前输入框里的草稿，结束编辑时放回去，不让「改一下某条消息」顺手吃掉没发的话 */
    private var draftBeforeEditing by mutableStateOf<String?>(null)

    /** 进编辑态之前输入框里挂的附件，退出编辑时连同新加的一起放回去（原消息的附件仍归原消息） */
    private var contentBeforeEditing: List<UIMessagePart>? = null

    fun clearInput() {
        textContent.setTextAndPlaceCursorAtEnd("")
        messageContent = emptyList()
        editingMessage = null
        editingReasoning = null
        editingParts = null
        editingAttachmentUrls = emptySet()
        draftBeforeEditing = null
        contentBeforeEditing = null
        quotedText = null
    }

    /** 进入编辑某条历史消息：先记住输入框里的草稿，再换成这条消息的内容 */
    fun beginEdit(messageId: Uuid, contents: List<UIMessagePart>) {
        if (!isEditing()) {
            draftBeforeEditing = textContent.text.toString().takeIf { it.isNotBlank() }
            contentBeforeEditing = messageContent
        }
        editingMessage = messageId
        // 引用属于「正在写的新消息」，进编辑后先收起，避免引用块混进历史消息
        quotedText = null
        setContents(contents)
    }

    /**
     * 取消编辑：把进编辑之前的草稿与附件放回来。
     *
     * 编辑期间新加的附件也要留下——它属于「正在写的新消息」，用户没有取消它；
     * 原消息的附件仍然归原消息，所以这里按 [editingParts] 做差集剔除。
     */
    fun cancelEdit() = exitEditing(keepAttachments = true)

    /**
     * 退出编辑态。
     *
     * [keepAttachments] 只在取消编辑时为 true：编辑期间新加的附件属于「正在写的新消息」，
     * 用户并没有取消它；原消息的附件仍归原消息，所以按 [editingParts] 做差集剔除。
     * 提交编辑时附件已经写进那条历史消息，再放回输入框会重复。
     */
    private fun exitEditing(keepAttachments: Boolean) {
        if (!isEditing()) return
        val draft = draftBeforeEditing
        val before = contentBeforeEditing.orEmpty()
        val original = editingParts.orEmpty()
        val addedWhileEditing = if (keepAttachments) {
            messageContent.filter { part -> original.none { it == part } }
        } else {
            emptyList()
        }
        clearInput()
        // 取消：进编辑前的附件 + 编辑期间新加的；提交：只放回进编辑前的（新加的已经写进那条消息）
        messageContent = if (keepAttachments) before + addedWhileEditing else before
        if (!draft.isNullOrBlank()) setMessageText(draft)
    }

    /** 提交旧消息编辑与取消编辑都保留原来的新消息草稿；只有发送新消息才清空它。 */
    fun resetAfterSubmit() {
        // 提交编辑时附件已经随这条历史消息保存，不能再放回输入框（会重复）
        if (isEditing()) exitEditing(keepAttachments = false) else clearInput()
    }

    /** 单独读取可持久化的新消息草稿，不能把历史消息正文误存成草稿。 */
    fun draftTextForPersistence(): String =
        if (isEditing()) draftBeforeEditing.orEmpty() else textContent.text.toString()

    fun isEditing() = editingMessage != null

    /**
     * 引用一段消息：发送时变成 Markdown 引用块放在正文前面。
     *
     * 编辑历史消息时不接受引用——那条消息的内容已经写进输入框，再叠一段引用会让编辑结果不可预期。
     */
    fun quote(text: String) {
        if (isEditing()) return
        if (text.isBlank()) return
        quotedText = text
    }

    fun clearQuote() {
        quotedText = null
    }

    private fun quotedMarkdown(): String? = quotedText?.let(::formatChatQuote)

    fun setMessageText(text: String) {
        textContent.setTextAndPlaceCursorAtEnd(text)
    }

    // 追加到已有文本之后；已有内容且不以换行结尾时自动补一个换行
    fun appendText(content: String) {
        val current = textContent.text.toString()
        val text = when {
            current.isBlank() -> content
            current.endsWith('\n') -> current + content
            else -> current + "\n" + content
        }
        textContent.setTextAndPlaceCursorAtEnd(text)
    }

    fun setContents(contents: List<UIMessagePart>) {
        val lastTextIndex = contents.indexOfLast { it is UIMessagePart.Text }
        val text = if (lastTextIndex >= 0) {
            (contents[lastTextIndex] as UIMessagePart.Text).text
        } else {
            ""
        }
        textContent.setTextAndPlaceCursorAtEnd(text)
        val reasoning = contents.editableReasoningOrNull()
        editingReasoning = reasoning?.let { TextFieldState(it.reasoning) }
        messageContent = contents.filter { it !is UIMessagePart.Text && (reasoning == null || it !is UIMessagePart.Reasoning) }
        editingParts = contents
        editingAttachmentUrls = contents.mapNotNull { it.attachmentUrlOrNull() }.toSet()
    }

    fun getContents(): List<UIMessagePart> {
        val text = textContent.text.toString()
        if (isEditing()) {
            val originalParts = editingParts
            if (originalParts != null) {
                val editedTextIndex = originalParts.indexOfLast { it is UIMessagePart.Text }
                val remainingAttachments = messageContent.toMutableList()
                val merged = mutableListOf<UIMessagePart>()

                originalParts.forEachIndexed { index, part ->
                    when {
                        index == editedTextIndex -> {
                            if (text.isNotBlank()) {
                                merged.add(UIMessagePart.Text(text))
                            }
                        }

                        part is UIMessagePart.Text -> {
                            if (part.text.isNotBlank()) {
                                merged.add(part)
                            }
                        }

                        part is UIMessagePart.Reasoning && editingReasoning != null -> {
                            val reasoning = editingReasoning!!.text.toString()
                            if (reasoning.isNotBlank()) {
                                merged.add(part.copy(reasoning = reasoning))
                            }
                        }

                        else -> {
                            val currentIndex = remainingAttachments.indexOf(part)
                            if (currentIndex >= 0) {
                                merged.add(remainingAttachments.removeAt(currentIndex))
                            }
                        }
                    }
                }
                if (editedTextIndex < 0 && text.isNotBlank()) {
                    merged.add(0, UIMessagePart.Text(text))
                }
                // Newly added attachments are appended in insertion order.
                merged.addAll(remainingAttachments)
                return merged
            }
            return if (text.isBlank()) messageContent else listOf(UIMessagePart.Text(text)) + messageContent
        }
        // 引用块属于这条新消息的一部分，发送后随 clearInput 一起清掉
        val composed = listOfNotNull(quotedMarkdown(), text.takeIf { it.isNotBlank() })
            .joinToString("\n\n")
        return if (composed.isBlank()) messageContent else listOf(UIMessagePart.Text(composed)) + messageContent
    }

    fun isEmpty(): Boolean {
        // 只有引用没有正文时不算可发送；引用会随下一条真正发出的消息一起走
        return textContent.text.isBlank() && messageContent.isEmpty()
    }

    fun addImages(uris: List<Uri>) {
        val newMessage = messageContent.toMutableList()
        uris.forEach { uri ->
            newMessage.add(UIMessagePart.Image(uri.toString()))
        }
        messageContent = newMessage
    }

    fun addVideos(uris: List<Uri>) {
        val newMessage = messageContent.toMutableList()
        uris.forEach { uri ->
            newMessage.add(UIMessagePart.Video(uri.toString()))
        }
        messageContent = newMessage
    }

    fun addAudios(uris: List<Uri>) {
        val newMessage = messageContent.toMutableList()
        uris.forEach { uri ->
            newMessage.add(UIMessagePart.Audio(uri.toString()))
        }
        messageContent = newMessage
    }

    fun addFiles(uris: List<UIMessagePart.Document>) {
        val newMessage = messageContent.toMutableList()
        uris.forEach {
            newMessage.add(it)
        }
        messageContent = newMessage
    }

    /**
     * 仅删除当前输入组件临时新增的本地文件。
     * 编辑历史消息时，原有附件不在这里删除，由会话层统一做差异清理。
     */
    fun shouldDeleteFileOnRemove(part: UIMessagePart): Boolean {
        val url = part.attachmentUrlOrNull() ?: return false
        if (!url.startsWith("file:")) return false
        return !isEditing() || url !in editingAttachmentUrls
    }

    /**
     * 只有一段思考加正文的消息才允许改思考内容。
     * 带 metadata 的思考（Claude/Gemini 签名、OpenAI 加密内容等）回传时要和原文对得上，改了会失效或被拒，不允许编辑。
     */
    private fun List<UIMessagePart>.editableReasoningOrNull(): UIMessagePart.Reasoning? {
        if (!all { it is UIMessagePart.Text || it is UIMessagePart.Reasoning }) return null
        val reasoning = filterIsInstance<UIMessagePart.Reasoning>().singleOrNull() ?: return null
        return reasoning.takeIf { it.metadata.isNullOrEmpty() }
    }

    private fun UIMessagePart.attachmentUrlOrNull(): String? {
        return when (this) {
            is UIMessagePart.Image -> this.url
            is UIMessagePart.Video -> this.url
            is UIMessagePart.Audio -> this.url
            is UIMessagePart.Document -> this.url
            else -> null
        }
    }
}
