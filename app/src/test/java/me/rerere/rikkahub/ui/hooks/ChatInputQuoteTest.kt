package me.rerere.rikkahub.ui.hooks

import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * RM-016：引用回复。
 *
 * 引用最终是用户消息正文的一部分（Markdown 引用块），这样历史、导出、跨端预览都能原样显示，
 * 不需要再给消息 schema 加字段。
 */
class ChatInputQuoteTest {

    private fun textOf(state: ChatInputState): String =
        (state.getContents().first() as UIMessagePart.Text).text

    @Test
    fun `quoted paragraph is sent before the typed text`() {
        val state = ChatInputState()
        state.setMessageText("我的看法")
        state.quote("第一行\n第二行")

        assertEquals("> 第一行\n> 第二行\n\n我的看法", textOf(state))
    }

    @Test
    fun `cancel removes the quote without touching the draft`() {
        val state = ChatInputState()
        state.setMessageText("还没发的话")
        state.quote("被引用的内容")

        state.clearQuote()

        assertNull(state.quotedText)
        assertEquals(listOf(UIMessagePart.Text("还没发的话")), state.getContents())
    }

    @Test
    fun `editing a history message ignores quotes`() {
        val state = ChatInputState()
        state.beginEdit(Uuid.random(), listOf(UIMessagePart.Text("原文")))
        state.quote("插进来的引用")

        assertNull(state.quotedText)
        assertEquals(listOf(UIMessagePart.Text("原文")), state.getContents())
    }

    @Test
    fun `the entire selection is sent even beyond the preview`() {
        val state = ChatInputState()
        state.setMessageText("继续")
        val selection = "字".repeat(1_200) + "👩‍💻（末尾）"
        state.quote(selection)

        assertEquals(selection, state.quotedText)
        assertEquals("> $selection\n\n继续", textOf(state))
    }

    @Test
    fun `quote keeps source whitespace and line endings without changing draft`() {
        val state = ChatInputState()
        state.setMessageText("草稿")
        val selection = "  第一行  \r\n\r\n\t第二行 \n"
        state.quote(selection)
        state.quote(" \n\t")

        assertEquals(selection, state.quotedText)
        assertEquals(">   第一行  \r\n> \r\n> \t第二行 \n> \n\n草稿", textOf(state))
    }

    @Test
    fun `quote only is not treated as a sendable message`() {
        val state = ChatInputState()
        state.quote("只引用不说话")

        // 引用不是独立消息，必须等用户输入正文或附件
        assertTrue(state.isEmpty())
    }

    @Test
    fun `sending clears the quote together with the text`() {
        val state = ChatInputState()
        state.setMessageText("发出去")
        state.quote("引用")

        state.clearInput()

        assertNull(state.quotedText)
    }
}
