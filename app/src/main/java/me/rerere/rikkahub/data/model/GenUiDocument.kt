package me.rerere.rikkahub.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import me.rerere.rikkahub.utils.JsonInstant

/**
 * 版本化声明式 UI 文档。
 *
 * 这里故意不使用多态序列化：模型或旧版本可能送来未知控件，解析层必须能降级成文本而不是整页失败。
 * 文档由工作区工具写入 `.rikkahub/ui.json`，渲染前统一走 [GenUiDocumentCodec] 的大小、深度、
 * 节点数、字符串长度和 ID 唯一性校验。
 */
@Serializable
data class GenUiDocument(
    val version: Int = 1,
    val title: String = "",
    val root: GenUiNode,
)

@Serializable
data class GenUiNode(
    val type: String,
    val id: String,
    val text: String = "",
    val label: String = "",
    val placeholder: String = "",
    val required: Boolean = false,
    val options: List<GenUiOption> = emptyList(),
    val children: List<GenUiNode> = emptyList(),
    val chart: GenUiChart? = null,
    val flow: GenUiFlow? = null,
) {
    val kind: GenUiNodeKind get() = GenUiNodeKind.fromWire(type)
}

@Serializable
data class GenUiOption(val value: String, val label: String)

@Serializable
data class GenUiChart(
    val kind: String = "bar",
    val labels: List<String> = emptyList(),
    val values: List<Double> = emptyList(),
    val description: String = "",
)

@Serializable
data class GenUiFlow(
    val nodes: List<GenUiFlowNode> = emptyList(),
    val edges: List<GenUiFlowEdge> = emptyList(),
    val description: String = "",
)

@Serializable
data class GenUiFlowNode(val id: String, val label: String, val x: Float = 0f, val y: Float = 0f)

@Serializable
data class GenUiFlowEdge(val from: String, val to: String, val label: String = "")

enum class GenUiNodeKind(val wire: String) {
    COLUMN("column"),
    ROW("row"),
    CARD("card"),
    TEXT("text"),
    INPUT("input"),
    TEXTAREA("textarea"),
    SELECT("select"),
    TOGGLE("toggle"),
    BUTTON("button"),
    CHART("chart"),
    FLOW("flow"),
    DIVIDER("divider"),
    UNKNOWN("unknown");

    companion object {
        fun fromWire(value: String): GenUiNodeKind {
            val normalized = value.trim().lowercase()
            return entries.firstOrNull { it.wire == normalized } ?: UNKNOWN
        }
    }
}

data class GenUiAction(val controlId: String, val values: Map<String, String>)

sealed interface GenUiParseResult {
    data class Success(val document: GenUiDocument) : GenUiParseResult
    data class Failure(val reason: String) : GenUiParseResult
}

object GenUiDocumentCodec {
    const val MAX_BYTES = 64 * 1024
    const val MAX_NODES = 200
    const val MAX_DEPTH = 8
    const val MAX_STRING = 4096

    fun parse(raw: String): GenUiParseResult {
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
            return GenUiParseResult.Failure("UI 文档超过 ${MAX_BYTES / 1024}KB 上限")
        }
        val document = try {
            JsonInstant.decodeFromString<GenUiDocument>(raw)
        } catch (error: Exception) {
            return GenUiParseResult.Failure("JSON 解析失败：${error.message ?: "格式不正确"}")
        }
        if (document.version != 1) {
            return GenUiParseResult.Failure("不支持的 UI 协议版本：${document.version}")
        }
        val ids = mutableSetOf<String>()
        var count = 0
        fun validate(node: GenUiNode, depth: Int): String? {
            count++
            if (count > MAX_NODES) return "控件数量超过 $MAX_NODES"
            if (depth > MAX_DEPTH) return "控件嵌套超过 $MAX_DEPTH 层"
            if (node.id.isBlank()) return "控件缺少 id"
            if (!ids.add(node.id)) return "控件 id 重复：${node.id}"
            if (node.text.length > MAX_STRING || node.label.length > MAX_STRING || node.placeholder.length > MAX_STRING) {
                return "控件文本超过 $MAX_STRING 字符"
            }
            if (node.kind == GenUiNodeKind.SELECT && node.options.isEmpty()) {
                return "下拉控件 ${node.id} 没有选项"
            }
            if (node.kind == GenUiNodeKind.CHART) {
                val chart = node.chart ?: return "图表控件 ${node.id} 缺少数据"
                if (chart.labels.size != chart.values.size) return "图表 ${node.id} 标签与数据数量不一致"
                if (chart.labels.any { it.length > MAX_STRING }) return "图表 ${node.id} 标签过长"
            }
            if (node.kind == GenUiNodeKind.FLOW) {
                val flow = node.flow ?: return "流程图 ${node.id} 缺少节点"
                if (flow.nodes.size > MAX_NODES) return "流程图 ${node.id} 节点过多"
                val flowIds = flow.nodes.map { it.id }.toSet()
                if (flowIds.size != flow.nodes.size) return "流程图 ${node.id} 节点 id 重复"
                if (flow.edges.any { it.from !in flowIds || it.to !in flowIds }) {
                    return "流程图 ${node.id} 引用了不存在的节点"
                }
            }
            for (child in node.children) {
                validate(child, depth + 1)?.let { return it }
            }
            return null
        }
        validate(document.root, 1)?.let { return GenUiParseResult.Failure(it) }
        return GenUiParseResult.Success(document)
    }
}

/** 可恢复的表单状态：不持有 Compose 状态，便于单元测试“提交只读、不产生隐式副作用”。 */
class GenUiFormState(initial: Map<String, String> = emptyMap()) {
    private val values = initial.toMutableMap()

    fun value(id: String): String = values[id].orEmpty()

    fun set(id: String, value: String) {
        values[id] = value.take(GenUiDocumentCodec.MAX_STRING)
    }

    fun snapshot(): Map<String, String> = values.toMap()

    fun validate(document: GenUiDocument): List<String> {
        val missing = mutableListOf<String>()
        fun walk(node: GenUiNode) {
            if (node.kind == GenUiNodeKind.INPUT || node.kind == GenUiNodeKind.TEXTAREA ||
                node.kind == GenUiNodeKind.SELECT || node.kind == GenUiNodeKind.TOGGLE
            ) {
                if (node.required && values[node.id].isNullOrBlank()) {
                    missing += (node.label.ifBlank { node.id })
                }
            }
            node.children.forEach(::walk)
        }
        walk(document.root)
        return missing
    }
}
