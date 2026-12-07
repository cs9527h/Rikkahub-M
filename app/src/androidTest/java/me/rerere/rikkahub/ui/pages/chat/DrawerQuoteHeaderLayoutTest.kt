package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

/**
 * 抽屉「昵称 + 每日一句」排版的几何回归（2.3.1 每日一句专项）。
 *
 * 实机反馈：42 字、占三行的新闻式长句把侧栏头部的呼吸感压没了。这个测试把验收清单里
 * 与布局有关的部分钉死：
 * 1. 正常字号下，契约允许的最长中文句子只占两行（不缩字号、不靠视觉截断凑合）；
 * 2. 即使上游漏了长度收敛，排版层也只显示两行，不会把头部撑成三行；
 * 3. 200% 系统字号下最多三行，且始终不越出 320dp 窄屏；
 * 4. 头像不与文字列重叠，昵称与短句左对齐到同一条边，长昵称自己省略而不挤走编辑图标；
 * 5. 关闭开关显示问候、开启但未生成显示配置提示，两种情况都只占一行。
 */
class DrawerQuoteHeaderLayoutTest {
    @get:Rule val compose = createComposeRule()

    /** 契约允许的最长中文句子：24 字。 */
    private val longestChineseQuote = "生活不是等待风暴过去而是学会在雨中跳舞然后慢慢"

    /** 实机反馈的原句，42 字，正常流程不该再出现这个长度。 */
    private val reportedLongQuote = "红海与印尼近海珊瑚礁里新发现的五种微型海马，最大的也不到二点五厘米。"

    private fun content(
        quote: String,
        quoteEnabled: Boolean = true,
        nickname: String = "曹朔",
        width: Int = 320,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = fontScale),
            ) {
                MaterialExpressiveTheme {
                    Column {
                        // 单行标尺：与短句同 style 的一枚汉字，高度 = 一行
                        Text(
                            text = "参",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            modifier = Modifier.testTag("quote_line_reference"),
                        )
                        Text(
                            text = "参",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            modifier = Modifier.testTag("name_line_reference"),
                        )
                        Box(Modifier.width(width.dp).testTag("drawer_container")) {
                            DrawerQuoteHeader(
                                nickname = nickname,
                                quote = quote,
                                quoteEnabled = quoteEnabled,
                                onEditNickname = {},
                                onOpenQuoteSettings = {},
                                avatar = {
                                    Box(
                                        Modifier
                                            .size(50.dp)
                                            .background(Color.LightGray)
                                            .testTag("drawer_avatar"),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // DpRect 没有 width/height 属性，这里统一用右下 - 左上求尺寸
    private fun DpRect.heightDp(): Float = (bottom - top).value

    private fun quoteLineHeight(): Float =
        compose.onNodeWithTag("quote_line_reference").getUnclippedBoundsInRoot().heightDp()

    private fun nameLineHeight(): Float =
        compose.onNodeWithTag("name_line_reference").getUnclippedBoundsInRoot().heightDp()

    @Test
    fun normalFontKeepsLongestQuoteAtTwoLines() {
        content(quote = longestChineseQuote, fontScale = 1f)

        val quote = compose.onNodeWithTag("drawer_daily_quote").getUnclippedBoundsInRoot()
        val oneLine = quoteLineHeight()

        assertTrue("24 字短句至少要占两行，实测 ${quote.heightDp()}/$oneLine", quote.heightDp() >= oneLine * 1.4f)
        assertTrue("正常字号最多两行，实测 ${quote.heightDp()}/$oneLine", quote.heightDp() <= oneLine * 2.15f)
        assertTrue("短句不能越出 320dp 容器", quote.right <= 320.dp)
    }

    @Test
    fun reportedNewsStyleQuoteIsClampedToTwoLines() {
        content(quote = reportedLongQuote, fontScale = 1f)

        val quote = compose.onNodeWithTag("drawer_daily_quote").getUnclippedBoundsInRoot()
        val oneLine = quoteLineHeight()

        assertTrue(
            "长句必须被限制在两行内，实测 ${quote.heightDp()}/$oneLine",
            quote.heightDp() <= oneLine * 2.15f,
        )
        assertTrue("长句宽度不能越出容器", quote.right <= 320.dp)
    }

    @Test
    fun twoHundredPercentFontAllowsThreeLinesButStaysInBounds() {
        content(quote = longestChineseQuote, fontScale = 2f)

        val container = compose.onNodeWithTag("drawer_container").getUnclippedBoundsInRoot()
        val quote = compose.onNodeWithTag("drawer_daily_quote").getUnclippedBoundsInRoot()
        val oneLine = quoteLineHeight()

        assertTrue("200% 字号最多三行，实测 ${quote.heightDp()}/$oneLine", quote.heightDp() <= oneLine * 3.15f)
        assertTrue("200% 字号下左侧不出界", quote.left >= container.left - 0.5.dp)
        assertTrue("200% 字号下右侧不出界", quote.right <= container.right + 0.5.dp)
    }

    @Test
    fun wideScreenKeepsTheQuoteWithinTwoLinesAndInBounds() {
        // 411dp 是主流直板机宽度：同一句 24 字可能只占一行，但绝不能超过两行或越界
        content(quote = longestChineseQuote, width = 411)

        val container = compose.onNodeWithTag("drawer_container").getUnclippedBoundsInRoot()
        val quote = compose.onNodeWithTag("drawer_daily_quote").getUnclippedBoundsInRoot()
        val oneLine = quoteLineHeight()

        assertTrue("宽屏也不能超过两行", quote.heightDp() <= oneLine * 2.15f)
        assertTrue("宽屏下右侧不出界", quote.right <= container.right + 0.5.dp)
    }

    @Test
    fun avatarAndTextColumnDoNotOverlapAndShareLeftEdge() {
        content(quote = longestChineseQuote)

        val container = compose.onNodeWithTag("drawer_container").getUnclippedBoundsInRoot()
        val avatar = compose.onNodeWithTag("drawer_avatar").getUnclippedBoundsInRoot()
        val nickname = compose.onNodeWithTag("drawer_nickname").getUnclippedBoundsInRoot()
        val quote = compose.onNodeWithTag("drawer_daily_quote").getUnclippedBoundsInRoot()

        assertTrue("头像必须在容器左边", avatar.left >= container.left - 0.5.dp)
        assertTrue("昵称不能压到头像上", nickname.left > avatar.right)
        assertTrue("昵称和短句必须左对齐", abs(nickname.left.value - quote.left.value) <= 0.5f)
        assertTrue("短句右边缘不能越界", quote.right <= container.right + 0.5.dp)
        // 头像垂直居中：文字列整体（昵称顶到短句底）的中心应与头像中心大致重合
        val columnCenter = (nickname.top.value + quote.bottom.value) / 2
        val avatarCenter = (avatar.top.value + avatar.bottom.value) / 2
        assertTrue(
            "头像应与文字列居中对齐（偏差 ${columnCenter - avatarCenter}）",
            abs(columnCenter - avatarCenter) <= 6f,
        )
    }

    @Test
    fun longNicknameIsEllipsisedInsteadOfPushingTheEditIconOut() {
        content(
            quote = longestChineseQuote,
            nickname = "这是一个特别特别长的昵称用来验证编辑图标不会被挤出屏幕",
        )

        val container = compose.onNodeWithTag("drawer_container").getUnclippedBoundsInRoot()
        val nickname = compose.onNodeWithTag("drawer_nickname").getUnclippedBoundsInRoot()

        assertTrue("长昵称不能越出容器", nickname.right <= container.right + 0.5.dp)
        assertTrue("长昵称必须保持单行", nickname.heightDp() <= nameLineHeight() * 1.5f)
    }

    @Test
    fun greetingFillsTheSlotWhenTheFeatureIsOff() {
        content(quote = "", quoteEnabled = false)

        val greeting = compose.onNodeWithTag("drawer_greeting").getUnclippedBoundsInRoot()
        assertTrue("问候只占一行", greeting.heightDp() <= quoteLineHeight() * 1.5f)
    }

    @Test
    fun setupPromptFillsTheSlotBeforeTheFirstQuote() {
        content(quote = "", quoteEnabled = true)

        val setup = compose.onNodeWithTag("drawer_daily_quote").getUnclippedBoundsInRoot()
        assertTrue("配置提示只占一行", setup.heightDp() <= quoteLineHeight() * 1.5f)
    }
}
