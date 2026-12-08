package me.rerere.rikkahub.data.ai.cache

import me.rerere.rikkahub.data.ai.transformers.unreachableWorkspacePrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回归：远程工作区连不上时，注入系统提示词的占位文本必须与当次探测的异常文本解耦。
 *
 * 一次 SSH / 超时重试的 `error.message`（重试序号、时间戳、异常类名、超时描述）每轮都可能变；
 * 它落在系统提示词里就会改掉稳定前缀，整段提示词缓存失效。原始异常只进本地日志，
 * 模型可见的那段必须是逐字稳定的占位说明。
 */
class UnreachableWorkspacePrefixTest {

    @Test
    fun `unreachable prompt does not carry the per-attempt error message`() {
        val first = unreachableWorkspacePrompt("demo", "u@host", "/workspace")
        val second = unreachableWorkspacePrompt("demo", "u@host", "/workspace")

        // 同一工作区、同一目录，两次探测（哪怕底层异常不同）给出的系统提示必须逐字一致。
        assertEquals("不可达占位提示必须稳定", first, second)
        assertTrue(first.contains("unreachable"))
        assertFalse(first.contains("timeout"))
        assertFalse(first.contains("IOException"))
        assertFalse(first.contains("Connection refused"))
    }

    @Test
    fun `unreachable prompt still records the stable identity facts`() {
        val prompt = unreachableWorkspacePrompt("ledger", "ops@10.0.0.8", "/srv/ledger")
        assertTrue(prompt.contains("ledger"))
        assertTrue(prompt.contains("ops@10.0.0.8"))
        assertTrue(prompt.contains("/srv/ledger"))
        assertTrue(prompt.contains("Workspace tools will fail"))
    }
}
