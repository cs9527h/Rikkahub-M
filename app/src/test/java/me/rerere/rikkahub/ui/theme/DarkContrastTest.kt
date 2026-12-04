package me.rerere.rikkahub.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import me.rerere.bettertext.highlight.HighlightTextColorPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * RM-019：深色模式对比度。
 *
 * 对每个预设主题的深色配色逐对算 WCAG 对比度：正文 ≥4.5:1，图标/控件/大字号 ≥3:1。
 * 失败信息里带实测比值，方便直接看差多少；要修的是配色，不是这里的阈值。
 */
class DarkContrastTest {

    private data class Check(
        val label: String,
        val foreground: Color,
        val background: Color,
        val min: Double,
    )

    private data class ThemeUnderTest(val id: String, val scheme: ColorScheme)

    private val themes: List<ThemeUnderTest> by lazy {
        PresetThemes.map { ThemeUnderTest(it.id, it.standardDark) }
    }

    @Test
    fun everyPresetThemeIsCovered() {
        assertEquals(
            "预设主题清单变了，深色对比度用例要同步覆盖",
            7,
            themes.size,
        )
        assertEquals(
            setOf("sakura", "ocean", "spring", "autumn", "black", "minimal", "claude"),
            themes.map { it.id }.toSet(),
        )
    }

    @Test
    fun darkBodyAndSecondaryTextMeetWcagTextContrast() {
        themes.forEach { theme ->
            val scheme = theme.scheme
            textChecks(scheme).forEach { check ->
                assertAtLeast(theme.id, check)
            }
        }
    }

    @Test
    fun darkIconsSelectionAndBordersMeetThreeToOne() {
        themes.forEach { theme ->
            val scheme = theme.scheme
            val uiChecks = listOf(
                // 输入框/卡片边框、图标
                Check("outline/surface", scheme.outline, scheme.surface, Contrast.UI_COMPONENT_MIN),
                Check(
                    "outline/surfaceContainer",
                    scheme.outline,
                    scheme.surfaceContainer,
                    Contrast.UI_COMPONENT_MIN,
                ),
                // 深色模式文本选择的底色：primary 以 DARK_TEXT_SELECTION_ALPHA 压在 surface 上
                Check(
                    "selection(primary@${Contrast.DARK_TEXT_SELECTION_ALPHA})/surface",
                    Contrast.overlay(scheme.primary, scheme.surface, Contrast.DARK_TEXT_SELECTION_ALPHA),
                    scheme.surface,
                    Contrast.UI_COMPONENT_MIN,
                ),
                Check(
                    "selection(primary@${Contrast.DARK_TEXT_SELECTION_ALPHA})/surfaceContainer",
                    Contrast.overlay(scheme.primary, scheme.surfaceContainer, Contrast.DARK_TEXT_SELECTION_ALPHA),
                    scheme.surfaceContainer,
                    Contrast.UI_COMPONENT_MIN,
                ),
                // 禁用态：RmTextEmphasis.disabled 的 onSurface@45%（Material 默认 38% 在
                // surfaceBright/surfaceContainerHigh 这些真实禁用底上只有 2.6–2.9:1，看不见）。
                // WCAG 对禁用内容豁免，这里仍守住「看得见」的 3:1 下限。
                Check(
                    "disabled(onSurface@${RmTextEmphasis.DISABLED_ALPHA})/surface",
                    Contrast.overlay(scheme.onSurface, scheme.surface, RmTextEmphasis.DISABLED_ALPHA),
                    scheme.surface,
                    Contrast.LARGE_TEXT_MIN,
                ),
            )
            uiChecks.forEach { assertAtLeast(theme.id, it) }
        }
    }

    @Test
    fun darkCodeTokensMeetWcagOnEveryCodeBackground() {
        // 代码块底色是 surfaceContainer（HighlightCodeBlock 的容器背景）
        codeTokens(AtomOneDarkPalette).forEach { (token, color) ->
            themes.forEach { theme ->
                assertAtLeast(
                    theme.id,
                    Check(
                        "code/$token on surfaceContainer",
                        color,
                        theme.scheme.surfaceContainer,
                        Contrast.TEXT_MIN,
                    ),
                )
            }
        }
    }

    @Test
    fun darkQuoteAndInlineCodeStayReadable() {
        themes.forEach { theme ->
            val scheme = theme.scheme
            listOf(
                // 引用块正文（Markdown.kt 用 tertiary）
                Check("quote text(tertiary)/surfaceContainer", scheme.tertiary, scheme.surfaceContainer, Contrast.TEXT_MIN),
                // 引用块标记（MaterialMarkdown.kt 用 onSurfaceVariant）
                Check(
                    "quote marker(onSurfaceVariant)/surfaceContainer",
                    scheme.onSurfaceVariant,
                    scheme.surfaceContainer,
                    Contrast.UI_COMPONENT_MIN,
                ),
                // 链接（MaterialMarkdown.kt 用 primary）
                Check("link(primary)/surface", scheme.primary, scheme.surface, Contrast.TEXT_MIN),
                Check("inline code(primary)/surfaceContainer", scheme.primary, scheme.surfaceContainer, Contrast.TEXT_MIN),
            ).forEach { assertAtLeast(theme.id, it) }
        }
    }

    @Test
    fun amoledBlackBackgroundKeepsBodyTextReadable() {
        // Theme.kt 的 AMOLED 模式把 background/surface 直接换成纯黑，正文色不变
        themes.forEach { theme ->
            assertAtLeast(
                theme.id,
                Check(
                    "onSurface/amoledBlack",
                    theme.scheme.onSurface,
                    Color.Black,
                    Contrast.TEXT_MIN,
                ),
            )
        }
    }

    @Test
    fun calculatorMatchesWcagReferenceValues() {
        // 黑白是 21:1，同色是 1:1，这些是公式的固定参照点
        assertEquals(21.0, Contrast.ratio(Color.White, Color.Black), 0.01)
        assertEquals(1.0, Contrast.ratio(Color.Black, Color.Black), 0.01)
        // 灰底上的白字按 WCAG 约为 3.94:1（#767676 与白字）
        assertEquals(4.54, Contrast.ratio(Color.White, Color(0xFF767676)), 0.02)
        // 半透明合成：50% 白压在黑上得到 #7F7F7F，对比度约 5.32:1
        assertEquals(5.32, Contrast.overlayRatio(Color.White, Color.Black, 0.5f), 0.05)
    }

    @Test
    fun checkerWouldStillFlagTheOriginalDarkCodeCommentColor() {
        // 回归护栏：旧注释色 #5c6370 在最亮的深色代码底色上确实不达标，
        // 证明这套断言不是「改完就自动通过」的空检查。
        val worstBackground = themes
            .map { it.scheme.surfaceContainer }
            .maxByOrNull { Contrast.relativeLuminance(it) }!!
        val legacy = Contrast.ratio(Color(0xFF5C6370), worstBackground)
        assertTrue(
            "旧注释色应该不达标，实际 $legacy",
            legacy < Contrast.TEXT_MIN,
        )
        // 现在用的颜色达标
        assertTrue(
            "新注释色应该达标，实际 ${Contrast.ratio(Color(0xFF8B94A2), worstBackground)}",
            Contrast.ratio(Color(0xFF8B94A2), worstBackground) >= Contrast.TEXT_MIN,
        )
    }

    private fun textChecks(scheme: ColorScheme): List<Check> = listOf(
        // 正文
        Check("onBackground/background", scheme.onBackground, scheme.background, Contrast.TEXT_MIN),
        Check("onSurface/surface", scheme.onSurface, scheme.surface, Contrast.TEXT_MIN),
        // 次要文字
        Check("onSurfaceVariant/surfaceVariant", scheme.onSurfaceVariant, scheme.surfaceVariant, Contrast.TEXT_MIN),
        Check("onSurfaceVariant/surface", scheme.onSurfaceVariant, scheme.surface, Contrast.TEXT_MIN),
        Check("onSurfaceVariant/surfaceContainer", scheme.onSurfaceVariant, scheme.surfaceContainer, Contrast.TEXT_MIN),
        Check(
            "onSurfaceVariant/surfaceContainerHighest",
            scheme.onSurfaceVariant,
            scheme.surfaceContainerHighest,
            Contrast.TEXT_MIN,
        ),
        // 卡片 / 列表容器（CustomColors 用 surfaceContainer 与 surfaceBright）
        Check("onSurface/surfaceContainer", scheme.onSurface, scheme.surfaceContainer, Contrast.TEXT_MIN),
        Check("onSurface/surfaceContainerHigh", scheme.onSurface, scheme.surfaceContainerHigh, Contrast.TEXT_MIN),
        Check("onSurface/surfaceContainerHighest", scheme.onSurface, scheme.surfaceContainerHighest, Contrast.TEXT_MIN),
        Check("onSurface/surfaceBright", scheme.onSurface, scheme.surfaceBright, Contrast.TEXT_MIN),
        Check("onSurface/surfaceDim", scheme.onSurface, scheme.surfaceDim, Contrast.TEXT_MIN),
        // 错误色
        Check("error/surface", scheme.error, scheme.surface, Contrast.TEXT_MIN),
        Check("error/background", scheme.error, scheme.background, Contrast.TEXT_MIN),
        Check("onErrorContainer/errorContainer", scheme.onErrorContainer, scheme.errorContainer, Contrast.TEXT_MIN),
        // 强调色与容器
        Check("primary/surface", scheme.primary, scheme.surface, Contrast.TEXT_MIN),
        Check("onPrimary/primary", scheme.onPrimary, scheme.primary, Contrast.TEXT_MIN),
        Check(
            "onPrimaryContainer/primaryContainer",
            scheme.onPrimaryContainer,
            scheme.primaryContainer,
            Contrast.TEXT_MIN,
        ),
        Check(
            "onSecondaryContainer/secondaryContainer",
            scheme.onSecondaryContainer,
            scheme.secondaryContainer,
            Contrast.TEXT_MIN,
        ),
        Check(
            "onTertiaryContainer/tertiaryContainer",
            scheme.onTertiaryContainer,
            scheme.tertiaryContainer,
            Contrast.TEXT_MIN,
        ),
    )

    private fun codeTokens(palette: HighlightTextColorPalette): List<Pair<String, Color>> = listOf(
        "keyword" to palette.keyword,
        "string" to palette.string,
        "number" to palette.number,
        "comment" to palette.comment,
        "function" to palette.function,
        "operator" to palette.operator,
        "punctuation" to palette.punctuation,
        "className" to palette.className,
        "property" to palette.property,
        "boolean" to palette.boolean,
        "variable" to palette.variable,
        "tag" to palette.tag,
        "attrName" to palette.attrName,
        "attrValue" to palette.attrValue,
        "fallback" to palette.fallback,
    )

    private fun assertAtLeast(themeId: String, check: Check) {
        val ratio = Contrast.ratio(check.foreground, check.background)
        // 标签里带 %（如 disabled(onSurface38%)），不能整段丢给 String.format 当格式串
        val actual = "%.2f".format(Locale.ROOT, ratio)
        assertTrue(
            "深色主题 $themeId ${check.label} 对比度 $actual:1，低于要求的 ${check.min}:1",
            ratio >= check.min,
        )
    }
}
