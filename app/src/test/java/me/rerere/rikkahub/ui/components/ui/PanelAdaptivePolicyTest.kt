package me.rerere.rikkahub.ui.components.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-014：面板宽度决策。
 *
 * 覆盖需求里点名的 320 / 360 / 412dp，加上平板横屏和 100%~200% 系统字号。
 * 关键是「有效宽度」= 可用宽度 ÷ 字体缩放：200% 字号下 360dp 的屏幕不等于两列还放得下。
 */
class PanelAdaptivePolicyTest {

    /** 屏幕宽度对应的面板内容区宽度（两侧各 20dp 内边距）。 */
    private val phoneWidths = listOf(320f, 360f, 412f)
    private val contentWidths = phoneWidths.map { it - 40f }

    @Test
    fun `two metrics stack vertically on narrow phones`() {
        // 320dp 屏幕 → 内容区 280dp：两列各 130dp，放不下「缓存读取 143.5K」这类标签
        assertEquals(
            PanelAdaptivePolicy.Axis.Vertical,
            PanelAdaptivePolicy.axisForMetrics(280f, fontScale = 1f),
        )
        assertEquals(
            PanelAdaptivePolicy.Axis.Horizontal,
            PanelAdaptivePolicy.axisForMetrics(320f, fontScale = 1f),
        )
        assertEquals(
            PanelAdaptivePolicy.Axis.Horizontal,
            PanelAdaptivePolicy.axisForMetrics(372f, fontScale = 1f),
        )
    }

    @Test
    fun `large font switches metrics to vertical`() {
        contentWidths.forEach { width ->
            assertEquals(
                "宽度 $width / 200% 字号应竖排",
                PanelAdaptivePolicy.Axis.Vertical,
                PanelAdaptivePolicy.axisForMetrics(width, fontScale = 2f),
            )
        }
    }

    @Test
    fun `tablet and landscape keep horizontal metrics`() {
        listOf(560f, 800f, 1240f).forEach { width ->
            assertEquals(
                PanelAdaptivePolicy.Axis.Horizontal,
                PanelAdaptivePolicy.axisForMetrics(width, fontScale = 1f),
            )
        }
    }

    @Test
    fun `quick action grid uses four columns on a normal phone`() {
        assertEquals(4, PanelAdaptivePolicy.gridColumns(320f, fontScale = 1f))
        assertEquals(4, PanelAdaptivePolicy.gridColumns(372f, fontScale = 1f))
    }

    @Test
    fun `quick action grid drops columns as the font grows`() {
        // 360dp 屏幕的内容区 320dp，200% 字号：有效宽度 160dp，只放得下两列
        assertEquals(2, PanelAdaptivePolicy.gridColumns(320f, fontScale = 2f))
        // 内容区 320dp / 150%：约 213dp，放两列（不足三列的 228dp）
        assertEquals(2, PanelAdaptivePolicy.gridColumns(320f, fontScale = 1.5f))
        // 内容区 360dp / 150%：240dp，放三列
        assertEquals(3, PanelAdaptivePolicy.gridColumns(360f, fontScale = 1.5f))
    }

    @Test
    fun `quick action grid never goes below two or above four columns`() {
        assertEquals(2, PanelAdaptivePolicy.gridColumns(240f, fontScale = 2f))
        assertEquals(4, PanelAdaptivePolicy.gridColumns(2000f, fontScale = 1f))
    }

    @Test
    fun `grid columns never increase when the font grows`() {
        phoneWidths.forEach { width ->
            val scales = listOf(1f, 1.15f, 1.3f, 1.5f, 2f)
            scales.zipWithNext { small, large ->
                assertTrue(
                    "宽度 $width：字号 $small -> $large 时列数不应变多",
                    PanelAdaptivePolicy.gridColumns(width, small) >=
                        PanelAdaptivePolicy.gridColumns(width, large),
                )
            }
        }
    }

    @Test
    fun `effective width clamps font scale into the supported range`() {
        // 系统字号 300% 也按 200% 折算，避免算出一个不存在的布局
        assertEquals(180f, PanelAdaptivePolicy.effectiveWidthDp(360f, 3f), 1e-3f)
        assertEquals(360f, PanelAdaptivePolicy.effectiveWidthDp(360f, 0.5f), 1e-3f)
    }
}
