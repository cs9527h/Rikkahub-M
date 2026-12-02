package me.rerere.rikkahub.ui.pages.chat

import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.data.model.toMessageNode
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.uuid.Uuid

class ChatPageSearchTargetTest {
    private val first = UIMessage.assistant("第一个回答")
    private val second = UIMessage.assistant("第二个回答")
    private val node = MessageNode(messages = listOf(first, second), selectIndex = 0)

    @Test
    fun `search hit selects the branch that actually contains the message`() {
        assertEquals(1, branchIndexOf(node, second.id))
    }

    @Test
    fun `current branch reports its own index so no write is issued`() {
        assertEquals(0, branchIndexOf(node, first.id))
    }

    @Test
    fun `deleted message or absent target resolves to no branch`() {
        assertEquals(-1, branchIndexOf(node, Uuid.random()))
        assertEquals(-1, branchIndexOf(node, null))
    }

    @Test
    fun `single message node still resolves through the same rule`() {
        val single = UIMessage.user("只有一条").toMessageNode()
        assertEquals(0, branchIndexOf(single, single.messages.first().id))
    }
}
