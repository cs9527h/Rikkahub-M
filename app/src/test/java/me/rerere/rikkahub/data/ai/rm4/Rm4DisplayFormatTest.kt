package me.rerere.rikkahub.data.ai.rm4

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4DisplayFormatTest {
    @Test
    fun `default number uses significant digits and keeps integer counts readable`() {
        assertEquals("1195", Rm4DisplayFormat.number(1195.0))
        assertEquals("48.9", Rm4DisplayFormat.number(48.855274, 3))
        assertEquals("48.86", Rm4DisplayFormat.number(48.855274, 4))
        assertEquals("12", Rm4DisplayFormat.number(12.0000))
        assertEquals("0", Rm4DisplayFormat.number(0.0000))
        assertEquals("0", Rm4DisplayFormat.number(-0.0))
        assertEquals("-48.9", Rm4DisplayFormat.number(-48.855274, 3))
        assertEquals("3", Rm4DisplayFormat.number(3.0))
        assertEquals("0.5", Rm4DisplayFormat.number(0.5))
        assertEquals("1.23e-4", Rm4DisplayFormat.number(0.000123))
        assertEquals("0.00123", Rm4DisplayFormat.number(0.00123, 3))
        assertEquals("100000", Rm4DisplayFormat.number(99999.6, 5))
        assertEquals("1.235e+6", Rm4DisplayFormat.number(1234567.8, 4))
        assertEquals("10000000", Rm4DisplayFormat.number(10000000.0))
    }

    @Test
    fun `fixed percent scientific engineering and SI prefix have stable output`() {
        assertEquals("12.00", Rm4DisplayFormat.fixed(12.0, 2))
        assertEquals("12", Rm4DisplayFormat.fixed(12.0, 2, trim = true))
        assertEquals("48.9%", Rm4DisplayFormat.percent(0.48855274))
        assertEquals("48.86%", Rm4DisplayFormat.percent(0.48855274, 2))
        assertEquals("50%", Rm4DisplayFormat.percent(0.5, 1, trim = true))
        assertEquals("48.9%", Rm4DisplayFormat.percentValue(48.855274))
        // 进度图使用 trim=true：精确整数百分比不显示 .0，非整数仍保留一位有效小数。
        assertEquals("75%", Rm4DisplayFormat.percentValue(75.0, 1, trim = true))
        assertEquals("48.9%", Rm4DisplayFormat.percentValue(48.855274, 1, trim = true))
        assertEquals("1.23e-4", Rm4DisplayFormat.scientific(0.000123, 3))
        assertEquals("1.235e+3", Rm4DisplayFormat.scientific(1234.5, 4))
        assertEquals("1e+3", Rm4DisplayFormat.scientific(999.9, 1))
        assertEquals("123e-6", Rm4DisplayFormat.engineering(0.000123, 3))
        assertEquals("1.235e+6", Rm4DisplayFormat.engineering(1234567.0, 4))
        assertEquals("4.7 mA", Rm4DisplayFormat.siPrefix(0.0047, "A"))
        assertEquals("12 kV", Rm4DisplayFormat.siPrefix(12000.0, "V"))
        assertEquals("12 V", Rm4DisplayFormat.siPrefix(12.0, "V"))
        assertEquals("470 nA", Rm4DisplayFormat.siPrefix(0.00000047, "A"))
        assertEquals("1.5 GΩ", Rm4DisplayFormat.siPrefix(1.5e9, "Ω"))
        assertEquals("0 V", Rm4DisplayFormat.siPrefix(0.0, "V"))
        assertEquals("NaN", Rm4DisplayFormat.number(Double.NaN))
        assertEquals("∞", Rm4DisplayFormat.number(Double.POSITIVE_INFINITY))
        assertEquals("-∞", Rm4DisplayFormat.number(Double.NEGATIVE_INFINITY))
    }

    @Test
    fun `localized and approximate wrappers respect locale and precision`() {
        assertEquals("1,195", Rm4DisplayFormat.localized(1195.0, Locale.US))
        assertEquals("1,234.5", Rm4DisplayFormat.localized(1234.5, Locale.US, 5))
        assertEquals("1.234,5", Rm4DisplayFormat.localized(1234.5, Locale.GERMANY, 5))
        assertEquals("≈ 48.9%", Rm4DisplayFormat.approximate(Rm4DisplayFormat.percent(0.48855274)))
        assertEquals("12 V", Rm4DisplayFormat.quantity(12.0, "V"))
        assertEquals("输入电压（Vin）", Rm4DisplayFormat.parameterLabel("Vin"))
        assertEquals("电阻", Rm4DisplayFormat.parameterLabel("R", "电阻"))
        assertTrue(Rm4DisplayFormat.siPrefix(1e-12, "F").contains("pF"))
    }
}
