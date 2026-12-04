package me.rerere.rikkahub.ui.pages.assistant.detail

import me.rerere.rikkahub.data.model.Assistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class MemoryShareTargetsTest {
    private val workspace = Uuid.random()

    @Test
    fun `only assistants with their own readable store are listed`() {
        val current = Assistant(name = "当前", id = Uuid.random(), enableMemory = true)
        val private = Assistant(name = "私有", id = Uuid.random(), enableMemory = true)
        val disabled = Assistant(name = "关闭", id = Uuid.random(), enableMemory = false)
        val global = Assistant(name = "全局", id = Uuid.random(), enableMemory = true, useGlobalMemory = true)

        val targets = shareableMemoryTargets(
            current,
            listOf(current, private, disabled, global),
        )

        assertEquals(listOf(private.id), targets.map { it.id })
    }

    @Test
    fun `project peers pointing at the same store collapse to one target`() {
        val current = Assistant(name = "当前", id = Uuid.random(), enableMemory = true, workspaceId = workspace)
        val peerA =
            Assistant(
                name = "A",
                id = Uuid.random(),
                enableMemory = true,
                workspaceId = workspace,
                writeToProjectMemory = true
            )
        val peerB =
            Assistant(
                name = "B",
                id = Uuid.random(),
                enableMemory = true,
                workspaceId = workspace,
                writeToProjectMemory = true
            )
        val other =
            Assistant(
                name = "C",
                id = Uuid.random(),
                enableMemory = true,
                workspaceId = Uuid.random(),
                writeToProjectMemory = true
            )

        val targets = shareableMemoryTargets(current, listOf(peerA, peerB, other))

        assertEquals(2, targets.size)
        assertTrue(targets.any { it.id == peerA.id || it.id == peerB.id })
        assertTrue(targets.any { it.id == other.id })
    }
}
