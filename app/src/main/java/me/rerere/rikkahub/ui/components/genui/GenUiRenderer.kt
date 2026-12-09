package me.rerere.rikkahub.ui.components.genui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.rerere.rikkahub.data.model.GenUiAction
import me.rerere.rikkahub.data.model.GenUiChart
import me.rerere.rikkahub.data.model.GenUiDocument
import me.rerere.rikkahub.data.model.GenUiFlow
import me.rerere.rikkahub.data.model.GenUiFormState
import me.rerere.rikkahub.data.model.GenUiNode
import me.rerere.rikkahub.data.model.GenUiNodeKind
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.ui.theme.rounded
import kotlin.math.max
import kotlin.math.min

/**
 * 只做“渲染 + 用户提交回调”，不执行网络、文件或工具副作用。
 * 表单值由调用方保存，屏幕旋转后可从 rememberSaveable 恢复。
 */
@Composable
fun GenUiRenderer(
    document: GenUiDocument,
    values: Map<String, String>,
    onValueChange: (id: String, value: String) -> Unit,
    onAction: (GenUiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var validationErrors by remember(document, values) { mutableStateOf<List<String>>(emptyList()) }
    Box(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value)) {
            if (document.title.isNotBlank()) {
                Text(document.title, style = MaterialTheme.typography.titleLarge)
            }
            GenUiNodeView(
                node = document.root,
                values = values,
                onValueChange = onValueChange,
                onButton = { node ->
                    val errors = GenUiFormState(values).validate(document)
                    validationErrors = errors
                    if (errors.isEmpty()) onAction(GenUiAction(node.id, values))
                },
            )
            if (validationErrors.isNotEmpty()) {
                Text(
                    "请先填写：" + validationErrors.joinToString("、"),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun GenUiNodeView(
    node: GenUiNode,
    values: Map<String, String>,
    onValueChange: (String, String) -> Unit,
    onButton: (GenUiNode) -> Unit,
) {
    when (node.kind) {
        GenUiNodeKind.COLUMN -> Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Snug.value)) {
            node.children.forEach { GenUiNodeView(it, values, onValueChange, onButton) }
        }

        GenUiNodeKind.ROW -> Row(
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Snug.value),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            node.children.forEach { GenUiNodeView(it, values, onValueChange, onButton) }
        }

        GenUiNodeKind.CARD -> Surface(
            shape = RmTheme.shapes.rounded(RmTheme.shapes.card),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(RmTheme.spacing.cardPadding.value), verticalArrangement = Arrangement.spacedBy(RmSpace.Snug.value)) {
                node.children.forEach { GenUiNodeView(it, values, onValueChange, onButton) }
            }
        }

        GenUiNodeKind.TEXT -> Text(node.text)
        GenUiNodeKind.INPUT -> OutlinedTextField(
            value = values[node.id].orEmpty(),
            onValueChange = { onValueChange(node.id, it) },
            label = { Text(node.label.ifBlank { "输入" } + if (node.required) " *" else "") },
            placeholder = { if (node.placeholder.isNotBlank()) Text(node.placeholder) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        GenUiNodeKind.TEXTAREA -> OutlinedTextField(
            value = values[node.id].orEmpty(),
            onValueChange = { onValueChange(node.id, it) },
            label = { Text(node.label.ifBlank { "输入" } + if (node.required) " *" else "") },
            placeholder = { if (node.placeholder.isNotBlank()) Text(node.placeholder) },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )

        GenUiNodeKind.SELECT -> SelectField(node, values[node.id], onValueChange)
        GenUiNodeKind.TOGGLE -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(node.label.ifBlank { node.id }, modifier = Modifier.weight(1f))
            Switch(
                checked = values[node.id].toBoolean(),
                onCheckedChange = { onValueChange(node.id, it.toString()) },
            )
        }

        GenUiNodeKind.BUTTON -> Button(onClick = { onButton(node) }) {
            Text(node.label.ifBlank { "提交" })
        }

        GenUiNodeKind.CHART -> ChartView(node.id, node.chart)
        GenUiNodeKind.FLOW -> FlowView(node.id, node.flow)
        GenUiNodeKind.DIVIDER -> HorizontalDivider()
        GenUiNodeKind.UNKNOWN -> Text(
            node.text.ifBlank { "当前版本不支持控件「${node.type}」" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SelectField(node: GenUiNode, value: String?, onValueChange: (String, String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selected = node.options.firstOrNull { it.value == value }?.label
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(
                selected ?: node.placeholder.ifBlank { node.label.ifBlank { "请选择" } },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            node.options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        onValueChange(node.id, option.value)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun ChartView(id: String, chart: GenUiChart?) {
    if (chart == null) return
    val density = LocalDensity.current
    val labelSize = with(density) { 11.sp.toPx() }
    val textColor = MaterialTheme.colorScheme.onSurface
    val barColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val description = chart.description.ifBlank {
        "图表：" + chart.labels.zip(chart.values).joinToString("，") { "${it.first} ${it.second}" }
    }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(190.dp)
                .semantics { contentDescription = description },
        ) {
            if (chart.values.isEmpty()) return@Canvas
            val maxValue = max(chart.values.maxOrNull() ?: 0.0, 1e-9)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.GRAY
                textSize = labelSize
                textAlign = Paint.Align.CENTER
            }
            val left = 8.dp.toPx()
            val bottom = size.height - 26.dp.toPx()
            val top = 8.dp.toPx()
            drawLine(gridColor, Offset(left, bottom), Offset(size.width - 4.dp.toPx(), bottom), 1.dp.toPx())
            if (chart.kind.equals("line", ignoreCase = true)) {
                val step = if (chart.values.size <= 1) 0f else (size.width - left - 8.dp.toPx()) / (chart.values.size - 1)
                val points = chart.values.mapIndexed { index, value ->
                    Offset(left + step * index, bottom - (bottom - top) * (value / maxValue).toFloat())
                }
                points.zipWithNext().forEach { (a, b) -> drawLine(barColor, a, b, 3.dp.toPx()) }
                points.forEach { drawCircle(barColor, 4.dp.toPx(), it) }
            } else {
                val slot = (size.width - left - 4.dp.toPx()) / chart.values.size
                val barWidth = min(slot * 0.62f, 42.dp.toPx())
                chart.values.forEachIndexed { index, value ->
                    val height = (bottom - top) * (value / maxValue).toFloat()
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(left + slot * index + (slot - barWidth) / 2, bottom - height),
                        size = androidx.compose.ui.geometry.Size(barWidth, height),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
                    )
                }
            }
            drawIntoCanvas { canvas ->
                chart.labels.forEachIndexed { index, label ->
                    val slot = (size.width - left - 4.dp.toPx()) / chart.values.size
                    val x = left + slot * index + slot / 2
                    paint.color = textColor.copy(alpha = 0.75f).toArgb()
                    canvas.nativeCanvas.drawText(label.take(6), x, size.height - 6.dp.toPx(), paint)
                }
            }
        }
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FlowView(id: String, flow: GenUiFlow?) {
    if (flow == null) return
    var zoom by remember(id) { mutableFloatStateOf(1f) }
    val density = LocalDensity.current
    val labelSize = with(density) { 10.sp.toPx() }
    val nodeColor = MaterialTheme.colorScheme.primaryContainer
    val borderColor = MaterialTheme.colorScheme.primary
    val textColor = MaterialTheme.colorScheme.onPrimaryContainer
    val description = flow.description.ifBlank {
        "流程：" + flow.nodes.joinToString("，") { it.label }
    }
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
            TextButton(onClick = { zoom = (zoom - 0.2f).coerceAtLeast(0.5f) }) { Text("缩小") }
            Text("${(zoom * 100).toInt()}%", modifier = Modifier.align(Alignment.CenterVertically))
            TextButton(onClick = { zoom = (zoom + 0.2f).coerceAtMost(2.0f) }) { Text("放大") }
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(220.dp)
                .semantics { contentDescription = description },
        ) {
            if (flow.nodes.isEmpty()) return@Canvas
            val positions = flow.nodes.mapIndexed { index, node ->
                if (node.x != 0f || node.y != 0f) Offset(node.x, node.y)
                else Offset(
                    x = 20.dp.toPx() + (index % 3) * 100.dp.toPx() * zoom,
                    y = 20.dp.toPx() + (index / 3) * 64.dp.toPx() * zoom,
                )
            }
            val indexById = flow.nodes.mapIndexed { index, node -> node.id to index }.toMap()
            flow.edges.forEach { edge ->
                val from = indexById[edge.from] ?: return@forEach
                val to = indexById[edge.to] ?: return@forEach
                drawLine(borderColor, positions[from], positions[to], 2.dp.toPx())
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = labelSize * zoom
                textAlign = Paint.Align.CENTER
                color = textColor.toArgb()
            }
            flow.nodes.forEachIndexed { index, node ->
                val p = positions[index]
                val w = 78.dp.toPx() * zoom
                val h = 30.dp.toPx() * zoom
                drawRoundRect(
                    color = nodeColor,
                    topLeft = Offset(p.x - w / 2, p.y - h / 2),
                    size = androidx.compose.ui.geometry.Size(w, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(7.dp.toPx()),
                )
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawText(node.label.take(8), p.x, p.y + labelSize * zoom / 3, paint)
                }
            }
        }
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun Color.toArgb(): Int = android.graphics.Color.argb(
    (alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt()
)
