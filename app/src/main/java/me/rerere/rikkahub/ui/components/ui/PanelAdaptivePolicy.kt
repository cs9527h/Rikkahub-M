package me.rerere.rikkahub.ui.components.ui

/**
 * 面板的宽度决策（RM-014）。
 *
 * 用量面板、消息菜单这类底部弹层在手机上是一条竖列，在平板/横屏上却有一半宽度是空的；
 * 反过来，200% 字号下按「屏幕宽度」排两列就会把数字挤成换行。所以判断依据不是窗口宽度，
 * 而是 **可用宽度 ÷ 字体缩放**：字放大一倍等于可用横向空间减半。
 *
 * 纯函数，JVM 单测覆盖 320/360/412dp、平板、横屏和 100%~200% 字号。
 */
internal object PanelAdaptivePolicy {

    /** 一列内容需要的最小有效宽度：低于它两列并排时数字/标签会换行。 */
    const val MIN_COLUMN_WIDTH_DP = 132f

    /** 两列指标之间的横向间隙（与面板里的 Arrangement.spacedBy 保持一致）。 */
    const val METRIC_COLUMN_GAP_DP = 20f

    /** 宫格单元需要的最小有效宽度：图标 + 两到四个字。 */
    const val MIN_GRID_CELL_WIDTH_DP = 76f

    /** 宫格最多四列：再多每个单元就只剩图标，反而难点。 */
    const val MAX_GRID_COLUMNS = 4

    /** 最少两列：一列会让「四宫格」退化成纵向列表。 */
    const val MIN_GRID_COLUMNS = 2

    enum class Axis { Horizontal, Vertical }

    /** 有效宽度：可用宽度按字体缩放折算，并夹在合理范围内。 */
    fun effectiveWidthDp(availableWidthDp: Float, fontScale: Float): Float =
        (availableWidthDp / fontScale.coerceIn(1f, 2f)).coerceAtLeast(0f)

    /**
     * 两列指标（速度 / 耗时、缓存 / 未命中）该横排还是竖排。
     *
     * [availableWidthDp] 传内容区宽度（已扣掉面板内边距）。两列还要再扣掉中间的间隙，
     * 所以门槛是 `两列最小宽度 + 间隙`：320dp 屏幕的内容区约 280dp，会竖排。
     */
    fun axisForMetrics(availableWidthDp: Float, fontScale: Float): Axis {
        val effective = effectiveWidthDp(availableWidthDp, fontScale)
        val threshold = MIN_COLUMN_WIDTH_DP * 2 + METRIC_COLUMN_GAP_DP
        return if (effective >= threshold) Axis.Horizontal else Axis.Vertical
    }

    /**
     * 快捷操作宫格的列数：按有效宽度能放下几个单元，夹在 2..4。
     *
     * 360dp / 100% 字号 → 4 列；360dp / 200% 字号 → 2 列；平板横屏仍是 4 列，
     * 不因为屏幕变宽就摊成一行长条。
     */
    fun gridColumns(availableWidthDp: Float, fontScale: Float): Int {
        val effective = effectiveWidthDp(availableWidthDp, fontScale)
        val fit = (effective / MIN_GRID_CELL_WIDTH_DP).toInt()
        return fit.coerceIn(MIN_GRID_COLUMNS, MAX_GRID_COLUMNS)
    }
}
