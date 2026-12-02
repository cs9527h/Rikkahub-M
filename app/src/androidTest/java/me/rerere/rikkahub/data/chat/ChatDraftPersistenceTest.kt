package me.rerere.rikkahub.data.chat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.ui.hooks.ChatInputState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

/**
 * 草稿持久化的真机（模拟器）侧验证：走真实的 SharedPreferences 文件，
 * 覆盖进程重建、页面重建、会话切换、发送清空、编辑历史消息和异常退出。
 *
 * 每次都用新的 store 实例读，等价于「进程被杀之后重新打开」。
 */
@RunWith(AndroidJUnit4::class)
class ChatDraftPersistenceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val ids = listOf("e2e-draft-a", "e2e-draft-b")

    @Before
    @After
    fun clearDrafts() {
        val store = newStore()
        ids.forEach { store.clear(it) }
    }

    private fun newStore(): ChatDraftStore = SharedPreferencesChatDraftStore(context)

    @Test
    fun `typing survives losing the store instance`() {
        ChatDraftSession(ids[0], newStore()).persist("还没发出去的话", editing = false)

        // 全新的 store + 全新的 session：等价于进程被杀后重进会话
        val restored = ChatDraftSession(ids[0], newStore()).restoreInto("", editing = false)

        assertEquals("还没发出去的话", restored)
    }

    @Test
    fun `switching conversations keeps each draft apart`() {
        ChatDraftSession(ids[0], newStore()).persist("给 A 的", editing = false)
        ChatDraftSession(ids[1], newStore()).persist("给 B 的", editing = false)

        assertEquals("给 A 的", ChatDraftSession(ids[0], newStore()).restoreInto("", editing = false))
        assertEquals("给 B 的", ChatDraftSession(ids[1], newStore()).restoreInto("", editing = false))
    }

    @Test
    fun `sending the message clears the stored draft`() {
        val session = ChatDraftSession(ids[0], newStore())
        session.persist("发出去", editing = false)

        // 发送后输入框被清空，剩下的就是空串
        session.persist("", editing = false)

        assertNull(ChatDraftSession(ids[0], newStore()).restoreInto("", editing = false))
    }

    @Test
    fun `deleting the conversation drops its draft`() {
        newStore().write(ids[0], "删了就没了")

        newStore().clear(ids[0])

        assertNull(ChatDraftSession(ids[0], newStore()).restoreInto("", editing = false))
    }

    @Test
    fun `cancelling an edit brings the half-typed draft back`() {
        val state = ChatInputState()
        state.setMessageText("我自己打的草稿")

        state.beginEdit(Uuid.random(), listOf(UIMessagePart.Text("历史消息原文")))
        assertEquals("历史消息原文", state.textContent.text.toString())

        state.cancelEdit()

        assertEquals("我自己打的草稿", state.textContent.text.toString())
        assertEquals(null, state.editingMessage)
    }

    @Test
    fun `editing a message never writes the original text into the draft`() {
        val session = ChatDraftSession(ids[0], newStore())
        session.persist("我自己打的草稿", editing = false)

        val state = ChatInputState()
        state.setMessageText("我自己打的草稿")
        state.beginEdit(Uuid.random(), listOf(UIMessagePart.Text("历史消息原文")))

        // 防抖回调在编辑态也会触发，必须什么都不写
        session.persist(state.textContent.text.toString(), editing = state.isEditing())

        assertEquals("我自己打的草稿", newStore().read(ids[0]))
    }

    @Test
    fun `an unexpected exit still leaves the last typed text`() {
        // onCleared 里补的那一次写盘：不做防抖，直接落盘
        val state = ChatInputState()
        state.setMessageText("刚打了两个字就被杀了")
        ChatDraftSession(ids[0], newStore()).persist(
            state.textContent.text.toString(),
            editing = state.isEditing(),
        )

        assertEquals(
            "刚打了两个字就被杀了",
            ChatDraftSession(ids[0], newStore()).restoreInto("", editing = false),
        )
    }
}
