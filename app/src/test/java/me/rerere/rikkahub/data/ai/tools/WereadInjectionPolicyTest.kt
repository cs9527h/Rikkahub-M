package me.rerere.rikkahub.data.ai.tools

import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 预制扩展的「未授权零注入」口径。
 *
 * 微信读书的 5 个工具必须有用户自己的 Key 才允许进入模型上下文：
 * 只有技能开关、没有凭据时注入，等于把一堆必然 401 的工具塞进请求，
 * 既浪费 Token 也让模型误判权限。
 */
class WereadInjectionPolicyTest {

    @Test
    fun `no tools when skill is off`() {
        assertFalse(
            ChatToolFactory.shouldInjectWereadTools(
                Assistant(enabledSkills = emptySet()),
                Settings(wereadApiKey = "wrk-123"),
            ),
        )
    }

    @Test
    fun `no tools when skill is on but key is blank`() {
        assertFalse(
            ChatToolFactory.shouldInjectWereadTools(
                Assistant(enabledSkills = setOf("weread")),
                Settings(wereadApiKey = "  "),
            ),
        )
    }

    @Test
    fun `tools injected only when skill is on and key present`() {
        assertTrue(
            ChatToolFactory.shouldInjectWereadTools(
                Assistant(enabledSkills = setOf("weread")),
                Settings(wereadApiKey = "wrk-123"),
            ),
        )
    }
}
