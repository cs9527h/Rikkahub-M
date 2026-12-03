package me.rerere.ai.ui

import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageEstimationTest {
    private fun assistant(vararg parts: UIMessagePart) =
        UIMessage(role = MessageRole.ASSISTANT, parts = parts.toList())

    @Test
    fun `reported usage stays provider sourced and is never replaced by an estimate`() {
        val reported = TokenUsage(promptTokens = 1_200, completionTokens = 80, totalTokens = 1_280)
        val message = assistant(UIMessagePart.Text("a rather long reply ".repeat(50)))
            .copy(usage = reported, lastUsage = reported, stepCount = 1)

        val source = message.resolveUsageSource()

        assertEquals(TokenUsageSource.Provider, source.source)
        assertNull(source.estimatedTokens)
        assertSame(reported, message.usage)
        assertSame(reported, message.lastRequestUsage())
    }

    @Test
    fun `an explicitly reported zero stays provider sourced`() {
        val message = assistant(UIMessagePart.Text("hello")).copy(usage = TokenUsage())

        val source = message.resolveUsageSource()

        assertEquals(TokenUsageSource.Provider, source.source)
        assertNull(source.estimatedTokens)
    }

    @Test
    fun `missing usage falls back to a marked estimate`() {
        val text = "The quick brown fox jumps over the lazy dog."
        val message = assistant(UIMessagePart.Text(text))

        val source = message.resolveUsageSource()

        assertEquals(TokenUsageSource.Estimated, source.source)
        assertEquals(estimateTokenCount(text), source.estimatedTokens)
        assertTrue((source.estimatedTokens ?: 0) > 0)
    }

    @Test
    fun `empty replies and media only replies are unavailable`() {
        val replies = listOf(
            assistant(),
            assistant(UIMessagePart.Text("")),
            assistant(UIMessagePart.Image("https://example.com/cat.png")),
            assistant(UIMessagePart.Image("https://example.com/cat.png"), UIMessagePart.Text("   ")),
        )

        replies.forEach { message ->
            val source = message.resolveUsageSource()
            assertEquals(TokenUsageSource.Unavailable, source.source)
            assertNull(source.estimatedTokens)
        }
    }

    @Test
    fun `more text never estimates fewer tokens`() {
        assertEquals(0, estimateTokenCount(""))
        assertEquals(0, estimateTokenCount(" \n\t "))

        val growing = listOf("token", "token token", "token token token", "token token token token")
        val estimates = growing.map(::estimateTokenCount)
        assertEquals(estimates.sorted(), estimates)
        assertTrue(estimates.last() > estimates.first())
    }

    @Test
    fun `chinese text costs more tokens per character than ascii prose`() {
        // 10 个汉字按 1 字 1 Token 计，10 个 ASCII 字母按 4 字符 1 Token 计
        assertTrue(estimateTokenCount("这是一个中文测试字符串") > estimateTokenCount("abcdefghij"))
    }

    @Test
    fun `fenced code is estimated denser than prose with the same body`() {
        val body = "println(value)"

        val prose = estimateTokenCount(body)
        val fenced = estimateTokenCount("```\n$body\n```")

        assertTrue("fenced=$fenced prose=$prose", fenced > prose)
    }

    @Test
    fun `tool arguments are estimated while tool output is not`() {
        val arguments = """{"query":"weather in beijing"}"""
        val tool = UIMessagePart.Tool(
            toolCallId = "call-1",
            toolName = "search",
            input = arguments,
            output = listOf(UIMessagePart.Text("result ".repeat(500))),
        )

        val source = assistant(tool).resolveUsageSource()

        assertEquals(TokenUsageSource.Estimated, source.source)
        assertEquals(estimateTokenCount(arguments), source.estimatedTokens)
    }

    @Test
    fun `reasoning text counts toward the estimate`() {
        val reasoning = "first think about the context window budget"
        val message = assistant(UIMessagePart.Reasoning(reasoning))

        assertEquals(estimateTokenCount(reasoning), message.resolveUsageSource().estimatedTokens)
    }
}
