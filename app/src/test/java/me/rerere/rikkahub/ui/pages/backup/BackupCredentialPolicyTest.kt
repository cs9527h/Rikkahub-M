package me.rerere.rikkahub.ui.pages.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.sync.BackupManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-045：备份是否携带凭据。
 *
 * 产品口径是「默认带、可主动排除」，所以这里既锁默认值，也锁旧设置文件的反序列化结果，
 * 避免以后改动默认值时悄悄改变老用户的备份内容。
 */
class BackupCredentialPolicyTest {

    @Test
    fun `backups include credentials by default`() {
        assertTrue(Settings().backupReminderConfig.includeCredentialsInBackup)
        assertFalse(Settings().backupReminderConfig.excludeCredentialsFromBackup)
    }

    @Test
    fun `turning the option on excludes credentials from every target`() {
        val settings = Settings().let { current ->
            current.copy(
                backupReminderConfig = current.backupReminderConfig.copy(
                    excludeCredentialsFromBackup = true,
                )
            )
        }
        assertFalse(settings.backupReminderConfig.includeCredentialsInBackup)
    }

    @Test
    fun `old settings files without the field keep including credentials`() {
        // 这个字段是本轮新增的；老版本导出的 settings.json 里没有它。
        val decoded = Json { ignoreUnknownKeys = true }.decodeFromString<Settings>("{}")
        assertFalse(decoded.backupReminderConfig.excludeCredentialsFromBackup)
        assertTrue(decoded.backupReminderConfig.includeCredentialsInBackup)
    }

    @Test
    fun `explicit value survives a settings round trip`() {
        val settings = Settings().let { current ->
            current.copy(
                backupReminderConfig = current.backupReminderConfig.copy(
                    excludeCredentialsFromBackup = true,
                )
            )
        }
        val encoded = Json.encodeToString(Settings.serializer(), settings)
        val decoded = Json.decodeFromString<Settings>(encoded)
        assertTrue(decoded.backupReminderConfig.excludeCredentialsFromBackup)
        assertFalse(decoded.backupReminderConfig.includeCredentialsInBackup)
    }

    @Test
    fun `saved exclusion redacts settings in a new archive after reload`() {
        val json = Json { ignoreUnknownKeys = true }
        val saved = json.decodeFromString<Settings>(
            """{"backupReminderConfig":{"excludeCredentialsFromBackup":true}}"""
        )
        val input = json.parseToJsonElement(
            """{"providers":[{"id":"example","apiKey":"SYNTHETIC_KEY","oauth":{"accessToken":"SYNTHETIC_TOKEN"}}]}"""
        ).jsonObject

        val output = BackupManager.portableSettings(
            input,
            includeCredentials = saved.backupReminderConfig.includeCredentialsInBackup,
        ).toString()

        assertTrue(output.contains("example"))
        assertFalse(output.contains("SYNTHETIC_KEY"))
        assertFalse(output.contains("SYNTHETIC_TOKEN"))
    }
}
