package me.rerere.rikkahub.data.ai.rm4

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * RM4 富媒体消息协议 v1。
 *
 * 传输格式：聊天正文里的 Markdown 代码块 ```rm4-ui ... ```，块内为 JSON 文档。
 * 协议不绑定任何模型或服务商；普通 Markdown 与历史消息原样保留。
 * 所有解析都做大小/深度/数量/字符串长度校验，解析失败或流式未闭合时回退为原始文本。
 */
@Serializable
data class Rm4RichDocument(
    val version: Int = 1,
    val title: String = "",
    val blocks: List<Rm4RichBlock> = emptyList(),
)

@Serializable
data class Rm4RichBlock(
    val type: String = "",
    val id: String = "",
    /** 同一知识点的语义分组键；同组组件共享参数状态、合并标题与重复控件。 */
    val group: String = "",
    /** 语义角色：explanation/visual/parameters/result/interaction 或 technical/log/debug。 */
    val role: String = "",
    val title: String = "",
    val text: String = "",
    val kind: String = "",
    val labels: List<String> = emptyList(),
    val values: List<Double> = emptyList(),
    val series: List<Rm4Series> = emptyList(),
    val columns: List<String> = emptyList(),
    val rows: List<List<String>> = emptyList(),
    val items: List<Rm4RichBlock> = emptyList(),
    val options: List<String> = emptyList(),
    val answer: Int? = null,
    val status: String = "",
    val url: String = "",
    val caption: String = "",
    val expression: String = "",
    val parameters: List<Rm4Parameter> = emptyList(),
    val xMin: Double? = null,
    val xMax: Double? = null,
    val yMin: Double? = null,
    val yMax: Double? = null,
    /** 通用科研图表坐标轴标题与单位（所有学科共用，不绑定特定模板）。 */
    val xLabel: String = "",
    val yLabel: String = "",
    val xUnit: String = "",
    val yUnit: String = "",
    /** 双纵轴图表的右轴标题与单位；未指定右轴时所有系列共用左纵轴。 */
    val y2Label: String = "",
    val y2Unit: String = "",
    val zLabel: String = "",
    val zUnit: String = "",
    val details: String = "",
    val svg: String = "",
    /** 通用科学公式协议：参数定义、输出表达式、依赖关系、适用条件与绘图表达式。 */
    val variables: List<Rm4ScienceVariable> = emptyList(),
    val outputs: List<Rm4ScienceOutput> = emptyList(),
    val dependencies: Map<String, String> = emptyMap(),
    val assumptions: List<String> = emptyList(),
    val plotExpressions: List<String> = emptyList(),
    /** matrix_transform 绘图使用的 2x2 线性变换矩阵（行优先）。 */
    val matrix: List<List<Double>> = emptyList(),
    /** 科学绘图可选交互动画：按参数范围周期性推进变量并实时重采样。 */
    val animation: Rm4PlotAnimation? = null,
    /** 模型指定图表颜色（#RGB/#RRGGBB/rgb()/颜色名），客户端会校验合法性、对比度与重复色。 */
    val colors: List<String> = emptyList(),
    /** 环形/线性进度：百分比（0–100 或 0–1）或与 completed/total 二选一。 */
    val progress: Double? = null,
    val total: Double? = null,
    val completed: Double? = null,
    val remaining: Double? = null,
    val statusLabel: String = "",
    val unit: String = "",
) {
    val normalizedType: String get() = type.trim().lowercase()
}

@Serializable
data class Rm4Series(
    val name: String = "",
    val values: List<Double> = emptyList(),
    val x: List<Double> = emptyList(),
    val color: String = "",
    /** 双纵轴归属：空字符串/left/y1 为左轴，right/y2 为右轴。 */
    val axis: String = "",
    /** 该系列单位；缺省时回退到所在纵轴单位。 */
    val unit: String = "",
)

@Serializable
data class Rm4Parameter(
    val name: String,
    val min: Double = -5.0,
    val max: Double = 5.0,
    val default: Double = 1.0,
    val step: Double = 0.1,
    /** 显式参数 ID；缺省时使用组作用域+name，避免不同作用域同名参数错误绑定。 */
    val id: String = "",
)

@Serializable
data class Rm4PlotAnimation(
    val variable: String,
    val min: Double,
    val max: Double,
    /** 每秒完成的参数往返周期数。 */
    val speed: Double = 0.25,
    val loop: Boolean = true,
)

@Serializable
data class Rm4ScienceVariable(
    val name: String,
    val label: String = "",
    val unit: String = "",
    val min: Double = -10.0,
    val max: Double = 10.0,
    val default: Double = 1.0,
    val step: Double = 0.1,
    /** slider / select / input / switch */
    val control: String = "slider",
    val options: List<String> = emptyList(),
    val description: String = "",
    /** 显式参数 ID：同一回答中跨组件共享同一语义参数时优先以 ID 绑定，缺省回退到组作用域+name。 */
    val id: String = "",
)

@Serializable
data class Rm4ScienceOutput(
    val name: String,
    val expression: String,
    val unit: String = "",
    val digits: Int = 6,
    val description: String = "",
)

@Serializable
sealed interface Rm4RichSegment {
    @Serializable
    @SerialName("markdown")
    data class Markdown(val text: String) : Rm4RichSegment

    @Serializable
    @SerialName("component")
    data class Component(val document: Rm4RichDocument) : Rm4RichSegment

    @Serializable
    @SerialName("invalid")
    data class Invalid(val raw: String, val reason: String) : Rm4RichSegment
}

data class Rm4RichParseResult(
    val segments: List<Rm4RichSegment>,
    val errors: List<String> = emptyList(),
) {
    val hasProtocol: Boolean get() = segments.any { it is Rm4RichSegment.Component || it is Rm4RichSegment.Invalid }
}

object Rm4RichProtocol {
    const val FENCE_INFO = "rm4-ui"
    const val VERSION = 1
    const val MAX_BYTES = 128 * 1024
    const val MAX_BLOCKS = 100
    const val MAX_DEPTH = 4
    const val MAX_STRING = 16 * 1024
    const val MAX_CHART_POINTS = 2_000
    const val MAX_EXPRESSION = 512

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = false }

    private val KNOWN_TYPES = setOf(
        "heading", "text", "markdown", "math", "chemistry", "table", "chart", "timeline", "comparison",
        "details", "quiz", "tool_status", "sources", "file", "function_plot", "callout",
        "image", "images", "image_carousel", "flow", "mindmap", "writing",
        "svg", "circuit", "waveform", "simulator", "science_calc", "science_plot", "data_card",
        "stages", "stage",
    )

    fun parse(markdown: String): Rm4RichParseResult {
        if (markdown.isBlank()) return Rm4RichParseResult(listOf(Rm4RichSegment.Markdown(markdown)))
        val segments = mutableListOf<Rm4RichSegment>()
        val errors = mutableListOf<String>()
        val text = StringBuilder()
        var inOtherFence: String? = null
        var inRm4 = false
        var inRm4FenceChar = ""
        val block = StringBuilder()
        var blockStartLine = ""

        fun flushText() {
            if (text.isNotEmpty()) {
                segments += Rm4RichSegment.Markdown(text.toString())
                text.clear()
            }
        }
        val lines = markdown.split("\n")
        for ((index, line) in lines.withIndex()) {
            val trimmed = line.trim()
            val newlineSuffix = if (index == lines.lastIndex) "" else "\n"
            if (!inRm4) {
                if (inOtherFence != null) {
                    text.append(line).append(newlineSuffix)
                    if (trimmed.startsWith(inOtherFence) && trimmed.all { it == inOtherFence[0] }) {
                        inOtherFence = null
                    }
                    continue
                }
                val fence = fenceInfo(line)
                if (fence != null && fence.second == FENCE_INFO) {
                    flushText()
                    inRm4 = true
                    inRm4FenceChar = fence.first
                    block.clear()
                    blockStartLine = line
                    block.append(line).append(newlineSuffix)
                } else {
                    if (fence != null) inOtherFence = fence.first
                    text.append(line).append(newlineSuffix)
                }
            } else {
                block.append(line).append(newlineSuffix)
                if (trimmed.length >= inRm4FenceChar.length && trimmed.all { it == inRm4FenceChar[0] } &&
                    trimmed.startsWith(inRm4FenceChar)
                ) {
                    val raw = block.toString().trimEnd('\n')
                    val payload = raw.removePrefix(blockStartLine).trimStart('\n').removeSuffix(trimmed).trim()
                    when (val parsed = parseDocument(payload)) {
                        is ParseOutcome.Ok -> {
                            flushText()
                            segments += Rm4RichSegment.Component(parsed.document)
                        }
                        is ParseOutcome.Error -> {
                            flushText()
                            segments += Rm4RichSegment.Invalid(raw, parsed.reason)
                            errors += parsed.reason
                        }
                    }
                    block.clear()
                    inRm4 = false
                }
            }
        }
        if (inRm4) {
            // 流式阶段还没闭合：不要把半截 JSON 当组件，原样回退为文本，等闭合后下一帧再解析。
            text.append(block)
            errors += "未闭合的 $FENCE_INFO 代码块"
        }
        flushText()
        return Rm4RichParseResult(segments.ifEmpty { listOf(Rm4RichSegment.Markdown(markdown)) }, errors)
    }

    fun encode(document: Rm4RichDocument): String =
        "```$FENCE_INFO\n" + json.encodeToString(document) + "\n```"

    /**
     * 仅用于流式展示：把末尾尚未闭合的 rm4-ui 代码块从可见文本中摘掉，避免用户看到半截 JSON。
     * 原始消息内容不受影响；闭合后 [parse] 会正常渲染为组件。
     */
    fun dropUnclosedRichBlock(markdown: String): String {
        if (markdown.isBlank()) return markdown
        var inOtherFence: String? = null
        var inRm4 = false
        var inRm4FenceChar = ""
        var prefixEnd = markdown.length
        var offset = 0
        val lines = markdown.split("\n")
        for ((index, line) in lines.withIndex()) {
            val trimmed = line.trim()
            val newlineLength = if (index == lines.lastIndex) 0 else 1
            if (!inRm4) {
                if (inOtherFence != null) {
                    if (trimmed.startsWith(inOtherFence) && trimmed.all { it == inOtherFence[0] }) {
                        inOtherFence = null
                    }
                    offset += line.length + newlineLength
                    continue
                }
                val fence = fenceInfo(line)
                if (fence != null && fence.second == FENCE_INFO) {
                    inRm4 = true
                    inRm4FenceChar = fence.first
                    prefixEnd = offset
                } else if (fence != null) {
                    inOtherFence = fence.first
                }
            } else if (trimmed.length >= inRm4FenceChar.length &&
                trimmed.startsWith(inRm4FenceChar) && trimmed.all { it == inRm4FenceChar[0] }
            ) {
                inRm4 = false
                prefixEnd = markdown.length
            }
            offset += line.length + newlineLength
        }
        if (!inRm4) return markdown
        return markdown.substring(0, prefixEnd).trimEnd()
    }

    private fun fenceInfo(line: String): Pair<String, String>? {
        val trimmed = line.trimStart()
        val match = Regex("^(```+|~~~+)([^`\\s]*)?.*$").find(trimmed) ?: return null
        return match.groupValues[1] to match.groupValues[2].trim().lowercase()
    }

    private sealed interface ParseOutcome {
        data class Ok(val document: Rm4RichDocument) : ParseOutcome
        data class Error(val reason: String) : ParseOutcome
    }

    private fun parseDocument(payload: String): ParseOutcome {
        if (payload.isEmpty()) return ParseOutcome.Error("空的富媒体文档")
        if (payload.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return ParseOutcome.Error("富媒体文档超过 ${MAX_BYTES / 1024}KB")
        val document = try {
            json.decodeFromString<Rm4RichDocument>(payload)
        } catch (e: Exception) {
            return ParseOutcome.Error("富媒体 JSON 解析失败：${e.message?.take(120) ?: "格式错误"}")
        }
        validate(document)?.let { return ParseOutcome.Error(it) }
        return ParseOutcome.Ok(document)
    }

    /**
     * 校验已解码文档。原生本地管线在校正弱模型输出后复用同一套安全/边界规则，
     * 不绕过协议对数量、深度、表达式与数值范围的限制。
     */
    fun validate(document: Rm4RichDocument): String? {
        if (document.version != VERSION) return "不支持的富媒体协议版本 ${document.version}"
        if (document.blocks.isEmpty()) return "富媒体文档没有组件"
        val ids = mutableSetOf<String>()
        var count = 0
        fun validate(block: Rm4RichBlock, depth: Int): String? {
            count++
            if (count > MAX_BLOCKS) return "组件数量超过 $MAX_BLOCKS"
            if (depth > MAX_DEPTH) return "组件嵌套超过 $MAX_DEPTH 层"
            if (block.id.isNotBlank() && !ids.add(block.id)) return "组件 id 重复：${block.id}"
            if (depth == 1 && block.normalizedType.isBlank()) return "组件缺少 type"
            val strings = listOf(
                block.title, block.text, block.caption, block.url, block.status, block.details,
                block.group, block.role, block.xLabel, block.yLabel, block.xUnit, block.yUnit,
                block.y2Label, block.y2Unit, block.zLabel, block.zUnit, block.statusLabel, block.unit,
            ) + block.labels + block.columns + block.options + block.colors
            if (strings.any { it.length > MAX_STRING }) return "组件 ${block.id.ifBlank { block.type }} 文本超过 $MAX_STRING 字符"
            if (listOf(block.group, block.role, block.xLabel, block.yLabel, block.xUnit, block.yUnit, block.y2Label, block.y2Unit, block.zLabel, block.zUnit)
                    .any { it.length > 128 }
            ) return "组件 ${block.id.ifBlank { block.type }} 语义标签超过 128 字符"
            if (block.expression.length > MAX_EXPRESSION) return "函数表达式超过 $MAX_EXPRESSION 字符"
            if (block.colors.size > 16) return "图表颜色数量超过 16"
            if (block.colors.any { it.length > 32 }) return "图表颜色值超过 32 字符"
            if (block.series.any { it.color.length > 32 }) return "图表系列颜色值超过 32 字符"
            if (block.series.any { it.name.length > 128 || it.unit.length > 32 }) return "图表系列名称或单位超限"
            if (block.series.any { series -> series.axis.trim().lowercase() !in setOf("", "left", "right", "y1", "y2", "secondary", "右", "右轴") }) {
                return "图表系列纵轴归属不合法"
            }
            val type = block.normalizedType
            when (type) {
                "math" -> {
                    if (block.text.ifBlank { block.expression }.isBlank()) return "数学公式为空"
                }
                "stages" -> {
                    if (block.items.size !in 2..8) return "阶段式教学组件需要 2-8 个阶段"
                    if (block.items.any { it.normalizedType != "stage" }) return "stages 的子项必须为 type=stage"
                }
                "stage" -> {
                    if (block.title.isBlank()) return "阶段缺少标题"
                    if (block.title.length > 128) return "阶段标题超过 128 字符"
                    if (block.items.size > 12) return "单个阶段最多包含 12 个子组件"
                    if (block.items.any { it.normalizedType in setOf("stages", "stage") }) return "阶段内不能嵌套阶段组件"
                }
                "chart" -> {
                    val chartKind = block.kind.ifBlank { "bar" }.lowercase()
                    if (chartKind !in setOf("line", "bar", "pie", "donut", "scatter", "progress", "ring_progress")) {
                        return "不支持的图表类型 $chartKind"
                    }
                    if (block.series.size > 8) return "通用图表系列数量超过 8"
                    if (chartKind in setOf("progress", "ring_progress")) {
                        val total = block.total
                        if (total != null && (!total.isFinite() || total <= 0.0)) return "进度总量必须大于 0"
                        if (block.values.size > 2) return "进度图最多使用 completed/total 两个数值"
                        if (block.series.any { it.values.size > 2 }) return "进度图系列数据不能超过 2 个数值"
                        if (block.colors.size > 1) return "进度图只接受一个主色"
                    } else {
                        if (chartKind == "scatter") {
                            if (block.series.any { it.x.size != it.values.size }) return "散点图 x/y 数量不一致"
                        } else {
                            if (block.labels.isNotEmpty() && block.values.isNotEmpty() && block.labels.size != block.values.size) {
                                return "图表 labels 与 values 数量不一致"
                            }
                            if (block.series.any { it.values.size > MAX_CHART_POINTS }) return "图表数据点超过 $MAX_CHART_POINTS"
                            if (chartKind in setOf("pie", "donut") &&
                                block.values.isEmpty() && block.series.isEmpty()
                            ) return "饼图/环形图缺少数据"
                            if (chartKind == "pie" || chartKind == "donut") {
                                val slices = block.values.ifEmpty { block.series.flatMap { it.values } }
                                val total = slices.sum()
                                if (slices.any { !it.isFinite() || it < 0.0 } || !total.isFinite() || total <= 0.0) {
                                    return "饼图/环形图要求非负数值和有限的正总量"
                                }
                            }
                            if (block.colors.size > 8 && chartKind in setOf("pie", "donut")) return "饼图/环形图颜色数量不能超过 8"
                        }
                    }
                }
                "chemistry" -> {
                    if (block.text.isBlank()) return "化学式内容为空"
                    if (block.text.length > 2048) return "化学式超过 2048 字符"
                }
                "table" -> {
                    if (block.columns.isEmpty() && block.rows.isEmpty()) return "表格没有内容"
                    if (block.rows.any { it.size != block.columns.size && block.columns.isNotEmpty() }) return "表格行列数量不一致"
                    if (block.rows.size > MAX_BLOCKS) return "表格行数过多"
                }
                "quiz" -> {
                    if (block.options.size !in 2..6) return "测验选项必须为 2-6 个"
                    val answer = block.answer ?: return "测验缺少答案索引"
                    if (answer !in block.options.indices) return "测验答案索引越界"
                }
                "data_card" -> {
                    if (block.items.isEmpty() && block.text.isBlank()) return "数据卡片没有条目"
                    if (block.items.size > 16) return "数据卡片条目超过 16 个"
                    if (block.items.any { it.title.length > 128 || it.text.length > 1024 }) return "数据卡片条目文本超限"
                }
                "function_plot" -> {
                    if (block.expression.isBlank()) return "函数图像缺少表达式"
                    if (block.parameters.size > 6) return "函数参数超过 6 个"
                    if (block.parameters.any { it.name.isBlank() || it.min >= it.max || it.default < it.min || it.default > it.max }) {
                        return "函数参数范围不合法"
                    }
                }
                "svg" -> {
                    val markup = block.svg.ifBlank { block.text }
                    if (markup.length > Rm4SvgSanitizer.MAX_SVG_CHARS) return "SVG 超过 ${Rm4SvgSanitizer.MAX_SVG_CHARS / 1024}KB"
                    if (Rm4SvgSanitizer.sanitize(markup) == null) return "SVG 未通过安全白名单校验"
                }
                "circuit" -> {
                    val kind = block.kind.ifBlank { "series_rlc" }
                    val topology = Rm4CircuitTopology.from(kind)
                    val powerTopology = Rm4PowerTopology.from(kind)
                    if (topology == null && powerTopology == null) return "不支持的电路拓扑 ${block.kind}"
                    if (block.parameters.size > 8) return "电路参数超过 8 个"
                    if (block.parameters.any { it.name.isBlank() || !it.min.isFinite() || !it.max.isFinite() || it.min >= it.max || !it.default.isFinite() || it.default < it.min || it.default > it.max }) {
                        return "电路参数范围不合法"
                    }
                    // 仅做拓扑存在性校验，具体数值由引擎在安全边界内归一化。
                    if (topology != null && topology.wireName.isBlank()) return "不支持的电路拓扑"
                    if (powerTopology != null && powerTopology.wireName.isBlank()) return "不支持的电路拓扑"
                }
                "waveform" -> {
                    if (Rm4SignalKind.from(block.kind.ifBlank { "sine" }) == null) return "不支持的波形类型 ${block.kind}"
                    if (block.parameters.size > 6) return "波形参数超过 6 个"
                    if (block.parameters.any { it.name.isBlank() || !it.min.isFinite() || !it.max.isFinite() || it.min >= it.max || !it.default.isFinite() || it.default < it.min || it.default > it.max }) {
                        return "波形参数范围不合法"
                    }
                }
                "simulator" -> {
                    val simulatorKind = block.kind.ifBlank { "projectile" }.lowercase().replace('-', '_')
                    if (simulatorKind !in setOf("projectile", "ohm", "quadratic")) return "不支持的模拟器类型 ${block.kind}"
                    if (block.parameters.size > 6) return "模拟器参数超过 6 个"
                    if (block.parameters.any { it.name.isBlank() || !it.min.isFinite() || !it.max.isFinite() || it.min >= it.max || !it.default.isFinite() || it.default < it.min || it.default > it.max }) {
                        return "模拟器参数范围不合法"
                    }
                }
                "science_calc" -> {
                    if (block.variables.size > 12) return "科学公式参数超过 12 个"
                    // 原生管线允许弱模型只写 expression，由本地科学引擎自动补全输出并求值；
                    // 若表达式也为空则仍然必须提供 outputs。
                    if (block.outputs.isEmpty() && (block.expression.isBlank() || block.expression.length > MAX_EXPRESSION)) return "科学公式缺少输出定义"
                    if (block.outputs.size > 8) return "科学公式输出超过 8 个"
                    if (block.outputs.any { it.expression.isBlank() || it.expression.length > MAX_EXPRESSION }) return "科学公式输出表达式为空或过长"
                    if (block.plotExpressions.size > 6 || block.plotExpressions.any { it.isBlank() || it.length > MAX_EXPRESSION }) return "科学公式绘图表达式超过 6 个或过长"
                    val names = mutableSetOf<String>()
                    val variableIds = mutableSetOf<String>()
                    for (v in block.variables) {
                        if (!Regex("[A-Za-z_][A-Za-z0-9_]*").matches(v.name)) return "科学公式参数名不合法：${v.name}"
                        if (!names.add(v.name)) return "科学公式参数名重复：${v.name}"
                        if (v.id.isNotBlank()) {
                            if (!Regex("[A-Za-z_][A-Za-z0-9_]{0,63}").matches(v.id)) return "科学公式参数 ID 不合法：${v.id}"
                            if (!variableIds.add(v.id)) return "科学公式参数 ID 重复：${v.id}"
                        }
                        if (v.label.length > 128 || v.unit.length > 32 || v.description.length > MAX_STRING || v.options.any { it.length > 128 }) {
                            return "科学公式参数文本超限：${v.name}"
                        }
                        val control = v.control.lowercase()
                        if (control !in setOf("slider", "select", "input", "switch")) return "不支持的参数控件：${v.control}"
                        if (control == "select") {
                            if (v.options.size !in 2..12) return "选择器参数必须提供 2-12 个选项：${v.name}"
                            if (!v.default.isFinite() || v.default != Math.floor(v.default) || v.default.toInt() !in v.options.indices) {
                                return "选择器默认值必须是有效选项索引：${v.name}"
                            }
                        }
                        if (control == "switch" && v.default != 0.0 && v.default != 1.0) return "开关参数默认值必须为 0 或 1：${v.name}"
                        if (control != "switch" && (!v.min.isFinite() || !v.max.isFinite() || v.min >= v.max || !v.default.isFinite() || v.default < v.min || v.default > v.max)) {
                            return "科学公式参数范围不合法：${v.name}"
                        }
                    }
                    if (block.outputs.any { it.name.isBlank() || it.name.length > 128 || it.unit.length > 32 || it.description.length > MAX_STRING || it.digits !in 1..12 }) return "科学公式输出定义不合法"
                    if (block.dependencies.size > 12) return "参数依赖超过 12 条"
                    if (block.dependencies.any { !Regex("[A-Za-z_][A-Za-z0-9_]*").matches(it.key) || it.value.isBlank() || it.value.length > MAX_EXPRESSION }) return "参数依赖定义不合法"
                    if (block.assumptions.size > 12 || block.assumptions.any { it.length > MAX_STRING }) return "适用条件数量或长度超限"
                }
                "science_plot" -> {
                    val plotKind = block.kind.ifBlank { "function" }.lowercase().replace('-', '_')
                    if (plotKind !in setOf("function", "implicit", "parametric", "polar", "vector_field", "contour", "surface3d", "statistics", "distribution", "time_series", "geometry", "phasor", "matrix_transform")) return "不支持的绘图类型 ${block.kind}"
                    if (block.parameters.size > 6) return "科学绘图参数超过 6 个"
                    val plotParamNames = mutableSetOf<String>()
                    val plotParamIds = mutableSetOf<String>()
                    for (param in block.parameters) {
                        if (!Regex("[A-Za-z_][A-Za-z0-9_]*").matches(param.name)) return "科学绘图参数名不合法：${param.name}"
                        if (!plotParamNames.add(param.name)) return "科学绘图参数名重复：${param.name}"
                        if (param.id.isNotBlank()) {
                            if (!Regex("[A-Za-z_][A-Za-z0-9_]{0,63}").matches(param.id)) return "科学绘图参数 ID 不合法：${param.id}"
                            if (!plotParamIds.add(param.id)) return "科学绘图参数 ID 重复：${param.id}"
                        }
                        if (!param.min.isFinite() || !param.max.isFinite() || param.min >= param.max || !param.default.isFinite() || param.default < param.min || param.default > param.max) {
                            return "科学绘图参数范围不合法：${param.name}"
                        }
                        if (!param.step.isFinite() || param.step <= 0.0) return "科学绘图参数步长不合法：${param.name}"
                    }
                    block.animation?.let { anim ->
                        if (plotKind !in setOf("function", "implicit", "parametric", "polar", "vector_field", "contour")) {
                            return "交互动画仅支持连续函数/隐函数/参数/极坐标/向量场/等高线绘图"
                        }
                        if (!Regex("[A-Za-z_][A-Za-z0-9_]*").matches(anim.variable)) return "动画变量名不合法：${anim.variable}"
                        val declared = block.parameters.firstOrNull { it.name == anim.variable } ?: return "动画变量必须在 parameters 中声明：${anim.variable}"
                        if (!anim.min.isFinite() || !anim.max.isFinite() || anim.max <= anim.min) return "动画范围必须是有限值且 max > min"
                        if (anim.min < declared.min || anim.max > declared.max) return "动画范围必须位于参数 ${declared.name} 的范围内"
                        if (!anim.speed.isFinite() || anim.speed <= 0.0 || anim.speed > 5.0) return "动画速度必须在 (0,5] 周期/秒"
                    }
                    fun validPolygons(): String? {
                        if (block.series.isEmpty() || block.series.size > 6) return "几何图形需要 1-6 个点列"
                        if (block.series.any { s ->
                                s.x.size < 2 || s.values.size != s.x.size || s.x.size > MAX_CHART_POINTS ||
                                    s.x.any { !it.isFinite() } || s.values.any { !it.isFinite() }
                            }) return "几何点列 x/y 长度必须一致、至少 2 点且不超过 $MAX_CHART_POINTS"
                        return null
                    }
                    if (plotKind == "distribution") {
                        val family = block.expression.trim().lowercase()
                        val expected = when (family) {
                            "normal" -> listOf("mu", "sigma")
                            "uniform" -> listOf("a", "b")
                            "exponential" -> listOf("lambda")
                            else -> return "不支持的连续分布类型：${block.expression}；支持 normal/uniform/exponential"
                        }
                        if (block.values.isNotEmpty()) {
                            if (block.values.size != expected.size) return "$family 分布需要 ${expected.size} 个参数：${expected.joinToString()}"
                            if (block.values.any { !it.isFinite() }) return "分布参数包含非有限值"
                            when (family) {
                                "normal" -> if (block.values[1] <= 0.0) return "正态分布标准差 sigma 必须大于 0"
                                "uniform" -> if (block.values[1] <= block.values[0]) return "均匀分布需满足 b > a"
                                "exponential" -> if (block.values[0] <= 0.0) return "指数分布率参数 lambda 必须大于 0"
                            }
                        }
                        if (block.parameters.isNotEmpty()) {
                            if (block.parameters.size > expected.size) return "$family 分布参数超过 ${expected.size} 个"
                            val seen = mutableSetOf<String>()
                            for (param in block.parameters) {
                                if (param.name !in expected) return "$family 分布不支持参数 ${param.name}；可用：${expected.joinToString()}"
                                if (!seen.add(param.name)) return "分布参数重复：${param.name}"
                                if (!param.min.isFinite() || !param.max.isFinite() || param.min >= param.max || !param.default.isFinite() || param.default < param.min || param.default > param.max) {
                                    return "分布参数范围不合法：${param.name}"
                                }
                                if ((family == "normal" && param.name == "sigma" || family == "exponential" && param.name == "lambda") && param.min <= 0.0) {
                                    return "${param.name} 参数下界必须大于 0"
                                }
                            }
                            val defaults = expected.associateWith { name ->
                                block.parameters.firstOrNull { it.name == name }?.default
                                    ?: expected.indexOf(name).let { block.values.getOrNull(it) }
                                    ?: if (family == "normal" && name == "sigma") 1.0 else if (family == "uniform" && name == "b") 1.0 else if (family == "exponential") 1.0 else 0.0
                            }
                            if (family == "normal" && defaults.getValue("sigma") <= 0.0) return "正态分布标准差 sigma 必须大于 0"
                            if (family == "uniform" && defaults.getValue("b") <= defaults.getValue("a")) return "均匀分布需满足 b > a"
                            if (family == "exponential" && defaults.getValue("lambda") <= 0.0) return "指数分布率参数 lambda 必须大于 0"
                        }
                    } else if (plotKind == "statistics") {
                        val samples = block.values.ifEmpty { block.series.flatMap { it.values } }
                        if (samples.isEmpty() || samples.size > MAX_CHART_POINTS) return "统计图样本数量必须在 1..$MAX_CHART_POINTS"
                        if (samples.any { !it.isFinite() }) return "统计图样本包含非有限值"
                    } else if (plotKind == "time_series") {
                        val series = block.series
                        if (series.isEmpty() || series.size > 6) return "时间序列需要 1-6 条序列"
                        if (series.any { it.values.isEmpty() || it.x.isEmpty() || it.x.size != it.values.size || it.values.size > MAX_CHART_POINTS }) {
                            return "时间序列 x/y 长度必须一致且不超过 $MAX_CHART_POINTS"
                        }
                        if (series.any { s -> s.x.any { !it.isFinite() } || s.values.any { !it.isFinite() } }) return "时间序列包含非有限值"
                    } else if (plotKind == "geometry") {
                        validPolygons()?.let { return it }
                    } else if (plotKind == "phasor") {
                        if (block.series.isEmpty() || block.series.size > 12) return "相量图需要 1-12 个二维向量"
                        if (block.series.any { it.values.size != 2 || it.values.any { v -> !v.isFinite() } }) return "相量图每个向量需提供 [实部, 虚部] 两个有限值"
                    } else if (plotKind == "matrix_transform") {
                        if (block.matrix.size != 2 || block.matrix.any { it.size != 2 }) return "矩阵变换需要 2x2 矩阵"
                        if (block.matrix.any { row -> row.any { !it.isFinite() } }) return "矩阵变换包含非有限值"
                        validPolygons()?.let { return it }
                    } else {
                        val expressions = block.plotExpressions.ifEmpty { listOfNotNull(block.expression.takeIf { it.isNotBlank() }) + block.series.map { it.name }.filter { it.isNotBlank() } }
                        if (expressions.isEmpty() || expressions.size > 6) return "科学绘图表达式为 0 或超过 6 个"
                        if (expressions.any { it.length > MAX_EXPRESSION }) return "科学绘图表达式超过 $MAX_EXPRESSION 字符"
                    }
                }
                else -> Unit
            }
            for (child in block.items) validate(child, depth + 1)?.let { return it }
            return null
        }
        for (block in document.blocks) validate(block, 1)?.let { return it }
        return null
    }

    fun isKnownType(type: String): Boolean = type.trim().lowercase() in KNOWN_TYPES
}

/**
 * 安全数学表达式求值器：只支持数字、变量、四则、幂与白名单函数，不使用脚本引擎/反射。
 * 任何语法错误、未知标识符、非有限结果都返回 null，由 UI 显示错误而不是崩溃。
 */
enum class Rm4ExpressionError {
    EMPTY, TOO_LONG, SYNTAX, UNKNOWN_VARIABLE, UNSUPPORTED_FUNCTION, DIVISION_BY_ZERO, DOMAIN,
}

/** 带错误分类的表达式求值结果：未定义变量、定义域和语法错误分别反馈，不再静默当成 NaN。 */
data class Rm4ExpressionEvaluation(
    val value: Double? = null,
    val error: Rm4ExpressionError? = null,
    val message: String = "",
) {
    val ok: Boolean get() = value != null && error == null
}

object Rm4Expression {
    private val identifierRegex = Regex("(?<![A-Za-z0-9_])[A-Za-z_][A-Za-z0-9_]*")
    private val functionNames = setOf(
        "sin", "cos", "tan", "asin", "acos", "atan", "sqrt", "abs",
        "ln", "log", "log10", "exp", "floor", "ceil", "pow", "min", "max",
    )

    /** 提取表达式中引用的变量名（已转小写，排除函数名与 pi/e 常量），用于依赖图和未定义变量检查。 */
    fun referencedVariables(expression: String): Set<String> {
        if (expression.isBlank() || expression.length > Rm4RichProtocol.MAX_EXPRESSION) return emptySet()
        val out = linkedSetOf<String>()
        identifierRegex.findAll(expression).forEach { match ->
            val name = match.value.lowercase()
            val after = expression.substring(match.range.last + 1).trimStart()
            val isCall = after.startsWith("(") && name in functionNames
            if (!isCall && name != "pi" && name != "e") out += name
        }
        return out
    }

    fun evaluate(expression: String, variables: Map<String, Double> = emptyMap()): Double? =
        evaluateDetailed(expression, variables).value

    fun evaluateDetailed(expression: String, variables: Map<String, Double> = emptyMap()): Rm4ExpressionEvaluation {
        if (expression.isBlank()) return Rm4ExpressionEvaluation(error = Rm4ExpressionError.EMPTY, message = "表达式为空")
        if (expression.length > Rm4RichProtocol.MAX_EXPRESSION) {
            return Rm4ExpressionEvaluation(error = Rm4ExpressionError.TOO_LONG, message = "表达式超过长度上限")
        }
        val normalized = variables.entries.associate { it.key.lowercase() to it.value }
        return try {
            val parser = Parser(expression, normalized)
            val value = parser.parseExpression(0)
            parser.skipSpaces()
            if (!parser.atEnd) {
                Rm4ExpressionEvaluation(error = Rm4ExpressionError.SYNTAX, message = "表达式存在未解析字符")
            } else if (!value.isFinite()) {
                Rm4ExpressionEvaluation(error = Rm4ExpressionError.DOMAIN, message = "结果非有限（定义域外或数值溢出）")
            } else {
                Rm4ExpressionEvaluation(value = value)
            }
        } catch (failure: EvalFailure) {
            Rm4ExpressionEvaluation(error = failure.code, message = failure.message)
        } catch (_: Exception) {
            Rm4ExpressionEvaluation(error = Rm4ExpressionError.SYNTAX, message = "表达式语法错误或不支持的结构")
        }
    }

    private class EvalFailure(val code: Rm4ExpressionError, override val message: String) : Exception(message)

    private class Parser(private val source: String, private val variables: Map<String, Double>) {
        private var pos = 0

        val atEnd: Boolean get() = pos >= source.length

        fun skipSpaces() {
            while (pos < source.length && source[pos].isWhitespace()) pos++
        }

        /** 加减乘除按左结合优先级解析；幂与一元负号由 parseUnary/parsePower 处理。 */
        fun parseExpression(minPrecedence: Int): Double {
            var left = parseUnary()
            while (true) {
                skipSpaces()
                if (atEnd) break
                val op = source[pos]
                val prec = when (op) {
                    '+', '-' -> 1
                    '*', '/' -> 2
                    else -> 0
                }
                if (prec == 0 || prec < minPrecedence) break
                pos++
                val right = parseExpression(prec + 1)
                left = when (op) {
                    '+' -> left + right
                    '-' -> left - right
                    '*' -> left * right
                    '/' -> if (right == 0.0) throw EvalFailure(Rm4ExpressionError.DIVISION_BY_ZERO, "除数不能为 0") else left / right
                    else -> Double.NaN
                }
                if (!left.isFinite()) throw EvalFailure(Rm4ExpressionError.DOMAIN, "中间结果超出数值范围")
            }
            return left
        }

        /** 一元负号优先级低于乘方：-2^2 = -(2^2)，2^-2 = 2^(-2)。 */
        private fun parseUnary(): Double {
            skipSpaces()
            if (pos < source.length && (source[pos] == '-' || source[pos] == '+')) {
                val sign = source[pos++]
                val value = parseUnary()
                return if (sign == '-') -value else value
            }
            return parsePower()
        }

        private fun parsePower(): Double {
            val base = parsePrimary()
            skipSpaces()
            if (pos < source.length && source[pos] == '^') {
                pos++
                val exponent = parseUnary()
                val result = Math.pow(base, exponent)
                if (!result.isFinite()) throw EvalFailure(Rm4ExpressionError.DOMAIN, "乘方结果非有限或超出实数定义域")
                return result
            }
            return base
        }

        private fun parsePrimary(): Double {
            skipSpaces()
            if (atEnd) throw EvalFailure(Rm4ExpressionError.SYNTAX, "表达式意外结束")
            val ch = source[pos]
            if (ch == '(') {
                pos++
                val value = parseExpression(0)
                skipSpaces()
                if (atEnd || source[pos] != ')') throw EvalFailure(Rm4ExpressionError.SYNTAX, "缺少右括号")
                pos++
                return value
            }
            if (ch.isDigit() || ch == '.') {
                val start = pos
                while (pos < source.length && (source[pos].isDigit() || source[pos] == '.')) pos++
                if (pos < source.length && (source[pos] == 'e' || source[pos] == 'E')) {
                    val save = pos
                    pos++
                    if (pos < source.length && (source[pos] == '+' || source[pos] == '-')) pos++
                    val expStart = pos
                    while (pos < source.length && source[pos].isDigit()) pos++
                    if (pos == expStart) pos = save
                }
                val raw = source.substring(start, pos)
                val parsed = raw.toDoubleOrNull() ?: throw EvalFailure(Rm4ExpressionError.SYNTAX, "数字格式错误：$raw")
                if (!parsed.isFinite()) throw EvalFailure(Rm4ExpressionError.DOMAIN, "数字超出范围：$raw")
                return parsed
            }
            if (ch.isLetter() || ch == '_') {
                val start = pos
                while (pos < source.length && (source[pos].isLetterOrDigit() || source[pos] == '_')) pos++
                val originalName = source.substring(start, pos)
                val name = originalName.lowercase()
                skipSpaces()
                if (!atEnd && source[pos] == '(') {
                    pos++
                    val args = mutableListOf<Double>()
                    skipSpaces()
                    if (!atEnd && source[pos] == ')') {
                        pos++
                    } else {
                        while (true) {
                            args += parseExpression(0)
                            skipSpaces()
                            if (atEnd) throw EvalFailure(Rm4ExpressionError.SYNTAX, "缺少右括号")
                            if (source[pos] == ',') { pos++; continue }
                            if (source[pos] == ')') { pos++; break }
                            throw EvalFailure(Rm4ExpressionError.SYNTAX, "函数参数分隔错误")
                        }
                    }
                    return callFunction(name, args)
                        ?: throw EvalFailure(Rm4ExpressionError.UNSUPPORTED_FUNCTION, "不支持的函数或参数个数：$originalName")
                }
                if (name == "pi") return Math.PI
                if (name == "e") return Math.E
                val variable = variables[name]
                    ?: throw EvalFailure(Rm4ExpressionError.UNKNOWN_VARIABLE, "未定义变量：$originalName")
                if (!variable.isFinite()) throw EvalFailure(Rm4ExpressionError.DOMAIN, "变量 $originalName 不是有限数")
                return variable
            }
            throw EvalFailure(Rm4ExpressionError.SYNTAX, "无法解析字符：$ch")
        }

        private fun callFunction(name: String, args: List<Double>): Double? {
            val value = when (name) {
                "sin" -> args.singleOrNull()?.let(Math::sin)
                "cos" -> args.singleOrNull()?.let(Math::cos)
                "tan" -> args.singleOrNull()?.let(Math::tan)
                "asin" -> args.singleOrNull()?.let(Math::asin)
                "acos" -> args.singleOrNull()?.let(Math::acos)
                "atan" -> args.singleOrNull()?.let(Math::atan)
                "sqrt" -> args.singleOrNull()?.let(Math::sqrt)
                "abs" -> args.singleOrNull()?.let(Math::abs)
                "ln", "log" -> args.singleOrNull()?.let(Math::log)
                "log10" -> args.singleOrNull()?.let(Math::log10)
                "exp" -> args.singleOrNull()?.let(Math::exp)
                "floor" -> args.singleOrNull()?.let(Math::floor)
                "ceil" -> args.singleOrNull()?.let(Math::ceil)
                "pow" -> if (args.size == 2) Math.pow(args[0], args[1]) else null
                "min" -> if (args.size == 2) minOf(args[0], args[1]) else null
                "max" -> if (args.size == 2) maxOf(args[0], args[1]) else null
                else -> null
            } ?: return null
            if (!value.isFinite()) throw EvalFailure(Rm4ExpressionError.DOMAIN, "函数 $name 的参数超出实数定义域")
            return value
        }
    }
}
