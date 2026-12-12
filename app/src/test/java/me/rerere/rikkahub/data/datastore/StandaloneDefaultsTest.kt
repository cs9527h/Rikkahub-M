package me.rerere.rikkahub.data.datastore

import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.data.model.Assistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StandaloneDefaultsTest {
    @Test fun defaultAssistantHasNoServerModel() {
        assertEquals(1, DEFAULT_ASSISTANTS.size)
        // 与上游一致：内置助手名字留空，界面按 stringResource 显示「默认助手 / Default Assistant」
        assertEquals("", DEFAULT_ASSISTANTS.single().name)
        assertEquals(me.rerere.rikkahub.data.model.Avatar.Dummy, DEFAULT_ASSISTANTS.single().avatar)
        assertNull(DEFAULT_ASSISTANTS.single().chatModelId)
        assertFalse(DEFAULT_PROVIDERS.any { it.id == LEGACY_MATE_PROVIDER_ID })
    }

    @Test fun invalidAutomaticBackupIntervalsAreClampedInsteadOfBreakingEveryRun() {
        val normalized = Settings(
            backupReminderConfig = BackupReminderConfig(
                autoSettingsIntervalHours = 0,
                autoChatsIntervalHours = -24,
            ),
        ).normalized()
        assertEquals(1, normalized.backupReminderConfig.autoSettingsIntervalHours)
        assertEquals(1, normalized.backupReminderConfig.autoChatsIntervalHours)
    }

    @Test fun importedQuoteHistoryIsTrimmedToTheDedupWindow() {
        // 旧备份恢复可能带来超长历史；去重只需要最近 30 条，不能让它无限增长
        val normalized = Settings(
            dailyQuoteHistory = (1..45).map { if (it % 10 == 0) "" else "第${it}句" },
        ).normalized()
        assertEquals(30, normalized.dailyQuoteHistory.size)
        assertEquals("第45句", normalized.dailyQuoteHistory.last())
        assertFalse(normalized.dailyQuoteHistory.any { it.isBlank() })
    }

    @Test fun upgradingRemovesGatewayNotPersonality() {
        val gateway = ProviderSetting.OpenAI(
            id = LEGACY_MATE_PROVIDER_ID,
            name = "云服务器",
            baseUrl = "",
            chatCompletionsPath = "/chat/stream"
        )
        val assistant = Assistant(
            id = DEFAULT_ASSISTANT_ID,
            name = "李鱼",
            chatModelId = LEGACY_MATE_MODEL_ID,
            systemPrompt = "kept persona"
        )
        val migrated = Settings(
            providers = listOf(gateway),
            assistants = listOf(assistant),
            assistantId = assistant.id,
            chatModelId = LEGACY_MATE_MODEL_ID
        ).normalized()
        assertFalse(migrated.providers.any { it.id == LEGACY_MATE_PROVIDER_ID })
        // 全局 chatModelId 是非空 Uuid，不能置空：有可用模型时回落到本地模型，
        // 没有任何模型时保留旧值但必须解析失败，由引导页提示用户选择模型。
        if (migrated.providers.any { it.models.isNotEmpty() }) {
            assertTrue(migrated.chatModelId != LEGACY_MATE_MODEL_ID)
            assertTrue(migrated.providers.flatMap { it.models }.any { it.id == migrated.chatModelId })
        } else {
            assertNull(migrated.findModelById(migrated.chatModelId))
        }
        assertNull(migrated.getCurrentAssistant().chatModelId)
        assertEquals("kept persona", migrated.getCurrentAssistant().systemPrompt)
        assertTrue(migrated.providers.any { it.name == "DeepSeek" })
    }

    @Test fun mimoProviderShipsBalanceQuery() {
        // 移植上游 82855e960：MIMO 的余额接口独立于默认 /credits，必须随内置提供商一起下发
        val mimo = DEFAULT_PROVIDERS.filterIsInstance<ProviderSetting.OpenAI>().single { it.name == "MIMO" }
        val quota = mimo.quotaQuery
        assertTrue(quota.enabled)
        assertEquals("{{baseUrl}}/platform/balance", quota.url)
        assertEquals("balance_infos[0].total_available", quota.resultPath)
    }
}
