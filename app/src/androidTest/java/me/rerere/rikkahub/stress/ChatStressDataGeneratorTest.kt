package me.rerere.rikkahub.stress

import android.os.Bundle
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.db.entity.ConversationEntity
import me.rerere.rikkahub.data.db.entity.MessageNodeEntity
import me.rerere.rikkahub.utils.JsonInstant
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.uuid.Uuid

/**
 * 真机长会话数据生成器。只由 scripts/perf/run-physical-stress.sh 通过 instrumentation 调用，
 * 不进入生产 UI，也不会自动运行。
 *
 * 参数：
 * - messageCount: 100 / 1000 / 10000
 * - keepExisting: true 时保留已有的 [STRESS] 会话；默认只清理由本工具创建的会话
 *
 * 生成的是真实 Room 行（conversationentity + message_node），不是截图或内存假数据。
 */
@RunWith(AndroidJUnit4::class)
class ChatStressDataGeneratorTest {
    @Test
    fun generate() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        // 普通 androidTest 全量回归会跑到本类；没有显式参数时只跳过，不生成任何数据。
        val count = args.getString("messageCount")?.toIntOrNull() ?: run {
            Log.i("RMStress", "skipped: pass -e messageCount 100|1000|10000|20000")
            return@runBlocking
        }
        require(count in setOf(100, 1000, 10000, 20000)) { "messageCount must be 100/1000/10000/20000" }
        val context = instrumentation.targetContext
        val db = AppDatabaseFactory.create(context)
        val started = System.currentTimeMillis()
        val conversationId = Uuid.random().toString()
        val titlePrefix = "[STRESS] ${count} messages"

        try {
            if (args.getString("keepExisting") != "true") {
                db.conversationDao().getAllIds()
                    .forEach { id ->
                        db.conversationDao().getConversationById(id)?.let { entity ->
                            if (entity.title.startsWith("[STRESS]")) {
                                db.messageNodeDao().deleteByConversation(id)
                                db.conversationDao().delete(entity)
                            }
                        }
                    }
            }

            val now = System.currentTimeMillis()
            db.conversationDao().insert(
                ConversationEntity(
                    id = conversationId,
                    assistantId = "0950e2dc-9bd5-4801-afa3-aa887aa36b4e",
                    title = "$titlePrefix ${java.time.Instant.now()}",
                    nodes = "[]",
                    createAt = now,
                    updateAt = now,
                    chatSuggestions = "[]",
                    isPinned = false,
                )
            )

            val chunk = 500
            var index = 0
            while (index < count) {
                val end = minOf(index + chunk, count)
                db.messageNodeDao().insertAll(
                    (index until end).map { i ->
                        val role = if (i % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT
                        val text = buildString {
                            append("压力测试消息 #").append(i).append('\n')
                            append("公式：").append('$')
                            append("x^2 + y^2 = z^2")
                            append('$').append('\n')
                            append("| 列A | 列B |\n| --- | --- |\n| ").append(i).append(" | ok |\n")
                            if (i % 10 == 0) {
                                append("```kotlin\nfun stress$i() = ").append(i).append("\n```")
                            }
                        }
                        MessageNodeEntity(
                            id = Uuid.random().toString(),
                            conversationId = conversationId,
                            nodeIndex = i,
                            messages = JsonInstant.encodeToString(
                                listOf(UIMessage(role = role, parts = listOf(UIMessagePart.Text(text))))
                            ),
                            selectIndex = 0,
                        )
                    }
                )
                index = end
            }

            val elapsed = System.currentTimeMillis() - started
            val report = JSONObject()
                .put("conversationId", conversationId)
                .put("messageCount", count)
                .put("elapsedMs", elapsed)
                .put("database", context.getDatabasePath("rikka_hub").absolutePath)
                .put("generatedAt", java.time.Instant.now().toString())
                .put("status", "ok")
            File(context.filesDir, "stress-report.json").writeText(report.toString(2))
            Log.i("RMStress", report.toString())
            instrumentation.sendStatus(0, Bundle().apply { putString("stressReport", report.toString()) })
        } finally {
            db.close()
        }
    }
}
