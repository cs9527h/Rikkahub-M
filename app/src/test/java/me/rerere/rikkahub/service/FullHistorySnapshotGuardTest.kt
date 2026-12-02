package me.rerere.rikkahub.service

import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.model.Conversation
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * 写入/差异守卫：窗口态不能落库，也不能当差异基准。
 * `Conversation.files` 由节点推导，拿窗口做差异会把数据库里仍在的节点和附件判成「已删除」。
 */
class FullHistorySnapshotGuardTest {

    private fun conversation(complete: Boolean, nodes: Int = 3): Conversation {
        val full = Conversation.ofId(Uuid.random()).updateCurrentMessages(
            (0 until nodes).map { UIMessage.user("m$it") }
        )
        return if (complete) full else full.copy(
            messageNodes = full.messageNodes.takeLast(1),
            historyStart = nodes - 1,
            historyTotal = nodes,
            historyComplete = false,
        )
    }

    @Test
    fun `windowed current is refused`() {
        val window = conversation(complete = false)
        val failure = assertThrows(IllegalStateException::class.java) {
            requireFullHistorySnapshot(window, conversation(complete = true))
        }
        assertTrue(failure.message!!.contains("windowed conversation"))
    }

    @Test
    fun `windowed baseline is refused even when current is full`() {
        val failure = assertThrows(IllegalStateException::class.java) {
            requireFullHistorySnapshot(conversation(complete = true), conversation(complete = false))
        }
        assertTrue(failure.message!!.contains("windowed baseline"))
    }

    @Test
    fun `first write has no previous snapshot and is allowed`() {
        requireFullHistorySnapshot(conversation(complete = true), null)
    }

    @Test
    fun `full to full write is allowed`() {
        requireFullHistorySnapshot(conversation(complete = true), conversation(complete = true))
    }
}
