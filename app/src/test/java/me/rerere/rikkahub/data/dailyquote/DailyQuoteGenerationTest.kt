package me.rerere.rikkahub.data.dailyquote

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 有界重试的回归：正常只请求一次，命中近重复才重来一次，绝不超过两次。
 */
class DailyQuoteGenerationTest {
    private val history = listOf(
        "生活不是等待风暴过去，而是学会在雨中跳舞。",
        "相信自己，你可以的。",
        "企鹅的膝盖藏在羽毛下面，所以看起来像不会弯腿。",
    )

    @Test
    fun `a fresh line is accepted on the first attempt`() = runBlocking {
        val result = DailyQuoteGeneration.generateAcceptedQuote(history) { _, _ ->
            "雪落下来的声音比你想象的更轻。"
        }

        assertEquals("雪落下来的声音比你想象的更轻。", result.text)
        assertEquals(1, result.attempts)
        assertTrue(result.accepted)
        assertTrue(result.rejected.isEmpty())
    }

    @Test
    fun `duplicate first attempt triggers exactly one more request`() = runBlocking {
        var calls = 0
        val result = DailyQuoteGeneration.generateAcceptedQuote(history) { _, retryFor ->
            calls += 1
            if (calls == 1) "相信自己，你一定可以的。" else "海上的雾散得比想象慢。"
        }

        assertEquals(2, result.attempts)
        assertEquals(2, calls)
        assertEquals("海上的雾散得比想象慢。", result.text)
        assertEquals(listOf("相信自己，你一定可以的。"), result.rejected)
    }

    @Test
    fun `retry is told what was rejected`() = runBlocking {
        var seenRetryFor: String? = null
        DailyQuoteGeneration.generateAcceptedQuote(history) { _, retryFor ->
            seenRetryFor = retryFor
            if (retryFor == null) "相信自己，你一定可以的。" else "海上的雾散得比想象慢。"
        }

        assertEquals("相信自己，你一定可以的。", seenRetryFor)
    }

    @Test
    fun `history is passed to the prompt but never more than the prompt window`() = runBlocking {
        var seenAvoid: List<String> = emptyList()
        val longHistory = (1..40).map { "第${it}句旧文案" }
        DailyQuoteGeneration.generateAcceptedQuote(longHistory) { avoid, _ ->
            seenAvoid = avoid
            "海上的雾散得比想象慢。"
        }

        assertEquals(DailyQuoteDedup.PROMPT_HISTORY, seenAvoid.size)
        assertEquals("第40句旧文案", seenAvoid.last())
    }

    @Test
    fun `two duplicates give up instead of looping`() = runBlocking {
        var calls = 0
        val result = DailyQuoteGeneration.generateAcceptedQuote(history) { _, _ ->
            calls += 1
            "相信自己，你可以的。"
        }

        assertNull(result.text)
        assertEquals(DailyQuoteGeneration.MAX_ATTEMPTS, result.attempts)
        assertEquals(DailyQuoteGeneration.MAX_ATTEMPTS, calls)
        assertEquals(DailyQuoteGeneration.MAX_ATTEMPTS, result.rejected.size)
        assertTrue(!result.accepted)
    }

    @Test
    fun `half sentence is retried once`() = runBlocking {
        var calls = 0
        val result = DailyQuoteGeneration.generateAcceptedQuote(history) { _, _ ->
            calls += 1
            if (calls == 1) "雪落" else "雪落下来的声音比你想象的更轻。"
        }

        assertEquals(2, result.attempts)
        assertEquals("雪落下来的声音比你想象的更轻。", result.text)
    }

    @Test
    fun `empty output does not consume the only retry silently`() = runBlocking {
        var calls = 0
        val result = DailyQuoteGeneration.generateAcceptedQuote(history) { _, _ ->
            calls += 1
            if (calls == 1) "   " else "海上的雾散得比想象慢。"
        }

        assertEquals(2, result.attempts)
        assertEquals("海上的雾散得比想象慢。", result.text)
        assertTrue(result.rejected.all { it.isNotBlank() })
    }

    @Test
    fun `maximum attempts is exactly two so refresh never adds extra api calls`() {
        assertEquals(2, DailyQuoteGeneration.MAX_ATTEMPTS)
    }
}
