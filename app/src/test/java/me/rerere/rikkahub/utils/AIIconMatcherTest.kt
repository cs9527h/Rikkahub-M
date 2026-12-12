package me.rerere.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 移植上游 1faa51c3：百灵规则原来按子串匹配 ling/ring，Inkling、spring、scoring
 * 等名字都会命中；改为要求 ling/ring 作为独立的词出现。
 */
class AIIconMatcherTest {

    @Test
    fun `thinking machines models match thinking machines icon`() {
        listOf(
            "Inkling-2-Mini",
            "thinkingmachines/inkling-2",
            "Thinking Machines",
        ).forEach { name ->
            assertEquals(name, "thinkingmachines.svg", computeAIIconByName(name))
        }
    }

    @Test
    fun `ling and ring models match ling icon`() {
        listOf(
            "Ling-1T",
            "ling-flash-2.0",
            "inclusionAI/Ling-mini-2.0",
            "Ring-1T",
            "inclusionAI/Ring-flash-2.0",
            "ring 2",
            "百灵",
        ).forEach { name ->
            assertEquals(name, "ling.png", computeAIIconByName(name))
        }
    }

    @Test
    fun `words containing ling or ring do not match ling icon`() {
        listOf(
            "Inkling-2-Mini",
            "spring-model",
            "scoring-v1",
            "kling-v2",
            "lingo-7b",
        ).forEach { name ->
            assertNotEquals(name, "ling.png", computeAIIconByName(name))
        }
    }

    @Test
    fun `happywan video model uses the qwen icon`() {
        // 回归上游 be3c8ba21：happywan 是通义家族的视频模型，此前没有命中任何规则
        listOf("happywan", "wan/happywan", "HappyWan-v1").forEach { name ->
            assertEquals(name, "qwen-color.svg", computeAIIconByName(name))
        }
    }
}
