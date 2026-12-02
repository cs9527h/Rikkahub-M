package me.rerere.rikkahub.data.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatDraftSessionTest {

    private class FakeStore : ChatDraftStore {
        val entries = mutableMapOf<String, String>()

        override fun read(conversationId: String): String? = entries[conversationId]

        override fun write(conversationId: String, text: String) {
            val clean = sanitizeDraft(text)
            if (clean == null) clear(conversationId) else entries[conversationId] = clean
        }

        override fun clear(conversationId: String) {
            entries.remove(conversationId)
        }
    }

    @Test
    fun `restores the draft of its own conversation only`() {
        val store = FakeStore()
        store.write("a", "还没发出去的话")
        store.write("b", "另一个会话的草稿")

        assertEquals("还没发出去的话", ChatDraftSession("a", store).restoreInto("", editing = false))
        assertEquals("另一个会话的草稿", ChatDraftSession("b", store).restoreInto("", editing = false))
        assertNull(ChatDraftSession("c", store).restoreInto("", editing = false))
    }

    @Test
    fun `does not overwrite text that is already in the box`() {
        val store = FakeStore()
        store.write("a", "旧草稿")

        // 页面重建但输入状态还活着：现场的文字更新，不能被旧草稿盖回去
        assertNull(ChatDraftSession("a", store).restoreInto("正在写的新的", editing = false))
    }

    @Test
    fun `never restores or persists while editing a history message`() {
        val store = FakeStore()
        store.write("a", "草稿")
        val session = ChatDraftSession("a", store)

        // 编辑时输入框里是别人发过的原文，既不该被草稿覆盖，也不该写进草稿
        assertNull(session.restoreInto("", editing = true))
        session.persist("被编辑的消息原文", editing = true)
        assertEquals("草稿", store.read("a"))
    }

    @Test
    fun `persists typing and clears it once the message is sent`() {
        val store = FakeStore()
        val session = ChatDraftSession("a", store)

        session.persist("打到一半", editing = false)
        assertEquals("打到一半", store.read("a"))

        // 发送后输入框清空 → 草稿也要跟着没了，否则下次进来凭空冒出来
        session.persist("", editing = false)
        assertNull(store.read("a"))
        assertFalse(store.entries.containsKey("a"))
    }

    @Test
    fun `blank typing is not stored`() {
        val store = FakeStore()
        ChatDraftSession("a", store).persist("   \n  ", editing = false)

        assertTrue(store.entries.isEmpty())
    }

    @Test
    fun `clear removes only the draft of this conversation`() {
        val store = FakeStore()
        store.write("a", "one")
        store.write("b", "two")

        ChatDraftSession("a", store).clear()

        assertNull(store.read("a"))
        assertEquals("two", store.read("b"))
    }

    @Test
    fun `an over-long draft is truncated instead of dropped`() {
        val store = FakeStore()
        ChatDraftSession("a", store).persist("x".repeat(MAX_DRAFT_LENGTH + 100), editing = false)

        assertEquals(MAX_DRAFT_LENGTH, store.read("a")?.length)
    }
}
