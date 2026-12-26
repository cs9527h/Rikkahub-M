package me.rerere.rikkahub.ui.components.rm4

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import androidx.compose.ui.layout.ContentScale
import me.rerere.rikkahub.data.ai.rm4.Rm4ChartAxisSide
import me.rerere.rikkahub.data.ai.rm4.Rm4ChartSemantics
import me.rerere.rikkahub.data.ai.rm4.Rm4CircuitEngine
import me.rerere.rikkahub.data.ai.rm4.Rm4CircuitParams
import me.rerere.rikkahub.data.ai.rm4.Rm4CircuitTopology
import me.rerere.rikkahub.data.ai.rm4.Rm4Parameter
import me.rerere.rikkahub.data.ai.rm4.Rm4PowerConverterEngine
import me.rerere.rikkahub.data.ai.rm4.Rm4PowerParams
import me.rerere.rikkahub.data.ai.rm4.Rm4PowerTopology
import me.rerere.rikkahub.data.ai.rm4.Rm4ProjectileResult
import me.rerere.rikkahub.data.ai.rm4.Rm4SignalKind
import me.rerere.rikkahub.data.ai.rm4.Rm4SimulatorEngine
import me.rerere.rikkahub.data.ai.rm4.Rm4SvgSanitizer
import me.rerere.rikkahub.data.ai.rm4.Rm4WaveParams
import me.rerere.rikkahub.data.ai.rm4.Rm4WaveformEngine
import me.rerere.rikkahub.data.ai.rm4.Rm4ChemScript
import me.rerere.rikkahub.data.ai.rm4.Rm4ChemistryFormatter
import me.rerere.rikkahub.data.ai.rm4.Rm4EquationReferences
import me.rerere.rikkahub.data.ai.rm4.Rm4ConsistencyIssue
import me.rerere.rikkahub.data.ai.rm4.Rm4DisplayMetrics
import me.rerere.rikkahub.data.ai.rm4.Rm4DisplayMode
import me.rerere.rikkahub.data.ai.rm4.Rm4ExplanationConsistency
import me.rerere.rikkahub.data.ai.rm4.Rm4Expression
import me.rerere.rikkahub.data.ai.rm4.Rm4NativeRichMedia
import me.rerere.rikkahub.data.ai.rm4.Rm4DisplayFormat
import me.rerere.rikkahub.data.ai.rm4.Rm4GeometryMath
import me.rerere.rikkahub.data.ai.rm4.Rm4HistogramBin
import me.rerere.rikkahub.data.ai.rm4.Rm4PlotMath
import me.rerere.rikkahub.data.ai.rm4.Rm4PlotViewport
import me.rerere.rikkahub.data.ai.rm4.Rm4PlotSamplePoint
import me.rerere.rikkahub.data.ai.rm4.Rm4SurfaceCamera
import me.rerere.rikkahub.data.ai.rm4.Rm4RichBlock
import me.rerere.rikkahub.data.ai.rm4.Rm4RichDocument
import me.rerere.rikkahub.data.ai.rm4.Rm4RichParseResult
import me.rerere.rikkahub.data.ai.rm4.Rm4RichProtocol
import me.rerere.rikkahub.data.ai.rm4.Rm4RichSegment
import me.rerere.rikkahub.data.ai.rm4.Rm4ScienceEngine
import me.rerere.rikkahub.data.ai.rm4.Rm4ScienceExport
import me.rerere.rikkahub.data.ai.rm4.Rm4ScienceOperations
import me.rerere.rikkahub.data.ai.rm4.Rm4ScienceResult
import me.rerere.rikkahub.data.ai.rm4.Rm4ScienceStatus
import me.rerere.rikkahub.data.ai.rm4.Rm4ScienceVariable
import me.rerere.rikkahub.data.ai.rm4.Rm4MarkdownTechnicalSplit
import me.rerere.rikkahub.data.ai.rm4.Rm4SemanticControl
import me.rerere.rikkahub.data.ai.rm4.Rm4SemanticGroup
import me.rerere.rikkahub.data.ai.rm4.Rm4SemanticLayout
import me.rerere.rikkahub.data.ai.rm4.Rm4SemanticLayoutResult
import me.rerere.rikkahub.ui.components.richtext.MarkdownBlock
import me.rerere.rikkahub.ui.components.richtext.ZoomableAsyncImage
import me.rerere.rikkahub.ui.components.richtext.MathBlock
import me.rerere.rikkahub.data.ai.rm4.Rm4ChartData
import me.rerere.rikkahub.data.ai.rm4.Rm4ChartPalette
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.rikkahub.ui.theme.RmInset
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private val LocalRm4EquationRefs = compositionLocalOf { emptyMap<String, Int>() }
private val LocalRm4DisplayMode = compositionLocalOf { Rm4DisplayMode.COMFORTABLE }
private val LocalRm4SharedParams = compositionLocalOf<Rm4SharedParameterState?> { null }
private val LocalRm4GroupKey = compositionLocalOf<String?> { null }
private val LocalRm4HideParameterControls = compositionLocalOf { false }

@Stable
private class Rm4SharedParameterState {
    val values = mutableStateMapOf<String, Double>()

    fun get(groupKey: String, name: String, default: Double, min: Double, max: Double): Double =
        (values["$groupKey|$name"] ?: default).coerceIn(min, max)

    fun set(groupKey: String, name: String, value: Double) {
        values["$groupKey|$name"] = value
    }
}

/** 同一 group 内共享参数状态；无共享上下文时退回组件本地 rememberSaveable。 */
@Stable
private class Rm4ParameterController(
    private val localState: androidx.compose.runtime.MutableState<Map<String, Double>>,
    private val shared: Rm4SharedParameterState?,
    private val groupKey: String?,
    private val bounds: Map<String, Pair<Double, Double>>,
    private val stateKeys: Map<String, String>,
) {
    private fun keyOf(name: String): String = stateKeys[name]?.trim()?.ifBlank { name } ?: name

    fun values(defaults: Map<String, Double>): Map<String, Double> {
        if (shared == null || groupKey == null) return localState.value
        return defaults.mapValues { (name, default) ->
            val bound = bounds[name]
            shared.get(groupKey, keyOf(name), default, bound?.first ?: -1e12, bound?.second ?: 1e12)
        }
    }

    fun value(name: String, default: Double): Double {
        if (shared == null || groupKey == null) return localState.value[name] ?: default
        val bound = bounds[name]
        return shared.get(groupKey, keyOf(name), default, bound?.first ?: -1e12, bound?.second ?: 1e12)
    }

    fun set(name: String, value: Double) {
        if (shared != null && groupKey != null) shared.set(groupKey, keyOf(name), value)
        else localState.value = localState.value + (name to value)
    }

    fun reset(defaults: Map<String, Double>) {
        if (shared != null && groupKey != null) {
            defaults.forEach { (name, value) -> shared.set(groupKey, keyOf(name), value) }
        } else {
            localState.value = defaults
        }
    }
}

@Composable
private fun rememberRm4ParameterController(
    block: Rm4RichBlock,
    defaults: Map<String, Double>,
    bounds: Map<String, Pair<Double, Double>>,
): Rm4ParameterController {
    val saveKey: Any? = block
    val shared = LocalRm4SharedParams.current
    val groupKey = LocalRm4GroupKey.current
    val stateKeys = remember(block) {
        val keys = linkedMapOf<String, String>()
        block.variables.forEach { keys[it.name] = it.id.trim().ifBlank { it.name } }
        block.parameters.forEach { if (!keys.containsKey(it.name)) keys[it.name] = it.id.trim().ifBlank { it.name } }
        keys
    }
    val localState = rememberSaveable(
        saveKey,
        stateSaver = listSaver<Map<String, Double>, String>(
            save = { state -> state.entries.flatMap { listOf(it.key, it.value.toString()) } },
            restore = { flat ->
                flat.chunked(2).filter { it.size == 2 }
                    .associate { it[0] to (it[1].toDoubleOrNull() ?: 0.0) }
            },
        ),
    ) { mutableStateOf(defaults) }
    val safeShared = if (shared != null && !groupKey.isNullOrBlank()) shared else null
    return remember(localState, safeShared, groupKey, bounds, stateKeys) {
        Rm4ParameterController(localState, safeShared, groupKey, bounds, stateKeys)
    }
}

@Composable
private fun currentRm4Mode(): Rm4DisplayMode = LocalRm4DisplayMode.current

@Composable
private fun currentRm4Metrics(): Rm4DisplayMetrics = currentRm4Mode().metrics

private fun primaryControlCount(total: Int, limit: Int): Int = if (total <= limit + 1) total else limit

@Composable
private fun RichMarkdown(content: String, modifier: Modifier = Modifier) {
    val refs = LocalRm4EquationRefs.current
    MarkdownBlock(content = Rm4EquationReferences.resolveText(content, refs), modifier = modifier)
}

/** 聊天消息正文入口：普通 Markdown 仍走既有 MarkdownBlock；命中 rm4-ui 协议时按顺序混合渲染。 */
@Composable
fun Rm4MessageContent(
    content: String,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
    displayMode: Rm4DisplayMode? = null,
    onClickCitation: (String) -> Unit = {},
) {
    val prepared = remember(content, streaming) { Rm4NativeRichMedia.prepare(content, streaming = streaming) }
    val visibleParsed = prepared.result
    val pendingRichBlock = prepared.pending
    if (!visibleParsed.hasProtocol) {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
            val visibleText = visibleParsed.segments
                .filterIsInstance<Rm4RichSegment.Markdown>()
                .joinToString("") { it.text }
                .trimEnd()
            if (visibleText.isNotBlank()) {
                MarkdownBlock(content = visibleText, streaming = streaming, onClickCitation = onClickCitation)
            }
            if (pendingRichBlock) {
                Text(
                    text = rm4UiText("正在生成交互内容…", "Generating interactive content…"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }
    val consistencyIssues = remember(visibleParsed) {
        val markdown = visibleParsed.segments.filterIsInstance<Rm4RichSegment.Markdown>().joinToString("\n") { it.text }
        val blocks = visibleParsed.segments.filterIsInstance<Rm4RichSegment.Component>().flatMap { it.document.blocks }
        Rm4ExplanationConsistency.check(markdown, blocks)
    }
    val activeMode = displayMode ?: currentRm4Mode()
    val sharedParams = remember { Rm4SharedParameterState() }
    CompositionLocalProvider(
        LocalRm4DisplayMode provides activeMode,
        LocalRm4SharedParams provides sharedParams,
    ) {
        val metrics = activeMode.metrics
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value * metrics.contentGapScale)) {
            if (consistencyIssues.isNotEmpty()) Rm4ConsistencyBanner(consistencyIssues)
            Rm4ParsedContent(
                parsed = visibleParsed,
                streaming = streaming,
                onClickCitation = onClickCitation,
            )
            if (pendingRichBlock) {
                Text(
                    text = rm4UiText("正在生成交互内容…", "Generating interactive content…"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Rm4ConsistencyBanner(issues: List<Rm4ConsistencyIssue>) {
    var expanded by remember(issues) { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.86f),
        shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = RmSpace.Md.value, vertical = RmSpace.Sm.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "文字解释与本地计算结果可能不一致",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        if (expanded) "请核对推导；数值与状态以本地确定性计算结果为准（抽检，不替代独立审查）。"
                        else "已发现 ${issues.size} 处不一致，点击查看详情。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.86f),
                    )
                }
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) rm4UiText("收起", "Hide") else rm4UiText("查看", "View"))
                }
            }
            if (expanded) {
                issues.forEach { issue ->
                    Text(
                        "• ${issue.message()}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
    }
}

private data class Rm4PreparedSegment(
    val segment: Rm4RichSegment,
    val cleanMarkdown: String? = null,
    val layout: Rm4SemanticLayoutResult? = null,
    val hiddenText: List<String> = emptyList(),
)

@Composable
fun Rm4ParsedContent(
    parsed: Rm4RichParseResult,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
    onClickCitation: (String) -> Unit = {},
) {
    val sharedParams = LocalRm4SharedParams.current ?: remember { Rm4SharedParameterState() }
    val hasRichDocument = parsed.segments.any { it is Rm4RichSegment.Component }
    val prepared = remember(parsed, hasRichDocument) {
        parsed.segments.map { segment ->
            when (segment) {
                is Rm4RichSegment.Markdown -> {
                    val split = if (hasRichDocument) {
                        Rm4SemanticLayout.splitTechnicalMarkdown(segment.text)
                    } else {
                        Rm4MarkdownTechnicalSplit(cleanMarkdown = segment.text)
                    }
                    Rm4PreparedSegment(
                        segment = segment,
                        cleanMarkdown = split.cleanMarkdown,
                        hiddenText = split.hiddenSections,
                    )
                }
                is Rm4RichSegment.Component -> Rm4PreparedSegment(
                    segment = segment,
                    layout = Rm4SemanticLayout.organize(segment.document),
                )
                is Rm4RichSegment.Invalid -> Rm4PreparedSegment(segment = segment)
            }
        }
    }
    val technicalBlocks = prepared.flatMap { it.layout?.technicalBlocks.orEmpty() }
    val technicalText = prepared.flatMap { it.hiddenText }
    val metrics = currentRm4Metrics()
    CompositionLocalProvider(LocalRm4SharedParams provides sharedParams) {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value * metrics.contentGapScale)) {
            prepared.forEach { item ->
                when (val segment = item.segment) {
                    is Rm4RichSegment.Markdown -> {
                        val clean = item.cleanMarkdown.orEmpty().trim()
                        if (clean.isNotBlank()) {
                            MarkdownBlock(
                                content = clean,
                                streaming = streaming,
                                onClickCitation = onClickCitation,
                            )
                        }
                    }
                    is Rm4RichSegment.Invalid -> {
                        val fallback = Rm4NativeRichMedia.safeFallbackMarkdown(segment.raw)
                        if (fallback.isNotBlank()) {
                            MarkdownBlock(
                                content = fallback,
                                streaming = streaming,
                                onClickCitation = onClickCitation,
                            )
                        }
                    }
                    is Rm4RichSegment.Component -> {
                        val layout = item.layout ?: Rm4SemanticLayout.organize(segment.document)
                        Rm4DocumentLayoutView(segment.document, layout, includeTechnical = false)
                    }
                }
            }
            if (technicalBlocks.isNotEmpty() || technicalText.isNotEmpty()) {
                Rm4TechnicalDetails(technicalBlocks, technicalText)
            }
        }
    }
}

/** 独立渲染文档时保留 4.0.2 的语义布局、共享参数与技术详情折叠。 */
@Composable
fun Rm4DocumentView(document: Rm4RichDocument, displayMode: Rm4DisplayMode? = null) {
    val existingShared = LocalRm4SharedParams.current
    val sharedParams = existingShared ?: remember { Rm4SharedParameterState() }
    val normalized = remember(document) { Rm4NativeRichMedia.normalize(document) }
    val layout = remember(normalized) { Rm4SemanticLayout.organize(normalized) }
    val activeMode = displayMode ?: currentRm4Mode()
    CompositionLocalProvider(
        LocalRm4DisplayMode provides activeMode,
        LocalRm4SharedParams provides sharedParams,
        LocalRm4EquationRefs provides remember(normalized) { Rm4EquationReferences.collect(normalized) },
    ) {
        Rm4DocumentLayoutView(normalized, layout, includeTechnical = true)
    }
}

@Composable
private fun Rm4DocumentLayoutView(
    document: Rm4RichDocument,
    layout: Rm4SemanticLayoutResult,
    includeTechnical: Boolean,
) {
    val metrics = currentRm4Metrics()
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value * metrics.rowGapScale)) {
        val duplicateDocTitle = layout.groups.any { group ->
            group.blocks.size > 1 && group.title.trim().equals(document.title.trim(), ignoreCase = true)
        }
        if (document.title.isNotBlank() && !duplicateDocTitle) {
            Text(document.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        layout.groups.forEach { group -> Rm4SemanticGroupView(group) }
        if (includeTechnical && layout.technicalBlocks.isNotEmpty()) {
            Rm4TechnicalDetails(layout.technicalBlocks, emptyList())
        }
    }
}

@Composable
private fun Rm4SemanticGroupView(group: Rm4SemanticGroup) {
    val sharedParams = LocalRm4SharedParams.current
    val metrics = currentRm4Metrics()
    val showGroupTitle = group.blocks.size > 1 && group.title.isNotBlank()
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value * metrics.rowGapScale)) {
        if (showGroupTitle) {
            Text(
                group.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { contentDescription = "知识点：${group.title}" },
            )
        }
        if (group.shared && sharedParams != null && group.controls.isNotEmpty()) {
            Rm4SharedControlPanel(group, sharedParams)
        }
        group.blocks.forEach { original ->
            val block = if (showGroupTitle && original.title.trim().equals(group.title.trim(), ignoreCase = true)) {
                original.copy(title = "")
            } else {
                original
            }
            val hasModelParameters = original.parameters.isNotEmpty() || original.variables.isNotEmpty()
            CompositionLocalProvider(
                LocalRm4GroupKey provides if (group.shared) group.key else null,
                LocalRm4HideParameterControls provides (group.shared && hasModelParameters),
            ) {
                Rm4BlockView(block)
            }
        }
    }
}

@Composable
private fun Rm4SharedControlPanel(group: Rm4SemanticGroup, sharedParams: Rm4SharedParameterState) {
    val metrics = currentRm4Metrics()
    val controls = group.controls
    val primaryCount = primaryControlCount(controls.size, metrics.visiblePrimaryParameters)
    val primary = controls.take(primaryCount)
    val advanced = controls.drop(primaryCount)
    var showAdvanced by rememberSaveable(group.key, controls.map { it.name }) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 2)) {
        primary.forEach { control ->
            val value = sharedParams.get(group.key, control.stateKey, control.default, control.min, control.max)
            RichScienceControl(
                variable = control.toScienceVariable(),
                value = value,
                onChange = { sharedParams.set(group.key, control.stateKey, it) },
            )
        }
        if (advanced.isNotEmpty()) {
            TextButton(onClick = { showAdvanced = !showAdvanced }) {
                Text(
                    if (showAdvanced) "收起高级参数（${advanced.size}）" else "高级参数（${advanced.size}）",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            if (showAdvanced) {
                advanced.forEach { control ->
                    val value = sharedParams.get(group.key, control.stateKey, control.default, control.min, control.max)
                    RichScienceControl(
                        variable = control.toScienceVariable(),
                        value = value,
                        onChange = { sharedParams.set(group.key, control.stateKey, it) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Rm4TechnicalDetails(blocks: List<Rm4RichBlock>, texts: List<String>) {
    var expanded by remember(blocks, texts) { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f),
        shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = RmSpace.Sm.value, vertical = RmSpace.Xs.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(rm4UiText("技术详情", "Technical details"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        rm4UiText("采样过程、计算日志与原始 JSON 默认收起", "Sampling, calculation logs, and raw JSON are collapsed by default"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    )
                }
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) rm4UiText("收起", "Hide") else rm4UiText("展开", "Expand"), style = MaterialTheme.typography.labelSmall)
                }
            }
            if (expanded) {
                texts.forEach { raw ->
                    Text(raw, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                blocks.forEach { block ->
                    if (block.normalizedType == "tool_status") {
                        RichToolStatus(block)
                    } else {
                        val summary = listOf(block.title, block.text, block.status)
                            .filter { it.isNotBlank() }.joinToString(" · ")
                        if (summary.isNotBlank()) {
                            Text(summary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Rm4BlockView(block: Rm4RichBlock) {
    when (block.normalizedType) {
        "heading" -> Text(
            block.text.ifBlank { block.title },
            style = when (block.kind.lowercase()) {
                "h1" -> MaterialTheme.typography.headlineSmall
                "h2" -> MaterialTheme.typography.titleLarge
                else -> MaterialTheme.typography.titleMedium
            },
            fontWeight = FontWeight.SemiBold,
        )
        "text", "markdown" -> RichMarkdown(content = block.text)
        "math" -> RichMathBlock(block)
        "stages" -> RichStages(block)
        "stage" -> {
            if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
            if (block.text.isNotBlank()) RichMarkdown(block.text)
            if (block.expression.isNotBlank()) MathBlock(block.expression, modifier = Modifier.fillMaxWidth())
            block.items.forEach { Rm4BlockView(it) }
        }
        "chemistry" -> RichChemistry(block)
        "table" -> RichTable(block)
        "chart" -> RichChart(block)
        "timeline" -> RichTimeline(block)
        "comparison" -> RichComparison(block)
        "details" -> RichDetails(block)
        "quiz" -> RichQuiz(block)
        "tool_status" -> RichToolStatus(block)
        "sources" -> RichSources(block)
        "file" -> RichFile(block)
        "function_plot" -> InteractiveFunctionPlot(block)
        "image", "images", "image_carousel" -> RichImages(block)
        "data_card" -> RichDataCard(block)
        "flow" -> RichFlow(block)
        "mindmap" -> RichMindMap(block)
        "writing" -> RichWriting(block)
        "svg" -> RichSvg(block)
        "circuit" -> if (Rm4PowerTopology.from(block.kind) != null) RichPowerConverter(block) else RichCircuit(block)
        "waveform" -> RichWaveform(block)
        "simulator" -> RichSimulator(block)
        "science_calc" -> RichScienceCalc(block)
        "science_plot" -> RichSciencePlot(block)
        "callout" -> Surface(
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
            shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
        ) {
            Column(Modifier.padding(RmSpace.Md.value), verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
                if (block.text.isNotBlank()) RichMarkdown(content = block.text)
            }
        }
        else -> MarkdownBlock(
            content = block.text.ifBlank { block.title }.ifBlank { "（暂不支持组件：${block.type}）" },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RichMathBlock(block: Rm4RichBlock) {
    val context = LocalContext.current
    val latex = block.text.ifBlank { block.expression }
    val refNumber = LocalRm4EquationRefs.current[block.id.trim()]
    var copied by remember(latex) { mutableStateOf(false) }
    val copyDescription = rm4UiText("复制 LaTeX", "Copy LaTeX")
    val copyLatex = {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        manager?.setPrimaryClip(ClipData.newPlainText("LaTeX", latex))
        copied = true
    }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 2)) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        MathBlock(latex = latex, modifier = Modifier.fillMaxWidth())
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 3),
        ) {
            if (refNumber != null) {
                Text(rm4UiText("($refNumber) · ${block.id}", "($refNumber) · ${block.id}"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (block.id.isNotBlank()) {
                Text(rm4UiText("编号：${block.id}", "ID: ${block.id}"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // 轻量复制入口：长按或点按复制，保留无障碍语义；不再为每个公式显示整行“复制 LaTeX”按钮。
            Box(
                modifier = Modifier
                    .widthIn(min = 40.dp)
                    .heightIn(min = 28.dp)
                    .clip(RoundedCornerShape(RmTheme.shapes.tiny.dp))
                    .combinedClickable(
                        onClick = copyLatex,
                        onLongClick = copyLatex,
                    )
                    .semantics {
                        role = Role.Button
                        contentDescription = copyDescription
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (copied) rm4UiText("已复制", "Copied") else rm4UiText("复制", "Copy"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = RmSpace.Xs.value),
                )
            }
        }
    }
}

@Composable
private fun RichChemistry(block: Rm4RichBlock) {
    val tokens = remember(block.text) { Rm4ChemistryFormatter.tokenize(block.text) }
    val formatted = buildAnnotatedString {
        tokens.forEach { token ->
            when (token.script) {
                Rm4ChemScript.SUB -> withStyle(SpanStyle(baselineShift = BaselineShift.Subscript)) { append(token.text) }
                Rm4ChemScript.SUPER -> withStyle(SpanStyle(baselineShift = BaselineShift.Superscript)) { append(token.text) }
                Rm4ChemScript.NONE -> append(token.text)
            }
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "化学式：${block.text}" },
        verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
    ) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        Text(formatted, style = MaterialTheme.typography.bodyLarge)
        if (block.caption.isNotBlank()) Text(block.caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RichScienceCalc(block: Rm4RichBlock) {
    val context = LocalContext.current
    val metrics = currentRm4Metrics()
    val hideParameters = LocalRm4HideParameterControls.current
    val defaultValues = remember(block) { block.variables.associate { it.name to it.default } }
    val bounds = remember(block) { block.variables.associate { it.name to (it.min to it.max) } }
    val parameterController = rememberRm4ParameterController(block, defaultValues, bounds)
    val values = parameterController.values(defaultValues)
    var showAdvanced by rememberSaveable(block) { mutableStateOf(false) }
    var showDetails by rememberSaveable(block) { mutableStateOf(false) }
    val dependencyResult = remember(values, block.dependencies) {
        Rm4ScienceEngine.resolveVariablesDetailed(values, block.dependencies)
    }
    val env = dependencyResult.value ?: values
    val outputResults = remember(env, block.outputs) {
        block.outputs.map { output -> output to Rm4ScienceOperations.executeEvaluateReal(output.expression, env) }
    }
    val primary = MaterialTheme.colorScheme.primary
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    val errorColor = MaterialTheme.colorScheme.error
    var pendingExportPayload by remember { mutableStateOf<String?>(null) }
    var exportStatus by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val payload = pendingExportPayload
        pendingExportPayload = null
        if (uri == null || payload == null) {
            exportStatus = null
        } else {
            exportStatus = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(payload.toByteArray(Charsets.UTF_8))
                } ?: error("无法打开输出文件")
                "已导出 JSON 文件"
            }.getOrElse { "导出失败：${it.javaClass.simpleName}" }
        }
    }
    val primaryCount = primaryControlCount(block.variables.size, metrics.visiblePrimaryParameters)
    val primaryVariables = block.variables.take(primaryCount)
    val advancedVariables = block.variables.drop(primaryVariables.size)

    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        if (block.expression.isNotBlank()) {
            MathBlock(latex = block.expression, modifier = Modifier.fillMaxWidth())
        }
        if (block.text.isNotBlank()) RichMarkdown(content = block.text)
        if (primaryVariables.isNotEmpty() && !hideParameters) {
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 2)) {
                primaryVariables.forEach { variable ->
                    val value = values[variable.name] ?: variable.default
                    RichScienceControl(
                        variable = variable,
                        value = value,
                        onChange = { parameterController.set(variable.name, it) },
                    )
                }
                if (advancedVariables.isNotEmpty()) {
                    TextButton(onClick = { showAdvanced = !showAdvanced }) {
                        Text(
                            if (showAdvanced) "收起高级参数（${advancedVariables.size}）"
                            else "高级参数（${advancedVariables.size}）",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    if (showAdvanced) {
                        advancedVariables.forEach { variable ->
                            val value = values[variable.name] ?: variable.default
                            RichScienceControl(
                                variable = variable,
                                value = value,
                                onChange = { parameterController.set(variable.name, it) },
                            )
                        }
                    }
                }
            }
        }
        if (!dependencyResult.ok && dependencyResult.message.isNotBlank()) {
            Text("依赖关系错误：${dependencyResult.message}", style = MaterialTheme.typography.labelSmall, color = errorColor)
        }
        outputResults.forEach { (output, result) ->
            val statusText = when (result.status) {
                Rm4ScienceStatus.VERIFIED -> "已验证"
                Rm4ScienceStatus.EXACT -> "精确"
                Rm4ScienceStatus.COMPUTED -> "已计算"
                Rm4ScienceStatus.APPROXIMATE -> "近似"
                Rm4ScienceStatus.UNSUPPORTED -> "不支持"
                Rm4ScienceStatus.ERROR -> "错误"
            }
            val number = result.value?.let { raw ->
                val digits = output.digits.coerceIn(2, 12)
                Rm4DisplayFormat.number(raw, digits)
            } ?: "—"
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 3)) {
                    Text(
                        "${output.name} = $number ${output.unit}".trim(),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (result.ok) primary else errorColor,
                    )
                    if (!result.ok && result.message.isNotBlank()) {
                        Text(result.message, style = MaterialTheme.typography.labelSmall, color = errorColor)
                    }
                }
                if (metrics.showInlineStatus || !result.ok) {
                    Text(
                        statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (result.ok) variant else errorColor,
                    )
                }
            }
        }
        if (block.outputs.isNotEmpty() || block.variables.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            ) {
                if (block.outputs.isNotEmpty()) {
                    TextButton(onClick = {
                        val summary = buildString {
                            append(block.title.ifBlank { "科学计算" }).append('\n')
                            outputResults.forEach { (output, r) ->
                                val digits = output.digits.coerceIn(2, 12)
                                val value = r.value?.let { Rm4DisplayFormat.number(it, digits) } ?: "—"
                                append(output.name).append(" = ").append(value)
                                if (output.unit.isNotBlank()) append(' ').append(output.unit)
                                append(" [").append(r.status.name).append("]\n")
                            }
                            if (!dependencyResult.ok) append("依赖错误：").append(dependencyResult.message).append('\n')
                        }
                        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        manager?.setPrimaryClip(ClipData.newPlainText("science_result", summary))
                        exportStatus = "已复制结果"
                    }) { Text(rm4UiText("复制结果", "Copy result")) }
                }
                if (block.variables.isNotEmpty()) {
                    TextButton(onClick = {
                        parameterController.reset(defaultValues)
                        exportStatus = "已恢复默认参数"
                    }) { Text(rm4UiText("恢复默认", "Reset defaults")) }
                }
                TextButton(onClick = { showDetails = !showDetails }) {
                    Text(if (showDetails) rm4UiText("收起详情", "Hide details") else rm4UiText("计算详情", "Calculation details"))
                }
            }
            if (exportStatus != null) {
                Text(exportStatus!!, style = MaterialTheme.typography.labelSmall, color = variant)
            }
        }
        if (showDetails) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
                shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(RmSpace.Sm.value),
                    verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                ) {
                    outputResults.forEach { (output, result) ->
                        val details = listOf(
                            if (metrics.showInlineStatus) "" else result.status.name,
                            output.description,
                            result.message,
                        ).filter { it.isNotBlank() }
                        if (details.isNotEmpty()) {
                            Text("${output.name}：${details.joinToString("；")}", style = MaterialTheme.typography.labelSmall, color = variant)
                        }
                    }
                    if (block.outputs.isNotEmpty()) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                            verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 2),
                        ) {
                            TextButton(onClick = {
                                val json = Rm4ScienceExport.buildCalcJson(block, env).toString()
                                val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                manager?.setPrimaryClip(ClipData.newPlainText("science_result_json", json))
                                exportStatus = "已复制 JSON"
                            }) { Text(rm4UiText("复制 JSON", "Copy JSON"), style = MaterialTheme.typography.labelSmall) }
                            TextButton(onClick = {
                                pendingExportPayload = Rm4ScienceExport.buildCalcJson(block, env).toString()
                                exportLauncher.launch("science-result.json")
                            }) { Text(rm4UiText("导出 JSON 文件", "Export JSON file"), style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                    block.variables.filter { it.description.isNotBlank() }.forEach { variable ->
                        Text(
                            "${Rm4DisplayFormat.parameterLabel(variable.name, variable.label)}：${variable.description}",
                            style = MaterialTheme.typography.labelSmall,
                            color = variant,
                        )
                    }
                    if (block.assumptions.isNotEmpty()) {
                        Text(rm4UiText("适用条件：", "Assumptions: ") + block.assumptions.joinToString("；"), style = MaterialTheme.typography.labelSmall, color = variant)
                    }
                    if (!dependencyResult.ok && dependencyResult.message.isNotBlank()) {
                        Text("依赖关系：${dependencyResult.message}", style = MaterialTheme.typography.labelSmall, color = errorColor)
                    }
                    Text(
                        "表达式由本地确定性求值；成功求值不代表公式推导已独立验证。",
                        style = MaterialTheme.typography.labelSmall,
                        color = variant,
                    )
                }
            }
        }
        if (block.plotExpressions.isNotEmpty()) {
            RichSciencePlot(block.copy(plotExpressions = block.plotExpressions, title = ""), env = env)
        }
    }
}

@Composable
private fun RichScienceControl(
    variable: Rm4ScienceVariable,
    value: Double,
    onChange: (Double) -> Unit,
) {
    val label = Rm4DisplayFormat.parameterLabel(variable.name, variable.label)
    val unit = if (variable.unit.isBlank()) "" else " ${variable.unit}"
    when (variable.control.lowercase()) {
        "select" -> {
            val selectedIndex = if (variable.options.isEmpty()) -1 else value.toInt().coerceIn(0, variable.options.lastIndex)
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 2)) {
                Text("$label = ${variable.options.getOrNull(selectedIndex) ?: "—"}", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                ) {
                    variable.options.forEachIndexed { index, option ->
                        if (value.toInt() == index) {
                            OutlinedButton(onClick = { onChange(index.toDouble()) }) { Text(option) }
                        } else {
                            TextButton(onClick = { onChange(index.toDouble()) }) { Text(option) }
                        }
                    }
                }
            }
        }
        "switch" -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
            Switch(
                checked = value >= 0.5,
                onCheckedChange = { onChange(if (it) 1.0 else 0.0) },
                modifier = Modifier.semantics { contentDescription = label },
            )
            Text("$label = ${if (value >= 0.5) "开" else "关"}", style = MaterialTheme.typography.labelMedium)
        }
        "input" -> {
            var text by remember(variable.name) { mutableStateOf(formatRm4Number(value)) }
            OutlinedTextField(
                value = text,
                onValueChange = { raw ->
                    text = raw
                    raw.toDoubleOrNull()?.takeIf { it.isFinite() && it >= variable.min && it <= variable.max }?.let(onChange)
                },
                label = { Text(label + unit) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        else -> {
            // 大字号下同步放宽标签列，避免数值被省略号吞掉；普通字号保持紧凑的 108dp。
            val labelWidth = (108f * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)).dp
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            ) {
                Text(
                    "$label = ${formatRm4Number(value)}$unit",
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(labelWidth),
                )
                Slider(
                    value = value.toFloat().coerceIn(variable.min.toFloat(), variable.max.toFloat()),
                    onValueChange = { raw ->
                        val stepped = if (variable.step > 0) {
                            (Math.round(raw / variable.step) * variable.step).coerceIn(variable.min, variable.max)
                        } else raw.toDouble().coerceIn(variable.min, variable.max)
                        onChange(stepped)
                    },
                    modifier = Modifier.weight(1f).semantics {
                        contentDescription = "$label：${formatRm4Number(value)}$unit"
                    },
                    valueRange = variable.min.toFloat()..variable.max.toFloat(),
                )
            }
        }
    }
}

private data class Rm4PlotData(
    val kind: String,
    val functionSegments: List<Pair<String, List<List<Pair<Double, Double>>>>> = emptyList(),
    val coordinateSegments: List<Pair<String, List<Pair<Pair<Double, Double>, Pair<Double, Double>>>>> = emptyList(),
    val polylines: List<Pair<String, List<Pair<Double, Double>>>> = emptyList(),
    val referencePolylines: List<Pair<String, List<Pair<Double, Double>>>> = emptyList(),
    val phasorVectors: List<Pair<String, Pair<Double, Double>>> = emptyList(),
    val vectors: List<Rm4ScienceEngine.Rm4VectorSample> = emptyList(),
    val surface: List<List<Double?>> = emptyList(),
    val histogram: List<Rm4HistogramBin> = emptyList(),
    val summary: Map<String, Double> = emptyMap(),
    val xRange: Pair<Double, Double> = -10.0 to 10.0,
    val yRange: Pair<Double, Double> = -10.0 to 10.0,
    val notes: List<String> = emptyList(),
    val dualAxisDistribution: Boolean = false,
)

private fun paddedRange(values: List<Double>, fallbackMin: Double, fallbackMax: Double, symmetric: Boolean = false): Pair<Double, Double> =
    Rm4PlotMath.paddedRange(values, fallbackMin, fallbackMax, symmetric = symmetric)

/** 绘图采样通过结构化 plot_sample 协议执行（在 Dispatchers.Default 后台线程调用），渲染器不直接求值。 */
private fun computePlotData(
    block: Rm4RichBlock,
    mode: String,
    expressions: List<String>,
    xMin: Double,
    xMax: Double,
    yMin: Double,
    yMax: Double,
    env: Map<String, Double>,
): Rm4PlotData {
    val normalizations = if (mode == "function") {
        expressions.map { expression ->
            expression to Rm4PlotMath.normalizeFunctionExpression(expression, env)
        }
    } else {
        emptyList()
    }
    normalizations.forEach { (_, normalized) ->
        if (!normalized.ok) throw IllegalArgumentException(normalized.errorMessage() ?: "函数表达式不支持")
    }
    val effectiveExpressions = if (mode == "function") normalizations.map { it.second.expression } else expressions
    val notes = normalizations.mapNotNull { (original, normalized) ->
        normalized.replacedVariable?.let { variable ->
            "横轴变量“$variable”未声明，已按 x 绘制：$original → ${normalized.expression}"
        }
    }
    val sampled = Rm4ScienceOperations.executePlotSample(
        mode = mode,
        expressions = effectiveExpressions,
        xMin = xMin, xMax = xMax, yMin = yMin, yMax = yMax,
        variables = env,
        values = block.values,
        series = block.series,
        labels = block.labels,
        matrix = block.matrix,
        highResolution = true,
    )
    val payload = sampled.value ?: throw IllegalStateException(sampled.message.ifBlank { "绘图采样失败" })
    return when (mode) {
        "implicit", "contour" -> {
            if (payload.coordinateSegments.all { it.second.isEmpty() }) {
                throw IllegalStateException("隐函数/等高线在范围内没有可绘制的等值线；请检查表达式与 x/y 范围")
            }
            Rm4PlotData(
                kind = mode,
                coordinateSegments = payload.coordinateSegments,
                xRange = xMin to xMax,
                yRange = yMin to yMax,
                notes = notes,
            )
        }
        "parametric" -> {
            val pts = payload.polylines.flatMap { it.second }
            if (pts.size < 2) throw IllegalStateException("参数曲线在 t 区间内没有有效点；请检查 x(t)/y(t) 与 t 范围")
            val xr = if (block.xMin != null || block.xMax != null) xMin to xMax else paddedRange(pts.map { it.first }, -1.0, 1.0, symmetric = true)
            val yr = if (block.yMin != null || block.yMax != null) yMin to yMax else paddedRange(pts.map { it.second }, -1.0, 1.0, symmetric = true)
            Rm4PlotData(kind = mode, polylines = payload.polylines, xRange = xr, yRange = yr, notes = notes)
        }
        "polar" -> {
            val pts = payload.polylines.flatMap { it.second }
            if (pts.size < 2) throw IllegalStateException("极坐标曲线在角度区间内没有有效点；请检查 r(θ) 表达式")
            val auto = paddedRange(pts.flatMap { listOf(it.first, it.second) }, -1.0, 1.0, symmetric = true)
            val xr = if (block.xMin != null || block.xMax != null) xMin to xMax else auto
            val yr = if (block.yMin != null || block.yMax != null) yMin to yMax else auto
            Rm4PlotData(kind = mode, polylines = payload.polylines, xRange = xr, yRange = yr, notes = notes)
        }
        "vector_field" -> {
            if (payload.vectors.isEmpty()) throw IllegalStateException("向量场在范围内没有有效向量；请检查 u(x,y)、v(x,y) 表达式")
            Rm4PlotData(kind = mode, vectors = payload.vectors, xRange = xMin to xMax, yRange = yMin to yMax, notes = notes)
        }
        "surface3d" -> {
            if (payload.surface.all { row -> row.all { it == null } }) throw IllegalStateException("三维曲面在范围内没有有效 z(x,y) 值；请检查表达式与定义域")
            Rm4PlotData(kind = mode, surface = payload.surface, xRange = xMin to xMax, yRange = yMin to yMax, notes = notes)
        }
        "distribution" -> {
            if (payload.polylines.isEmpty() || payload.polylines.all { it.second.isEmpty() }) {
                throw IllegalStateException("分布曲线没有有效点；请检查分布参数（如 sigma > 0）")
            }
            val pdfPoints = payload.polylines.first().second
            val xs = pdfPoints.map { it.first }
            val xr = if (block.xMin != null || block.xMax != null) xMin to xMax else {
                paddedRange(xs, 0.0, 1.0)
            }
            val explicitY = block.yMin != null || block.yMax != null
            val pdfPeak = payload.polylines.first().second.maxOfOrNull { it.second }?.takeIf { it.isFinite() && it > 0 } ?: 1.0
            val yr = if (explicitY) yMin to yMax else 0.0 to (pdfPeak * 1.18)
            Rm4PlotData(
                kind = mode,
                polylines = payload.polylines,
                summary = payload.summary,
                xRange = xr,
                yRange = yr,
                notes = notes,
                dualAxisDistribution = !explicitY && payload.polylines.size >= 2,
            )
        }
        "statistics" -> {
            if (payload.histogram.isEmpty()) throw IllegalStateException("统计直方图没有可用的分箱数据")
            val maxCount = payload.histogram.maxOfOrNull { it.count }?.toDouble()?.takeIf { it > 0 } ?: 1.0
            val lo = payload.histogram.firstOrNull()?.from ?: xMin
            val hi = payload.histogram.lastOrNull()?.to ?: xMax
            Rm4PlotData(
                kind = mode,
                histogram = payload.histogram,
                summary = payload.summary,
                xRange = lo to (hi.takeIf { it > lo } ?: (lo + 1.0)),
                yRange = 0.0 to (maxCount * 1.15),
                notes = notes,
            )
        }
        "time_series" -> {
            val pts = payload.polylines.flatMap { it.second }
            if (pts.isEmpty()) throw IllegalStateException("时间序列没有有效数据点")
            val autoX = paddedRange(pts.map { it.first }, 0.0, 1.0)
            val autoY = Rm4PlotMath.autoAxisRange(pts.map { it.second }, -1.0, 1.0, includeZero = false)
            val xr = if (block.xMin != null || block.xMax != null) xMin to xMax else autoX
            val yr = if (block.yMin != null || block.yMax != null) yMin to yMax else autoY
            Rm4PlotData(kind = mode, polylines = payload.polylines, xRange = xr, yRange = yr, notes = notes)
        }
        "geometry" -> {
            val points = payload.polylines.flatMap { it.second }
            if (points.size < 2) throw IllegalStateException("几何图形没有足够顶点；请检查 series")
            val auto = paddedRange(points.flatMap { listOf(it.first, it.second) }, -1.0, 1.0, symmetric = true)
            val xr = if (block.xMin != null || block.xMax != null) xMin to xMax else auto
            val yr = if (block.yMin != null || block.yMax != null) yMin to yMax else auto
            Rm4PlotData(kind = mode, polylines = payload.polylines, xRange = xr, yRange = yr, notes = notes)
        }
        "phasor" -> {
            if (payload.phasorVectors.isEmpty()) throw IllegalStateException("相量图没有有效向量")
            val values = payload.phasorVectors.flatMap { listOf(it.second.first, it.second.second) } + 0.0
            val auto = paddedRange(values, -1.0, 1.0, symmetric = true)
            val xr = if (block.xMin != null || block.xMax != null) xMin to xMax else auto
            val yr = if (block.yMin != null || block.yMax != null) yMin to yMax else auto
            Rm4PlotData(kind = mode, phasorVectors = payload.phasorVectors, xRange = xr, yRange = yr, notes = notes)
        }
        "matrix_transform" -> {
            val all = (payload.polylines + payload.referencePolylines).flatMap { it.second }
            if (all.isEmpty()) throw IllegalStateException("矩阵变换图没有有效点列")
            val auto = paddedRange(all.flatMap { listOf(it.first, it.second) }, -1.0, 1.0, symmetric = true)
            val xr = if (block.xMin != null || block.xMax != null) xMin to xMax else auto
            val yr = if (block.yMin != null || block.yMax != null) yMin to yMax else auto
            Rm4PlotData(
                kind = mode,
                polylines = payload.polylines,
                referencePolylines = payload.referencePolylines,
                xRange = xr, yRange = yr, notes = notes,
            )
        }
        else -> {
            val functions = payload.functionSegments.mapIndexed { index, (_, segs) ->
                (expressions.getOrNull(index) ?: effectiveExpressions.getOrNull(index) ?: "f") to segs
            }
            val ys = functions.flatMap { (_, segs) -> segs.flatten().map { it.second } }
            if (ys.isEmpty()) {
                throw IllegalStateException("函数在绘图区间内没有可绘制的实数值；请检查表达式、定义域与参数")
            }
            val auto = Rm4PlotMath.autoAxisRange(ys, -10.0, 10.0, includeZero = false)
            val lo = block.yMin ?: auto.first
            val hi = block.yMax ?: auto.second
            val fixedY = if (hi > lo) lo to hi else lo to (lo + 1.0)
            Rm4PlotData(
                kind = "function",
                functionSegments = functions,
                xRange = xMin to xMax,
                yRange = fixedY,
                notes = notes,
            )
        }
    }
}

private fun collectPlotSamples(data: Rm4PlotData): List<Rm4PlotSamplePoint> {
    val out = ArrayList<Rm4PlotSamplePoint>()
    if (data.kind == "function") {
        data.functionSegments.forEach { (label, segments) ->
            segments.forEach { segment ->
                segment.forEach { (x, y) -> out += Rm4PlotSamplePoint(label, x, y) }
            }
        }
    } else {
        data.polylines.forEach { (label, points) ->
            val isCdf = data.dualAxisDistribution && (label.equals("CDF", ignoreCase = true))
            points.forEach { (x, y) ->
                val mappedY = if (isCdf) y * data.yRange.second else y
                out += Rm4PlotSamplePoint(if (isCdf) "$label（右轴 0–1）" else label, x, mappedY, displayY = y)
            }
        }
        data.referencePolylines.forEach { (label, points) ->
            points.forEach { (x, y) -> out += Rm4PlotSamplePoint("原始 $label", x, y) }
        }
    }
    data.phasorVectors.forEach { (name, reim) ->
        out += Rm4PlotSamplePoint(name, reim.first, reim.second)
    }
    data.histogram.forEach { bin ->
        out += Rm4PlotSamplePoint(
            label = "分箱 ${Rm4PlotMath.formatAxisLabel(bin.from)}–${Rm4PlotMath.formatAxisLabel(bin.to)}",
            x = (bin.from + bin.to) / 2.0,
            y = bin.count.toDouble(),
        )
    }
    return out.take(3000)
}

private fun plotLegendEntries(data: Rm4PlotData, mode: String, expressions: List<String>, block: Rm4RichBlock, palette: List<Color>, variant: Color): List<Pair<String, Color>> {
    val entries = mutableListOf<Pair<String, Color>>()
    fun colorAt(index: Int): Color = palette[index % palette.size.coerceAtLeast(1)]
    when (mode) {
        "function" -> {
            val names = data.functionSegments.map { it.first }.ifEmpty { expressions }
            names.forEachIndexed { index, name -> entries += name to colorAt(index) }
        }
        "distribution" -> {
            data.polylines.forEachIndexed { index, (name, _) ->
                val label = if (data.dualAxisDistribution && name.equals("CDF", ignoreCase = true)) "CDF（右轴 0–1）" else name
                entries += label to colorAt(index)
            }
        }
        "statistics" -> entries += "频数分布" to colorAt(0)
        "surface3d" -> entries += ("z = ${expressions.firstOrNull().orEmpty()}".trim()) to colorAt(0)
        "implicit", "contour" -> entries += ("${if (mode == "contour") "等高线 " else "隐函数 "}${expressions.firstOrNull().orEmpty()}".trim()) to colorAt(0)
        "vector_field" -> entries += "向量场" to colorAt(0)
        "matrix_transform" -> {
            data.referencePolylines.forEach { (name, _) -> entries += "$name（原始）" to variant }
            data.polylines.forEachIndexed { index, (name, _) -> entries += "$name（变换后）" to colorAt(index) }
        }
        "phasor" -> data.phasorVectors.forEachIndexed { index, (name, _) -> entries += name to colorAt(index) }
        "geometry" -> data.polylines.forEachIndexed { index, (name, _) -> entries += name to colorAt(index) }
        "polar" -> entries += "r = ${expressions.firstOrNull().orEmpty()}" to colorAt(0)
        "parametric" -> entries += (expressions.take(2).joinToString(" ; ").ifBlank { "参数曲线" }) to colorAt(0)
        "time_series" -> data.polylines.forEachIndexed { index, (name, _) -> entries += name.ifBlank { "序列 ${index + 1}" } to colorAt(index) }
        else -> data.polylines.forEachIndexed { index, (name, _) -> entries += name.ifBlank { "曲线 ${index + 1}" } to colorAt(index) }
    }
    return entries.filter { it.first.isNotBlank() }
}

@Composable
private fun RichSciencePlot(block: Rm4RichBlock, env: Map<String, Double> = emptyMap()) {
    val mode = block.kind.ifBlank { "function" }.lowercase().replace('-', '_')
    val expressions = block.plotExpressions.ifEmpty { listOfNotNull(block.expression.takeIf { it.isNotBlank() }) }
    val xMin = (block.xMin ?: -10.0).takeIf { it.isFinite() } ?: -10.0
    val xMax = (block.xMax ?: 10.0).takeIf { it.isFinite() && it > xMin } ?: (xMin + 20.0)
    val yMin = (block.yMin ?: -10.0).takeIf { it.isFinite() } ?: -10.0
    val yMax = (block.yMax ?: 10.0).takeIf { it.isFinite() && it > yMin } ?: (yMin + 20.0)
    val scheme = MaterialTheme.colorScheme
    val primary = scheme.primary
    val secondary = scheme.tertiary
    val grid = scheme.outlineVariant
    val surfaceColor = scheme.surfaceContainerLow
    val variant = scheme.onSurfaceVariant
    val onSurface = scheme.onSurface
    val fixedPalette = Rm4ChartPalette.resolve(emptyList(), 5, LocalDarkMode.current, surfaceColor).colors
    val palette = fixedPalette
    val metrics = currentRm4Metrics()
    val hideParameters = LocalRm4HideParameterControls.current
    val plotSpecs = block.parameters.take(6)
    val defaultParameterValues = remember(plotSpecs) { plotSpecs.associate { it.name to it.default } }
    val parameterBounds = remember(plotSpecs) { plotSpecs.associate { it.name to (it.min to it.max) } }
    val parameterController = rememberRm4ParameterController(block, defaultParameterValues, parameterBounds)
    val parameterValues = parameterController.values(defaultParameterValues)
    val animation = block.animation?.takeIf { anim -> plotSpecs.any { it.name == anim.variable } }
    var animationRunning by remember(block) { mutableStateOf(false) }
    val plotEnv = env + parameterValues
    var plotData by remember { mutableStateOf<Rm4PlotData?>(null) }
    var plotError by remember { mutableStateOf<String?>(null) }
    var showPlotDetails by rememberSaveable(block) { mutableStateOf(false) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var yaw by rememberSaveable(block) { mutableStateOf(35f) }
    var pitch by rememberSaveable(block) { mutableStateOf(26f) }
    var zoom by rememberSaveable(block) { mutableStateOf(1.0f) }
    var localZoom by rememberSaveable(block) { mutableStateOf(1.0f) }
    var touchPoint by remember(plotData, mode) { mutableStateOf<Rm4PlotSamplePoint?>(null) }
    val density = LocalDensity.current
    val samplingTimeoutMessage = rm4UiText("采样超时，请缩小范围或减少表达式", "Sampling timed out; narrow the range or reduce expressions")

    LaunchedEffect(animationRunning, animation?.variable, animation?.min, animation?.max, animation?.speed, animation?.loop) {
        val anim = animation ?: return@LaunchedEffect
        if (!animationRunning) return@LaunchedEffect
        val span = anim.max - anim.min
        val initial = ((parameterValues[anim.variable] ?: anim.min) - anim.min) / span
        val startNanos = System.nanoTime()
        var lastSampleNanos = startNanos
        while (true) {
            // 固定 20fps 采样：比逐帧动画更省电，也避免 Composable 始终占用 Choreographer 帧导致测试/无障碍服务无法进入空闲。
            kotlinx.coroutines.delay(50)
            val frame = System.nanoTime()
            val elapsed = (frame - startNanos) / 1_000_000_000.0
            if ((frame - lastSampleNanos) >= 45_000_000L) {
                val raw = initial + elapsed * anim.speed
                val progress = if (anim.loop) raw - kotlin.math.floor(raw) else raw.coerceIn(0.0, 1.0)
                val next = anim.min + span * progress
                parameterController.set(anim.variable, next)
                lastSampleNanos = frame
                if (!anim.loop && progress >= 1.0) {
                    animationRunning = false
                    break
                }
            }
        }
    }
    LaunchedEffect(expressions, mode, xMin, xMax, yMin, yMax, plotEnv, block.xMin, block.xMax, block.yMin, block.yMax, block.series, block.values, block.labels, block.matrix) {
        plotData = null
        plotError = null
        // 节流/去抖：滑杆快速变化时取消上一轮并合并短时间内的重复采样。
        kotlinx.coroutines.delay(40)
        try {
            // 超时计时必须和采样计算处在同一后台调度器：若在主线程上下文计时，
            // 首次组合/仪器化主线程被大文档布局阻塞时，即使后台采样已完成也会被误判超时，
            // 随后永久停在采样占位/错误提示直到参数变化。放到 Default 后由后台事件循环准确计时。
            val computed = withContext(Dispatchers.Default) {
                withTimeoutOrNull(1800) {
                    computePlotData(block, mode, expressions, xMin, xMax, yMin, yMax, plotEnv)
                }
            }
            if (computed != null) {
                plotData = computed
                plotError = null
            } else {
                plotError = samplingTimeoutMessage
            }
        } catch (cancellation: CancellationException) {
            // 参数变化会取消上一轮采样；取消不是错误，绝不能把内部协程异常显示给用户。
            throw cancellation
        } catch (failure: Throwable) {
            plotError = failure.message?.takeIf { it.isNotBlank() } ?: "绘图采样失败"
        }
    }

    val data = plotData
    val displayXRange = remember(data, localZoom) {
        data?.let { zoomCenter(it.xRange, localZoom) } ?: (-10.0 to 10.0)
    }
    val displayYRange = remember(data, localZoom) {
        data?.let { zoomCenter(it.yRange, localZoom) } ?: (-10.0 to 10.0)
    }
    val xLabel = block.xLabel.trim().ifBlank { if (mode == "time_series") "t" else "x" }
    val yLabel = block.yLabel.trim().ifBlank { "y" }
    val xUnit = block.xUnit.trim()
    val yUnit = block.yUnit.trim()
    val viewport = remember(data, canvasSize, density, mode, displayXRange, displayYRange, xLabel, yLabel, xUnit, yUnit) {
        if (data == null || data.kind == "surface3d" || data.kind == "geometry" || canvasSize.width <= 0 || canvasSize.height <= 0) {
            null
        } else {
            with(density) {
                Rm4PlotMath.computeViewport(
                    width = canvasSize.width.toFloat(),
                    height = canvasSize.height.toFloat(),
                    xRange = displayXRange,
                    yRange = displayYRange,
                    equalAspect = Rm4PlotMath.usesEqualAspect(data.kind),
                    leftMargin = 46.dp.toPx(),
                    rightMargin = if (data.dualAxisDistribution) 28.dp.toPx() else 14.dp.toPx(),
                    topMargin = 12.dp.toPx(),
                    bottomMargin = 36.dp.toPx(),
                )
            }
        }
    }
    val touchSamples = remember(data) { data?.let(::collectPlotSamples).orEmpty() }
    val touchRadiusPx = with(density) { 56.dp.toPx() }
    val chartHeight = if (mode == "surface3d") (metrics.chartHeightDp + 18).dp else metrics.chartHeightDp.dp
    val legendEntries = remember(data, mode, expressions, palette, variant) {
        data?.let { plotLegendEntries(it, mode, expressions, block, palette, variant) }.orEmpty()
    }

    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        if (animation != null) {
            Row(
                modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = "科学绘图动画 ${animation.variable}：${if (animationRunning) "播放中" else "已暂停"}"
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            ) {
                OutlinedButton(onClick = { animationRunning = !animationRunning }) {
                    Text(if (animationRunning) rm4UiText("暂停动画", "Pause animation") else rm4UiText("播放动画", "Play animation"))
                }
                Text(
                    "${animation.variable} = ${formatRm4Number(parameterValues[animation.variable] ?: animation.min)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = variant,
                )
            }
        }
        if (plotSpecs.isNotEmpty() && !hideParameters) {
            ParameterSliders(
                specs = plotSpecs,
                values = parameterValues,
                onChange = { name, value ->
                    parameterController.set(name, value)
                    if (animation?.variable == name) animationRunning = false
                },
            )
        }
        Surface(color = surfaceColor, shape = RoundedCornerShape(RmTheme.shapes.tiny.dp)) {
            when {
                data == null -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(140.dp).padding(RmSpace.Sm.value),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            plotError ?: rm4UiText("采样计算中…", "Sampling…"),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (plotError != null) scheme.error else variant,
                        )
                    }
                }
                data.kind == "geometry" -> GeometryBoard(data, primary, secondary, grid, variant)
                data.kind == "surface3d" -> {
                    val camera = Rm4SurfaceCamera(yaw.toDouble(), pitch.toDouble(), zoom.toDouble())
                    Surface3DPlot(
                        data = data,
                        palette = palette,
                        variant = variant,
                        onSurface = onSurface,
                        camera = camera,
                        onCameraChange = { next ->
                            yaw = next.yawDeg.toFloat()
                            pitch = next.pitchDeg.toFloat()
                            zoom = next.zoom.toFloat()
                        },
                        xLabel = block.xLabel.trim().ifBlank { "x" },
                        yLabel = block.yLabel.trim().ifBlank { "y" },
                        zLabel = block.zLabel.trim().ifBlank { "z" },
                        zUnit = block.zUnit.trim(),
                        modifier = Modifier.fillMaxWidth().height(chartHeight),
                    )
                }
                else -> {
                    Box(modifier = Modifier.fillMaxWidth().height(chartHeight)) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .onSizeChanged { canvasSize = it }
                                .pointerInput(data, viewport, touchSamples, touchRadiusPx) {
                                    if (viewport == null) return@pointerInput
                                    detectTapGestures { offset ->
                                        touchPoint = Rm4PlotMath.nearestPoint(
                                            samples = touchSamples,
                                            touchX = offset.x,
                                            touchY = offset.y,
                                            viewport = viewport,
                                            maxPixelDistance = touchRadiusPx,
                                        )
                                    }
                                }
                                .semantics {
                                    val names = legendEntries.map { it.first }.ifEmpty { listOf(mode) }
                                    contentDescription = "科学绘图 $mode：${names.joinToString("；")}；点按曲线可查看最近采样点数值"
                                },
                        ) {
                            val vp = viewport ?: return@Canvas
                            drawSciencePlotCanvas(
                                viewport = vp,
                                data = data,
                                palette = palette,
                                grid = grid,
                                variant = variant,
                                surfaceColor = surfaceColor,
                                onSurface = onSurface,
                                touch = touchPoint,
                                xLabel = xLabel,
                                yLabel = yLabel,
                                xUnit = xUnit,
                                yUnit = yUnit,
                            )
                        }
                    }
                }
            }
        }
        data?.notes?.forEach { note ->
            Text(note, style = MaterialTheme.typography.labelSmall, color = variant)
        }
        if (data?.kind == "surface3d") {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 2),
            ) {
                TextButton(onClick = { yaw -= 15f }) { Text(rm4UiText("左转", "Left")) }
                TextButton(onClick = { yaw += 15f }) { Text(rm4UiText("右转", "Right")) }
                TextButton(onClick = { zoom = (zoom * 0.85f).coerceIn(0.55f, 2.4f) }) { Text(rm4UiText("缩小", "Zoom out")) }
                TextButton(onClick = { zoom = (zoom * 1.18f).coerceIn(0.55f, 2.4f) }) { Text(rm4UiText("放大", "Zoom in")) }
                TextButton(onClick = { yaw = 35f; pitch = 26f; zoom = 1f }) { Text(rm4UiText("重置", "Reset")) }
            }
            Text(
                "拖动旋转 · 双指缩放 · 视角 ${yaw.toInt()}° / ${pitch.toInt()}° / ${"%.1f".format(zoom)}×",
                style = MaterialTheme.typography.labelSmall,
                color = variant,
            )
        }
        if (legendEntries.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 2),
            ) {
                legendEntries.forEach { (label, color) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(color),
                        )
                        Text(label, style = MaterialTheme.typography.labelSmall, color = variant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 2),
        ) {
            if (data != null && data.kind != "surface3d" && data.kind != "geometry") {
                if (localZoom > 1.01f) {
                    TextButton(onClick = { localZoom = (localZoom / 1.25f).coerceAtLeast(1f) }) {
                        Text(rm4UiText("缩小视图", "Zoom out"), style = MaterialTheme.typography.labelSmall)
                    }
                    Text("${"%.1f".format(localZoom)}×", style = MaterialTheme.typography.labelSmall, color = variant)
                }
                TextButton(onClick = { localZoom = (localZoom * 1.25f).coerceAtMost(4f) }) {
                    Text(rm4UiText("局部放大", "Zoom in"), style = MaterialTheme.typography.labelSmall)
                }
                if (localZoom > 1.01f) {
                    TextButton(onClick = { localZoom = 1f }) {
                        Text(rm4UiText("重置视图", "Reset view"), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            TextButton(onClick = { showPlotDetails = !showPlotDetails }) {
                Text(if (showPlotDetails) rm4UiText("收起图表详情", "Hide chart details") else rm4UiText("图表详情", "Chart details"), style = MaterialTheme.typography.labelSmall)
            }
        }
        if (showPlotDetails) {
            Surface(
                color = surfaceColor.copy(alpha = 0.85f),
                shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(RmSpace.Sm.value),
                    verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                ) {
                    if (data != null) {
                        val rangeText = "$xLabel${if (xUnit.isNotBlank()) " ($xUnit)" else ""} ∈ [${Rm4PlotMath.formatAxisLabel(data.xRange.first)},${Rm4PlotMath.formatAxisLabel(data.xRange.second)}] " +
                            "$yLabel${if (yUnit.isNotBlank()) " ($yUnit)" else ""} ∈ [${Rm4PlotMath.formatAxisLabel(data.yRange.first)},${Rm4PlotMath.formatAxisLabel(data.yRange.second)}]"
                        Text(rangeText, style = MaterialTheme.typography.labelSmall, color = variant)
                        if (localZoom > 1.01f) {
                            Text(rm4UiText("局部放大 ${"%.2f".format(localZoom)}×（以视口中心缩放显示，原始数据与采样范围不变）", "Zoomed ${"%.2f".format(localZoom)}× (centered on the viewport; raw data and sampling range are unchanged)"), style = MaterialTheme.typography.labelSmall, color = variant)
                        }
                    }
                    if (block.details.isNotBlank()) {
                        Text(block.details, style = MaterialTheme.typography.labelSmall, color = variant)
                    }
                    if (mode == "distribution" && data?.dualAxisDistribution == true) {
                        Text("PDF 使用左轴密度刻度；CDF 归一化映射到全高并使用右侧 0–1 刻度。", style = MaterialTheme.typography.labelSmall, color = variant)
                    }
                    if (data != null) {
                        Text(
                            "后台本地确定性采样 · ${mode.uppercase()} · 采样点 ${touchSamples.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = variant,
                        )
                    }
                }
            }
        }
    }
}

private fun zoomCenter(range: Pair<Double, Double>, zoom: Float): Pair<Double, Double> {
    val factor = zoom.toDouble().coerceAtLeast(1.0)
    val center = (range.first + range.second) / 2.0
    val half = (range.second - range.first) / 2.0 / factor
    val a = center - half
    val b = center + half
    return if (a.isFinite() && b.isFinite() && b > a) a to b else range
}

private data class Rm4ProjectedVertex(val x: Float, val y: Float, val depth: Double)
private data class Rm4SurfaceQuad(val depth: Double, val points: List<Rm4ProjectedVertex>, val color: Color)

@Composable
private fun Surface3DPlot(
    data: Rm4PlotData,
    palette: List<Color>,
    variant: Color,
    onSurface: Color,
    camera: Rm4SurfaceCamera,
    onCameraChange: (Rm4SurfaceCamera) -> Unit,
    modifier: Modifier = Modifier,
    xLabel: String = "x",
    yLabel: String = "y",
    zLabel: String = "z",
    zUnit: String = "",
) {
    val latestCamera by rememberUpdatedState(camera)
    val latestOnChange by rememberUpdatedState(onCameraChange)
    val colors = palette.ifEmpty { listOf(onSurface) }
    Canvas(
        modifier = modifier
            .pointerInput(data) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    val current = latestCamera
                    latestOnChange(
                        Rm4SurfaceCamera(
                            yawDeg = current.yawDeg + pan.x * 0.35,
                            pitchDeg = (current.pitchDeg - pan.y * 0.25).coerceIn(-12.0, 78.0),
                            zoom = (current.zoom * gestureZoom).coerceIn(0.55, 2.4),
                        )
                    )
                }
            }
            .semantics {
                contentDescription = "三维曲面，可拖动旋转、双指缩放；$xLabel ${Rm4PlotMath.formatAxisLabel(data.xRange.first)} 到 ${Rm4PlotMath.formatAxisLabel(data.xRange.second)}，$yLabel ${Rm4PlotMath.formatAxisLabel(data.yRange.first)} 到 ${Rm4PlotMath.formatAxisLabel(data.yRange.second)}；视角 ${camera.yawDeg.toInt()} 度，俯仰 ${camera.pitchDeg.toInt()} 度，缩放 ${"%.1f".format(camera.zoom)} 倍"
            },
    ) {
        val gridData = data.surface
        val rows = gridData.size
        val cols = gridData.maxOfOrNull { it.size } ?: 0
        if (rows < 2 || cols < 2) return@Canvas
        val flat = gridData.flatten().filterNotNull().filter { it.isFinite() }
        if (flat.isEmpty()) return@Canvas
        val zMin = flat.minOrNull() ?: 0.0
        val zMax = flat.maxOrNull() ?: 1.0
        val zSpan = (zMax - zMin).takeIf { it > 1e-12 } ?: 1.0
        val radius = min(size.width, size.height) * 0.36f
        val centerX = size.width * 0.5f
        val centerY = size.height * 0.55f
        fun project(nx: Double, ny: Double, nz: Double): Rm4ProjectedVertex {
            val p = Rm4PlotMath.projectSurfacePoint(nx, ny, nz, camera, centerX, centerY, radius)
            return Rm4ProjectedVertex(p.x, p.y, p.depth)
        }
        // 地面参考网格：让 z=最小值 的基准面与空间方向清晰可见。
        val floorAlpha = 0.16f
        for (step in -2..2) {
            val t = step / 2.0
            val a = project(-1.0, t, -1.0)
            val b = project(1.0, t, -1.0)
            drawLine(onSurface.copy(alpha = floorAlpha), Offset(a.x, a.y), Offset(b.x, b.y), strokeWidth = 1f)
            val c = project(t, -1.0, -1.0)
            val d = project(t, 1.0, -1.0)
            drawLine(onSurface.copy(alpha = floorAlpha), Offset(c.x, c.y), Offset(d.x, d.y), strokeWidth = 1f)
        }
        fun vertex(j: Int, i: Int): Rm4ProjectedVertex? {
            val z = gridData.getOrNull(j)?.getOrNull(i) ?: return null
            if (!z.isFinite()) return null
            val nx = i.toDouble() / (cols - 1) * 2.0 - 1.0
            val ny = j.toDouble() / (rows - 1) * 2.0 - 1.0
            val nz = (z - zMin) / zSpan * 2.0 - 1.0
            val p = Rm4PlotMath.projectSurfacePoint(nx, ny, nz, camera, centerX, centerY, radius)
            return Rm4ProjectedVertex(p.x, p.y, p.depth)
        }

        val quads = ArrayList<Rm4SurfaceQuad>((rows - 1) * (cols - 1))
        for (j in 0 until rows - 1) {
            for (i in 0 until cols - 1) {
                val a = vertex(j, i) ?: continue
                val b = vertex(j, i + 1) ?: continue
                val c = vertex(j + 1, i + 1) ?: continue
                val d = vertex(j + 1, i) ?: continue
                val points = listOf(a, b, c, d)
                val avgDepth = points.sumOf { it.depth } / 4.0
                val avgZ = (listOf(gridData[j][i], gridData[j][i + 1], gridData[j + 1][i + 1], gridData[j + 1][i])
                    .mapNotNull { it?.takeIf { v -> v.isFinite() } }.average())
                val t = ((avgZ - zMin) / zSpan).toFloat().coerceIn(0f, 1f)
                quads += Rm4SurfaceQuad(avgDepth, points, lerp(colors[0], colors.getOrElse(1) { colors[0] }, t))
            }
        }
        // depth 越大越远；先画远处方块，保证透视遮挡正确。
        quads.sortByDescending { it.depth }
        val edge = onSurface.copy(alpha = 0.16f)
        quads.forEach { quad ->
            val path = Path().apply {
                moveTo(quad.points[0].x, quad.points[0].y)
                lineTo(quad.points[1].x, quad.points[1].y)
                lineTo(quad.points[2].x, quad.points[2].y)
                lineTo(quad.points[3].x, quad.points[3].y)
                close()
            }
            drawPath(path, quad.color.copy(alpha = 0.84f))
            drawPath(path, edge, style = Stroke(width = 0.7.dp.toPx()))
        }
        // 空间坐标轴：x/y/z 三轴、刻度与范围，在曲面之上绘制以保证可读性。
        fun drawAxis(from: Rm4ProjectedVertex, to: Rm4ProjectedVertex, color: Color, label: String, rangeText: String) {
            val start = Offset(from.x, from.y)
            val end = Offset(to.x, to.y)
            drawLine(color, start, end, strokeWidth = 1.5.dp.toPx())
            val dx = end.x - start.x
            val dy = end.y - start.y
            for (tick in 1..4) {
                val f = tick / 5f
                val tx = start.x + dx * f
                val ty = start.y + dy * f
                val len = 7f
                val normal = if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > 0.001f) {
                    Offset(-dy, dx).let { vector ->
                        val length = kotlin.math.sqrt(vector.x * vector.x + vector.y * vector.y).coerceAtLeast(0.001f)
                        Offset(vector.x / length, vector.y / length)
                    }
                } else Offset(0f, 1f)
                drawLine(color.copy(alpha = 0.75f), Offset(tx, ty), Offset(tx + normal.x * len, ty + normal.y * len), strokeWidth = 1.2.dp.toPx())
            }
            val labelPaint = android.graphics.Paint().apply {
                this.color = color.toArgb()
                textSize = 9.sp.toPx()
                isAntiAlias = true
                isFakeBoldText = true
            }
            drawContext.canvas.nativeCanvas.drawText(label, end.x + 4.dp.toPx(), end.y - 3.dp.toPx(), labelPaint)
            labelPaint.isFakeBoldText = false
            labelPaint.color = variant.toArgb()
            labelPaint.textSize = 8.sp.toPx()
            drawContext.canvas.nativeCanvas.drawText(rangeText, end.x + 4.dp.toPx(), end.y + 8.sp.toPx(), labelPaint)
        }
        val axisOrigin = project(-1.0, -1.0, -1.0)
        val zAxisColor = palette.getOrElse(1) { onSurface }
        val xAxisColor = palette.getOrElse(0) { onSurface }
        val yAxisColor = palette.getOrElse(2) { variant }
        drawAxis(axisOrigin, project(1.0, -1.0, -1.0), xAxisColor, xLabel, "${Rm4PlotMath.formatAxisLabel(data.xRange.first)}…${Rm4PlotMath.formatAxisLabel(data.xRange.second)}")
        drawAxis(axisOrigin, project(-1.0, 1.0, -1.0), yAxisColor, yLabel, "${Rm4PlotMath.formatAxisLabel(data.yRange.first)}…${Rm4PlotMath.formatAxisLabel(data.yRange.second)}")
        drawAxis(axisOrigin, project(-1.0, -1.0, 1.0), zAxisColor, zLabel, "${Rm4PlotMath.formatAxisLabel(zMin)}…${Rm4PlotMath.formatAxisLabel(zMax)}${if (zUnit.isNotBlank()) " $zUnit" else ""}")
        val labelPaint = android.graphics.Paint().apply {
            color = variant.toArgb()
            textSize = 9.sp.toPx()
            isAntiAlias = true
        }
        drawContext.canvas.nativeCanvas.drawText(
            "$zLabel${if (zUnit.isNotBlank()) " ($zUnit)" else ""}: ${Rm4PlotMath.formatAxisLabel(zMin)} … ${Rm4PlotMath.formatAxisLabel(zMax)}",
            10.dp.toPx(),
            16.dp.toPx(),
            labelPaint,
        )
    }
}

private fun DrawScope.drawSciencePlotCanvas(
    viewport: Rm4PlotViewport,
    data: Rm4PlotData,
    palette: List<Color>,
    grid: Color,
    variant: Color,
    surfaceColor: Color,
    onSurface: Color,
    touch: Rm4PlotSamplePoint?,
    xLabel: String = "x",
    yLabel: String = "y",
    xUnit: String = "",
    yUnit: String = "",
) {
    val colors = palette.ifEmpty { listOf(onSurface) }
    fun colorAt(index: Int): Color = colors[index % colors.size]
    val left = viewport.left
    val top = viewport.top
    val right = viewport.right
    val bottom = viewport.bottom
    val xTicks = Rm4PlotMath.niceTicks(viewport.xMin, viewport.xMax, if (viewport.width > 230f) 5 else 4)
    val yTicks = Rm4PlotMath.niceTicks(viewport.yMin, viewport.yMax, if (viewport.height > 130f) 5 else 4)
    val tickTextSize = 9.sp.toPx()
    val tickPaint = android.graphics.Paint().apply {
        color = variant.toArgb()
        textSize = tickTextSize
        isAntiAlias = true
    }
    val gridAlpha = 0.32f
    xTicks.forEach { value ->
        val px = viewport.sx(value)
        if (px in left..right) drawLine(grid.copy(alpha = gridAlpha), Offset(px, top), Offset(px, bottom), strokeWidth = 1f)
    }
    yTicks.forEach { value ->
        val py = viewport.sy(value)
        if (py in top..bottom) drawLine(grid.copy(alpha = gridAlpha), Offset(left, py), Offset(right, py), strokeWidth = 1f)
    }
    if (0.0 in viewport.xMin..viewport.xMax) {
        val zeroX = viewport.sx(0.0)
        drawLine(grid.copy(alpha = 0.95f), Offset(zeroX, top), Offset(zeroX, bottom), strokeWidth = 1.4.dp.toPx())
    }
    if (0.0 in viewport.yMin..viewport.yMax) {
        val zeroY = viewport.sy(0.0)
        drawLine(grid.copy(alpha = 0.95f), Offset(left, zeroY), Offset(right, zeroY), strokeWidth = 1.4.dp.toPx())
    }

    clipRect(left = left, top = top, right = right, bottom = bottom) {
        fun strokePath(points: List<Pair<Double, Double>>, color: Color, width: Float = 2.3.dp.toPx(), alpha: Float = 1f, dashed: Boolean = false, close: Boolean = false, mapY: ((Double) -> Double)? = null) {
            if (points.size < 2) return
            val path = Path()
            var started = false
            points.forEach { (x, y) ->
                val pyRaw = mapY?.invoke(y) ?: y
                if (!x.isFinite() || !pyRaw.isFinite()) {
                    started = false
                    return@forEach
                }
                val px = viewport.sx(x)
                val py = viewport.sy(pyRaw)
                if (!started) {
                    path.moveTo(px, py)
                    started = true
                } else {
                    path.lineTo(px, py)
                }
            }
            if (close && started) path.close()
            if (started) {
                drawPath(
                    path,
                    color.copy(alpha = alpha),
                    style = Stroke(
                        width = width,
                        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) else null,
                    ),
                )
            }
        }
        when (data.kind) {
            "implicit", "contour" -> data.coordinateSegments.forEach { (_, segments) ->
                segments.forEach { (a, b) ->
                    if (listOf(a.first, a.second, b.first, b.second).all { it.isFinite() }) {
                        drawLine(colorAt(0), Offset(viewport.sx(a.first), viewport.sy(a.second)), Offset(viewport.sx(b.first), viewport.sy(b.second)), strokeWidth = 1.7.dp.toPx())
                    }
                }
            }
            "matrix_transform" -> {
                data.referencePolylines.forEach { (_, pts) ->
                    strokePath(pts, variant, width = 1.5.dp.toPx(), alpha = 0.75f, dashed = true, close = pts.size >= 3)
                }
                data.polylines.forEachIndexed { index, (_, pts) ->
                    val color = colorAt(index)
                    if (pts.size >= 3) {
                        val path = Path()
                        var started = false
                        pts.forEach { (x, y) ->
                            if (x.isFinite() && y.isFinite()) {
                                if (!started) { path.moveTo(viewport.sx(x), viewport.sy(y)); started = true }
                                else path.lineTo(viewport.sx(x), viewport.sy(y))
                            }
                        }
                        if (started) {
                            path.close()
                            drawPath(path, color.copy(alpha = 0.13f))
                        }
                    }
                    strokePath(pts, color, width = 2.4.dp.toPx())
                    pts.forEach { (x, y) -> if (x.isFinite() && y.isFinite()) drawCircle(color, radius = 3.dp.toPx(), center = Offset(viewport.sx(x), viewport.sy(y))) }
                }
            }
            "phasor" -> {
                val originX = viewport.sx(0.0); val originY = viewport.sy(0.0)
                data.phasorVectors.forEachIndexed { index, (_, reim) ->
                    val color = colorAt(index)
                    val tipX = viewport.sx(reim.first); val tipY = viewport.sy(reim.second)
                    drawLine(color, Offset(originX, originY), Offset(tipX, tipY), strokeWidth = 2.6.dp.toPx())
                    val angle = kotlin.math.atan2((tipY - originY).toDouble(), (tipX - originX).toDouble())
                    val head = 7.dp.toPx()
                    val a1 = angle + Math.PI * 0.84
                    val a2 = angle - Math.PI * 0.84
                    val headPath = Path().apply {
                        moveTo(tipX, tipY)
                        lineTo(tipX + (head * kotlin.math.cos(a1)).toFloat(), tipY + (head * kotlin.math.sin(a1)).toFloat())
                        moveTo(tipX, tipY)
                        lineTo(tipX + (head * kotlin.math.cos(a2)).toFloat(), tipY + (head * kotlin.math.sin(a2)).toFloat())
                    }
                    drawPath(headPath, color, style = Stroke(width = 2.dp.toPx()))
                    drawCircle(color, radius = 3.5.dp.toPx(), center = Offset(tipX, tipY))
                }
            }
            "statistics" -> {
                val base = viewport.sy(0.0)
                data.histogram.forEach { bin ->
                    val leftPx = viewport.sx(bin.from)
                    val rightPx = viewport.sx(bin.to)
                    val topPx = viewport.sy(bin.count.toDouble())
                    drawRoundRect(
                        color = colorAt(0).copy(alpha = 0.72f),
                        topLeft = Offset(leftPx + 1f, minOf(topPx, base)),
                        size = Size((rightPx - leftPx - 2f).coerceAtLeast(1f), kotlin.math.abs(base - topPx).coerceAtLeast(1f)),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                    )
                }
                data.summary["mean"]?.let { mean ->
                    if (mean.isFinite() && mean in viewport.xMin..viewport.xMax) {
                        val mx = viewport.sx(mean)
                        drawLine(colorAt(1), Offset(mx, top), Offset(mx, bottom), strokeWidth = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)))
                    }
                }
            }
            "distribution" -> {
                data.polylines.forEachIndexed { index, (name, pts) ->
                    val color = colorAt(index)
                    val isCdf = data.dualAxisDistribution && (name.equals("CDF", ignoreCase = true) || index > 0)
                    val mappedY: (Double) -> Double = if (isCdf) { y -> y * viewport.yMax } else { y -> y }
                    if (index == 0 && pts.size >= 2) {
                        val fill = Path()
                        fill.moveTo(viewport.sx(pts.first().first), viewport.sy(0.0))
                        pts.forEach { (x, y) -> if (x.isFinite() && y.isFinite()) fill.lineTo(viewport.sx(x), viewport.sy(y)) }
                        fill.lineTo(viewport.sx(pts.last().first), viewport.sy(0.0))
                        fill.close()
                        drawPath(fill, color.copy(alpha = 0.16f))
                    }
                    strokePath(pts, color, width = if (isCdf) 2.0.dp.toPx() else 2.4.dp.toPx(), mapY = mappedY)
                }
                data.summary["mean"]?.let { mean ->
                    if (mean.isFinite() && mean in viewport.xMin..viewport.xMax) {
                        val mx = viewport.sx(mean)
                        drawLine(colorAt(1), Offset(mx, top), Offset(mx, bottom), strokeWidth = 1.4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)))
                    }
                }
            }
            "vector_field" -> {
                val maxMag = data.vectors.maxOfOrNull { hypot(it.u, it.v) }?.takeIf { it > 0 && it.isFinite() } ?: 1.0
                data.vectors.forEach { sample ->
                    val mag = hypot(sample.u, sample.v)
                    if (mag > 1e-12 && mag.isFinite()) {
                        val x0 = viewport.sx(sample.x); val y0 = viewport.sy(sample.y)
                        val len = 15.dp.toPx() * (mag / maxMag).toFloat()
                        val dx = (sample.u / mag * len).toFloat()
                        val dy = (-sample.v / mag * len).toFloat()
                        val color = colorAt(if (mag / maxMag > 0.55) 1 else 0)
                        drawLine(color, Offset(x0, y0), Offset(x0 + dx, y0 + dy), strokeWidth = 1.7.dp.toPx())
                        drawCircle(color, radius = 1.8.dp.toPx(), center = Offset(x0 + dx, y0 + dy))
                    }
                }
            }
            "parametric", "polar", "time_series" -> data.polylines.forEachIndexed { index, (_, pts) ->
                strokePath(pts, colorAt(index), width = 2.3.dp.toPx())
            }
            "function" -> data.functionSegments.forEachIndexed { index, (_, segments) ->
                val color = colorAt(index)
                segments.forEach { segment -> strokePath(segment, color, width = 2.4.dp.toPx()) }
            }
            else -> data.polylines.forEachIndexed { index, (_, pts) ->
                strokePath(pts, colorAt(index), width = 2.3.dp.toPx())
            }
        }
    }

    // 刻度标签与轴说明
    tickPaint.textAlign = android.graphics.Paint.Align.CENTER
    val xLabelY = min(size.height - 2f, bottom + tickTextSize + 5.dp.toPx())
    xTicks.forEach { value ->
        val px = viewport.sx(value).coerceIn(left, right)
        val text = Rm4PlotMath.formatAxisLabel(value)
        val half = tickPaint.measureText(text) / 2f
        val drawX = px.coerceIn(half + 1f, size.width - half - 1f)
        drawContext.canvas.nativeCanvas.drawText(text, drawX, xLabelY, tickPaint)
    }
    tickPaint.textAlign = android.graphics.Paint.Align.RIGHT
    yTicks.forEach { value ->
        val py = viewport.sy(value)
        val drawY = py.coerceIn(tickTextSize, size.height - 2f)
        drawContext.canvas.nativeCanvas.drawText(Rm4PlotMath.formatAxisLabel(value), left - 5.dp.toPx(), drawY + tickTextSize * 0.32f, tickPaint)
    }
    if (data.dualAxisDistribution) {
        tickPaint.textAlign = android.graphics.Paint.Align.LEFT
        tickPaint.color = colorAt(1).toArgb()
        listOf(0.0 to 0.0, 0.5 to 0.5, 1.0 to 1.0).forEach { (labelValue, normalized) ->
            val py = viewport.sy(viewport.yMax * normalized)
            val drawY = py.coerceIn(tickTextSize, size.height - 2f)
            drawContext.canvas.nativeCanvas.drawText(Rm4PlotMath.formatAxisLabel(labelValue), right + 2.dp.toPx(), drawY + tickTextSize * 0.32f, tickPaint)
        }
    }
    val axisPaint = android.graphics.Paint().apply {
        color = variant.toArgb()
        textSize = 9.sp.toPx()
        isAntiAlias = true
    }
    val xAxisTitle = xLabel + if (xUnit.isNotBlank()) " ($xUnit)" else ""
    val yAxisTitle = yLabel + if (yUnit.isNotBlank()) " ($yUnit)" else ""
    axisPaint.textAlign = android.graphics.Paint.Align.CENTER
    drawContext.canvas.nativeCanvas.drawText(
        xAxisTitle,
        (left + right) / 2f,
        size.height - 2.dp.toPx(),
        axisPaint,
    )
    val yTitleX = 8.dp.toPx()
    val yTitleY = (top + bottom) / 2f
    drawContext.canvas.nativeCanvas.apply {
        save()
        rotate(-90f, yTitleX, yTitleY)
        drawText(yAxisTitle, yTitleX, yTitleY + axisPaint.textSize * 0.35f, axisPaint)
        restore()
    }

    // 触摸数据提示：最近采样点十字准星 + 数值气泡
    if (touch != null && touch.x.isFinite() && touch.y.isFinite() && touch.x in viewport.xMin..viewport.xMax && touch.y in viewport.yMin..viewport.yMax) {
        val px = viewport.sx(touch.x)
        val py = viewport.sy(touch.y)
        val dash = PathEffect.dashPathEffect(floatArrayOf(5f, 5f))
        clipRect(left = left, top = top, right = right, bottom = bottom) {
            drawLine(variant.copy(alpha = 0.45f), Offset(px, top), Offset(px, bottom), strokeWidth = 1.dp.toPx(), pathEffect = dash)
            drawLine(variant.copy(alpha = 0.45f), Offset(left, py), Offset(right, py), strokeWidth = 1.dp.toPx(), pathEffect = dash)
            drawCircle(colorAt(0), radius = 4.5.dp.toPx(), center = Offset(px, py))
            drawCircle(surfaceColor, radius = 2.dp.toPx(), center = Offset(px, py))
        }
        fun formatTouch(v: Double): String = when {
            !v.isFinite() -> "—"
            abs(v) >= 1e4 || (abs(v) > 0 && abs(v) < 1e-3) -> String.format(java.util.Locale.US, "%.3e", v)
            else -> String.format(java.util.Locale.US, "%.4g", v)
        }
        val line1 = touch.label.take(22)
        val xUnitText = if (xUnit.isNotBlank()) " $xUnit" else ""
        val yUnitText = if (yUnit.isNotBlank()) " $yUnit" else ""
        val line2 = "$xLabel=${formatTouch(touch.x)}$xUnitText  $yLabel=${formatTouch(touch.displayY)}$yUnitText"
        val textPaint = android.graphics.Paint().apply {
            isAntiAlias = true
            textSize = 10.sp.toPx()
        }
        val lineHeight = textPaint.textSize * 1.25f
        val padding = 7.dp.toPx()
        textPaint.textSize = 9.sp.toPx()
        val line1Width = textPaint.measureText(line1)
        textPaint.textSize = 10.sp.toPx()
        val line2Width = textPaint.measureText(line2)
        val boxWidth = minOf(size.width - 4.dp.toPx(), maxOf(line1Width, line2Width) + padding * 2f)
        val boxHeight = lineHeight * 2f + padding * 1.4f
        val gap = 8.dp.toPx()
        val boxLeft = if (px + gap + boxWidth > size.width - 2f) (px - gap - boxWidth).coerceAtLeast(2f) else px + gap
        val boxTop = if (py - gap - boxHeight < 2f) (py + gap).coerceAtMost(size.height - boxHeight - 2f) else py - gap - boxHeight
        drawRoundRect(
            color = surfaceColor.copy(alpha = 0.97f),
            topLeft = Offset(boxLeft, boxTop),
            size = Size(boxWidth, boxHeight),
            cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx()),
        )
        drawRoundRect(
            color = variant.copy(alpha = 0.38f),
            topLeft = Offset(boxLeft, boxTop),
            size = Size(boxWidth, boxHeight),
            cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx()),
            style = Stroke(width = 1.dp.toPx()),
        )
        textPaint.textAlign = android.graphics.Paint.Align.LEFT
        textPaint.color = onSurface.toArgb()
        textPaint.textSize = 9.sp.toPx()
        drawContext.canvas.nativeCanvas.drawText(line1, boxLeft + padding, boxTop + padding + textPaint.textSize * 0.85f, textPaint)
        textPaint.textSize = 10.sp.toPx()
        drawContext.canvas.nativeCanvas.drawText(line2, boxLeft + padding, boxTop + padding + lineHeight + textPaint.textSize * 0.9f, textPaint)
    }
}

private data class GeometryViewTransform(
    val ox: Float, val oy: Float, val drawW: Float, val drawH: Float,
    val xRange: Pair<Double, Double>, val yRange: Pair<Double, Double>,
) {
    fun sx(x: Double): Float = ox + ((x - xRange.first) / (xRange.second - xRange.first) * drawW).toFloat()
    fun sy(y: Double): Float = oy + ((yRange.second - y) / (yRange.second - yRange.first) * drawH).toFloat()
}

private fun geometryViewTransform(
    width: Float, height: Float,
    xRange: Pair<Double, Double>, yRange: Pair<Double, Double>,
): GeometryViewTransform? {
    if (width <= 1f || height <= 1f) return null
    val xSpan = (xRange.second - xRange.first).takeIf { it > 1e-12 } ?: return null
    val ySpan = (yRange.second - yRange.first).takeIf { it > 1e-12 } ?: return null
    val unit = minOf(width / xSpan, height / ySpan).toFloat()
    val drawW = (xSpan * unit).toFloat()
    val drawH = (ySpan * unit).toFloat()
    return GeometryViewTransform((width - drawW) / 2f, (height - drawH) / 2f, drawW, drawH, xRange, yRange)
}

/** 交互式几何画板：顶点可拖动实时改形，面积/周长/边长标签随形状更新，支持一键重置。 */
@Composable
private fun GeometryBoard(
    data: Rm4PlotData,
    primary: Color,
    secondary: Color,
    grid: Color,
    variant: Color,
) {
    var overrides by remember(data) { mutableStateOf<Map<Pair<Int, Int>, Pair<Double, Double>>>(emptyMap()) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var dragging by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val polylines = data.polylines.mapIndexed { si, (name, pts) ->
        name to pts.mapIndexed { pi, point -> overrides[si to pi] ?: point }
    }
    val measurement = polylines.joinToString("；") { (name, pts) ->
        val area = Rm4GeometryMath.area(pts)
        val perimeter = Rm4GeometryMath.perimeter(pts)
        "$name 面积 ${formatRm4Number(area)} · 周长 ${formatRm4Number(perimeter)}"
    }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp)
                .padding(RmSpace.Sm.value)
                .onSizeChanged { canvasSize = it }
                .semantics {
                    val names = data.polylines.map { it.first }.ifEmpty { listOf("geometry") }
                    contentDescription = "科学绘图 geometry：${names.joinToString("；")}"
                }
                .pointerInput(data, canvasSize) {
                    val width = canvasSize.width.toFloat()
                    val height = canvasSize.height.toFloat()
                    val tr = geometryViewTransform(width, height, data.xRange, data.yRange) ?: return@pointerInput
                    detectDragGestures(
                        onDragStart = { pos ->
                            var best: Pair<Int, Int>? = null
                            var bestDistance = 30.dp.toPx()
                            polylines.forEachIndexed { si, (_, pts) ->
                                pts.forEachIndexed { pi, point ->
                                    val d = hypot((tr.sx(point.first) - pos.x).toDouble(), (tr.sy(point.second) - pos.y).toDouble()).toFloat()
                                    if (d <= bestDistance) { bestDistance = d; best = si to pi }
                                }
                            }
                            dragging = best
                        },
                        onDrag = { change, _ ->
                            val target = dragging
                            if (target != null) {
                                change.consume()
                                val mapped = Rm4GeometryMath.screenToData(
                                    change.position.x, change.position.y, width, height, data.xRange, data.yRange,
                                )
                                if (mapped != null) {
                                    overrides = overrides + (target to mapped)
                                }
                            }
                        },
                        onDragEnd = { dragging = null },
                        onDragCancel = { dragging = null },
                    )
                },
        ) {
            val tr = geometryViewTransform(size.width, size.height, data.xRange, data.yRange) ?: return@Canvas
            val clipLeft = tr.ox; val clipTop = tr.oy; val clipRight = tr.ox + tr.drawW; val clipBottom = tr.oy + tr.drawH
            for (i in 0..4) {
                val gx = clipLeft + tr.drawW * i / 4f
                val gy = clipTop + tr.drawH * i / 4f
                drawLine(grid.copy(alpha = 0.35f), Offset(gx, clipTop), Offset(gx, clipBottom), strokeWidth = 1f)
                drawLine(grid.copy(alpha = 0.35f), Offset(clipLeft, gy), Offset(clipRight, gy), strokeWidth = 1f)
            }
            val axisX = tr.sx(0.0); val axisY = tr.sy(0.0)
            if (axisX in clipLeft..clipRight) drawLine(grid, Offset(axisX, clipTop), Offset(axisX, clipBottom), strokeWidth = 1.5f)
            if (axisY in clipTop..clipBottom) drawLine(grid, Offset(clipLeft, axisY), Offset(clipRight, axisY), strokeWidth = 1.5f)
            val tickPaint = android.graphics.Paint().apply {
                color = variant.toArgb()
                textSize = 9.sp.toPx()
                isAntiAlias = true
            }
            clipRect(left = clipLeft, top = clipTop, right = clipRight, bottom = clipBottom) {
                polylines.forEachIndexed { index, (_, pts) ->
                    val color = if (index % 2 == 0) primary else secondary
                    val path = Path()
                    pts.forEachIndexed { i, (x, y) ->
                        val px = tr.sx(x); val py = tr.sy(y)
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    if (pts.size >= 3) path.close()
                    drawPath(path, color.copy(alpha = 0.16f))
                    drawPath(path, color, style = Stroke(width = 2.4f))
                    pts.forEachIndexed { i, (x, y) ->
                        val px = tr.sx(x); val py = tr.sy(y)
                        val active = dragging == (index to i)
                        drawCircle(color, radius = if (active) 6f else 4f, center = Offset(px, py))
                        if (pts.size <= 16) {
                            val label = if (i < 26) ('A' + i).toString() else "${i + 1}"
                            drawContext.canvas.nativeCanvas.drawText(label, px + 6f, py - 6f, tickPaint)
                        }
                    }
                }
            }
            tickPaint.color = variant.toArgb()
            drawContext.canvas.nativeCanvas.drawText(
                String.format(java.util.Locale.US, "%.3g", data.xRange.first),
                clipLeft, (size.height - 1f).coerceAtLeast(clipBottom + 10.dp.toPx()), tickPaint,
            )
            drawContext.canvas.nativeCanvas.drawText(
                String.format(java.util.Locale.US, "%.3g", data.xRange.second),
                (clipRight - 32.dp.toPx()).coerceAtLeast(clipLeft), (size.height - 1f).coerceAtLeast(clipBottom + 10.dp.toPx()), tickPaint,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = RmSpace.Sm.value),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        ) {
            Text(
                "几何画板：$measurement" + if (dragging != null) " · 正在拖动" else "",
                modifier = Modifier.weight(1f).semantics {
                    contentDescription = "几何测量：$measurement" + if (dragging != null) " · 正在拖动" else ""
                },
                style = MaterialTheme.typography.labelSmall,
                color = variant,
            )
            if (overrides.isNotEmpty()) {
                TextButton(onClick = { overrides = emptyMap(); dragging = null }) { Text(rm4UiText("重置几何", "Reset geometry")) }
            }
        }
    }
}

@Composable
private fun RichTable(block: Rm4RichBlock) {
    val numericColumns = remember(block.rows) {
        val columnCount = maxOf(block.columns.size, block.rows.maxOfOrNull { it.size } ?: 0)
        (0 until columnCount).mapNotNull { column ->
            if (column == 0 && columnCount > 1) return@mapNotNull null
            val values = block.rows.map { row -> row.getOrNull(column)?.trim()?.toDoubleOrNull() ?: return@mapNotNull null }
            if (values.isEmpty() || values.any { !it.isFinite() }) null else column to values
        }
    }
    var selectedColumn by remember(block.rows, block.columns) {
        mutableStateOf(numericColumns.firstOrNull()?.first)
    }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            if (block.columns.isNotEmpty()) {
                Row {
                    block.columns.forEach { header ->
                        RichTableCell(
                            text = header,
                            modifier = Modifier.widthIn(min = 88.dp, max = 220.dp).padding(RmSpace.Tight.value),
                            header = true,
                        )
                    }
                }
                HorizontalDivider()
            }
            block.rows.forEach { row ->
                Row {
                    row.forEach { cell ->
                        RichTableCell(
                            text = cell,
                            modifier = Modifier.widthIn(min = 88.dp, max = 220.dp).padding(RmSpace.Tight.value),
                            header = false,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        }
        if (numericColumns.isEmpty()) return@Column
        val current = numericColumns.firstOrNull { it.first == selectedColumn } ?: numericColumns.first()
        val columnIndex = current.first
        val values = current.second
        val columnName = block.columns.getOrNull(columnIndex)?.ifBlank { "列 ${columnIndex + 1}" } ?: "列 ${columnIndex + 1}"
        val labels = block.rows.mapIndexed { index, row ->
            row.firstOrNull()?.takeIf { columnIndex != 0 && it.isNotBlank() } ?: "${index + 1}"
        }
        Text(rm4UiText("表图联动 · $columnName", "Table–chart link · $columnName"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
        ) {
            numericColumns.forEach { (index, _) ->
                val label = block.columns.getOrNull(index)?.ifBlank { "列 ${index + 1}" } ?: "列 ${index + 1}"
                if (index == columnIndex) {
                    OutlinedButton(onClick = { selectedColumn = index }) { Text(label) }
                } else {
                    TextButton(onClick = { selectedColumn = index }) { Text(label) }
                }
            }
        }
        val tablePalette = Rm4ChartPalette.resolve(
            emptyList(),
            2,
            LocalDarkMode.current,
            MaterialTheme.colorScheme.surfaceContainerLow,
        ).colors
        val primary = tablePalette[0]
        val tertiary = tablePalette[1]
        val grid = MaterialTheme.colorScheme.outlineVariant
        val chartLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
        val summary = "表格联动柱状图 $columnName，${values.size} 行，最大值 ${formatRm4Number(values.maxOf { it })}，最小值 ${formatRm4Number(values.minOf { it })}"
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .padding(RmSpace.Sm.value)
                    .semantics { contentDescription = summary },
            ) {
                val w = size.width
                val h = size.height
                val maxAbs = values.maxOf { kotlin.math.abs(it) }.takeIf { it > 1e-12 } ?: 1.0
                val baseline = if (values.any { it < 0.0 }) h / 2f else h
                val usableH = if (values.any { it < 0.0 }) h / 2f else h
                drawLine(grid, Offset(0f, baseline), Offset(w, baseline), strokeWidth = 1.4f)
                val slot = w / values.size.coerceAtLeast(1)
                val barWidth = (slot * 0.68f).coerceAtLeast(1f)
                values.forEachIndexed { index, value ->
                    val heightPx = (kotlin.math.abs(value) / maxAbs * usableH * 0.9).toFloat()
                    val left = index * slot + (slot - barWidth) / 2f
                    val top = if (value >= 0.0) baseline - heightPx else baseline
                    drawRect(
                        color = if (value >= 0.0) primary.copy(alpha = 0.78f) else tertiary.copy(alpha = 0.78f),
                        topLeft = Offset(left, top),
                        size = Size(barWidth, heightPx.coerceAtLeast(1f)),
                    )
                }
                val paint = android.graphics.Paint().apply {
                    color = chartLabelColor.toArgb()
                    textSize = 9.sp.toPx()
                    isAntiAlias = true
                }
                labels.take(6).forEachIndexed { index, label ->
                    if (index < values.size) {
                        val x = index * slot + (slot - barWidth) / 2f
                        drawContext.canvas.nativeCanvas.drawText(label.take(8), x, h - 1f, paint)
                    }
                }
            }
        }
    }
}

@Composable
private fun RichProgressChart(block: Rm4RichBlock, kind: String) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalDarkMode.current
    val progress = remember(block) { Rm4ChartData.resolveProgress(block) }
    val background = colors.surfaceContainerLow
    val primaryColor = Rm4ChartPalette.resolve(block.colors, 1, dark, background).colors.first()
    val unitText = progress.unit.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
    fun amount(value: Double): String = "${Rm4DisplayFormat.number(value, 4)}$unitText"
    val percentText = Rm4DisplayFormat.percentValue(progress.percent, 1, trim = true)
    val summary = if (kind == "ring_progress") {
        "环形进度 $percentText：已完成 ${amount(progress.completed)}，剩余 ${amount(progress.remaining)}，总量 ${amount(progress.total)}，状态 ${progress.statusLabel}"
    } else {
        "进度条 $percentText：已完成 ${amount(progress.completed)}，剩余 ${amount(progress.remaining)}，总量 ${amount(progress.total)}，状态 ${progress.statusLabel}"
    }
    val tag = "rm4-chart-${block.id.ifBlank { kind }}"
    val barShape = RoundedCornerShape(percent = RmTheme.shapes.capsulePercent)
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall)
        if (progress.error.isNotBlank()) {
            Text(progress.error, style = MaterialTheme.typography.labelSmall, color = colors.error)
            return@Column
        }
        if (kind == "ring_progress") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(tag)
                    .semantics { contentDescription = summary },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(128.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 11.dp.toPx()
                        val inset = stroke / 2f
                        val arcSize = Size(size.width - stroke, size.height - stroke)
                        drawArc(
                            color = colors.outlineVariant.copy(alpha = 0.35f),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round),
                        )
                        if (progress.fraction > 0.0) {
                            drawArc(
                                color = primaryColor,
                                startAngle = -90f,
                                sweepAngle = 360f * progress.fraction.toFloat(),
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = stroke, cap = StrokeCap.Round),
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(percentText, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = colors.onSurface)
                        if (progress.statusLabel.isNotBlank()) {
                            Text(progress.statusLabel, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(tag)
                    .semantics { contentDescription = summary },
                verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(progress.statusLabel, style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
                    Text(percentText, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = primaryColor)
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(barShape)
                        .background(colors.outlineVariant.copy(alpha = 0.32f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress.fraction.toFloat().coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .clip(barShape)
                            .background(primaryColor)
                            .testTag("$tag-bar"),
                    )
                }
            }
        }
        Text(
            "已完成 ${amount(progress.completed)} · 剩余 ${amount(progress.remaining)} · 总量 ${amount(progress.total)}",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun RichChart(block: Rm4RichBlock) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalDarkMode.current
    val kind = block.kind.ifBlank { "bar" }.lowercase()
    if (kind == "progress" || kind == "ring_progress") {
        RichProgressChart(block, kind)
        return
    }
    val metrics = currentRm4Metrics()
    val surfaceColor = colors.surfaceContainerLow
    val series = block.series.ifEmpty { listOf(me.rerere.rikkahub.data.ai.rm4.Rm4Series(values = block.values)) }
    val axisMetas = remember(block) { Rm4ChartSemantics.seriesMeta(block) }
    val hasSecondaryAxis = remember(block) { axisMetas.any { it.axis == Rm4ChartAxisSide.RIGHT } }
    val slices = if (kind == "pie" || kind == "donut") Rm4ChartData.pieSlices(block) else emptyList()
    val barPerCategoryColors = kind == "bar" && series.size == 1 && block.colors.size > 1
    val requestedColors = when {
        kind == "pie" || kind == "donut" -> slices.map { it.requestedColor }
        barPerCategoryColors -> block.colors
        else -> List(series.size) { index ->
            block.series.getOrNull(index)?.color?.takeIf { it.isNotBlank() }
                ?: block.colors.getOrNull(index).orEmpty()
        }
    }
    val colorCount = when {
        kind == "pie" || kind == "donut" -> slices.size
        barPerCategoryColors -> series.first().values.size
        else -> series.size
    }
    val resolvedColors = remember(block, dark, surfaceColor) {
        Rm4ChartPalette.resolve(requestedColors, colorCount, dark, surfaceColor)
    }
    val palette = resolvedColors.colors.ifEmpty { Rm4ChartPalette.palette(dark) }
    val legend: List<Pair<String, Color>> = when {
        kind == "pie" || kind == "donut" -> slices.mapIndexed { index, slice ->
            slice.label to palette.getOrElse(index) { palette.first() }
        }
        barPerCategoryColors -> block.labels.mapIndexed { index, label ->
            label to palette.getOrElse(index) { palette.first() }
        }
        else -> axisMetas.map { meta ->
            meta.legendLabel to palette[meta.index % palette.size]
        }
    }
    var localZoom by rememberSaveable(block) { mutableStateOf(1f) }
    val categorical = kind == "bar" || (
        kind == "line" && block.labels.isNotEmpty() &&
            block.labels.any { it.trim().toDoubleOrNull() == null }
        )
    val xLabel = block.xLabel.trim().ifBlank { if (categorical) "类别" else "x" }
    val yLabel = block.yLabel.trim().ifBlank { "y" }
    val xUnit = block.xUnit.trim()
    val yUnit = block.yUnit.trim()
    var touchHint by remember(block) { mutableStateOf<Rm4ChartTouch?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall)
        if (kind == "pie" || kind == "donut") {
            if (slices.isEmpty()) {
                Text(rm4UiText("暂无可绘制的分类数据", "No categorical data to plot"), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                return@Column
            }
            val total = slices.sumOf { it.value }
            val tag = "rm4-chart-${block.id.ifBlank { kind }}"
            val summary = "通用图表 $kind：${block.title.ifBlank { slices.joinToString("、") { it.label } }}；分类占比：" +
                slices.joinToString("、") { "${it.label} ${Rm4DisplayFormat.number(it.value / total * 100, 3)}%" } +
                "；点按图例查看数值"
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(metrics.chartHeightDp.dp)
                    .testTag(tag)
                    .semantics { contentDescription = summary },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val side = min(size.width * 0.62f, size.height * 0.92f)
                    val centerX = size.width / 2f
                    val centerY = size.height / 2f
                    var start = -90f
                    val maxGap = if (slices.size > 1) 0.8f else 0f
                    slices.forEachIndexed { index, slice ->
                        val sweep = (slice.value / total * 360.0).toFloat()
                        val gap = min(maxGap, sweep * 0.1f)
                        val drawSweep = sweep - gap
                        val color = palette.getOrElse(index) { palette.first() }
                        if (kind == "donut") {
                            val stroke = side * 0.20f
                            val arcSide = (side - stroke).coerceAtLeast(1f)
                            drawArc(
                                color = color,
                                startAngle = start + gap / 2f,
                                sweepAngle = drawSweep,
                                useCenter = false,
                                topLeft = Offset(centerX - arcSide / 2f, centerY - arcSide / 2f),
                                size = Size(arcSide, arcSide),
                                style = Stroke(width = stroke),
                            )
                        } else {
                            drawArc(
                                color = color,
                                startAngle = start + gap / 2f,
                                sweepAngle = drawSweep,
                                useCenter = true,
                                topLeft = Offset(centerX - side / 2f, centerY - side / 2f),
                                size = Size(side, side),
                            )
                        }
                        start += sweep
                    }
                }
                if (kind == "donut") {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(Rm4DisplayFormat.number(total, 4), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                        Text(rm4UiText("合计", "Total"), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                }
            }
            if (legend.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
                    verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 2),
                ) {
                    legend.forEach { (label, color) ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                            Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
            return@Column
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(metrics.chartHeightDp.dp)
                .testTag("rm4-chart-${block.id.ifBlank { kind }}")
                .pointerInput(block, localZoom) {
                    detectTapGestures { offset ->
                        val finiteValues = series.flatMap { it.values }.filter { it.isFinite() }
                        if (finiteValues.isEmpty()) return@detectTapGestures
                        val scatter = kind == "scatter"
                        val xs = series.flatMap { item -> item.x.ifEmpty { item.values.indices.map { i -> i.toDouble() } } }
                        val xMin: Double = xs.minOrNull() ?: 0.0
                        val xMax: Double = xs.maxOrNull() ?: 1.0
                        val xSpan = if (xMax - xMin == 0.0) 1.0 else xMax - xMin
                        val maxCount = if (categorical) maxOf(series.maxOf { it.values.size }, block.labels.size, 1) else series.maxOf { it.values.size }.coerceAtLeast(1)
                        val baseXRange = if (scatter) {
                            Rm4PlotMath.paddedRange(xs, xMin, xMin + xSpan)
                        } else {
                            -0.5 to (maxCount - 0.5).coerceAtLeast(0.5)
                        }
                        val leftBaseRange = Rm4ChartSemantics.axisRange(block, Rm4ChartAxisSide.LEFT, kind)
                        val rightBaseRange = Rm4ChartSemantics.axisRange(block, Rm4ChartAxisSide.RIGHT, kind)
                        val displayLeft = zoomCenter(leftBaseRange, localZoom)
                        val displayRight = zoomCenter(rightBaseRange, localZoom)
                        val vp = Rm4PlotMath.computeViewport(
                            width = size.width.toFloat(),
                            height = size.height.toFloat(),
                            xRange = zoomCenter(baseXRange, localZoom),
                            yRange = displayLeft,
                            equalAspect = false,
                            leftMargin = 46.dp.toPx(),
                            rightMargin = if (hasSecondaryAxis) 46.dp.toPx() else 14.dp.toPx(),
                            topMargin = 12.dp.toPx(),
                            bottomMargin = 36.dp.toPx(),
                        ) ?: return@detectTapGestures
                        fun yPx(value: Double, side: Rm4ChartAxisSide): Float {
                            if (side == Rm4ChartAxisSide.LEFT) return vp.sy(value)
                            val span = (displayRight.second - displayRight.first).takeIf { it > 1e-12 } ?: 1.0
                            return vp.top + ((displayRight.second - value) / span * vp.height).toFloat()
                        }
                        val maxDistance = 48.dp.toPx()
                        var best: Rm4ChartTouch? = null
                        var bestDistance = maxDistance * maxDistance
                        series.forEachIndexed { si, item ->
                            val axis = axisMetas.getOrNull(si)?.axis ?: Rm4ChartAxisSide.LEFT
                            val seriesXs = item.x.ifEmpty { item.values.indices.map { i -> i.toDouble() } }
                            item.values.forEachIndexed { i, value ->
                                if (!value.isFinite()) return@forEachIndexed
                                val x = if (scatter) seriesXs.getOrNull(i) ?: return@forEachIndexed else i.toDouble()
                                if (!x.isFinite()) return@forEachIndexed
                                val dx = vp.sx(x) - offset.x
                                val dy = yPx(value, axis) - offset.y
                                val distance = dx * dx + dy * dy
                                if (distance <= bestDistance) {
                                    bestDistance = distance
                                    val hitColor = if (barPerCategoryColors) palette.getOrElse(i) { palette.first() } else palette[si % palette.size]
                                    best = Rm4ChartTouch(
                                        seriesName = axisMetas.getOrNull(si)?.legendLabel ?: item.name.ifBlank { "系列 ${si + 1}" },
                                        label = block.labels.getOrNull(i) ?: Rm4PlotMath.formatAxisLabel(x),
                                        value = value,
                                        color = hitColor,
                                    )
                                }
                            }
                        }
                        touchHint = best
                    }
                }
                .semantics {
                    val axisSummary = if (categorical) {
                        val axisName = xLabel.ifBlank { "类别" }
                        val categories = block.labels.filter { it.isNotBlank() }.take(8).joinToString("、")
                        "分类轴 $axisName${if (xUnit.isNotBlank()) "（$xUnit）" else ""}${if (categories.isNotBlank()) "：$categories" else ""}，纵轴 $yLabel${if (yUnit.isNotBlank()) "（$yUnit）" else ""}"
                    } else if (hasSecondaryAxis) {
                        "横轴 $xLabel${if (xUnit.isNotBlank()) "（$xUnit）" else ""}，左纵轴 ${Rm4ChartSemantics.axisLabelWithUnit(block, Rm4ChartAxisSide.LEFT)}，右纵轴 ${Rm4ChartSemantics.axisLabelWithUnit(block, Rm4ChartAxisSide.RIGHT)}"
                    } else {
                        "横轴 $xLabel${if (xUnit.isNotBlank()) "（$xUnit）" else ""}，纵轴 $yLabel${if (yUnit.isNotBlank()) "（$yUnit）" else ""}"
                    }
                    contentDescription = "通用图表 $kind：${block.title.ifBlank { legend.joinToString("、") { it.first }.ifBlank { yLabel } }}；$axisSummary；点按数据点查看数值"
                },
        ) {
            val allValues = series.flatMap { it.values }.filter { it.isFinite() }
            if (allValues.isEmpty()) return@Canvas
            val scatter = kind == "scatter"
            val catLabels = when {
                block.labels.isNotEmpty() -> block.labels
                kind == "bar" && series.size > 1 && series.all { it.values.size == 1 } -> axisMetas.map { it.name.ifBlank { it.legendLabel } }
                else -> emptyList()
            }
            val xs = series.flatMap { s -> s.x.ifEmpty { s.values.indices.map { i -> i.toDouble() } } }
            val xMin: Double = xs.minOrNull() ?: 0.0
            val xMax: Double = xs.maxOrNull() ?: 1.0
            val xSpan = if (xMax - xMin == 0.0) 1.0 else xMax - xMin
            val maxCount = if (categorical) maxOf(series.maxOf { it.values.size }, catLabels.size, 1) else series.maxOf { it.values.size }.coerceAtLeast(1)
            val baseXRange = if (scatter) {
                Rm4PlotMath.paddedRange(xs, xMin, xMin + xSpan)
            } else {
                -0.5 to (maxCount - 0.5).coerceAtLeast(0.5)
            }
            val leftBaseRange = Rm4ChartSemantics.axisRange(block, Rm4ChartAxisSide.LEFT, kind)
            val rightBaseRange = Rm4ChartSemantics.axisRange(block, Rm4ChartAxisSide.RIGHT, kind)
            val displayX = zoomCenter(baseXRange, localZoom)
            val displayLeft = zoomCenter(leftBaseRange, localZoom)
            val displayRight = zoomCenter(rightBaseRange, localZoom)
            val vp = Rm4PlotMath.computeViewport(
                width = size.width,
                height = size.height,
                xRange = displayX,
                yRange = displayLeft,
                equalAspect = false,
                leftMargin = 46.dp.toPx(),
                rightMargin = if (hasSecondaryAxis) 46.dp.toPx() else 14.dp.toPx(),
                topMargin = 12.dp.toPx(),
                bottomMargin = 36.dp.toPx(),
            ) ?: return@Canvas
            fun yPx(value: Double, side: Rm4ChartAxisSide): Float {
                if (side == Rm4ChartAxisSide.LEFT) return vp.sy(value)
                val span = (displayRight.second - displayRight.first).takeIf { it > 1e-12 } ?: 1.0
                return vp.top + ((displayRight.second - value) / span * vp.height).toFloat()
            }
            val xTicks = Rm4PlotMath.niceTicks(vp.xMin, vp.xMax, 5)
            val yTicks = Rm4PlotMath.niceTicks(displayLeft.first, displayLeft.second, 5)
            val rightYTicks = if (hasSecondaryAxis) Rm4PlotMath.niceTicks(displayRight.first, displayRight.second, 5) else emptyList()
            if (!categorical) {
                xTicks.forEach { value ->
                    val px = vp.sx(value)
                    drawLine(colors.outlineVariant.copy(alpha = 0.3f), Offset(px, vp.top), Offset(px, vp.bottom), strokeWidth = 1f)
                }
            }
            yTicks.forEach { value ->
                val py = vp.sy(value)
                drawLine(colors.outlineVariant.copy(alpha = 0.3f), Offset(vp.left, py), Offset(vp.right, py), strokeWidth = 1f)
            }
            clipRect(left = vp.left, top = vp.top, right = vp.right, bottom = vp.bottom) {
                if (scatter) {
                    series.forEachIndexed { si, item ->
                        val axis = axisMetas.getOrNull(si)?.axis ?: Rm4ChartAxisSide.LEFT
                        val seriesXs = item.x.ifEmpty { item.values.indices.map { i -> i.toDouble() } }
                        item.values.forEachIndexed { i, value ->
                            val x = seriesXs.getOrNull(i) ?: return@forEachIndexed
                            if (!x.isFinite() || !value.isFinite()) return@forEachIndexed
                            drawCircle(palette[si % palette.size], radius = 3.6.dp.toPx(), center = Offset(vp.sx(x), yPx(value, axis)))
                        }
                    }
                } else if (kind == "bar") {
                    series.forEachIndexed { si, item ->
                        val axis = axisMetas.getOrNull(si)?.axis ?: Rm4ChartAxisSide.LEFT
                        item.values.forEachIndexed { i, value ->
                            if (!value.isFinite()) return@forEachIndexed
                            val leftX = vp.sx(i - 0.36 + (si + 0.5) * 0.72 / series.size - 0.72 / series.size / 2)
                            val rightX = vp.sx(i - 0.36 + (si + 1.5) * 0.72 / series.size - 0.72 / series.size / 2)
                            val topY = yPx(max(0.0, value), axis)
                            val zeroY = yPx(0.0, axis)
                            val rectTop = minOf(topY, zeroY)
                            val rectHeight = kotlin.math.abs(zeroY - topY).coerceAtLeast(1f)
                            val barColor = if (barPerCategoryColors) palette.getOrElse(i) { palette.first() } else palette[si % palette.size]
                            drawRoundRect(
                                color = barColor,
                                topLeft = Offset(leftX, rectTop),
                                size = Size((rightX - leftX).coerceAtLeast(1f), rectHeight),
                                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                            )
                        }
                    }
                } else {
                    series.forEachIndexed { si, item ->
                        val axis = axisMetas.getOrNull(si)?.axis ?: Rm4ChartAxisSide.LEFT
                        val path = Path()
                        item.values.forEachIndexed { i, value ->
                            if (!value.isFinite()) return@forEachIndexed
                            val x = vp.sx(i.toDouble())
                            val y = yPx(value, axis)
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, palette[si % palette.size], style = Stroke(width = 2.4.dp.toPx()))
                    }
                }
            }
            val leftAxisColor = palette[(axisMetas.firstOrNull { it.axis == Rm4ChartAxisSide.LEFT }?.index ?: 0) % palette.size]
            val rightAxisColor = palette[(axisMetas.firstOrNull { it.axis == Rm4ChartAxisSide.RIGHT }?.index ?: 0) % palette.size]
            val tickPaint = android.graphics.Paint().apply {
                color = if (hasSecondaryAxis) leftAxisColor.toArgb() else colors.onSurfaceVariant.toArgb()
                textSize = 9.sp.toPx()
                isAntiAlias = true
            }
            tickPaint.textAlign = android.graphics.Paint.Align.CENTER
            if (categorical) {
                val maxLabels = ((vp.right - vp.left) / 42.dp.toPx()).toInt().coerceAtLeast(2)
                val step = kotlin.math.ceil(catLabels.size.toDouble() / maxLabels).toInt().coerceAtLeast(1)
                catLabels.forEachIndexed { index, label ->
                    if (index % step == 0 && label.isNotBlank()) {
                        val px = vp.sx(index.toDouble()).coerceIn(vp.left, vp.right)
                        drawContext.canvas.nativeCanvas.drawText(label.take(6), px, size.height - 18.dp.toPx(), tickPaint)
                    }
                }
            } else {
                xTicks.forEach { value ->
                    val px = vp.sx(value).coerceIn(vp.left, vp.right)
                    val nearest = value.toInt()
                    val text = if (!scatter && block.labels.isNotEmpty() &&
                        kotlin.math.abs(value - nearest) < 1e-6 && nearest in block.labels.indices
                    ) {
                        block.labels[nearest]
                    } else Rm4PlotMath.formatAxisLabel(value)
                    drawContext.canvas.nativeCanvas.drawText(text.take(8), px, size.height - 18.dp.toPx(), tickPaint)
                }
            }
            tickPaint.textAlign = android.graphics.Paint.Align.RIGHT
            yTicks.forEach { value ->
                val py = vp.sy(value).coerceIn(vp.top, vp.bottom)
                drawContext.canvas.nativeCanvas.drawText(Rm4PlotMath.formatAxisLabel(value), vp.left - 5.dp.toPx(), py + tickPaint.textSize * 0.32f, tickPaint)
            }
            if (hasSecondaryAxis) {
                val rightTickPaint = android.graphics.Paint().apply {
                    color = rightAxisColor.toArgb()
                    textSize = 9.sp.toPx()
                    isAntiAlias = true
                    textAlign = android.graphics.Paint.Align.LEFT
                }
                rightYTicks.forEach { value ->
                    val py = yPx(value, Rm4ChartAxisSide.RIGHT).coerceIn(vp.top, vp.bottom)
                    drawContext.canvas.nativeCanvas.drawText(Rm4PlotMath.formatAxisLabel(value), vp.right + 5.dp.toPx(), py + rightTickPaint.textSize * 0.32f, rightTickPaint)
                }
            }
            val axisText = "${if (categorical) xLabel.ifBlank { "类别" } else xLabel}${if (xUnit.isNotBlank()) " ($xUnit)" else ""}"
            tickPaint.textAlign = android.graphics.Paint.Align.CENTER
            drawContext.canvas.nativeCanvas.drawText(axisText, (vp.left + vp.right) / 2f, size.height - 2.dp.toPx(), tickPaint)
            val yText = Rm4ChartSemantics.axisLabelWithUnit(block, Rm4ChartAxisSide.LEFT)
            val yX = 8.dp.toPx()
            val yY = (vp.top + vp.bottom) / 2f
            drawContext.canvas.nativeCanvas.apply {
                save()
                rotate(-90f, yX, yY)
                drawText(yText, yX, yY + tickPaint.textSize * 0.35f, tickPaint)
                restore()
            }
            if (hasSecondaryAxis) {
                val rightText = Rm4ChartSemantics.axisLabelWithUnit(block, Rm4ChartAxisSide.RIGHT)
                val rightX = size.width - 8.dp.toPx()
                val rightY = (vp.top + vp.bottom) / 2f
                drawContext.canvas.nativeCanvas.apply {
                    save()
                    rotate(90f, rightX, rightY)
                    drawText(rightText, rightX, rightY + tickPaint.textSize * 0.35f, tickPaint)
                    restore()
                }
            }
        }
        if (legend.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 2),
            ) {
                legend.forEach { (label, color) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
        touchHint?.let { hit ->
            Row(
                modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = "图表触摸提示：${hit.label}，${hit.seriesName} = ${formatRm4Number(hit.value)}"
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(hit.color))
                Text(
                    "${hit.label} · ${hit.seriesName} = ${formatRm4Number(hit.value)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurface,
                )
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 2),
        ) {
            if (localZoom > 1.01f) {
                TextButton(onClick = { localZoom = (localZoom / 1.25f).coerceAtLeast(1f) }) {
                    Text(rm4UiText("缩小视图", "Zoom out"), style = MaterialTheme.typography.labelSmall)
                }
                Text("${"%.1f".format(localZoom)}×", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            TextButton(onClick = { localZoom = (localZoom * 1.25f).coerceAtMost(4f) }) {
                Text(rm4UiText("局部放大", "Zoom in"), style = MaterialTheme.typography.labelSmall)
            }
            if (localZoom > 1.01f) {
                TextButton(onClick = { localZoom = 1f }) {
                    Text(rm4UiText("重置视图", "Reset view"), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private data class Rm4ChartTouch(
    val seriesName: String,
    val label: String,
    val value: Double,
    val color: Color,
)

@Composable
private fun RichTimeline(block: Rm4RichBlock) {
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall)
        val items = block.items.ifEmpty { listOf(Rm4RichBlock(type = "item", text = block.text)) }
        items.forEach { item ->
            Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value)) {
                Box(Modifier.padding(top = RmSpace.Tight.value).size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                Column(Modifier.weight(1f)) {
                    if (item.title.isNotBlank()) Text(item.title, fontWeight = FontWeight.SemiBold)
                    if (item.text.isNotBlank()) RichMarkdown(content = item.text)
                }
            }
        }
    }
}

@Composable
private fun RichComparison(block: Rm4RichBlock) {
    val columns = block.columns.ifEmpty { block.items.map { it.title } }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall)
        if (columns.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value)) {
                columns.forEach { col ->
                    Text(col, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (block.rows.isNotEmpty()) {
            block.rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value)) {
                    row.forEach { cell ->
                        Text(cell, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value)) {
                block.items.forEach { item ->
                    Column(Modifier.weight(1f)) {
                        if (item.title.isNotBlank()) Text(item.title, fontWeight = FontWeight.SemiBold)
                        RichMarkdown(content = item.text)
                    }
                }
            }
        }
    }
}

@Composable
private fun RichDetails(block: Rm4RichBlock) {
    var expanded by remember(block.id) { mutableStateOf(false) }
    Column {
        TextButton(onClick = { expanded = !expanded }) {
            Text((if (expanded) "▾ " else "▸ ") + (block.title.ifBlank { "详情" }))
        }
        if (expanded) {
            val body = block.text.ifBlank { block.details }
            if (body.isNotBlank()) RichMarkdown(content = body, modifier = Modifier.padding(start = RmSpace.Md.value))
            block.items.forEach { Rm4BlockView(it) }
        }
    }
}

@Composable
private fun RichStages(block: Rm4RichBlock) {
    val stages = block.items.filter { it.normalizedType == "stage" }
    if (stages.isEmpty()) {
        RichMarkdown(block.text)
        return
    }
    var active by rememberSaveable(block.id, stages.size) { mutableStateOf(0) }
    val index = active.coerceIn(0, stages.lastIndex)
    val stage = stages[index]
    val stagesDescription = rm4UiText(
        "阶段式教学：共 ${stages.size} 个阶段，当前 ${index + 1}：${stage.title}",
        "Interactive stages: ${stages.size} steps, current ${index + 1}: ${stage.title}",
    )
    val currentStageDescription = rm4UiText(
        "当前阶段 ${index + 1}/${stages.size}：${stage.title}",
        "Current step ${index + 1}/${stages.size}: ${stage.title}",
    )
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (block.text.isNotBlank()) RichMarkdown(block.text)
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("rm4-stages-${block.id.ifBlank { "stages" }}")
                .semantics { contentDescription = stagesDescription },
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 2),
        ) {
            stages.forEachIndexed { i, item ->
                val label = "${i + 1}. ${item.title.ifBlank { rm4UiText("阶段 ${i + 1}", "Step ${i + 1}") }}"
                val tabModifier = Modifier.semantics { selected = i == index }
                if (i == index) {
                    OutlinedButton(onClick = { active = i }, modifier = tabModifier) {
                        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    TextButton(onClick = { active = i }, modifier = tabModifier) {
                        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("rm4-stage-content-${block.id.ifBlank { "stages" }}")
                .semantics { contentDescription = currentStageDescription },
            verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
        ) {
            // 阶段标题已在所选标签中展示；内容区仅保留轻量进度标记，避免同一标题重复出现两次。
            Text(
                rm4UiText("阶段 ${index + 1}/${stages.size}", "Stage ${index + 1}/${stages.size}"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (stage.text.isNotBlank()) RichMarkdown(stage.text)
            if (stage.expression.isNotBlank()) MathBlock(latex = stage.expression, modifier = Modifier.fillMaxWidth())
            stage.items.forEach { child -> Rm4BlockView(child) }
        }
    }
}

@Composable
private fun RichQuiz(block: Rm4RichBlock) {
    var selected by remember(block) { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        Text(block.title.ifBlank { block.text.ifBlank { "小测验" } }, fontWeight = FontWeight.SemiBold)
        if (block.title.isNotBlank() && block.text.isNotBlank()) RichMarkdown(content = block.text)
        block.options.forEachIndexed { index, option ->
            val isSelected = selected == index
            val correct = block.answer == index
            OutlinedButton(
                onClick = { selected = index },
                shape = RoundedCornerShape(RmTheme.shapes.sm.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("${'A' + index}. $option")
            }
            if (isSelected) {
                Text(
                    if (correct) "回答正确" else "再想想：正确答案是 ${'A' + (block.answer ?: 0)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (correct) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(start = RmSpace.Md.value),
                )
            }
        }
    }
}

@Composable
private fun RichToolStatus(block: Rm4RichBlock) {
    val color = when (block.status.lowercase()) {
        "success", "done", "completed" -> MaterialTheme.colorScheme.primary
        "error", "failed" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.tertiary
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(block.title.ifBlank { block.text.ifBlank { "工具状态" } }, style = MaterialTheme.typography.labelLarge)
            if (block.title.isNotBlank() && block.text.isNotBlank()) {
                Text(block.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RichSources(block: Rm4RichBlock) {
    val uriHandler = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall)
        val sources = block.items.ifEmpty { listOf(Rm4RichBlock(type = "source", title = block.caption, url = block.url)) }
        sources.forEachIndexed { index, source ->
            val url = source.url
            TextButton(onClick = { if (url.isNotBlank()) runCatching { uriHandler.openUri(url) } }) {
                Text("[${index + 1}] ${source.title.ifBlank { url }}")
            }
        }
    }
}

@Composable
private fun RichFile(block: Rm4RichBlock) {
    val uriHandler = LocalUriHandler.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(RmSpace.Md.value), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(block.title.ifBlank { "文件" }, fontWeight = FontWeight.SemiBold)
                if (block.caption.isNotBlank()) {
                    Text(block.caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (block.url.isNotBlank()) {
                TextButton(onClick = { runCatching { uriHandler.openUri(block.url) } }) { Text("打开") }
            }
        }
    }
}

/** 交互式函数绘图：参数滑块直接本地重算 Canvas，不再次请求模型，也不调用付费生图。 */
@Composable
private fun InteractiveFunctionPlot(block: Rm4RichBlock) {
    val metrics = currentRm4Metrics()
    val hideParameters = LocalRm4HideParameterControls.current
    val defaultParams = remember(block) { block.parameters.associate { it.name to it.default } }
    val paramBounds = remember(block) { block.parameters.associate { it.name to (it.min to it.max) } }
    val parameterController = rememberRm4ParameterController(block, defaultParams, paramBounds)
    val params = parameterController.values(defaultParams)
    val scheme = MaterialTheme.colorScheme
    val xMin = (block.xMin ?: -10.0).takeIf { it.isFinite() } ?: -10.0
    val xMax = (block.xMax ?: 10.0).takeIf { it.isFinite() && it > xMin } ?: (xMin + 20.0)
    val normalization = remember(block.expression, params) {
        Rm4PlotMath.normalizeFunctionExpression(block.expression, params)
    }
    var sampled by remember { mutableStateOf<Rm4ScienceResult<List<List<Pair<Double, Double>>>>?>(null) }
    var samplingError by remember { mutableStateOf<String?>(null) }
    val functionTimeoutMessage = rm4UiText("函数采样超时，请缩小范围或减少参数", "Function sampling timed out; narrow the range or reduce parameters")
    LaunchedEffect(block.expression, params, xMin, xMax) {
        sampled = null
        samplingError = null
        if (!normalization.ok) {
            samplingError = normalization.errorMessage()
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(40)
        val result = try {
            withContext(Dispatchers.Default) {
                withTimeoutOrNull(1800) {
                    Rm4ScienceOperations.executeFunctionPlot(normalization.expression, params, xMin, xMax, 360)
                }
            }
        } catch (cancellation: CancellationException) {
            // 参数/区间快速变化时旧任务被取消，不能把 CancellationException 文本写进新任务的状态。
            throw cancellation
        } catch (failure: Throwable) {
            samplingError = failure.message?.takeIf { it.isNotBlank() } ?: "函数采样失败"
            return@LaunchedEffect
        }
        when {
            result == null -> samplingError = functionTimeoutMessage
            !result.ok -> samplingError = result.message.ifBlank { "函数采样失败" }
            result.value.isNullOrEmpty() -> samplingError = "函数在区间 [$xMin, $xMax] 内没有可绘制点；请检查定义域与参数"
            else -> sampled = result
        }
    }
    val segments = sampled?.value.orEmpty()
    val yRange = remember(segments) {
        val ys = segments.flatten().map { it.second }
        if (ys.isEmpty()) -1.0 to 1.0 else Rm4PlotMath.autoAxisRange(ys, -1.0, 1.0, includeZero = true)
    }
    val plotData = remember(segments, xMin, xMax, yRange, block.expression) {
        if (segments.isEmpty()) null else Rm4PlotData(
            kind = "function",
            functionSegments = listOf(block.expression to segments),
            xRange = xMin to xMax,
            yRange = yRange,
            notes = normalization.replacedVariable?.let { variable ->
                listOf("横轴变量“$variable”未声明，已按 x 绘制：${block.expression} → ${normalization.expression}")
            }.orEmpty(),
        )
    }
    val palette = listOf(scheme.primary, scheme.tertiary, scheme.error, scheme.secondary, scheme.inversePrimary)
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var localZoom by rememberSaveable(block) { mutableStateOf(1.0f) }
    val density = LocalDensity.current
    val xLabel = block.xLabel.trim().ifBlank { "x" }
    val yLabel = block.yLabel.trim().ifBlank { "y" }
    val xUnit = block.xUnit.trim()
    val yUnit = block.yUnit.trim()
    val displayRange = remember(plotData, localZoom) {
        plotData?.let { zoomCenter(it.xRange, localZoom) to zoomCenter(it.yRange, localZoom) }
    }
    val viewport = remember(plotData, canvasSize, density, displayRange, xLabel, yLabel, xUnit, yUnit) {
        if (plotData == null || displayRange == null || canvasSize.width <= 0 || canvasSize.height <= 0) null else with(density) {
            Rm4PlotMath.computeViewport(
                width = canvasSize.width.toFloat(),
                height = canvasSize.height.toFloat(),
                xRange = displayRange.first,
                yRange = displayRange.second,
                equalAspect = false,
                leftMargin = 46.dp.toPx(),
                rightMargin = 14.dp.toPx(),
                topMargin = 12.dp.toPx(),
                bottomMargin = 36.dp.toPx(),
            )
        }
    }
    var touch by remember(plotData) { mutableStateOf<Rm4PlotSamplePoint?>(null) }
    val samples = remember(plotData) { plotData?.let(::collectPlotSamples).orEmpty() }
    val touchRadiusPx = with(density) { 56.dp.toPx() }
    val currentPlotData = plotData
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall)
        val description = "函数图像 ${block.expression}，参数 " +
            params.entries.joinToString("，") { "${it.key}=${formatRm4Number(it.value)}" }
        Surface(
            color = scheme.surfaceContainerLow,
            shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
        ) {
            when {
                samplingError != null -> Box(
                    modifier = Modifier.fillMaxWidth().height(150.dp).padding(RmSpace.Sm.value),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(samplingError!!, style = MaterialTheme.typography.labelSmall, color = scheme.error)
                }
                currentPlotData == null -> Box(
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(rm4UiText("采样计算中…", "Sampling…"), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                }
                else -> Box(modifier = Modifier.fillMaxWidth().height(metrics.chartHeightDp.dp)) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { canvasSize = it }
                            .pointerInput(plotData, viewport, samples, touchRadiusPx) {
                                if (viewport == null) return@pointerInput
                                detectTapGestures { offset ->
                                    touch = Rm4PlotMath.nearestPoint(
                                        samples = samples,
                                        touchX = offset.x,
                                        touchY = offset.y,
                                        viewport = viewport,
                                        maxPixelDistance = touchRadiusPx,
                                    )
                                }
                            }
                            .semantics { contentDescription = "$description；点按曲线查看数值" },
                    ) {
                        val range = displayRange ?: (currentPlotData.xRange to currentPlotData.yRange)
                        val currentViewport = viewport ?: Rm4PlotMath.computeViewport(
                            width = size.width,
                            height = size.height,
                            xRange = range.first,
                            yRange = range.second,
                            equalAspect = false,
                            leftMargin = 46.dp.toPx(),
                            rightMargin = 14.dp.toPx(),
                            topMargin = 12.dp.toPx(),
                            bottomMargin = 36.dp.toPx(),
                        ) ?: return@Canvas
                        drawSciencePlotCanvas(
                            viewport = currentViewport,
                            data = currentPlotData,
                            palette = palette,
                            grid = scheme.outlineVariant,
                            variant = scheme.onSurfaceVariant,
                            surfaceColor = scheme.surfaceContainerLow,
                            onSurface = scheme.onSurface,
                            touch = touch,
                            xLabel = xLabel,
                            yLabel = yLabel,
                            xUnit = xUnit,
                            yUnit = yUnit,
                        )
                    }
                }
            }
        }
        if (!hideParameters) {
            CompactParameterSliders(
                specs = block.parameters,
                values = params,
                onChange = { name, value -> parameterController.set(name, value) },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
        ) {
            if (localZoom > 1.01f) {
                TextButton(onClick = { localZoom = (localZoom / 1.25f).coerceAtLeast(1f) }) {
                    Text(rm4UiText("缩小视图", "Zoom out"), style = MaterialTheme.typography.labelSmall)
                }
                Text("${"%.1f".format(localZoom)}×", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            }
            TextButton(onClick = { localZoom = (localZoom * 1.25f).coerceAtMost(4f) }) {
                Text(rm4UiText("局部放大", "Zoom in"), style = MaterialTheme.typography.labelSmall)
            }
            if (localZoom > 1.01f) {
                TextButton(onClick = { localZoom = 1f }) {
                    Text(rm4UiText("重置视图", "Reset view"), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (block.caption.isNotBlank()) {
            Text(block.caption, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        currentPlotData?.notes?.forEach { note ->
            Text(note, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RichImages(block: Rm4RichBlock) {
    val images = block.items.ifEmpty {
        if (block.url.isNotBlank()) listOf(Rm4RichBlock(type = "image", url = block.url, caption = block.caption))
        else emptyList()
    }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        ) {
            images.forEach { image ->
                Column(Modifier.width(200.dp), verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                    ZoomableAsyncImage(
                        model = image.url,
                        contentDescription = image.caption.ifBlank { image.title },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(RmTheme.shapes.sm.dp)),
                        decodeHeight = 140.dp,
                    )
                    val caption = image.caption.ifBlank { image.title }
                    if (caption.isNotBlank()) {
                        Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun RichTableCell(text: String, modifier: Modifier, header: Boolean) {
    if (text.contains('$') || text.contains("\\")) {
        RichMarkdown(content = text, modifier = modifier)
    } else {
        Text(
            text = text,
            modifier = modifier,
            fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
            style = if (header) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun RichDataCard(block: Rm4RichBlock) {
    val items = block.items.ifEmpty {
        block.text.lines().mapNotNull { line ->
            val trimmed = line.trim().removePrefix("- ").removePrefix("* ").trim()
            if (trimmed.isBlank()) return@mapNotNull null
            val split = trimmed.indexOfFirst { it == '：' || it == ':' }
            if (split <= 0 || split >= trimmed.lastIndex) null else {
                val label = trimmed.substring(0, split).trim()
                val value = trimmed.substring(split + 1).trim()
                Rm4RichBlock(type = "item", title = label, text = value)
            }
        }
    }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        if (block.title.isNotBlank()) {
            Text(block.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        ) {
            items.forEach { item ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(RmTheme.shapes.sm.dp),
                    modifier = Modifier.widthIn(min = 132.dp, max = 240.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = RmSpace.Md.value, vertical = RmSpace.Sm.value),
                        verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 2),
                    ) {
                        if (item.title.isNotBlank()) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (item.text.isNotBlank()) RichMarkdown(content = item.text)
                    }
                }
            }
        }
        if (block.caption.isNotBlank()) {
            Text(block.caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RichFlow(block: Rm4RichBlock) {
    val nodes = block.items.ifEmpty { listOf(Rm4RichBlock(type = "step", title = block.title, text = block.text)) }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, style = MaterialTheme.typography.titleSmall)
        nodes.forEachIndexed { index, node ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(RmTheme.shapes.sm.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(RmSpace.Md.value), verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                    Text(
                        text = if (node.title.isNotBlank()) "${index + 1}. ${node.title}" else "步骤 ${index + 1}",
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (node.text.isNotBlank()) RichMarkdown(content = node.text)
                }
            }
            if (index < nodes.lastIndex) {
                Text(
                    text = "↓",
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
        }
    }
}

@Composable
private fun RichMindMap(block: Rm4RichBlock) {
    val branches = block.items
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(RmTheme.shapes.sm.dp),
        ) {
            Text(
                text = block.title.ifBlank { block.text.ifBlank { "思维导图" } },
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = RmSpace.Lg.value, vertical = RmSpace.Sm.value),
            )
        }
        branches.forEach { branch ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    Modifier
                        .padding(top = RmSpace.Tight.value)
                        .size(8.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                    if (branch.title.isNotBlank()) Text(branch.title, fontWeight = FontWeight.SemiBold)
                    if (branch.text.isNotBlank()) RichMarkdown(content = branch.text)
                    branch.items.forEach { leaf ->
                        Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                            Text("•", color = MaterialTheme.colorScheme.primary)
                            Text(leaf.text.ifBlank { leaf.title }, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RichWriting(block: Rm4RichBlock) {
    var text by remember(block) { mutableStateOf(block.text) }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            label = { Text(block.title.ifBlank { "写作草稿（仅本地编辑，不会自动发送）" }) },
        )
        if (block.caption.isNotBlank()) {
            Text(block.caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


@Composable
private fun RichSvg(block: Rm4RichBlock) {
    val raw = block.svg.ifBlank { block.text }
    val sanitized = remember(raw) { Rm4SvgSanitizer.sanitize(raw) }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        if (sanitized == null) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
            ) {
                Text(
                    "SVG 未通过安全校验或无法解析，已降级为文本。",
                    modifier = Modifier.padding(RmSpace.Md.value),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        } else {
            val context = LocalContext.current
            val model = remember(sanitized) {
                ImageRequest.Builder(context)
                    .data(sanitized.toByteArray(Charsets.UTF_8))
                    .build()
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
            ) {
                AsyncImage(
                    model = model,
                    contentDescription = block.caption.ifBlank { block.title.ifBlank { "SVG 示意图" } },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 360.dp)
                        .padding(RmSpace.Sm.value),
                )
            }
            if (block.caption.isNotBlank()) {
                Text(block.caption, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ParameterSliders(
    specs: List<Rm4Parameter>,
    values: Map<String, Double>,
    onChange: (String, Double) -> Unit,
    unitOf: (String) -> String = { "" },
) {
    CompactParameterSliders(specs = specs, values = values, onChange = onChange, unitOf = unitOf)
}

@Composable
private fun CompactParameterSliders(
    specs: List<Rm4Parameter>,
    values: Map<String, Double>,
    onChange: (String, Double) -> Unit,
    unitOf: (String) -> String = { "" },
) {
    val metrics = currentRm4Metrics()
    val primary = specs.take(primaryControlCount(specs.size, metrics.visiblePrimaryParameters))
    val advanced = specs.drop(primary.size)
    var showAdvanced by rememberSaveable(specs.map { it.name }) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 3)) {
        primary.forEach { spec -> CompactParameterRow(spec, values[spec.name] ?: spec.default, unitOf(spec.name), onChange) }
        if (advanced.isNotEmpty()) {
            TextButton(onClick = { showAdvanced = !showAdvanced }) {
                Text(
                    if (showAdvanced) "收起高级参数（${advanced.size}）" else "高级参数（${advanced.size}）",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            if (showAdvanced) {
                advanced.forEach { spec -> CompactParameterRow(spec, values[spec.name] ?: spec.default, unitOf(spec.name), onChange) }
            }
        }
    }
}

@Composable
private fun CompactParameterRow(
    spec: Rm4Parameter,
    value: Double,
    unit: String,
    onChange: (String, Double) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
    ) {
        Text(
            "${Rm4DisplayFormat.parameterLabel(spec.name)} = ${formatRm4Number(value)}$unit",
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(98.dp),
        )
        Slider(
            value = value.toFloat().coerceIn(spec.min.toFloat(), spec.max.toFloat()),
            onValueChange = { raw ->
                val stepped = if (spec.step > 0) {
                    (Math.round(raw / spec.step) * spec.step).coerceIn(spec.min, spec.max)
                } else raw.toDouble().coerceIn(spec.min, spec.max)
                onChange(spec.name, stepped)
            },
            modifier = Modifier.weight(1f).semantics {
                contentDescription = "${Rm4DisplayFormat.parameterLabel(spec.name)}：${formatRm4Number(value)}$unit"
            },
            valueRange = spec.min.toFloat()..spec.max.toFloat(),
        )
    }
}

private fun formatRm4Number(value: Double): String = when {
    !value.isFinite() -> if (value.isNaN()) "—" else if (value > 0) "∞" else "-∞"
    else -> Rm4DisplayFormat.number(value)
}

private fun abs(value: Double): Double = kotlin.math.abs(value)

private data class PowerNodeAnnotation(val text: String, val xFraction: Float, val yFraction: Float)

@Composable
private fun RichPowerConverter(block: Rm4RichBlock) {
    val topology = remember(block.kind) {
        Rm4PowerTopology.from(block.kind) ?: Rm4PowerTopology.BUCK
    }
    val schematic = remember(topology) { Rm4PowerConverterEngine.schematic(topology) }
    val fallbackSpecs = remember(topology) {
        buildList {
            add(Rm4Parameter("Vin", 1.0, 100.0, 12.0, 1.0))
            add(Rm4Parameter("D", 0.05, Rm4PowerConverterEngine.maxDuty(topology), 0.4, 0.05))
            add(Rm4Parameter("R", 1.0, 1000.0, 10.0, 1.0))
            add(Rm4Parameter("L", 0.01, 100.0, 0.1, 0.01))
            add(Rm4Parameter("C", 1.0, 10_000.0, 100.0, 1.0))
            add(Rm4Parameter("f", 1.0, 1_000.0, 50.0, 1.0))
            if (topology == Rm4PowerTopology.FORWARD || topology == Rm4PowerTopology.FLYBACK ||
                topology == Rm4PowerTopology.HALF_BRIDGE || topology == Rm4PowerTopology.FULL_BRIDGE
            ) {
                add(Rm4Parameter("n", 0.1, 10.0, 1.0, 0.1))
            }
        }
    }
    val metrics = currentRm4Metrics()
    val hideParameters = LocalRm4HideParameterControls.current
    val specs = block.parameters.ifEmpty { fallbackSpecs }
    val defaultValues = remember(specs) { specs.associate { it.name to it.default } }
    val bounds = remember(specs) { specs.associate { it.name to (it.min to it.max) } }
    val parameterController = rememberRm4ParameterController(block, defaultValues, bounds)
    val values = parameterController.values(defaultValues)
    var stageIndex by rememberSaveable(block, topology) { mutableStateOf(0) }
    var zoomStage by rememberSaveable(block, topology) { mutableStateOf(false) }
    var showDetails by rememberSaveable(block, topology) { mutableStateOf(false) }
    val params = Rm4PowerParams.fromMap(values)
    val result = remember(topology, params) { Rm4PowerConverterEngine.evaluate(topology, params) }
    val stages = result.stages
    val safeStage = if (stages.isEmpty()) 0 else stageIndex.coerceIn(0, stages.lastIndex)
    val activeStage = stages.getOrNull(safeStage)
    val scheme = MaterialTheme.colorScheme
    val primary = scheme.primary
    val secondary = scheme.tertiary
    val grid = scheme.outlineVariant
    val variant = scheme.onSurfaceVariant
    val surfaceColor = scheme.surfaceContainerLow
    val flowColor = scheme.primary
    val maxSwitchVoltage = result.samplesSwitchNode.maxOrNull()?.takeIf { it.isFinite() } ?: 0.0
    val nodeLabels = buildList {
        add(PowerNodeAnnotation("Vin = ${formatRm4Number(result.inputVoltage)} V", 0.02f, 0.11f))
        add(PowerNodeAnnotation("Vout = ${formatRm4Number(abs(result.outputVoltage))} V", 0.60f, 0.11f))
        add(PowerNodeAnnotation("Vsw(max) = ${formatRm4Number(maxSwitchVoltage)} V", 0.02f, 0.97f))
        when (topology) {
            Rm4PowerTopology.BUCK, Rm4PowerTopology.FORWARD -> {
                val vl = if (safeStage == 0) result.inputVoltage - abs(result.outputVoltage) else -abs(result.outputVoltage)
                add(PowerNodeAnnotation("VL ≈ ${formatRm4Number(vl)} V", 0.54f, 0.97f))
            }
            Rm4PowerTopology.BOOST, Rm4PowerTopology.BUCK_BOOST -> {
                val vl = if (safeStage == 0) result.inputVoltage else result.inputVoltage - abs(result.outputVoltage)
                add(PowerNodeAnnotation("VL ≈ ${formatRm4Number(vl)} V", 0.54f, 0.97f))
            }
            else -> Unit
        }
    }
    val stageRange: ClosedFloatingPointRange<Float>? = if (stages.isEmpty()) null else {
        val total = stages.sumOf { it.durationFraction.coerceAtLeast(0.0) }.takeIf { it > 1e-9 } ?: 1.0
        var prefix = 0.0
        for (i in 0 until safeStage) prefix += stages[i].durationFraction.coerceAtLeast(0.0)
        val start = (prefix / total).coerceIn(0.0, 1.0)
        val end = ((prefix + stages[safeStage].durationFraction) / total).coerceIn(start, 1.0)
        // 波形采样覆盖 2 个开关周期；阶段位于第一周期内，映射到样本列表的 0..0.5。
        val startFraction = (start * 0.5).toFloat()
        val endFraction = (end * 0.5).toFloat().coerceAtLeast(startFraction + 0.02f).coerceAtMost(0.5f)
        startFraction..endFraction
    }

    Surface(
        color = surfaceColor.copy(alpha = 0.90f),
        shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = "电力电子交互组件 ${topology.wireName}，当前阶段 ${activeStage?.phase ?: "未知"}，Vout ${formatRm4Number(result.outputVoltage)} 伏"
        },
    ) {
        Column(
            modifier = Modifier.padding(RmSpace.Sm.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            ) {
                if (block.title.isNotBlank()) {
                    Text(block.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                }
                Text(
                    topology.wireName.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = variant,
                )
            }
            if (!hideParameters) CompactParameterSliders(
                specs = specs,
                values = values,
                onChange = { name, value -> parameterController.set(name, value) },
                unitOf = { name ->
                    when (name) {
                        "Vin", "V" -> " V"
                        "R" -> " Ω"
                        "L" -> " mH"
                        "C" -> " µF"
                        "f" -> " kHz"
                        "n" -> " (Ns/Np)"
                        else -> ""
                    }
                },
            )
            if (stages.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    stages.forEachIndexed { index, stage ->
                        val label = "${stage.phase} ${(stage.durationFraction * 100).toInt()}%"
                        if (index == safeStage) {
                            OutlinedButton(onClick = { stageIndex = index }) { Text(label, style = MaterialTheme.typography.labelSmall) }
                        } else {
                            TextButton(onClick = { stageIndex = index }) { Text(label, style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }
            }
            Surface(
                color = scheme.surfaceContainerLowest.copy(alpha = 0.66f),
                shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (schematic.transformer) 178.dp else 150.dp)
                        .pointerInput(stages.size, safeStage) {
                            if (stages.size > 1) {
                                detectTapGestures { stageIndex = (safeStage + 1) % stages.size }
                            }
                        }
                        .semantics {
                            contentDescription = "电力电子拓扑原理图：${topology.wireName}，${schematic.note}；点按切换工作阶段"
                        },
                ) {
                    drawPowerSchematic(
                        topology = topology,
                        primary = primary,
                        secondary = secondary,
                        grid = grid,
                        stageIndex = safeStage,
                        flowColor = flowColor,
                        nodeLabels = nodeLabels,
                        textColor = variant,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            ) {
                Text(
                    if (result.ccm) "Vout = ${formatRm4Number(result.outputVoltage)} V · Iout = ${formatRm4Number(result.outputCurrent)} A · IL(avg) = ${formatRm4Number(result.inductorCurrentAvg)} A"
                    else "Vout = ${formatRm4Number(result.outputVoltage)} V · 接近/进入 DCM，CCM 公式仅供估算",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (result.ccm) variant else scheme.error,
                    modifier = Modifier.weight(1f),
                )
                if (stages.size > 1) {
                    TextButton(onClick = { stageIndex = if (safeStage == 0) 1 else 0 }) {
                        Text(if (safeStage == 0) rm4UiText("切换到关断", "Switch to OFF") else rm4UiText("切换到导通", "Switch to ON"), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Text(
                "ΔIL = ${formatRm4Number(result.inductorRipplePp)} A · ΔVout = ${formatRm4Number(result.outputVoltageRipplePp)} V · D = ${formatRm4Number(result.duty)}",
                style = MaterialTheme.typography.labelSmall,
                color = variant,
            )
            Text(
                "电感电流",
                style = MaterialTheme.typography.labelSmall,
                color = primary,
            )
            Rm4WaveCanvas(
                samples = result.samplesInductorCurrent,
                primary = primary,
                grid = grid,
                height = 74.dp,
                sampleRange = if (zoomStage) stageRange else null,
                showAxis = true,
            )
            Text(
                "开关节点电压",
                style = MaterialTheme.typography.labelSmall,
                color = secondary,
            )
            Rm4WaveCanvas(
                samples = result.samplesSwitchNode,
                primary = secondary,
                grid = grid,
                height = 74.dp,
                sampleRange = if (zoomStage) stageRange else null,
                showAxis = true,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 2),
            ) {
                TextButton(onClick = { zoomStage = !zoomStage }) {
                    Text(if (zoomStage) rm4UiText("显示全周期", "Show full cycle") else rm4UiText("放大所选阶段", "Zoom selected stage"), style = MaterialTheme.typography.labelSmall)
                }
                TextButton(onClick = { showDetails = !showDetails }) {
                    Text(if (showDetails) rm4UiText("收起工作原理", "Hide working principle") else rm4UiText("工作原理", "Working principle"), style = MaterialTheme.typography.labelSmall)
                }
            }
            if (showDetails) {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                    Text(schematic.note, style = MaterialTheme.typography.labelSmall, color = variant)
                    if (stages.isNotEmpty()) {
                        Text(
                            stages.joinToString("；") { "${it.phase}（${formatRm4Number(it.durationFraction)}T）：${it.currentPath}" },
                            style = MaterialTheme.typography.labelSmall,
                            color = variant,
                        )
                    }
                    Text(
                        "波形为理想 CCM 分段线性估算（两周期），未计入寄生参数、死区与闭环控制；原理图高亮为当前阶段主导导通路径近似。",
                        style = MaterialTheme.typography.labelSmall,
                        color = variant,
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawPowerSchematic(
    topology: Rm4PowerTopology,
    primary: Color,
    secondary: Color,
    grid: Color,
    stageIndex: Int = 0,
    flowColor: Color = primary,
    nodeLabels: List<PowerNodeAnnotation> = emptyList(),
    textColor: Color = secondary,
) {
    val spec = Rm4PowerConverterEngine.schematic(topology)
    val w = size.width
    val h = size.height
    val left = w * 0.085f
    val right = w * 0.93f
    val top = h * 0.25f
    val bottom = h * 0.76f
    val midY = (top + bottom) / 2f
    val stroke = max(1.8f, h * 0.018f)
    val paint = android.graphics.Paint().apply {
        color = secondary.toArgb()
        textSize = h * 0.105f
        isAntiAlias = true
    }

    fun label(text: String, x: Float, y: Float, color: Color = secondary) {
        paint.color = color.toArgb()
        drawContext.canvas.nativeCanvas.drawText(text, x, y, paint)
    }
    fun wireH(x1: Float, x2: Float, y: Float = top, color: Color = grid) {
        drawLine(color, Offset(x1, y), Offset(x2, y), strokeWidth = stroke)
    }
    fun wireV(x: Float, y1: Float, y2: Float, color: Color = grid) {
        drawLine(color, Offset(x, y1), Offset(x, y2), strokeWidth = stroke)
    }
    fun switchClosed(name: String): Boolean = when (topology) {
        Rm4PowerTopology.BUCK, Rm4PowerTopology.BOOST, Rm4PowerTopology.BUCK_BOOST,
        Rm4PowerTopology.FORWARD, Rm4PowerTopology.FLYBACK -> stageIndex == 0
        Rm4PowerTopology.HALF_BRIDGE -> (stageIndex == 0 && name == "S1") || (stageIndex == 1 && name == "S2")
        Rm4PowerTopology.FULL_BRIDGE ->
            (stageIndex == 0 && (name == "S1" || name == "S4")) || (stageIndex == 1 && (name == "S2" || name == "S3"))
    }
    fun switchH(x1: Float, x2: Float, y: Float = top, name: String) {
        val gap = (x2 - x1) * 0.22f
        val closed = switchClosed(name)
        val switchColor = if (closed) flowColor else primary
        wireH(x1, x1 + gap, y)
        wireH(x2 - gap, x2, y)
        if (closed) {
            drawLine(switchColor, Offset(x1 + gap, y), Offset(x2 - gap, y), strokeWidth = stroke * 1.8f)
        } else {
            drawLine(primary, Offset(x1 + gap, y), Offset(x2 - gap, y - h * 0.055f), strokeWidth = stroke * 1.5f)
        }
        label(name, (x1 + x2) / 2f - w * 0.012f, y - h * 0.075f, switchColor)
    }
    fun switchV(x: Float, y1: Float, y2: Float, name: String) {
        val gap = (y2 - y1) * 0.18f
        val closed = switchClosed(name)
        val switchColor = if (closed) flowColor else primary
        wireV(x, y1, y1 + gap)
        wireV(x, y2 - gap, y2)
        if (closed) {
            drawLine(switchColor, Offset(x, y1 + gap), Offset(x, y2 - gap), strokeWidth = stroke * 1.8f)
        } else {
            drawLine(primary, Offset(x, y1 + gap), Offset(x + w * 0.03f, y2 - gap), strokeWidth = stroke * 1.5f)
        }
        label(name, x + w * 0.04f, (y1 + y2) / 2f + h * 0.035f, switchColor)
    }
    fun diodeH(x1: Float, x2: Float, y: Float = top, name: String) {
        val mid = (x1 + x2) / 2f
        val half = minOf(w * 0.022f, (x2 - x1) * 0.30f)
        wireH(x1, mid - half, y)
        wireH(mid + half, x2, y)
        val path = Path().apply {
            moveTo(mid - half, y - half)
            lineTo(mid - half, y + half)
            lineTo(mid + half, y)
            close()
        }
        drawPath(path, secondary)
        drawLine(secondary, Offset(mid + half, y - half), Offset(mid + half, y + half), strokeWidth = stroke)
        label(name, mid - w * 0.014f, y - h * 0.06f)
    }
    fun diodeV(x: Float, y1: Float, y2: Float, name: String, upward: Boolean = false) {
        val mid = (y1 + y2) / 2f
        val half = minOf(h * 0.075f, (y2 - y1) * 0.28f)
        wireV(x, y1, mid - half)
        wireV(x, mid + half, y2)
        val dir = if (upward) -1f else 1f
        val path = Path().apply {
            moveTo(x - half, mid - half * dir)
            lineTo(x + half, mid - half * dir)
            lineTo(x, mid + half * dir)
            close()
        }
        drawPath(path, secondary)
        drawLine(secondary, Offset(x - half, mid - half * dir), Offset(x + half, mid - half * dir), strokeWidth = stroke)
        label(name, x + w * 0.03f, mid + h * 0.035f)
    }
    fun inductorH(x1: Float, x2: Float, y: Float = top, name: String = "L") {
        val radius = (x2 - x1) / 8f
        for (coil in 0 until 4) {
            drawArc(
                color = secondary,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(x1 + coil * 2 * radius, y - radius),
                size = Size(2 * radius, 2 * radius),
                style = Stroke(width = stroke),
            )
        }
        label(name, (x1 + x2) / 2f - w * 0.012f, y - h * 0.085f)
    }
    fun transformer(cx: Float, bridge: Boolean = false, primaryEnd: Float = bottom) {
        val px = cx - w * 0.035f
        val sx = cx + w * 0.035f
        val coilH = h * 0.085f
        if (!bridge) {
            for (coil in 0 until 3) {
                drawArc(
                    color = primary,
                    startAngle = 270f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(px - coilH, top + coil * coilH),
                    size = Size(coilH * 2f, coilH),
                    style = Stroke(width = stroke),
                )
            }
            wireV(px, top, primaryEnd, primary)
        } else {
            // 桥式原边绕组画在桥臂中点之间，避免误画成接地的单端绕组。
            val start = cx - w * 0.065f
            for (coil in 0 until 3) {
                drawArc(
                    color = primary,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(start + coil * w * 0.018f, midY),
                    size = Size(w * 0.018f, h * 0.07f),
                    style = Stroke(width = stroke),
                )
            }
        }
        for (coil in 0 until 3) {
            drawArc(
                color = secondary,
                startAngle = 90f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(sx - coilH, top + coil * coilH),
                size = Size(coilH * 2f, coilH),
                style = Stroke(width = stroke),
            )
        }
        wireV(sx, top, bottom, secondary)
        drawLine(grid, Offset(cx - w * 0.006f, top + h * 0.02f), Offset(cx - w * 0.006f, bottom - h * 0.02f), strokeWidth = stroke)
        drawLine(grid, Offset(cx + w * 0.006f, top + h * 0.02f), Offset(cx + w * 0.006f, bottom - h * 0.02f), strokeWidth = stroke)
        label("T", cx - w * 0.008f, top - h * 0.06f, primary)
    }
    fun capacitorV(x: Float, y: Float) {
        val halfW = w * 0.032f
        val gap = h * 0.026f
        wireV(x, top, y - gap)
        wireV(x, y + gap, bottom)
        drawLine(secondary, Offset(x - halfW, y - gap), Offset(x + halfW, y - gap), strokeWidth = stroke * 1.4f)
        drawLine(secondary, Offset(x - halfW, y + gap), Offset(x + halfW, y + gap), strokeWidth = stroke * 1.4f)
        label("C", x + w * 0.038f, y)
    }
    fun loadResistorV(x: Float) {
        val amp = w * 0.018f
        val height = h * 0.22f
        val path = Path().apply {
            moveTo(x, midY - height / 2f)
            val steps = 6
            for (step in 0..steps) {
                val y = midY - height / 2f + height * step / steps
                lineTo(x + if (step % 2 == 0) -amp else amp, y)
            }
            lineTo(x, midY + height / 2f)
        }
        wireV(x, top, midY - height / 2f)
        wireV(x, midY + height / 2f, bottom)
        drawPath(path, primary, style = Stroke(width = stroke))
        label("R", x + w * 0.03f, midY)
    }
    fun source() {
        val radius = h * 0.10f
        wireV(left, top, midY - radius)
        wireV(left, midY + radius, bottom)
        drawCircle(primary, radius = radius, center = Offset(left, midY), style = Stroke(width = stroke))
        label("Vin", left - w * 0.055f, top - h * 0.055f)
    }
    fun outputStage(capX: Float, loadX: Float) {
        capacitorV(capX, midY)
        loadResistorV(loadX)
    }

    source()
    if (spec.transformer) {
        // 隔离拓扑原/副边不共地：底部回流线在变压器处断开。
        wireH(left, w * 0.36f, bottom)
        wireH(w * 0.43f, right, bottom)
    } else {
        wireH(left, right, bottom)
    }

    when (topology) {
        Rm4PowerTopology.BUCK -> {
            val sw1 = w * 0.20f
            val sw2 = w * 0.30f
            val l1 = w * 0.42f
            val l2 = w * 0.62f
            wireH(left, sw1)
            switchH(sw1, sw2, name = "S")
            wireH(sw2, l1)
            inductorH(l1, l2)
            wireH(l2, w * 0.80f)
            diodeV(sw2, bottom, top, "D", upward = true)
            outputStage(w * 0.80f, right)
        }
        Rm4PowerTopology.BOOST -> {
            val l1 = w * 0.16f
            val l2 = w * 0.36f
            val node = w * 0.41f
            wireH(left, l1)
            inductorH(l1, l2)
            wireH(l2, node)
            wireH(node, w * 0.54f)
            diodeH(w * 0.54f, w * 0.66f, name = "D")
            wireH(w * 0.66f, w * 0.80f)
            switchV(node, top, bottom, "S")
            outputStage(w * 0.80f, right)
        }
        Rm4PowerTopology.BUCK_BOOST -> {
            val l1 = w * 0.16f
            val l2 = w * 0.36f
            val node = w * 0.43f
            wireH(left, l1)
            inductorH(l1, l2)
            wireH(l2, node)
            switchV(node, top, bottom, "S")
            diodeV(w * 0.57f, bottom, top, "D", upward = true)
            wireH(node, w * 0.80f)
            outputStage(w * 0.80f, right)
            label("−Vo", w * 0.80f, top - h * 0.055f, primary)
        }
        Rm4PowerTopology.FORWARD -> {
            val sw1 = w * 0.16f
            val sw2 = w * 0.25f
            val tx = w * 0.40f
            val px = tx - w * 0.035f
            val sx = tx + w * 0.035f
            wireH(left, sw1)
            switchH(sw1, sw2, name = "S")
            wireH(sw2, px)
            // 复位绕组与复位二极管：将磁化能量回馈至 Vin，避免原边短路。
            diodeV(w * 0.31f, top, bottom, "Dr")
            label("Nr", w * 0.285f, midY - h * 0.02f, primary)
            transformer(tx)
            diodeH(sx, w * 0.58f, name = "D1")
            diodeV(w * 0.58f, bottom, top, "D2", upward = true)
            wireH(w * 0.58f, w * 0.64f)
            inductorH(w * 0.64f, w * 0.78f)
            wireH(w * 0.78f, w * 0.84f)
            outputStage(w * 0.84f, right)
        }
        Rm4PowerTopology.FLYBACK -> {
            val tx = w * 0.39f
            val px = tx - w * 0.035f
            val sx = tx + w * 0.035f
            wireH(left, px)
            transformer(tx, primaryEnd = bottom - h * 0.10f)
            // 原边开关为低边开关：磁化绕组下端经 S 回到原边地。
            switchV(px, bottom - h * 0.10f, bottom, "S")
            diodeH(sx, w * 0.58f, name = "D")
            wireH(w * 0.58f, w * 0.84f)
            outputStage(w * 0.84f, right)
            label("无输出 L", w * 0.63f, top + h * 0.16f)
        }
        Rm4PowerTopology.HALF_BRIDGE -> {
            val divX = w * 0.17f
            val legX = w * 0.30f
            val tx = w * 0.41f
            val sx = tx + w * 0.035f
            val halfW = w * 0.025f
            // 分压电容 C1/C2 分别位于上/下半桥母线之间，中点接变压器原边一端。
            val c1 = (top + midY) / 2f
            val c2 = (midY + bottom) / 2f
            wireV(divX, top, c1 - h * 0.02f)
            wireV(divX, c1 + h * 0.02f, c2 - h * 0.02f)
            wireV(divX, c2 + h * 0.02f, bottom)
            listOf(c1, c2).forEach { cy ->
                drawLine(secondary, Offset(divX - halfW, cy - h * 0.012f), Offset(divX + halfW, cy - h * 0.012f), strokeWidth = stroke)
                drawLine(secondary, Offset(divX - halfW, cy + h * 0.012f), Offset(divX + halfW, cy + h * 0.012f), strokeWidth = stroke)
            }
            label("C1", divX - w * 0.04f, c1)
            label("C2", divX - w * 0.04f, c2)
            switchV(legX, top, midY, "S1")
            switchV(legX, midY, bottom, "S2")
            wireH(divX, legX, midY, primary)
            wireH(legX, tx - w * 0.065f, midY, primary)
            transformer(tx, bridge = true)
            val d2y = bottom - h * 0.12f
            diodeH(sx, w * 0.60f, top, "D1")
            wireV(sx, bottom, d2y)
            diodeH(w * 0.60f, sx, d2y, "D2")
            wireV(w * 0.60f, d2y, top)
            wireH(w * 0.60f, w * 0.64f)
            inductorH(w * 0.64f, w * 0.78f)
            wireH(w * 0.78f, w * 0.84f)
            outputStage(w * 0.84f, right)
        }
        Rm4PowerTopology.FULL_BRIDGE -> {
            val legA = w * 0.17f
            val legB = w * 0.31f
            val tx = w * 0.41f
            val sx = tx + w * 0.035f
            switchV(legA, top, midY, "S1")
            switchV(legA, midY, bottom, "S2")
            switchV(legB, top, midY, "S3")
            switchV(legB, midY, bottom, "S4")
            wireH(legA, legB, midY, primary)
            wireH(legB, tx - w * 0.065f, midY, primary)
            transformer(tx, bridge = true)
            val d2y = bottom - h * 0.12f
            diodeH(sx, w * 0.60f, top, "D1")
            wireV(sx, bottom, d2y)
            diodeH(w * 0.60f, sx, d2y, "D2")
            wireV(w * 0.60f, d2y, top)
            wireH(w * 0.60f, w * 0.64f)
            inductorH(w * 0.64f, w * 0.78f)
            wireH(w * 0.78f, w * 0.84f)
            outputStage(w * 0.84f, right)
            label("S1/S4 与 S2/S3 交替", w * 0.10f, bottom + h * 0.12f, primary)
        }
    }
    // 当前阶段主导导通路径高亮（近似示意，不替代精确回路方程）。
    fun flow(ax: Float, ay: Float, bx: Float, by: Float) {
        drawLine(flowColor.copy(alpha = 0.42f), Offset(ax, ay), Offset(bx, by), strokeWidth = stroke * 3.0f)
    }
    when (topology) {
        Rm4PowerTopology.BUCK -> {
            val sw1 = w * 0.20f; val sw2 = w * 0.30f; val l1 = w * 0.42f; val l2 = w * 0.62f; val out = w * 0.80f
            if (stageIndex == 0) {
                flow(left, top, sw1, top); flow(sw2, top, l1, top); flow(l2, top, right, top)
                flow(right, top, right, bottom); flow(right, bottom, left, bottom); flow(left, bottom, left, top)
            } else {
                flow(l1, top, l2, top); flow(l2, top, out, top); flow(out, top, right, top)
                flow(right, top, right, bottom); flow(right, bottom, sw2, bottom); flow(sw2, bottom, sw2, top)
            }
        }
        Rm4PowerTopology.BOOST -> {
            val l1 = w * 0.16f; val l2 = w * 0.36f; val node = w * 0.41f; val d1 = w * 0.54f; val d2 = w * 0.66f
            if (stageIndex == 0) {
                flow(left, top, l1, top); flow(l1, top, l2, top); flow(l2, top, node, top)
                flow(node, top, node, bottom); flow(node, bottom, left, bottom); flow(left, bottom, left, top)
            } else {
                flow(left, top, l1, top); flow(l1, top, l2, top); flow(l2, top, node, top)
                flow(node, top, d1, top); flow(d1, top, d2, top); flow(d2, top, right, top)
                flow(right, top, right, bottom); flow(right, bottom, left, bottom); flow(left, bottom, left, top)
            }
        }
        Rm4PowerTopology.BUCK_BOOST -> {
            val l1 = w * 0.16f; val l2 = w * 0.36f; val node = w * 0.43f; val d = w * 0.57f; val out = w * 0.80f
            if (stageIndex == 0) {
                flow(left, top, l1, top); flow(l1, top, l2, top); flow(l2, top, node, top)
                flow(node, top, node, bottom); flow(node, bottom, left, bottom); flow(left, bottom, left, top)
            } else {
                flow(l2, top, node, top); flow(node, top, out, top); flow(out, top, right, top)
                flow(right, top, right, bottom); flow(right, bottom, d, bottom); flow(d, bottom, d, top)
            }
        }
        Rm4PowerTopology.FORWARD -> {
            val sw1 = w * 0.16f; val sw2 = w * 0.25f; val tx = w * 0.40f; val sx = tx + w * 0.035f
            if (stageIndex == 0) {
                flow(left, top, sw1, top); flow(sw2, top, tx - w * 0.035f, top)
                flow(sx, top, w * 0.58f, top); flow(w * 0.58f, top, w * 0.64f, top)
                flow(w * 0.64f, top, w * 0.78f, top); flow(w * 0.78f, top, right, top)
                flow(right, top, right, bottom); flow(right, bottom, left, bottom); flow(left, bottom, left, top)
            } else {
                flow(w * 0.64f, top, w * 0.78f, top); flow(w * 0.78f, top, right, top)
                flow(right, top, right, bottom); flow(right, bottom, w * 0.58f, bottom); flow(w * 0.58f, bottom, w * 0.58f, top)
                flow(w * 0.31f, bottom, w * 0.31f, top)
            }
        }
        Rm4PowerTopology.FLYBACK -> {
            val tx = w * 0.39f; val px = tx - w * 0.035f; val sx = tx + w * 0.035f
            if (stageIndex == 0) {
                flow(left, top, px, top); flow(px, top, px, bottom - h * 0.10f)
                flow(px, bottom - h * 0.10f, px, bottom); flow(px, bottom, left, bottom); flow(left, bottom, left, top)
            } else {
                flow(sx, top, w * 0.58f, top); flow(w * 0.58f, top, right, top)
                flow(right, top, right, bottom); flow(right, bottom, tx, bottom)
            }
        }
        Rm4PowerTopology.HALF_BRIDGE, Rm4PowerTopology.FULL_BRIDGE -> {
            val legA = if (topology == Rm4PowerTopology.HALF_BRIDGE) w * 0.30f else w * 0.17f
            val tx = w * 0.41f; val sx = tx + w * 0.035f
            if (stageIndex == 0) {
                flow(legA, top, legA, midY); flow(legA, midY, tx - w * 0.065f, midY)
                flow(sx, top, w * 0.60f, top); flow(w * 0.60f, top, w * 0.64f, top)
                flow(w * 0.64f, top, w * 0.78f, top); flow(w * 0.78f, top, right, top)
                flow(right, top, right, bottom); flow(right, bottom, w * 0.60f, bottom)
            } else if (stageIndex == 1) {
                if (topology == Rm4PowerTopology.HALF_BRIDGE) flow(legA, bottom, legA, midY) else flow(w * 0.31f, bottom, w * 0.31f, midY)
                flow(legA, midY, tx - w * 0.065f, midY)
                flow(sx, bottom - h * 0.12f, w * 0.60f, bottom - h * 0.12f)
                flow(w * 0.60f, bottom - h * 0.12f, w * 0.60f, top)
                flow(w * 0.60f, top, right, top); flow(right, top, right, bottom)
            } else {
                flow(w * 0.78f, top, right, top); flow(right, top, right, bottom)
                flow(right, bottom, w * 0.60f, bottom); flow(w * 0.60f, bottom, w * 0.60f, top)
            }
        }
    }
    if (spec.transformer) {
        label("隔离变压器 · 副边整流", w * 0.44f, bottom + h * 0.12f)
    }
    if (nodeLabels.isNotEmpty()) {
        paint.textSize = h * 0.085f
        nodeLabels.forEach { annotation ->
            label(
                annotation.text,
                annotation.xFraction * w,
                annotation.yFraction * h,
                textColor,
            )
        }
    }
}

@Composable
private fun RichCircuit(block: Rm4RichBlock) {
    val topology = remember(block.kind) { Rm4CircuitTopology.from(block.kind.ifBlank { "series_rlc" }) ?: Rm4CircuitTopology.SERIES_RLC }
    val fallbackSpecs = remember(topology) {
        buildList {
            add(Rm4Parameter("R", 1.0, 10_000.0, 100.0, 1.0))
            if (topology != Rm4CircuitTopology.SERIES_R) add(Rm4Parameter("L", 0.0, 10_000.0, 100.0, 1.0))
            if (topology in setOf(Rm4CircuitTopology.SERIES_RC, Rm4CircuitTopology.SERIES_RLC, Rm4CircuitTopology.PARALLEL_RLC)) {
                add(Rm4Parameter("C", 0.01, 10_000.0, 10.0, 0.1))
            }
            add(Rm4Parameter("V", 0.1, 1_000.0, 10.0, 0.1))
            add(Rm4Parameter("f", 1.0, 10_000.0, 50.0, 1.0))
        }
    }
    val metrics = currentRm4Metrics()
    val hideParameters = LocalRm4HideParameterControls.current
    val specs = block.parameters.ifEmpty { fallbackSpecs }
    val defaultValues = remember(specs) { specs.associate { it.name to it.default } }
    val bounds = remember(specs) { specs.associate { it.name to (it.min to it.max) } }
    val parameterController = rememberRm4ParameterController(block, defaultValues, bounds)
    val values = parameterController.values(defaultValues)
    val params = Rm4CircuitParams.fromMap(values)
    val result = remember(topology, params) { Rm4CircuitEngine.evaluate(topology, params) }
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    val grid = MaterialTheme.colorScheme.outlineVariant

    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        if (!hideParameters) ParameterSliders(
            specs = specs,
            values = values,
            onChange = { name, value -> parameterController.set(name, value) },
            unitOf = { name -> circuitUnit(name) },
        )
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(RmTheme.shapes.tiny.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .padding(RmSpace.Sm.value),
            ) {
                val left = 12.dp.toPx()
                val right = size.width - 12.dp.toPx()
                val top = 18.dp.toPx()
                val bottom = size.height - 18.dp.toPx()
                val mid = (top + bottom) / 2f
                val stroke = Stroke(width = 2.dp.toPx())
                if (topology == Rm4CircuitTopology.PARALLEL_RLC) {
                    val rows = 3
                    for (row in 0 until rows) {
                        val y = top + (bottom - top) * row / (rows - 1)
                        drawLine(grid, Offset(left, y), Offset(right, y), strokeWidth = stroke.width)
                    }
                    drawLine(grid, Offset(left, top), Offset(left, bottom), strokeWidth = stroke.width)
                    drawLine(grid, Offset(right, top), Offset(right, bottom), strokeWidth = stroke.width)
                    drawLine(primary, Offset(left, top), Offset(left, bottom), strokeWidth = stroke.width)
                } else {
                    drawRect(color = grid, topLeft = Offset(left, top), size = Size(right - left, bottom - top), style = stroke)
                    val elements = buildList {
                        add("R")
                        when (topology) {
                            Rm4CircuitTopology.SERIES_RL, Rm4CircuitTopology.SERIES_RLC, Rm4CircuitTopology.PARALLEL_RLC -> add("L")
                            else -> Unit
                        }
                        when (topology) {
                            Rm4CircuitTopology.SERIES_RC, Rm4CircuitTopology.SERIES_RLC, Rm4CircuitTopology.PARALLEL_RLC -> add("C")
                            else -> Unit
                        }
                    }
                    val slot = (right - left) / (elements.size + 1)
                    elements.forEachIndexed { index, element ->
                        val cx = left + slot * (index + 1)
                        when (element) {
                            "R" -> {
                                val path = Path()
                                val width = 26.dp.toPx()
                                val amp = 8.dp.toPx()
                                path.moveTo(cx - width / 2, top)
                                val steps = 6
                                for (step in 0..steps) {
                                    path.lineTo(cx - width / 2 + width * step / steps, top + if (step % 2 == 0) -amp else amp)
                                }
                                path.lineTo(cx + width / 2, top)
                                drawPath(path, primary, style = stroke)
                            }
                            "L" -> {
                                val radius = 5.dp.toPx()
                                for (coil in 0 until 4) {
                                    drawArc(
                                        color = secondary,
                                        startAngle = 180f,
                                        sweepAngle = 180f,
                                        useCenter = false,
                                        topLeft = Offset(cx - 2 * radius + coil * 2 * radius, top - radius),
                                        size = Size(2 * radius, 2 * radius),
                                        style = stroke,
                                    )
                                }
                            }
                            "C" -> {
                                drawLine(secondary, Offset(cx, top), Offset(cx, top - 12.dp.toPx()), strokeWidth = stroke.width)
                                drawLine(secondary, Offset(cx, top + 12.dp.toPx()), Offset(cx, top), strokeWidth = stroke.width)
                                drawLine(secondary, Offset(cx - 10.dp.toPx(), top - 4.dp.toPx()), Offset(cx + 10.dp.toPx(), top - 4.dp.toPx()), strokeWidth = stroke.width)
                                drawLine(secondary, Offset(cx - 10.dp.toPx(), top + 4.dp.toPx()), Offset(cx + 10.dp.toPx(), top + 4.dp.toPx()), strokeWidth = stroke.width)
                            }
                        }
                    }
                    drawCircle(primary, radius = 9.dp.toPx(), center = Offset(left, mid), style = stroke)
                    drawLine(primary, Offset(left - 4.dp.toPx(), mid), Offset(left + 4.dp.toPx(), mid), strokeWidth = stroke.width)
                }
            }
        }
        Rm4WaveCanvas(samples = result.samplesV, secondarySamples = result.samplesI, primary = primary, secondary = secondary, grid = grid)
        Text(
            "Z = ${formatRm4Number(result.impedance)} Ω · I = ${formatRm4Number(result.currentRms)} A · φ = ${formatRm4Number(result.phaseDeg)}°" +
                (result.resonantHz?.let { " · f₀ = ${formatRm4Number(it)} Hz" } ?: ""),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(rm4UiText("蓝：电压波形  绿：电流波形", "Blue: voltage waveform Green: current waveform"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun circuitUnit(name: String): String = when (name) {
    "R" -> " Ω"
    "L" -> " mH"
    "C" -> " µF"
    "V" -> " V"
    "f" -> " Hz"
    else -> ""
}

@Composable
private fun Rm4WaveCanvas(
    samples: List<Double>,
    modifier: Modifier = Modifier,
    secondarySamples: List<Double>? = null,
    primary: Color = MaterialTheme.colorScheme.primary,
    secondary: Color = MaterialTheme.colorScheme.tertiary,
    grid: Color = MaterialTheme.colorScheme.outlineVariant,
    height: Dp = 110.dp,
    sampleRange: ClosedFloatingPointRange<Float>? = null,
    showAxis: Boolean = false,
) {
    val resolvedPrimary = if (primary == Color.Unspecified) MaterialTheme.colorScheme.primary else primary
    val resolvedSecondary = if (secondary == Color.Unspecified) MaterialTheme.colorScheme.tertiary else secondary
    val resolvedGrid = if (grid == Color.Unspecified) MaterialTheme.colorScheme.outlineVariant else grid
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .padding(vertical = RmSpace.Xs.value),
    ) {
        if (samples.size < 2) return@Canvas
        val startFraction = (sampleRange?.start ?: 0f).coerceIn(0f, 0.999f)
        val rawEnd = sampleRange?.endInclusive ?: 1f
        val endFraction = rawEnd.coerceIn(startFraction + 0.001f, 1f)
        val lastIndex = samples.lastIndex
        val startIndex = kotlin.math.floor(startFraction * lastIndex).toInt().coerceIn(0, lastIndex - 1)
        val endIndex = kotlin.math.ceil(endFraction * lastIndex).toInt().coerceIn(startIndex + 1, lastIndex)
        val visible = samples.subList(startIndex, endIndex + 1)
        val visibleSecondary = secondarySamples?.takeIf { it.size == samples.size }?.subList(startIndex, endIndex + 1)
        val top = 6.dp.toPx()
        val bottom = size.height - if (showAxis) 17.dp.toPx() else 6.dp.toPx()
        val pad = 8.dp.toPx()
        val left = pad
        val right = size.width - pad
        val midY = (top + bottom) / 2f
        drawLine(resolvedGrid.copy(alpha = 0.75f), Offset(left, midY), Offset(right, midY), strokeWidth = 1.dp.toPx())
        val maxAbs = max(
            0.0001,
            max(
                visible.maxOfOrNull { abs(it) } ?: 1.0,
                visibleSecondary?.maxOfOrNull { abs(it) } ?: 1.0,
            ),
        )
        fun drawSamples(data: List<Double>, color: Color) {
            if (data.size < 2) return
            val path = Path()
            var started = false
            data.forEachIndexed { index, value ->
                if (!value.isFinite()) return@forEachIndexed
                val x = left + (right - left) * index / (data.size - 1)
                val y = midY - (value / maxAbs * (bottom - top) / 2f).toFloat()
                if (!started) {
                    path.moveTo(x, y)
                    started = true
                } else {
                    path.lineTo(x, y)
                }
            }
            if (started) drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
        }
        drawSamples(visible, resolvedPrimary)
        visibleSecondary?.let { drawSamples(it, resolvedSecondary) }
        if (showAxis) {
            val axisPaint = android.graphics.Paint().apply {
                color = resolvedGrid.toArgb()
                textSize = 8.sp.toPx()
                isAntiAlias = true
            }
            val cycleStart = startFraction * 2f
            val cycleEnd = endFraction * 2f
            fun cycleLabel(value: Float): String = String.format(java.util.Locale.US, "%.2f", value).trimEnd('0').trimEnd('.') + "T"
            val baseline = size.height - 2.dp.toPx()
            axisPaint.textAlign = android.graphics.Paint.Align.LEFT
            drawContext.canvas.nativeCanvas.drawText(cycleLabel(cycleStart), left, baseline, axisPaint)
            axisPaint.textAlign = android.graphics.Paint.Align.RIGHT
            drawContext.canvas.nativeCanvas.drawText(cycleLabel(cycleEnd), right, baseline, axisPaint)
        }
    }
}

@Composable
private fun RichWaveform(block: Rm4RichBlock) {
    val kind = remember(block.kind) { Rm4SignalKind.from(block.kind.ifBlank { "sine" }) ?: Rm4SignalKind.SINE }
    val fallback = remember(kind) {
        buildList {
            add(Rm4Parameter("amplitude", 0.0, 10.0, 1.0, 0.1))
            add(Rm4Parameter("frequency", 0.1, 100.0, 1.0, 0.1))
            if (kind == Rm4SignalKind.PWM) add(Rm4Parameter("duty", 0.05, 0.95, 0.5, 0.05))
            add(Rm4Parameter("phase", -180.0, 180.0, 0.0, 5.0))
        }
    }
    val metrics = currentRm4Metrics()
    val hideParameters = LocalRm4HideParameterControls.current
    val specs = block.parameters.ifEmpty { fallback }
    val defaultValues = remember(specs) { specs.associate { it.name to it.default } }
    val bounds = remember(specs) { specs.associate { it.name to (it.min to it.max) } }
    val parameterController = rememberRm4ParameterController(block, defaultValues, bounds)
    val values = parameterController.values(defaultValues)
    val params = Rm4WaveParams(
        amplitude = values["amplitude"] ?: values["A"] ?: 1.0,
        frequencyHz = values["frequency"] ?: values["f"] ?: 1.0,
        duty = values["duty"] ?: 0.5,
        phaseDeg = values["phase"] ?: 0.0,
    )
    val result = remember(kind, params) { Rm4WaveformEngine.generate(kind, params) }

    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        if (!hideParameters) ParameterSliders(
            specs = specs,
            values = values,
            onChange = { name, value -> parameterController.set(name, value) },
            unitOf = { name ->
                when (name) {
                    "frequency", "f" -> " Hz"
                    "phase" -> "°"
                    "duty" -> ""
                    else -> ""
                }
            },
        )
        Rm4WaveCanvas(samples = result.samples)
        Text(
            "${kind.wireName} · peak = ${formatRm4Number(result.peak)} · RMS = ${formatRm4Number(result.rms)} · T = ${formatRm4Number(result.periodSeconds * 1000.0)} ms",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RichSimulator(block: Rm4RichBlock) {
    val kind = remember(block.kind) { block.kind.ifBlank { "projectile" }.lowercase().replace('-', '_') }
    val hideParameters = LocalRm4HideParameterControls.current
    val fallback = remember(kind) {
        when (kind) {
            "ohm" -> listOf(
                Rm4Parameter("voltage", 1.0, 240.0, 12.0, 1.0),
                Rm4Parameter("resistance", 1.0, 10_000.0, 100.0, 1.0),
            )
            "quadratic" -> listOf(
                Rm4Parameter("a", -5.0, 5.0, 1.0, 0.1),
                Rm4Parameter("b", -10.0, 10.0, 0.0, 0.5),
                Rm4Parameter("c", -10.0, 10.0, 0.0, 0.5),
            )
            else -> listOf(
                Rm4Parameter("v0", 1.0, 80.0, 20.0, 0.5),
                Rm4Parameter("angle", 5.0, 85.0, 45.0, 1.0),
                Rm4Parameter("gravity", 1.0, 20.0, 9.8, 0.1),
            )
        }
    }
    val specs = block.parameters.ifEmpty { fallback }
    val defaultValues = remember(specs) { specs.associate { it.name to it.default } }
    val bounds = remember(specs) { specs.associate { it.name to (it.min to it.max) } }
    val parameterController = rememberRm4ParameterController(block, defaultValues, bounds)
    val values = parameterController.values(defaultValues)
    val metrics = currentRm4Metrics()
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value * metrics.rowGapScale)) {
        if (block.title.isNotBlank()) Text(block.title, fontWeight = FontWeight.SemiBold)
        when (kind) {
            "ohm" -> {
                val result = remember(values) {
                    Rm4SimulatorEngine.ohm(values["voltage"] ?: values["V"] ?: 12.0, values["resistance"] ?: values["R"] ?: 100.0)
                }
                if (!hideParameters) ParameterSliders(specs, values, { name, value -> parameterController.set(name, value) })
                Text(
                    "I = ${formatRm4Number(result.current)} A · P = ${formatRm4Number(result.power)} W（欧姆定律 P=UI=I²R）",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            "quadratic" -> {
                val sampled = remember(values) {
                    Rm4ScienceOperations.executeQuadraticPlot(
                        a = values["a"] ?: 1.0,
                        b = values["b"] ?: 0.0,
                        c = values["c"] ?: 0.0,
                    )
                }
                if (!hideParameters) ParameterSliders(specs, values, { name, value -> parameterController.set(name, value) })
                val points = sampled.value
                if (sampled.ok && points != null) {
                    Rm4WaveCanvas(samples = points.map { it.second })
                    Text(rm4UiText("y = ax² + bx + c · 拖动滑块实时更新图像", "y = ax² + bx + c · drag sliders to update the plot"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(sampled.message.ifBlank { "函数采样失败" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
            else -> {
                val result = remember(values) {
                    Rm4ScienceOperations.executeProjectile(
                        v0 = values["v0"] ?: values["speed"] ?: 20.0,
                        angleDeg = values["angle"] ?: 45.0,
                        gravity = values["gravity"] ?: values["g"] ?: 9.8,
                    )
                }
                if (!hideParameters) ParameterSliders(
                    specs = specs,
                    values = values,
                    onChange = { name, value -> parameterController.set(name, value) },
                    unitOf = { name -> when (name) { "v0", "speed" -> " m/s"; "angle" -> "°"; "gravity", "g" -> " m/s²"; else -> "" } },
                )
                val projectile = result.value
                if (result.ok && projectile != null) {
                    Rm4WaveCanvas(samples = projectile.trajectory.map { it.second })
                    Text(
                        "射程 = ${formatRm4Number(projectile.range)} m · 最大高度 = ${formatRm4Number(projectile.maxHeight)} m · 飞行时间 = ${formatRm4Number(projectile.flightTime)} s",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(result.message.ifBlank { "抛体计算失败" }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
