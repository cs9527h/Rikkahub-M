package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4ChartSemanticsTest {
    @Test
    fun `dual axis parses aliases and resolves sides`() {
        assertEquals(Rm4ChartAxisSide.LEFT, Rm4ChartSemantics.parseAxis(""))
        assertEquals(Rm4ChartAxisSide.LEFT, Rm4ChartSemantics.parseAxis("left"))
        assertEquals(Rm4ChartAxisSide.RIGHT, Rm4ChartSemantics.parseAxis("right"))
        assertEquals(Rm4ChartAxisSide.RIGHT, Rm4ChartSemantics.parseAxis("Y2"))
        val block = Rm4RichBlock(
            type = "chart", kind = "line", yLabel = "电压", yUnit = "V", y2Label = "电流", y2Unit = "A",
            series = listOf(
                Rm4Series(name = "电压 U", values = listOf(12.0, 10.0)),
                Rm4Series(name = "电流 I", values = listOf(3.0, 2.5), axis = "right"),
            ),
        )
        assertTrue(Rm4ChartSemantics.hasRightAxis(block))
        assertEquals(listOf(12.0, 10.0), Rm4ChartSemantics.valuesForAxis(block, Rm4ChartAxisSide.LEFT))
        assertEquals(listOf(3.0, 2.5), Rm4ChartSemantics.valuesForAxis(block, Rm4ChartAxisSide.RIGHT))
        assertEquals("电压 (V)", Rm4ChartSemantics.axisLabelWithUnit(block, Rm4ChartAxisSide.LEFT))
        assertEquals("电流 (A)", Rm4ChartSemantics.axisLabelWithUnit(block, Rm4ChartAxisSide.RIGHT))
    }

    @Test
    fun `expression names are upgraded to semantic legend labels with expression as auxiliary`() {
        val block = Rm4RichBlock(
            type = "chart", kind = "line", yLabel = "电流", yUnit = "A",
            series = listOf(Rm4Series(name = "x/4", values = listOf(0.0, 1.0))),
        )
        val meta = Rm4ChartSemantics.seriesMeta(block).single()
        assertEquals("电流（A）（x/4）", meta.legendLabel)
        assertEquals("A", meta.unit)

        val square = Rm4RichBlock(
            type = "chart", kind = "line", yLabel = "能量", yUnit = "J",
            series = listOf(Rm4Series(name = "x²/4", values = listOf(0.0, 1.0))),
        )
        assertEquals("能量（J）（x²/4）", Rm4ChartSemantics.seriesMeta(square).single().legendLabel)
    }

    @Test
    fun `named series keep semantic name units and right axis marker only in dual charts`() {
        val block = Rm4RichBlock(
            type = "chart", kind = "line", yLabel = "收入", yUnit = "元",
            series = listOf(
                Rm4Series(name = "收入", values = listOf(1.0), unit = "元"),
                Rm4Series(name = "人数", values = listOf(2.0), axis = "right", unit = "人"),
            ),
        )
        val meta = Rm4ChartSemantics.seriesMeta(block)
        assertEquals("收入（元）", meta[0].legendLabel)
        assertEquals("人数（人） · 右轴", meta[1].legendLabel)
        assertEquals("y", Rm4ChartSemantics.axisTitle(Rm4RichBlock(type = "chart"), Rm4ChartAxisSide.RIGHT).let { if (it == "y") "y" else it })
        assertFalse(Rm4ChartSemantics.hasRightAxis(Rm4RichBlock(type = "chart", series = listOf(Rm4Series(values = listOf(1.0))))))
    }

    @Test
    fun `unnamed series receive readable legends instead of empty legend`() {
        val block = Rm4RichBlock(
            type = "chart", kind = "bar", yLabel = "销量", yUnit = "件", labels = listOf("一月"),
            series = listOf(Rm4Series(values = listOf(10.0))),
        )
        assertEquals("销量（件）", Rm4ChartSemantics.seriesMeta(block).single().legendLabel)
        val multi = block.copy(series = listOf(Rm4Series(values = listOf(10.0)), Rm4Series(values = listOf(20.0))))
        assertEquals(listOf("销量 1（件）", "销量 2（件）"), Rm4ChartSemantics.seriesMeta(multi).map { it.legendLabel })
        assertFalse(Rm4ChartSemantics.looksLikeExpressionName("阅读章节数"))
        assertFalse(Rm4ChartSemantics.looksLikeExpressionName("GDP"))
        assertTrue(Rm4ChartSemantics.looksLikeExpressionName("sin(x)"))
        assertTrue(Rm4ChartSemantics.looksLikeExpressionName("x"))
    }

    @Test
    fun `constant series produces non-zero finite range`() {
        val block = Rm4RichBlock(
            type = "chart",
            kind = "line",
            series = listOf(Rm4Series(name = "常量", values = listOf(5.0, 5.0, 5.0))),
        )
        val left = Rm4ChartSemantics.axisRange(block, Rm4ChartAxisSide.LEFT, "line")
        assertTrue("range must be finite", left.first.isFinite() && left.second.isFinite())
        assertTrue("range span must be > 0", left.second > left.first)
        val empty = Rm4ChartSemantics.axisRange(Rm4RichBlock(type = "chart"), Rm4ChartAxisSide.RIGHT, "line")
        assertTrue(empty.second > empty.first)
    }
}
