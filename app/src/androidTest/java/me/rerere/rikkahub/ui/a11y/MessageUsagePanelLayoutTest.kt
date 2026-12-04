package me.rerere.rikkahub.ui.a11y

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.rerere.ai.core.TokenUsage
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.message.MessageUsageContent
import me.rerere.rikkahub.ui.components.message.buildMessageUsagePanelData
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * RM-014：用量面板在窄屏 + 200% 字号下的真实排版。
 *
 * 纯函数测试只能证明「算出来该竖排」，这里用 Compose 规则真正把面板按 320dp 宽、
 * fontScale=2 渲染一遍，断言：
 * 1. 上下文占用、缓存命中率、速度、耗时都还在（没有被挤掉/裁掉）；
 * 2. 两列指标在这种宽度下确实换成上下两行，而不是叠在一起。
 *
 * 运行需要模拟器（`connectedGithubDebugAndroidTest`），由 CI 的 RM-021 工作流承接。
 */
@RunWith(AndroidJUnit4::class)
class MessageUsagePanelLayoutTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()

    private val data = buildMessageUsagePanelData(
        lastUsage = TokenUsage(
            promptTokens = 144_100,
            completionTokens = 1_200,
            cachedTokens = 143_420,
            cacheWriteTokens = 0,
        ),
        total = TokenUsage(
            promptTokens = 288_200,
            completionTokens = 2_400,
            cachedTokens = 286_840,
        ),
        steps = 2,
        durationMillis = 5_200,
        contextWindow = 1_000_000,
    )!!

    /**
     * 按指定 dp 宽度渲染面板。
     *
     * 模拟器窗口只有 320~411dp，直接 `width(600.dp)` 会被父约束夹回屏宽，量到的还是窄屏排版。
     * 这里把密度按 `窗口宽度 / 目标宽度` 缩小，让 600dp 正好铺满窗口：dp 尺寸、字号比例、
     * 换行行为都不变，只是整体等比缩放，能在一台窄屏模拟器上验证平板/横屏的排布。
     */
    private fun showPanel(fontScale: Float, widthDp: Int) {
        compose.setContent {
            val base = LocalDensity.current
            val windowDp = LocalConfiguration.current.screenWidthDp.toFloat().coerceAtLeast(1f)
            val fit = (windowDp / widthDp).coerceAtMost(1f)
            CompositionLocalProvider(
                LocalDensity provides Density(base.density * fit, fontScale)
            ) {
                MaterialExpressiveTheme {
                    Box(
                        Modifier
                            .width(widthDp.dp)
                            .height(2000.dp)
                            .background(Color.White)
                    ) {
                        MessageUsageContent(data = data, maxHeight = 2000.dp)
                    }
                }
            }
        }
    }

    /**
     * 文案有没有被横向挤掉。
     *
     * 只看 `didOverflowWidth`：`hasVisualOverflow` 在 200% 字号下会因为行高约束置位，
     * 即使标签完整也会报「溢出」，拿它当截断判据会得到假阳（实测确认过一次）。
     */
    private fun SemanticsNodeInteraction.textOverflowWidth(): Boolean {
        val results = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        val bounds = getUnclippedBoundsInRoot()
        results.forEach {
            println(
                "[usage-panel] text='" + it.layoutInput.text.text.replace('\n', ' ') +
                    "' size=${it.size.width}x${it.size.height}" +
                    " maxWidth=${it.layoutInput.constraints.maxWidth}" +
                    " lines=${it.lineCount}" +
                    " overflowW=${it.didOverflowWidth} overflowH=${it.didOverflowHeight}" +
                    " bounds=${bounds.left}..${bounds.right}",
            )
        }
        // 只看「真的画到约束边上」的情况：整行没有占满约束时 Compose 仍可能把
        // didOverflowWidth 置位（实测 200% 字号下 161px 文案、280px 约束也报 true），
        // 直接 any { it.didOverflowWidth } 会得到假阳。真正的省略号截断一定把宽度撑到约束上限。
        return results.any { result ->
            val maxWidth = result.layoutInput.constraints.maxWidth
            maxWidth != Constraints.Infinity && result.didOverflowWidth && result.size.width >= maxWidth - 1
        }
    }

    @Test
    fun narrowScreenAtTwoHundredPercentKeepsEveryHeadlineValue() {
        showPanel(fontScale = 2f, widthDp = 320)

        listOf(
            R.string.chat_message_usage_panel_context,
            R.string.chat_message_usage_panel_cache_hit,
            R.string.chat_message_usage_speed,
            R.string.chat_message_usage_duration,
        ).forEach { id ->
            compose.onNodeWithText(context.getString(id)).assertIsDisplayed()
        }
        // 命中率是算出来的百分比，不是「未上报」
        compose.onNodeWithText("99.53%").assertIsDisplayed()

        // 数值行本身也要在：面板里的「已用」是 prompt + completion（144,100 + 1,200），
        // 只断言标题会让「数值被挤掉」这种回归从用例底下溜过去
        val contextValue = compose.onNodeWithText("145.3K / 1M")
        contextValue.assertIsDisplayed()
        assertFalse("上下文数值被横向截断", contextValue.textOverflowWidth())
        assertTrue(
            "上下文数值越出 320dp 屏幕：${contextValue.getUnclippedBoundsInRoot()}",
            contextValue.getUnclippedBoundsInRoot().right.value <= 320f,
        )
        assertFalse("命中率被横向截断", compose.onNodeWithText("99.53%").textOverflowWidth())
    }

    @Test
    fun metricsStackInsteadOfOverlappingAtTwoHundredPercent() {
        showPanel(fontScale = 2f, widthDp = 320)

        val speed = compose.onNodeWithText(context.getString(R.string.chat_message_usage_speed))
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val duration = compose.onNodeWithText(context.getString(R.string.chat_message_usage_duration))
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        assertTrue(
            "200% 字号下速度与耗时应上下排布：speed=$speed duration=$duration",
            duration.top >= speed.bottom - 1.dp,
        )
    }

    @Test
    fun wideScreenKeepsTheTwoMetricsSideBySide() {
        showPanel(fontScale = 1f, widthDp = 600)

        val speed = compose.onNodeWithText(context.getString(R.string.chat_message_usage_speed))
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val duration = compose.onNodeWithText(context.getString(R.string.chat_message_usage_duration))
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        assertTrue(
            "宽屏下速度与耗时应在同一行：speed=$speed duration=$duration",
            duration.left >= speed.right - 1.dp,
        )
    }
}
