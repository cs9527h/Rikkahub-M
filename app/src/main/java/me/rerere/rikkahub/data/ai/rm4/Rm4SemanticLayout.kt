package me.rerere.rikkahub.data.ai.rm4

import kotlinx.serialization.Serializable

/** 4.0.2 通用富媒体展示模式：默认舒适，所有学科共用同一套排版与交互规则。 */
@Serializable
enum class Rm4DisplayMode(val label: String) {
    CONCISE("简洁"),
    COMFORTABLE("舒适"),
    PROFESSIONAL("专业");

    val metrics: Rm4DisplayMetrics get() = when (this) {
        CONCISE -> Rm4DisplayMetrics(
            contentGapScale = 0.72f,
            rowGapScale = 0.75f,
            chartHeightDp = 184,
            visiblePrimaryParameters = 2,
            showInlineStatus = false,
            showBlockMeta = false,
        )
        COMFORTABLE -> Rm4DisplayMetrics(
            contentGapScale = 1.0f,
            rowGapScale = 1.0f,
            chartHeightDp = 218,
            visiblePrimaryParameters = 3,
            showInlineStatus = false,
            showBlockMeta = false,
        )
        PROFESSIONAL -> Rm4DisplayMetrics(
            contentGapScale = 1.16f,
            rowGapScale = 1.15f,
            chartHeightDp = 248,
            visiblePrimaryParameters = 4,
            showInlineStatus = true,
            showBlockMeta = true,
        )
    }
}

data class Rm4DisplayMetrics(
    val contentGapScale: Float,
    val rowGapScale: Float,
    val chartHeightDp: Int,
    val visiblePrimaryParameters: Int,
    val showInlineStatus: Boolean,
    val showBlockMeta: Boolean,
)

/** 一个知识点内共享的参数控件描述（来自 science_calc.variables 或各交互组件的 parameters）。 */
data class Rm4SemanticControl(
    val name: String,
    val label: String = "",
    val unit: String = "",
    val min: Double = -5.0,
    val max: Double = 5.0,
    val default: Double = 1.0,
    val step: Double = 0.1,
    val control: String = "slider",
    val options: List<String> = emptyList(),
    val description: String = "",
    /** 显式参数 ID；跨组件共享状态优先按 ID 绑定，缺省回退到当前组作用域 + name。 */
    val id: String = "",
) {
    val stateKey: String get() = id.trim().ifBlank { name }

    fun toScienceVariable(): Rm4ScienceVariable = Rm4ScienceVariable(
        name = name,
        id = id,
        label = label,
        unit = unit,
        min = min,
        max = max,
        default = default,
        step = step,
        control = control,
        options = options,
        description = description,
    )
}

/** 语义区块：同一 group 的多个组件共享参数、只显示一次组标题，并合并重复的精确组件。 */
data class Rm4SemanticGroup(
    val key: String,
    val title: String,
    val blocks: List<Rm4RichBlock>,
    val controls: List<Rm4SemanticControl> = emptyList(),
    val inferred: Boolean = false,
    val removedDuplicates: Int = 0,
) {
    /** 是否由多个组件组成，渲染器据此决定是否只显示一次共享参数面板与组标题。 */
    val shared: Boolean get() = blocks.size > 1 && controls.isNotEmpty()
}

data class Rm4SemanticLayoutResult(
    val groups: List<Rm4SemanticGroup>,
    val technicalBlocks: List<Rm4RichBlock> = emptyList(),
    val removedDuplicates: Int = 0,
    val mergedParameters: Int = 0,
)

data class Rm4MarkdownTechnicalSplit(
    val cleanMarkdown: String,
    val hiddenSections: List<String> = emptyList(),
)

/**
 * 4.0.2 通用语义布局引擎。
 *
 * 不绑定任何学科或特定拓扑：只依据 group/参数名重合/精确重复做确定性整理，
 * 让“文字 + 公式 + 图形 + 参数 + 结果 + 交互控件”按知识点聚合，而不是堆成调试组件列表。
 */
object Rm4SemanticLayout {
    private val interactiveTypes = setOf(
        "science_calc", "science_plot", "function_plot", "circuit", "waveform", "simulator",
    )
    private val technicalTypes = setOf("tool_status")
    private val technicalRoles = setOf("log", "debug", "technical", "status", "sampling")
    private val technicalKinds = setOf("json", "log", "debug", "sampling_status", "calc_log")

    private data class Builder(
        val key: String,
        val inferred: Boolean,
        val headingFallback: String,
        val blocks: MutableList<Rm4RichBlock> = mutableListOf(),
        val controls: LinkedHashMap<String, Rm4SemanticControl> = linkedMapOf(),
        val paramNames: MutableSet<String> = linkedSetOf(),
        val signatures: MutableSet<String> = linkedSetOf(),
        val titles: MutableSet<String> = linkedSetOf(),
        var removedDuplicates: Int = 0,
        var explicitTitle: String = "",
    )

    fun organize(document: Rm4RichDocument): Rm4SemanticLayoutResult =
        organizeBlocks(document.blocks, document.title)

    fun organizeBlocks(blocks: List<Rm4RichBlock>, documentTitle: String = ""): Rm4SemanticLayoutResult {
        val builders = mutableListOf<Builder>()
        val explicitBuilders = linkedMapOf<String, Builder>()
        val technicalBlocks = mutableListOf<Rm4RichBlock>()
        var currentHeading = documentTitle.trim()
        var autoCounter = 0
        var soloCounter = 0
        var removedDuplicates = 0
        var mergedParameters = 0

        fun controlsFor(block: Rm4RichBlock): List<Rm4SemanticControl> {
            val out = mutableListOf<Rm4SemanticControl>()
            block.variables.forEach { v ->
                out += Rm4SemanticControl(
                    name = v.name, id = v.id, label = v.label, unit = v.unit,
                    min = v.min, max = v.max, default = v.default, step = v.step,
                    control = v.control, options = v.options, description = v.description,
                )
            }
            block.parameters.forEach { p ->
                if (out.none { it.name == p.name }) {
                    out += Rm4SemanticControl(
                        name = p.name, id = p.id, min = p.min, max = p.max,
                        default = p.default, step = p.step,
                    )
                }
            }
            return out
        }

        fun addToBuilder(builder: Builder, block: Rm4RichBlock, allowDedupe: Boolean): Boolean {
            val controlList = controlsFor(block)
            if (allowDedupe) {
                val signature = block.copy(
                    type = block.normalizedType, id = "", group = "", role = "", title = "",
                ).toString()
                if (!builder.signatures.add(signature)) {
                    builder.removedDuplicates++
                    removedDuplicates++
                    return false
                }
            }
            builder.blocks += block
            block.title.trim().takeIf { it.isNotBlank() }?.let { title ->
                builder.titles += title
                if (builder.explicitTitle.isBlank()) builder.explicitTitle = title
            }
            controlList.forEach { control ->
                val key = control.stateKey
                val existing = builder.controls[key]
                if (existing == null) {
                    builder.controls[key] = control
                } else {
                    // 同名参数只保留一个控件；优先保留信息更完整（带 label/unit/options）的定义。
                    val richer = when {
                        existing.label.isBlank() && control.label.isNotBlank() -> control
                        existing.unit.isBlank() && control.unit.isNotBlank() -> control
                        existing.control == "slider" && control.control != "slider" -> control
                        else -> existing
                    }
                    builder.controls[key] = richer
                    mergedParameters++
                }
                builder.paramNames += key
            }
            return true
        }

        blocks.forEach { block ->
            val type = block.normalizedType
            if (block.headingLike()) {
                val headingText = block.text.ifBlank { block.title }.trim()
                if (headingText.isNotBlank()) currentHeading = headingText
            }
            if (isTechnicalBlock(block)) {
                technicalBlocks += block
                return@forEach
            }
            val explicitKey = block.group.trim().lowercase()
            val controlNames = controlsFor(block).map { it.stateKey }.toSet()
            val interactive = type in interactiveTypes
            val builder: Builder
            var allowDedupe = false
            if (explicitKey.isNotBlank()) {
                val mapKey = "explicit:$explicitKey"
                builder = explicitBuilders.getOrPut(mapKey) {
                    Builder(
                        key = mapKey,
                        inferred = false,
                        headingFallback = currentHeading,
                        explicitTitle = currentHeading,
                    ).also { builders += it }
                }
                allowDedupe = true
            } else if (interactive && controlNames.isNotEmpty()) {
                val previous = builders.lastOrNull()
                val canJoin = previous != null &&
                    previous.inferred &&
                    (
                        previous.paramNames.any { it in controlNames } ||
                            (block.title.isNotBlank() && previous.explicitTitle.equals(block.title.trim(), ignoreCase = true))
                        )
                if (canJoin) {
                    builder = previous!!
                    allowDedupe = true
                } else {
                    autoCounter++
                    builder = Builder(
                        key = "auto:$autoCounter",
                        inferred = true,
                        headingFallback = currentHeading,
                    ).also { builders += it }
                    allowDedupe = true
                }
            } else {
                soloCounter++
                builder = Builder(
                    key = "solo:$soloCounter",
                    inferred = false,
                    headingFallback = "",
                    explicitTitle = block.title.trim(),
                ).also { builders += it }
                allowDedupe = false
            }
            addToBuilder(builder, block, allowDedupe)
        }

        var inlineRemovedTotal = 0
        val groups = builders.mapNotNull { builder ->
            if (builder.blocks.isEmpty()) return@mapNotNull null
            // 同一知识点中，science_calc 的内嵌绘图与独立 science_plot 表达同一图表时只保留独立图表。
            val standalonePlotKeys = builder.blocks.mapNotNull { block ->
                if (block.normalizedType in setOf("science_plot", "function_plot") && block.expression.isNotBlank()) {
                    plotSignature(block.expression, block.kind, block.xMin, block.xMax)
                } else null
            }.toSet()
            var inlineRemoved = 0
            val cleanBlocks = builder.blocks.map { block ->
                if (block.normalizedType == "science_calc" && block.plotExpressions.isNotEmpty() && standalonePlotKeys.isNotEmpty()) {
                    val kept = block.plotExpressions.filterNot { expression ->
                        plotSignature(expression, block.kind, block.xMin, block.xMax) in standalonePlotKeys
                    }
                    inlineRemoved += block.plotExpressions.size - kept.size
                    if (kept.size != block.plotExpressions.size) block.copy(plotExpressions = kept) else block
                } else block
            }
            inlineRemovedTotal += inlineRemoved
            val actualTitle = cleanBlocks.firstNotNullOfOrNull { it.title.trim().takeIf { value -> value.isNotBlank() } }
                ?: builder.headingFallback.takeIf { it.isNotBlank() && cleanBlocks.size > 1 }
                ?: ""
            Rm4SemanticGroup(
                key = builder.key,
                title = actualTitle,
                blocks = cleanBlocks,
                controls = builder.controls.values.toList(),
                inferred = builder.inferred,
                removedDuplicates = builder.removedDuplicates + inlineRemoved,
            )
        }
        return Rm4SemanticLayoutResult(
            groups = groups,
            technicalBlocks = technicalBlocks,
            removedDuplicates = removedDuplicates + inlineRemovedTotal,
            mergedParameters = mergedParameters,
        )
    }

    private fun plotSignature(expression: String, kind: String, xMin: Double?, xMax: Double?): String {
        val normalizedExpression = expression.lowercase().replace(Regex("\\s+"), "")
        val normalizedKind = if (kind.trim().lowercase() in setOf("", "expression", "function")) "function" else kind.trim().lowercase()
        return "$normalizedKind|$normalizedExpression|${xMin ?: "d"}|${xMax ?: "d"}"
    }

    fun isTechnicalBlock(block: Rm4RichBlock): Boolean {
        val type = block.normalizedType
        if (type in technicalTypes) return true
        if (block.role.trim().lowercase() in technicalRoles) return true
        if (type in setOf("tool_status", "details") && block.kind.trim().lowercase() in technicalKinds) return true
        return false
    }

    private fun Rm4RichBlock.headingLike(): Boolean =
        normalizedType == "heading" || normalizedType == "callout" && kind.equals("heading", ignoreCase = true)

    private val technicalLinePattern = Regex(
        "(?i)^\\s*(?:计算日志|采样状态|计算状态|后台(?:本地)?(?:确定性)?采样|采样点|采样完成|sampling(?:\\s+status)?|calc(?:ulation)?\\s+log)\\s*[:：]"
    )
    private val technicalSentencePattern = Regex(
        "(?i)(后台本地确定性采样|后台本地采样|后台采样完成|采样状态[:：]|计算状态[:：]|计算日志[:：]|采样点\\s*\\d+|sampling status)"
    )

    private fun isRawProtocolJson(line: String): Boolean {
        val trimmed = line.trim()
        return trimmed.startsWith("{") && trimmed.endsWith("}") &&
            (trimmed.contains("\"blocks\"") || trimmed.contains("\"version\"") && trimmed.contains("\"type\""))
    }

    /**
     * 从富媒体消息的 Markdown 段落中摘出默认应收起的技术文字/JSON/日志。
     * 仅对包含 rm4-ui 的回复调用；普通聊天或用户明确要求代码/JSON 的场景不改变原文。
     */
    fun splitTechnicalMarkdown(markdown: String): Rm4MarkdownTechnicalSplit {
        if (markdown.isBlank()) return Rm4MarkdownTechnicalSplit(markdown)
        val clean = StringBuilder()
        val hidden = linkedSetOf<String>()
        var fence: String? = null
        var fenceInfo = ""
        val fenceBuffer = StringBuilder()

        fun flushFence() {
            val raw = fenceBuffer.toString()
            if (fenceInfo in setOf("json", "log", "status")) {
                if (raw.isNotBlank()) hidden += raw.trim()
            } else {
                clean.append(raw)
            }
            fenceBuffer.clear()
            fence = null
            fenceInfo = ""
        }

        markdown.split("\n").forEach { line ->
            val trimmed = line.trim()
            if (fence != null) {
                fenceBuffer.append(line).append('\n')
                if (trimmed.startsWith(fence!!) && trimmed.all { it == fence!![0] }) {
                    flushFence()
                }
                return@forEach
            }
            val fenceMatch = Regex("^\\s*(`{3,}|~{3,})\\s*([^\\s`]*)").find(line)
            if (fenceMatch != null) {
                fence = fenceMatch.groupValues[1]
                fenceInfo = fenceMatch.groupValues[2].lowercase()
                fenceBuffer.append(line).append('\n')
                return@forEach
            }
            if (technicalLinePattern.containsMatchIn(line) || isRawProtocolJson(trimmed)) {
                if (trimmed.isNotBlank()) hidden += trimmed
                return@forEach
            }
            // 句内重复的采样/日志说明：只摘出技术句子，保留同一行的正常结论。
            if (technicalSentencePattern.containsMatchIn(line)) {
                val sentences = Regex("[^。；;]+[。；;]?").findAll(line).map { it.value }.toList()
                val kept = mutableListOf<String>()
                sentences.forEach { sentence ->
                    if (technicalSentencePattern.containsMatchIn(sentence)) {
                        sentence.trim().takeIf { it.isNotBlank() }?.let { hidden += it }
                    } else {
                        kept += sentence
                    }
                }
                val remaining = kept.joinToString("").trimEnd()
                if (remaining.isNotBlank()) clean.append(remaining).append('\n')
                return@forEach
            }
            clean.append(line).append('\n')
        }
        if (fence != null) {
            // 未闭合的代码围栏原样保留，避免吞掉流式内容。
            clean.append(fenceBuffer)
        }
        val cleaned = clean.toString().trimEnd().replace(Regex("\\n{3,}"), "\n\n")
        return Rm4MarkdownTechnicalSplit(cleaned, hidden.toList())
    }
}
