package me.rerere.rikkahub.data.ai.rm4

/** 通用图表纵轴归属；所有学科与图表类型共用，不绑定具体示例。 */
enum class Rm4ChartAxisSide { LEFT, RIGHT }

data class Rm4ChartSeriesMeta(
    val index: Int,
    val name: String,
    val legendLabel: String,
    val axis: Rm4ChartAxisSide,
    val unit: String,
)

/**
 * 通用图表语义辅助：图例名称、双纵轴归属与轴标题/单位解析。
 * 纯计算逻辑，不依赖 Compose，便于跨主题和单元测试复用。
 */
object Rm4ChartSemantics {
    private val expressionLike = Regex("^[A-Za-z0-9_\\s().+\\-*/^=,²³⁰¹⁴⁵⁶⁷⁸⁹]+$")
    private val functionLike = Regex("[a-zA-Z]\\s*\\(")

    fun parseAxis(raw: String): Rm4ChartAxisSide = when (raw.trim().lowercase()) {
        "right", "y2", "secondary", "右", "右轴" -> Rm4ChartAxisSide.RIGHT
        else -> Rm4ChartAxisSide.LEFT
    }

    /**
     * 判断名称是否更像原始表达式而非语义名称。例如 "x/4"、"x^2"、"sin(x)" 返回 true；
     * "收入（元）"、"电流 I (A)"、"阅读章节数" 返回 false。
     * 注意 "I（A）" 这类带中文括号单位、只有单个变量字母的语义标签不应被判为表达式。
     */
    fun looksLikeExpressionName(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return false
        val superscripts = "²³⁰¹⁴⁵⁶⁷⁸⁹"
        if (text.any { it.code > 127 && it !in superscripts }) return false
        if (!expressionLike.matches(text)) return false
        if (text.any { it in "+*/^=" }) return true
        if (functionLike.containsMatchIn(text)) return true
        // 单字母或数字仅在完全像符号时视为表达式，避免误伤 "COP"/"GDP" 等语义缩写。
        val tokens = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        return tokens.any { token ->
            val t = token.trim('(', ')', ',')
            t.length == 1 && t[0].isLetter() ||
                Regex("[A-Za-z]_?\\d+").matches(t) ||
                Regex("\\d+(\\.\\d+)?").matches(t) && tokens.size == 1 && text.contains(' ')
        }
    }

    fun unitSuffix(unit: String): String {
        val u = unit.trim()
        return if (u.isBlank()) "" else "（$u）"
    }

    fun seriesMeta(block: Rm4RichBlock): List<Rm4ChartSeriesMeta> {
        val series = block.series.ifEmpty { listOf(Rm4Series(values = block.values)) }
        val rightUsed = series.any { parseAxis(it.axis) == Rm4ChartAxisSide.RIGHT }
        val leftUsed = series.any { parseAxis(it.axis) == Rm4ChartAxisSide.LEFT }
        val dual = rightUsed && leftUsed
        return series.mapIndexed { index, item ->
            val axis = parseAxis(item.axis)
            val unit = item.unit.trim().ifBlank { axisUnit(block, axis) }
            val rawName = item.name.trim()
            val base = when {
                rawName.isNotEmpty() && looksLikeExpressionName(rawName) -> {
                    val semantic = block.yLabel.trim()
                    when {
                        semantic.isNotBlank() -> "$semantic${unitSuffix(unit)}（$rawName）"
                        block.series.size == 1 && block.title.isNotBlank() -> "${block.title.trim()}${unitSuffix(unit)}（$rawName）"
                        else -> "曲线 ${index + 1}${unitSuffix(unit)}（$rawName）"
                    }
                }
                rawName.isNotEmpty() -> {
                    val hasUnit = unit.isNotBlank() && (
                        rawName.endsWith(unit, ignoreCase = true) ||
                            rawName.contains("（$unit）") ||
                            rawName.contains("($unit)") ||
                            rawName.endsWith(" $unit", ignoreCase = true)
                        )
                    if (unit.isNotBlank() && !hasUnit) rawName + unitSuffix(unit) else rawName
                }
                series.size > 1 && block.labels.size == series.size && series.all { it.values.size == 1 } &&
                    block.labels.getOrNull(index)?.isNotBlank() == true ->
                    block.labels[index].trim() + unitSuffix(unit)
                block.yLabel.isNotBlank() -> {
                    val semantic = block.yLabel.trim()
                    val baseName = if (series.size == 1) semantic else "$semantic ${index + 1}"
                    baseName + unitSuffix(unit)
                }
                else -> "系列 ${index + 1}" + unitSuffix(unit)
            }
            val legend = if (dual && axis == Rm4ChartAxisSide.RIGHT) "$base · 右轴" else base
            Rm4ChartSeriesMeta(index, rawName, legend, axis, unit)
        }
    }

    fun axisTitle(block: Rm4RichBlock, side: Rm4ChartAxisSide): String = when (side) {
        Rm4ChartAxisSide.LEFT -> block.yLabel.trim().ifBlank { "y" }
        Rm4ChartAxisSide.RIGHT -> block.y2Label.trim().ifBlank { block.yLabel.trim().ifBlank { "y" } }
    }

    fun axisUnit(block: Rm4RichBlock, side: Rm4ChartAxisSide): String = when (side) {
        Rm4ChartAxisSide.LEFT -> block.yUnit.trim()
        Rm4ChartAxisSide.RIGHT -> block.y2Unit.trim().ifBlank { block.yUnit.trim() }
    }

    fun axisLabelWithUnit(block: Rm4RichBlock, side: Rm4ChartAxisSide): String {
        val title = axisTitle(block, side)
        val unit = axisUnit(block, side)
        return if (unit.isBlank()) title else "$title ($unit)"
    }

    fun hasRightAxis(block: Rm4RichBlock): Boolean = seriesMeta(block).any { it.axis == Rm4ChartAxisSide.RIGHT }

    fun valuesForAxis(block: Rm4RichBlock, side: Rm4ChartAxisSide): List<Double> {
        val series = block.series.ifEmpty { listOf(Rm4Series(values = block.values)) }
        return series.filter { parseAxis(it.axis) == side }.flatMap { it.values }.filter { it.isFinite() }
    }

    fun seriesForAxis(block: Rm4RichBlock, side: Rm4ChartAxisSide): List<Rm4Series> {
        val series = block.series.ifEmpty { listOf(Rm4Series(values = block.values)) }
        return series.filter { parseAxis(it.axis) == side }
    }

    /** 每个纵轴独立计算数据范围；双轴数据互不压缩，柱状图与含负值时包含 0。 */
    fun axisRange(
        block: Rm4RichBlock,
        side: Rm4ChartAxisSide,
        kind: String = "line",
        includeZero: Boolean = false,
    ): Pair<Double, Double> {
        val values = valuesForAxis(block, side)
        if (values.isEmpty()) return 0.0 to 1.0
        return Rm4PlotMath.autoAxisRange(
            values,
            fallbackMin = 0.0,
            fallbackMax = 1.0,
            includeZero = includeZero || kind == "bar" || values.any { it < 0.0 },
        )
    }
}
