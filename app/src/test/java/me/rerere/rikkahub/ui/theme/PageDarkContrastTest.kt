package me.rerere.rikkahub.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * RM-019：深色模式「页面级」对比度。
 *
 * [#230] 的 [DarkContrastTest] 只对配色 token 逐对算分；这里把断言落到具体页面与状态上：
 * 聊天页、设置页、主题页、文件页、关于页的正常 / 加载 / 错误 / 空状态，各自正文 ≥4.5:1，
 * 图标 / 边框 / 选中态 ≥3:1。
 *
 * 每条 check 的前景/背景 slot 都对照对应页面 Composable 里实际取用的 colorScheme 字段
 * （见各页面文件），不是另起一套测试专用配色。要修的是不合格的真实配色，不能下调阈值。
 *
 * 这些都是纯 Kotlin / Compose 数据，JVM 单测即可跑，不需要模拟器。
 */
class PageDarkContrastTest {

    private enum class State { Normal, Loading, Error, Empty }

    private data class Check(
        val label: String,
        val fg: ColorScheme.() -> Color,
        val bg: ColorScheme.() -> Color,
        val min: Double,
        val alpha: Float = 1f,
    )

    private data class PageSpec(
        val page: String,
        val state: State,
        val checks: List<Check>,
    )

    private val darkSchemes: List<Pair<String, ColorScheme>> by lazy {
        PresetThemes.map { it.id to it.standardDark }
    }

    /** 五个目标页面 × 四种状态实际取用的配色组合。 */
    private val specs: List<PageSpec> = listOf(
        // 聊天页
        PageSpec("chat", State.Normal, listOf(
            Check("正文 onSurface/surface", { onSurface }, { surface }, Contrast.TEXT_MIN),
            Check("次要信息 onSurfaceVariant/surfaceContainer", { onSurfaceVariant }, { surfaceContainer }, Contrast.TEXT_MIN),
            Check("链接/选中 primary/surface", { primary }, { surface }, Contrast.UI_COMPONENT_MIN),
        )),
        PageSpec("chat", State.Loading, listOf(
            Check("加载占位次要文字 onSurfaceVariant/surfaceContainerHigh", { onSurfaceVariant }, { surfaceContainerHigh }, Contrast.TEXT_MIN),
            Check("进度指示 primary/surface", { primary }, { surface }, Contrast.UI_COMPONENT_MIN),
        )),
        PageSpec("chat", State.Error, listOf(
            Check("错误标题 onErrorContainer/errorContainer", { onErrorContainer }, { errorContainer }, Contrast.TEXT_MIN),
            Check("错误正文 onErrorContainer@0.8/errorContainer", { onErrorContainer }, { errorContainer }, Contrast.TEXT_MIN, alpha = 0.8f),
            Check("错误图标 onErrorContainer/errorContainer", { onErrorContainer }, { errorContainer }, Contrast.UI_COMPONENT_MIN),
        )),
        PageSpec("chat", State.Empty, listOf(
            Check("空态文案 onSurfaceVariant/surface", { onSurfaceVariant }, { surface }, Contrast.TEXT_MIN),
            Check("空态图标 onPrimaryContainer/primaryContainer", { onPrimaryContainer }, { primaryContainer }, Contrast.UI_COMPONENT_MIN),
        )),

        // 设置页
        PageSpec("settings", State.Normal, listOf(
            Check("正文 onSurface/surface", { onSurface }, { surface }, Contrast.TEXT_MIN),
            Check("次要信息 onSurfaceVariant/surfaceContainer", { onSurfaceVariant }, { surfaceContainer }, Contrast.TEXT_MIN),
            Check("分组图标 onPrimaryContainer/primaryContainer", { onPrimaryContainer }, { primaryContainer }, Contrast.UI_COMPONENT_MIN),
            Check("分组图标 onSecondaryContainer/secondaryContainer", { onSecondaryContainer }, { secondaryContainer }, Contrast.UI_COMPONENT_MIN),
            Check("分组图标 onTertiaryContainer/tertiaryContainer", { onTertiaryContainer }, { tertiaryContainer }, Contrast.UI_COMPONENT_MIN),
        )),
        PageSpec("settings", State.Loading, listOf(
            Check("加载占位次要文字 onSurfaceVariant/surfaceContainerHigh", { onSurfaceVariant }, { surfaceContainerHigh }, Contrast.TEXT_MIN),
        )),
        PageSpec("settings", State.Error, listOf(
            Check("错误标题 onErrorContainer/errorContainer", { onErrorContainer }, { errorContainer }, Contrast.TEXT_MIN),
            Check("错误正文 onErrorContainer@0.8/errorContainer", { onErrorContainer }, { errorContainer }, Contrast.TEXT_MIN, alpha = 0.8f),
        )),
        PageSpec("settings", State.Empty, listOf(
            Check("空态文案 onSurfaceVariant/surface", { onSurfaceVariant }, { surface }, Contrast.TEXT_MIN),
        )),

        // 主题页
        PageSpec("theme", State.Normal, listOf(
            Check("标题/说明 onSurfaceVariant/surface", { onSurfaceVariant }, { surface }, Contrast.TEXT_MIN),
            Check("选中/强调 primary/surface", { primary }, { surface }, Contrast.UI_COMPONENT_MIN),
            Check("预览容器 onSurface/surfaceContainer", { onSurface }, { surfaceContainer }, Contrast.TEXT_MIN),
        )),
        PageSpec("theme", State.Empty, listOf(
            Check("自定义主题空态 onSurfaceVariant/surface", { onSurfaceVariant }, { surface }, Contrast.TEXT_MIN),
        )),

        // 文件页
        PageSpec("files", State.Normal, listOf(
            Check("文件元信息 onSurfaceVariant/surfaceContainerHigh", { onSurfaceVariant }, { surfaceContainerHigh }, Contrast.TEXT_MIN),
            Check("归属标签 primary/surfaceContainerHigh", { primary }, { surfaceContainerHigh }, Contrast.TEXT_MIN),
            Check("缩略图占位 onSurfaceVariant/surfaceContainerHigh", { onSurfaceVariant }, { surfaceContainerHigh }, Contrast.UI_COMPONENT_MIN),
        )),
        PageSpec("files", State.Loading, listOf(
            Check("进度指示 primary/surface", { primary }, { surface }, Contrast.UI_COMPONENT_MIN),
        )),
        PageSpec("files", State.Empty, listOf(
            Check("空态文案 onSurfaceVariant/surface", { onSurfaceVariant }, { surface }, Contrast.TEXT_MIN),
            Check("空态图标 onPrimaryContainer/primaryContainer", { onPrimaryContainer }, { primaryContainer }, Contrast.UI_COMPONENT_MIN),
        )),

        // 关于页
        PageSpec("about", State.Normal, listOf(
            Check("正文 onSurface/surface", { onSurface }, { surface }, Contrast.TEXT_MIN),
            Check("次要信息 onSurfaceVariant/surface", { onSurfaceVariant }, { surface }, Contrast.TEXT_MIN),
            Check("链接 tertiary/surface", { tertiary }, { surface }, Contrast.TEXT_MIN),
            Check("条目图标 onPrimaryContainer/primaryContainer", { onPrimaryContainer }, { primaryContainer }, Contrast.UI_COMPONENT_MIN),
            Check("条目图标 onTertiaryContainer/tertiaryContainer", { onTertiaryContainer }, { tertiaryContainer }, Contrast.UI_COMPONENT_MIN),
        )),
    )

    @Test
    fun everyTargetPageAndStateIsCovered() {
        val pages = specs.map { it.page }.toSet()
        assertEquals(setOf("chat", "settings", "theme", "files", "about"), pages)
        State.values().forEach { state ->
            assertTrue("状态 $state 至少要覆盖一个页面", specs.any { it.state == state })
        }
        // 主题页/关于页不单独走加载与错误态，这里固定记录覆盖范围，避免日后误以为漏了。
        val covered = specs.groupBy { it.page }.mapValues { (_, v) -> v.map { it.state }.toSet() }
        assertEquals(setOf(State.Normal, State.Loading, State.Error, State.Empty), covered.getValue("chat"))
        assertEquals(setOf(State.Normal, State.Loading, State.Error, State.Empty), covered.getValue("settings"))
        assertEquals(setOf(State.Normal, State.Empty), covered.getValue("theme"))
        assertEquals(setOf(State.Normal, State.Loading, State.Empty), covered.getValue("files"))
        assertEquals(setOf(State.Normal), covered.getValue("about"))
    }

    @Test
    fun darkPageSurfacesMeetWcagOnEveryPreset() {
        darkSchemes.forEach { (themeId, scheme) ->
            specs.forEach { spec ->
                spec.checks.forEach { check ->
                    val background = check.bg(scheme)
                    val foreground = if (check.alpha < 1f) {
                        Contrast.overlay(check.fg(scheme), background, check.alpha)
                    } else {
                        check.fg(scheme)
                    }
                    val ratio = Contrast.ratio(foreground, background)
                    val actual = "%.2f".format(Locale.ROOT, ratio)
                    assertTrue(
                        "深色主题 $themeId 页面 ${spec.page}/${spec.state} ${check.label} " +
                            "对比度 $actual:1，低于要求的 ${check.min}:1",
                        ratio >= check.min,
                    )
                }
            }
        }
    }

    @Test
    fun errorBodyAtEightyPercentStillHoldsInDark() {
        // ErrorCard 正文用 onErrorContainer.copy(alpha = 0.8f)；单独钉住这条半透明组合，
        // 防止有人把透明度再调低或换成更浅的容器色。
        darkSchemes.forEach { (themeId, scheme) ->
            val foreground = Contrast.overlay(scheme.onErrorContainer, scheme.errorContainer, 0.8f)
            val ratio = Contrast.ratio(foreground, scheme.errorContainer)
            assertTrue(
                "深色主题 $themeId 错误正文 80% 对比度 ${"%.2f".format(Locale.ROOT, ratio)}:1",
                ratio >= Contrast.TEXT_MIN,
            )
        }
    }
}
