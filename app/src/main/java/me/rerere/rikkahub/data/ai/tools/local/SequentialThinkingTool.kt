package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import java.util.concurrent.ConcurrentHashMap

/**
 * 顺序思考（Sequential Thinking）的原生实现。
 *
 * 官方只有 stdio/npx 版本，Android 端没有 Node 运行时；与其装一个连不上的 HTTP 服务，
 * 不如用本地工具实现同样的协议：逐步记录思考、支持修订与分支，并把进度回给模型。
 * 状态只在进程内保留（按分支限长），会话重开后从头开始。
 */
internal fun buildSequentialThinkingTool(): Tool = Tool(
    name = "sequential_thinking",
    description = """
        Break a complex problem into ordered, revisable thinking steps.
        Call repeatedly: each call records one thought and returns progress.
        Use isRevision/revisesThought to correct an earlier step, or branchFromThought/branchId to explore an alternative.
        This runs fully on-device; no Node.js or network is required.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("thought", buildJsonObject {
                    put("type", "string")
                    put("description", "The current thinking step.")
                })
                put("thoughtNumber", buildJsonObject {
                    put("type", "integer")
                    put("description", "1-based index of this thought.")
                })
                put("totalThoughts", buildJsonObject {
                    put("type", "integer")
                    put("description", "Estimated total thoughts; revise as you learn more.")
                })
                put("nextThoughtNeeded", buildJsonObject {
                    put("type", "boolean")
                    put("description", "False when the reasoning is complete.")
                })
                put("isRevision", buildJsonObject {
                    put("type", "boolean")
                    put("description", "True when correcting an earlier thought.")
                })
                put("revisesThought", buildJsonObject {
                    put("type", "integer")
                    put("description", "Which thought number is being revised.")
                })
                put("branchFromThought", buildJsonObject {
                    put("type", "integer")
                    put("description", "Thought number this branch starts from.")
                })
                put("branchId", buildJsonObject {
                    put("type", "string")
                    put("description", "Branch identifier; omit for the main line.")
                })
            },
            required = listOf("thought", "thoughtNumber", "totalThoughts", "nextThoughtNeeded"),
        )
    },
    execute = { args ->
        val result = SequentialThinkingStore.record(args.jsonObject)
        listOf(UIMessagePart.Text(result.toString()))
    },
)

/** 进程内的思考记录；按分支隔离并限长，避免长会话无限增长。 */
internal object SequentialThinkingStore {
    private const val MAX_THOUGHTS_PER_BRANCH = 200
    private const val MAX_BRANCHES = 16

    private data class Thought(
        val number: Int,
        val text: String,
        val isRevision: Boolean,
        val revisesThought: Int?,
    )

    private val branches = ConcurrentHashMap<String, MutableList<Thought>>()

    fun record(args: JsonObject): JsonObject {
        val thought = args.string("thought").orEmpty()
        val number = args.int("thoughtNumber") ?: (size() + 1)
        val total = (args.int("totalThoughts") ?: number).coerceAtLeast(number)
        val nextNeeded = args.boolean("nextThoughtNeeded") ?: true
        val isRevision = args.boolean("isRevision") ?: false
        val revises = args.int("revisesThought")
        val branchId = args.string("branchId")?.takeIf { it.isNotBlank() } ?: "main"

        if (branches.size >= MAX_BRANCHES && !branches.containsKey(branchId)) {
            branches.keys.firstOrNull()?.let(branches::remove)
        }
        val list = branches.computeIfAbsent(branchId) { mutableListOf() }
        synchronized(list) {
            list.removeAll { it.number == number && isRevision }
            list += Thought(number, thought, isRevision, revises)
            if (list.size > MAX_THOUGHTS_PER_BRANCH) {
                list.subList(0, list.size - MAX_THOUGHTS_PER_BRANCH).clear()
            }
        }

        return buildJsonObject {
            put("branchId", branchId)
            put("thoughtNumber", number)
            put("totalThoughts", total)
            put("nextThoughtNeeded", nextNeeded)
            put("recordedThoughts", size())
            put("isRevision", isRevision)
            revises?.let { put("revisesThought", it) }
            put("nextStep", if (nextNeeded) {
                "Continue with thought ${number + 1}."
            } else {
                "Reasoning complete. Summarize the conclusion and act on it."
            })
        }
    }

    private fun size(): Int = branches.values.sumOf { it.size }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.boolean(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    /** 仅测试使用：清空进程内状态。 */
    internal fun reset() = branches.clear()
}
