package me.rerere.rikkahub.data.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest

/** Content identity deliberately excludes ZIP timestamps, salts and operational backup counters. */
internal object BackupFingerprint {
    private val volatileStatus = setOf(
        "lastBackupTime",
        "lastAutoBackupTime",
        "lastAutoBackupError",
        "autoBackupStates",
    )

    /**
     * 顶层运行态字段：每日一句的正文/槽位/时间戳/报错与更新检查禁用截止时间会随使用自行变化，
     * 不代表备份相关配置被改动。纳入指纹会让这些易变状态每次都判定「内容已变」，触发一次本可避免的
     * 远程整包上传（流量/电量）。它们仍照常写进备份包，只是不参与内容一致性比较。
     */
    private val volatileTopLevel = setOf(
        "dailyQuoteText",
        "dailyQuoteSlot",
        "dailyQuoteUpdatedAt",
        "dailyQuoteError",
        "dailyQuoteAttemptAt",
        // 每日一句的去重历史同样每次生成都会变；它不是用户配置，纳入指纹会误触发远程整包上传。
        "dailyQuoteHistory",
        "updateCheckDisabledUntilEpochMillis",
    )

    fun calculate(kind: BackupKind, entries: List<BackupManifestEntry>, settingsJson: String?): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun append(value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            // Explicit length delimiters prevent ambiguous concatenation.
            digest.update(java.nio.ByteBuffer.allocate(8).putLong(bytes.size.toLong()).array())
            digest.update(bytes)
        }
        append("rikkahub-backup-content-v1")
        append(kind.wireName)
        for (entry in entries.sortedBy { it.path }) {
            append(entry.path)
            if (entry.path == "settings.json" && settingsJson != null) {
                val root = Json.parseToJsonElement(settingsJson) as? JsonObject
                    ?: error("设置备份不是 JSON 对象")
                val cleaned = (root - "launchCount").toMutableMap()
                cleaned.keys.removeAll(volatileTopLevel)
                (root["backupReminderConfig"] as? JsonObject)?.let { status ->
                    val meaningful = JsonObject(status.filterKeys { it !in volatileStatus })
                    if (meaningful.isEmpty()) {
                        cleaned.remove("backupReminderConfig")
                    } else {
                        cleaned["backupReminderConfig"] = meaningful
                    }
                }
                append(canonical(JsonObject(cleaned)))
            } else {
                append(entry.size.toString())
                append(entry.sha256)
            }
        }
        return "v1:" + BackupManifest.hex(digest.digest())
    }

    private fun canonical(value: JsonElement): String = when (value) {
        is JsonObject -> value.toSortedMap().entries.joinToString(",", "{", "}") { (key, child) ->
            kotlinx.serialization.json.JsonPrimitive(key).toString() + ":" + canonical(child)
        }
        is JsonArray -> value.joinToString(",", "[", "]") { canonical(it) }
        else -> value.toString()
    }
}
