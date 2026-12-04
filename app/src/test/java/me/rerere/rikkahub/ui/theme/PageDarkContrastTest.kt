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
 * 聊天页（用户/助手气泡、引用、行内代码、选中态、禁用态）、设置页（分组标题/行标题/描述/开关）、
 * 会话列表（标题/选中行/置顶图标/日期头）、抽屉、底栏（输入区/发送/停止）以及主题页、文件页、
 * 关于页的正常 / 加载 / 错误 / 空状态，各自正文 ≥4.5:1，图标 / 边框 / 选中态 / 禁用态 ≥3:1。
 *
 * 仍未覆盖（如实记录，不要当成已验收）：会话行的时间戳与未读徽标（当前产品没有渲染这两个元素）、
 * 用户气泡内部的选中高亮（全局选中色在 primaryContainer 上最高只有约 2.4:1，见测试说明）、
 * 输入框描边（outlineVariant@50%，装饰性）、真机观感。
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
            // 助手消息：气泡底色 surfaceContainerHigh（ChatMessageBubble 的 color）
            Check("助手正文 onSurface/surfaceContainerHigh", { onSurface }, { surfaceContainerHigh }, Contrast.TEXT_MIN),
            Check("助手正文 onSurface/surfaceContainerHigh（无气泡时直接落在 surface）", { onSurface }, { surface }, Contrast.TEXT_MIN),
            Check("助手元信息 onSurfaceVariant/surfaceContainerHigh", { onSurfaceVariant }, { surfaceContainerHigh }, Contrast.UI_COMPONENT_MIN),
            // 用户消息：气泡底色 primaryContainer
            Check("用户正文 onPrimaryContainer/primaryContainer", { onPrimaryContainer }, { primaryContainer }, Contrast.TEXT_MIN),
            // 引用块：正文 tertiary + 标记 onSurfaceVariant，底色 surfaceContainer（MaterialMarkdown）
            Check("引用正文 tertiary/surfaceContainer", { tertiary }, { surfaceContainer }, Contrast.TEXT_MIN),
            Check("引用标记 onSurfaceVariant/surfaceContainer", { onSurfaceVariant }, { surfaceContainer }, Contrast.UI_COMPONENT_MIN),
            // 行内代码：primary on surfaceContainer
            Check("行内代码 primary/surfaceContainer", { primary }, { surfaceContainer }, Contrast.TEXT_MIN),
            // 选中态：深色统一 primary@DARK_TEXT_SELECTION_ALPHA，正文实际落在气泡与输入框底色上
            Check(
                "选中底色 primary@${Contrast.DARK_TEXT_SELECTION_ALPHA}/surfaceContainerHigh",
                { primary },
                { surfaceContainerHigh },
                Contrast.UI_COMPONENT_MIN,
                alpha = Contrast.DARK_TEXT_SELECTION_ALPHA,
            ),
            Check(
                "选中底色 primary@${Contrast.DARK_TEXT_SELECTION_ALPHA}/surfaceContainerLow",
                { primary },
                { surfaceContainerLow },
                Contrast.UI_COMPONENT_MIN,
                alpha = Contrast.DARK_TEXT_SELECTION_ALPHA,
            ),
            Check(
                "选中底色 primary@${Contrast.DARK_TEXT_SELECTION_ALPHA}/surface",
                { primary },
                { surface },
                Contrast.UI_COMPONENT_MIN,
                alpha = Contrast.DARK_TEXT_SELECTION_ALPHA,
            ),
            // 禁用态：操作区图标用 RmTextEmphasis.disabled，落在气泡底 surfaceContainerHigh 上
            Check(
                "禁用态 onSurface@${RmTextEmphasis.DISABLED_ALPHA}/surfaceContainerHigh",
                { onSurface },
                { surfaceContainerHigh },
                Contrast.UI_COMPONENT_MIN,
                alpha = RmTextEmphasis.DISABLED_ALPHA,
            ),
            Check(
                "禁用态 onSurface@${RmTextEmphasis.DISABLED_ALPHA}/surface",
                { onSurface },
                { surface },
                Contrast.UI_COMPONENT_MIN,
                alpha = RmTextEmphasis.DISABLED_ALPHA,
            ),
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
            // CardGroup 的分组标题走 primary（titleSmallEmphasized），落在页面底色上
            Check("分组标题 primary/surface", { primary }, { surface }, Contrast.TEXT_MIN),
            // 列表行底色是 CustomColors.listItemColors.containerColor = surfaceBright
            Check("行标题 onSurface/surfaceBright", { onSurface }, { surfaceBright }, Contrast.TEXT_MIN),
            Check("行描述 onSurfaceVariant/surfaceBright", { onSurfaceVariant }, { surfaceBright }, Contrast.TEXT_MIN),
            // 开关：选中态轨道 primary、拇指 onPrimary；关闭态描边改为 onSurfaceVariant（见 CardGroup.switchItem）
            Check("开关选中轨道 primary/surfaceBright", { primary }, { surfaceBright }, Contrast.UI_COMPONENT_MIN),
            Check("开关选中拇指 onPrimary/primary", { onPrimary }, { primary }, Contrast.UI_COMPONENT_MIN),
            Check("开关关闭描边 onSurfaceVariant/surfaceBright", { onSurfaceVariant }, { surfaceBright }, Contrast.UI_COMPONENT_MIN),
            Check(
                "开关关闭图标 onSurfaceVariant/surfaceContainerHighest",
                { onSurfaceVariant },
                { surfaceContainerHighest },
                Contrast.UI_COMPONENT_MIN,
            ),
            // 禁用行（enabled = false 的开关行）
            Check(
                "禁用行 onSurface@${RmTextEmphasis.DISABLED_ALPHA}/surfaceBright",
                { onSurface },
                { surfaceBright },
                Contrast.UI_COMPONENT_MIN,
                alpha = RmTextEmphasis.DISABLED_ALPHA,
            ),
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

        // 会话列表（聊天抽屉里的会话行，ConversationList.kt）
        PageSpec("conversationList", State.Normal, listOf(
            // 抽屉底板是 ModalDrawerSheet 默认的 surfaceContainerLow
            Check("标题 onSurface/surfaceContainerLow", { onSurface }, { surfaceContainerLow }, Contrast.TEXT_MIN),
            // 选中行底色改成显式的 surfaceVariant
            Check("选中行标题 onSurface/surfaceVariant", { onSurface }, { surfaceVariant }, Contrast.TEXT_MIN),
            Check("未选中行置顶图标 primary/surfaceContainerLow", { primary }, { surfaceContainerLow }, Contrast.UI_COMPONENT_MIN),
            Check("选中行置顶图标 primary/surfaceVariant", { primary }, { surfaceVariant }, Contrast.UI_COMPONENT_MIN),
            // 日期分组头 / 置顶分组头：labelLarge + primary
            Check("日期分组头 primary/surfaceContainerLow", { primary }, { surfaceContainerLow }, Contrast.TEXT_MIN),
            Check("空会话提示 onSurface/surfaceContainerLow", { onSurface }, { surfaceContainerLow }, Contrast.TEXT_MIN),
        )),
        PageSpec("conversationList", State.Empty, listOf(
            Check("空列表文案 onSurface/surfaceContainerLow", { onSurface }, { surfaceContainerLow }, Contrast.TEXT_MIN),
        )),

        // 抽屉（DrawerEntry / 文件夹片 / 快速操作按钮，ChatDrawer.kt）
        PageSpec("drawer", State.Normal, listOf(
            Check("入口文字 onSurface/surfaceContainerLow", { onSurface }, { surfaceContainerLow }, Contrast.TEXT_MIN),
            Check("入口图标 onSurface/surfaceContainerLow", { onSurface }, { surfaceContainerLow }, Contrast.UI_COMPONENT_MIN),
            Check("行尾图标 onSurfaceVariant/surfaceContainerLow", { onSurfaceVariant }, { surfaceContainerLow }, Contrast.UI_COMPONENT_MIN),
            Check("文件夹片选中 onSecondaryContainer/secondaryContainer", { onSecondaryContainer }, { secondaryContainer }, Contrast.TEXT_MIN),
            Check("文件夹片未选中 onSurface/surfaceContainerLow", { onSurface }, { surfaceContainerLow }, Contrast.TEXT_MIN),
            Check("快速操作图标 onSurface/primaryContainer", { onSurface }, { primaryContainer }, Contrast.UI_COMPONENT_MIN),
        )),

        // 底栏（聊天输入区，ChatInput.kt）
        PageSpec("bottomBar", State.Normal, listOf(
            Check("输入正文 onSurface/surfaceContainerLow", { onSurface }, { surfaceContainerLow }, Contrast.TEXT_MIN),
            Check("占位提示 onSurfaceVariant/surfaceContainerLow", { onSurfaceVariant }, { surfaceContainerLow }, Contrast.TEXT_MIN),
            Check("发送图标 onPrimary/primary", { onPrimary }, { primary }, Contrast.UI_COMPONENT_MIN),
            Check("停止生成按钮 onErrorContainer/errorContainer", { onErrorContainer }, { errorContainer }, Contrast.TEXT_MIN),
            Check("附件/模式图标 primary/surfaceContainerHigh", { primary }, { surfaceContainerHigh }, Contrast.UI_COMPONENT_MIN),
        )),
        PageSpec("bottomBar", State.Empty, listOf(
            // 空输入时发送按钮走 RmTextEmphasis.disabled，底色 surfaceContainerHigh
            Check(
                "禁用发送图标 onSurface@${RmTextEmphasis.DISABLED_ALPHA}/surfaceContainerHigh",
                { onSurface },
                { surfaceContainerHigh },
                Contrast.UI_COMPONENT_MIN,
                alpha = RmTextEmphasis.DISABLED_ALPHA,
            ),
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
        assertEquals(
            setOf("chat", "settings", "conversationList", "drawer", "bottomBar", "theme", "files", "about"),
            pages,
        )
        State.values().forEach { state ->
            assertTrue("状态 $state 至少要覆盖一个页面", specs.any { it.state == state })
        }
        // 主题页/关于页不单独走加载与错误态，这里固定记录覆盖范围，避免日后误以为漏了。
        val covered = specs.groupBy { it.page }.mapValues { (_, v) -> v.map { it.state }.toSet() }
        assertEquals(setOf(State.Normal, State.Loading, State.Error, State.Empty), covered.getValue("chat"))
        assertEquals(setOf(State.Normal, State.Loading, State.Error, State.Empty), covered.getValue("settings"))
        assertEquals(setOf(State.Normal, State.Empty), covered.getValue("theme"))
        assertEquals(setOf(State.Normal, State.Loading, State.Empty), covered.getValue("files"))
        assertEquals(setOf(State.Normal, State.Empty), covered.getValue("conversationList"))
        assertEquals(setOf(State.Normal), covered.getValue("drawer"))
        assertEquals(setOf(State.Normal, State.Empty), covered.getValue("bottomBar"))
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

    @Test
    fun darkBubblesStayReadableAtEveryBubbleOpacity() {
        // 设置项「气泡不透明度」可以在 10%–100% 之间调（SettingPreferencesUIPage 的 Slider）。
        // 气泡底色是 primaryContainer / surfaceContainerHigh 乘透明度后压在 surface 上，
        // 所以最淡的那一档必须单独算：正文色不变，底色的合成结果变了。
        darkSchemes.forEach { (themeId, scheme) ->
            listOf(1f, 0.5f, 0.1f).forEach { opacity ->
                val userBackground = Contrast.overlay(scheme.primaryContainer, scheme.surface, opacity)
                val userRatio = Contrast.ratio(scheme.onPrimaryContainer, userBackground)
                assertTrue(
                    "深色主题 $themeId 气泡不透明度 ${(opacity * 100).toInt()}% 用户正文对比度 " +
                        "${"%.2f".format(Locale.ROOT, userRatio)}:1",
                    userRatio >= Contrast.TEXT_MIN,
                )
                val assistantBackground = Contrast.overlay(scheme.surfaceContainerHigh, scheme.surface, opacity)
                val assistantRatio = Contrast.ratio(scheme.onSurface, assistantBackground)
                assertTrue(
                    "深色主题 $themeId 气泡不透明度 ${(opacity * 100).toInt()}% 助手正文对比度 " +
                        "${"%.2f".format(Locale.ROOT, assistantRatio)}:1",
                    assistantRatio >= Contrast.TEXT_MIN,
                )
            }
        }
    }
}
