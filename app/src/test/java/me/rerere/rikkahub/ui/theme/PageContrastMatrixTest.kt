package me.rerere.rikkahub.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * RM-019：深色模式「全页面」对比度矩阵。
 *
 * [DarkContrastTest] 管的是正文/次要文字/代码/引用这几组基础 token。但页面里真正画出来的
 * 还有一整层，之前没有进过任何断言：
 *
 * - M3 的容器色对：`onPrimaryContainer/primaryContainer`、`onSecondaryContainer/secondaryContainer`、
 *   `onTertiaryContainer/tertiaryContainer`、`onErrorContainer/errorContainer`
 *   （设置项、提示条、错误横幅、FilledTonal 按钮都落在这一层）；
 * - `inverseSurface/inverseOnSurface`（Snackbar、终端页的浮层、反色提示）；
 * - `surfaceContainerLow/Lowest`（设置页卡片、底部面板、文件预览底色）；
 * - `outline`（输入框、未选中控件的可识别边框，按 1.4.11 走 3:1）。
 *
 * 刻意**不**断言 `outlineVariant`：它只用于 `HorizontalDivider/VerticalDivider` 的默认颜色，
 * 属于装饰性分隔，Material 规范本身就把它放在 1.2~1.3:1（黑白色主题实测 1.19:1、樱花浅色 1.63:1）。
 * 给装饰线套 3:1 会逼着把分隔线画成输入框边框，既不是 1.4.11 的要求，也不是这套主题的设计意图。
 * 需要「靠边框识别控件」的地方用的是 `outline`，那一条在下面对应的用例里守 3:1。
 *
 * 这里的做法不是「每个页面截图量一遍」，而是把**页面实际用到的底色 → 前景色对**列成矩阵，
 * 对 7 套预设 × 明暗两套逐对算 WCAG。任何一处掉到阈值以下都会带着页面名和实测比值失败。
 *
 * 边界：矩阵按 token 计算，不覆盖「容器色上再叠一层半透明遮罩」的组合；这类组合由
 * [Contrast.overlayRatio] 的用例单独覆盖（如文本选中态、禁用态）。
 */
class PageContrastMatrixTest {

    private data class PageSurface(
        val page: String,
        val background: Color,
        val surfaceName: String,
    )

    private data class ColorPair(val what: String, val fg: Color, val bg: Color, val min: Double)

    private val schemes: List<Pair<String, ColorScheme>> by lazy {
        PresetThemes.flatMap { preset ->
            listOf(
                "${preset.id}/light" to preset.standardLight,
                "${preset.id}/dark" to preset.standardDark,
            )
        }
    }

    /** 页面实际用到的底：值都取自对应页面里的 containerColor，不是另造一套。 */
    private fun pages(scheme: ColorScheme): List<PageSurface> = listOf(
        PageSurface("聊天页", scheme.surface, "surface"),
        PageSurface("设置首页/记忆中心/备份/搜索/收藏/关于", scheme.surface, "surface"),
        PageSurface("设置分组卡片、记忆详情、模型编辑", scheme.surfaceContainerLow, "surfaceContainerLow"),
        PageSurface("卡片内二级容器、消息操作菜单", scheme.surfaceContainer, "surfaceContainer"),
        PageSurface("对话框、底部面板", scheme.surfaceContainerHigh, "surfaceContainerHigh"),
        PageSurface("文件预览、全屏查看", scheme.surfaceContainerLowest, "surfaceContainerLowest"),
        PageSurface("终端页、Snackbar 等反色层", scheme.inverseSurface, "inverseSurface"),
    )

    @Test
    fun secondaryTextIsReadableOnEveryPageSurface() {
        assertEquals("必须覆盖 7 套预设的明暗两套配色", 14, schemes.size)
        schemes.forEach { (label, scheme) ->
            pages(scheme).forEach { page ->
                val fg = if (page.surfaceName ==
                    "inverseSurface") {
                    scheme.inverseOnSurface
                } else {
                    RmTextEmphasis.secondary(scheme)
                }
                assertRatio(
                    label,
                    ColorPair("${page.page}：次要文字", fg, page.background, Contrast.TEXT_MIN),
                )
            }
        }
    }

    @Test
    fun bodyTextIsReadableOnEveryPageSurface() {
        schemes.forEach { (label, scheme) ->
            pages(scheme).forEach { page ->
                val fg = if (page.surfaceName == "inverseSurface") scheme.inverseOnSurface else scheme.onSurface
                assertRatio(label, ColorPair("${page.page}：正文", fg, page.background, Contrast.TEXT_MIN))
            }
        }
    }

    @Test
    fun containerPairsMeetTextContrast() {
        schemes.forEach { (label, scheme) ->
            listOf(
                ColorPair(
                    "设置项/提示条 onPrimaryContainer",
                    scheme.onPrimaryContainer,
                    scheme.primaryContainer,
                    Contrast.TEXT_MIN
                ),
                ColorPair(
                    "FilledTonal 按钮 onSecondaryContainer",
                    scheme.onSecondaryContainer,
                    scheme.secondaryContainer,
                    Contrast.TEXT_MIN
                ),
                ColorPair(
                    "警告横幅 onTertiaryContainer",
                    scheme.onTertiaryContainer,
                    scheme.tertiaryContainer,
                    Contrast.TEXT_MIN
                ),
                ColorPair("错误横幅 onErrorContainer", scheme.onErrorContainer, scheme.errorContainer, Contrast.TEXT_MIN),
                ColorPair("反色提示 inverseOnSurface", scheme.inverseOnSurface, scheme.inverseSurface, Contrast.TEXT_MIN),
                // 搜索命中只换底色时，正文色在黑色主题浅色方案里是深灰压深灰（1.57:1）；
                // SearchPage.kt:305 连同文字一起换成 onTertiaryContainer，这里断言的就是实际那一对。
                ColorPair(
                    "搜索命中高亮 onTertiaryContainer/tertiaryContainer",
                    scheme.onTertiaryContainer,
                    scheme.tertiaryContainer,
                    Contrast.TEXT_MIN,
                ),
            ).forEach { assertRatio(label, it) }
        }
    }

    @Test
    fun inputBordersMeetThreeToOne() {
        schemes.forEach { (label, scheme) ->
            listOf(
                ColorPair("输入框边框 outline/surface", scheme.outline, scheme.surface, Contrast.UI_COMPONENT_MIN),
                ColorPair(
                    "输入框边框 outline/surfaceContainerLow",
                    scheme.outline,
                    scheme.surfaceContainerLow,
                    Contrast.UI_COMPONENT_MIN,
                ),
            ).forEach { assertRatio(label, it) }
        }
    }

    @Test
    fun secondaryTextUsesTheSurfaceVariantTokenWithoutExtraAlpha() {
        // 「弱化」只能靠 onSurfaceVariant 这一档 token，不允许再压透明度：
        // 一旦有人改回半透明，上面「每页 4.5:1」的断言会失去与实际绘制一致的依据。
        schemes.forEach { (label, scheme) ->
            assertEquals(
                "$label：次要文字必须是不透明的 onSurfaceVariant",
                1f,
                RmTextEmphasis.secondary(scheme).alpha,
                0.0001f,
            )
            assertEquals(
                "$label：次要文字必须是 onSurfaceVariant，而不是自造灰",
                scheme.onSurfaceVariant,
                RmTextEmphasis.secondary(scheme),
            )
        }
    }

    private fun assertRatio(themeLabel: String, pair: ColorPair) {
        val ratio = Contrast.ratio(pair.fg, pair.bg)
        assertTrue(
            String.format(
                Locale.US,
                "%s · %s 只有 %.2f:1，低于 %.1f:1（前景 #%08X，底色 #%08X）",
                themeLabel,
                pair.what,
                ratio,
                pair.min,
                pair.fg.value.toLong().toInt(),
                pair.bg.value.toLong().toInt(),
            ),
            ratio >= pair.min,
        )
    }
}
