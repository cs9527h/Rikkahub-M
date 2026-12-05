package me.rerere.rikkahub.ui.hooks

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.chat.ChatDraftSession
import me.rerere.rikkahub.data.chat.ChatDraftStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.uuid.Uuid

class ChatInputStateTest {
    private fun editing(parts: List<UIMessagePart>) = ChatInputState().apply {
        editingMessage = Uuid.random()
        setContents(parts)
    }

    @Test
    fun `submitting a history edit restores the unsent draft even after switching edited messages`() {
        val state = ChatInputState()
        state.setMessageText("还没发的新消息")
        state.beginEdit(Uuid.random(), listOf(UIMessagePart.Text("第一条历史消息")))
        state.setMessageText("第一条历史消息的修改")
        state.beginEdit(Uuid.random(), listOf(UIMessagePart.Text("第二条历史消息")))
        state.setMessageText("要提交的历史修改")

        assertEquals(listOf(UIMessagePart.Text("要提交的历史修改")), state.getContents())
        state.resetAfterSubmit()

        assertNull(state.editingMessage)
        assertEquals(listOf(UIMessagePart.Text("还没发的新消息")), state.getContents())
    }

    @Test
    fun `a draft snapshot while editing saves the current unsent draft and never the history text`() {
        val state = ChatInputState()
        state.setMessageText("尚未写盘的最新草稿")
        state.beginEdit(Uuid.random(), listOf(UIMessagePart.Text("历史消息")))
        state.setMessageText("正在修改的历史消息")
        assertEquals("尚未写盘的最新草稿", state.draftTextForPersistence())

        state.cancelEdit()
        assertEquals("尚未写盘的最新草稿", state.draftTextForPersistence())

        state.resetAfterSubmit()
        assertEquals("", state.draftTextForPersistence())
    }

    @Test
    fun `closing before debounce while editing restores only the new draft on reopen`() {
        val store = object : ChatDraftStore {
            private val byConversation = mutableMapOf("other" to "另一会话")
            override fun read(conversationId: String): String? = byConversation[conversationId]
            override fun write(conversationId: String, text: String) {
                byConversation[conversationId] = text
            }
            override fun clear(conversationId: String) {
                byConversation.remove(conversationId)
            }
        }
        val state = ChatInputState()
        state.setMessageText("尚未经过防抖的下一条消息")
        state.beginEdit(Uuid.random(), listOf(UIMessagePart.Text("历史原文")))
        state.setMessageText("历史编辑中的内容")

        ChatDraftSession("active", store).persist(state.draftTextForPersistence(), editing = false)

        val reopened = ChatInputState()
        ChatDraftSession("active", store).restoreInto("", editing = false)?.let(reopened::setMessageText)
        assertEquals("尚未经过防抖的下一条消息", reopened.draftTextForPersistence())
        assertEquals("另一会话", store.read("other"))
    }

    @Test
    fun `without a prior draft the history edit never creates a new draft`() {
        val state = ChatInputState()
        state.beginEdit(Uuid.random(), listOf(UIMessagePart.Text("历史消息")))
        assertEquals("", state.draftTextForPersistence())

        state.resetAfterSubmit()

        assertEquals(emptyList<UIMessagePart>(), state.getContents())
    }

    @Test
    fun `reasoning and text message allows editing reasoning in place`() {
        val reasoning = UIMessagePart.Reasoning("old thought")
        val state = editing(listOf(reasoning, UIMessagePart.Text("answer")))

        assertNotNull(state.editingReasoning)
        assertEquals(emptyList<UIMessagePart>(), state.messageContent)

        state.editingReasoning!!.setTextAndPlaceCursorAtEnd("new thought")
        state.textContent.setTextAndPlaceCursorAtEnd("new answer")

        assertEquals(
            listOf(reasoning.copy(reasoning = "new thought"), UIMessagePart.Text("new answer")),
            state.getContents(),
        )
    }

    @Test
    fun `blank reasoning is dropped`() {
        val state = editing(listOf(UIMessagePart.Reasoning("old thought"), UIMessagePart.Text("answer")))

        state.editingReasoning!!.setTextAndPlaceCursorAtEnd("  ")

        assertEquals(listOf(UIMessagePart.Text("answer")), state.getContents())
    }

    @Test
    fun `signed reasoning is not editable and kept as is`() {
        val reasoning = UIMessagePart.Reasoning(
            reasoning = "thought",
            metadata = buildJsonObject { put("signature", JsonPrimitive("sig")) },
        )
        val state = editing(listOf(reasoning, UIMessagePart.Text("answer")))

        assertNull(state.editingReasoning)
        state.textContent.setTextAndPlaceCursorAtEnd("new answer")

        assertEquals(listOf(reasoning, UIMessagePart.Text("new answer")), state.getContents())
    }

    @Test
    fun `message with other parts is not editable`() {
        val state = editing(
            listOf(
                UIMessagePart.Reasoning("thought"),
                UIMessagePart.Text("answer"),
                UIMessagePart.Image("file:///image.png"),
            )
        )

        assertNull(state.editingReasoning)
    }

    @Test
    fun `clear input resets reasoning editing`() {
        val state = editing(listOf(UIMessagePart.Reasoning("thought"), UIMessagePart.Text("answer")))

        state.clearInput()

        assertNull(state.editingReasoning)
    }

    @Test
    fun `cancelling an edit keeps newly added attachments and the draft`() {
        val state = ChatInputState()
        state.setMessageText("没发出去的话")
        state.addFiles(listOf(UIMessagePart.Document("file:///before-edit.pdf", "before-edit.pdf", "application/pdf")))
        state.beginEdit(
            Uuid.random(),
            listOf(UIMessagePart.Text("历史原文"), UIMessagePart.Document("file:///history.pdf", "history.pdf", "application/pdf")),
        )
        state.addFiles(listOf(UIMessagePart.Document("file:///added.pdf", "added-while-editing.pdf", "application/pdf")))

        state.cancelEdit()

        val docs = state.getContents().filterIsInstance<UIMessagePart.Document>().map { it.fileName }
        assertEquals(listOf("before-edit.pdf", "added-while-editing.pdf"), docs)
        assertEquals("没发出去的话", state.draftTextForPersistence())
    }

    @Test
    fun `submitting an edit restores the earlier draft but never duplicates the attachments`() {
        val state = ChatInputState()
        state.setMessageText("没发出去的话")
        state.addFiles(listOf(UIMessagePart.Document("file:///before-edit.pdf", "before-edit.pdf", "application/pdf")))
        state.beginEdit(
            Uuid.random(),
            listOf(UIMessagePart.Text("历史原文"), UIMessagePart.Document("file:///history.pdf", "history.pdf", "application/pdf")),
        )
        state.addFiles(listOf(UIMessagePart.Document("file:///added.pdf", "added-while-editing.pdf", "application/pdf")))

        state.resetAfterSubmit()

        val docs = state.getContents().filterIsInstance<UIMessagePart.Document>().map { it.fileName }
        assertEquals(listOf("before-edit.pdf"), docs)
        assertEquals("没发出去的话", state.draftTextForPersistence())
    }
}
