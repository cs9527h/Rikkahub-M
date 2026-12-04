package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-020：聊天页的宽度决策。
 *
 * 覆盖手机竖屏、手机横屏、折叠屏合上/展开、平板竖屏/横屏以及 200% 字号，
 * 保证三件事：
 * 1. 600dp（Material 3 medium）起就是双栏，窄屏保持单栏；
 * 2. 双栏下正文始终留得下（不小于 [ChatAdaptivePolicy.MIN_DETAIL_PANE_WIDTH_DP]）；
 * 3. 同一窗口宽度在两种容器里用的是同一份列表栏宽度，折叠时不会跳宽。
 */
class ChatAdaptivePolicyTest {

    @Test
    fun `手机竖屏与折叠屏合上保持单栏`() {
        assertFalse(ChatAdaptivePolicy.isTwoPane(360f))
        assertFalse(ChatAdaptivePolicy.isTwoPane(599f))
        assertEquals(300f, ChatAdaptivePolicy.drawerWidthDp(360f, 1f), 0.01f)
        assertEquals(300f, ChatAdaptivePolicy.drawerWidthDp(599f, 1f), 0.01f)
    }

    @Test
    fun `600dp 起进入双栏且正文仍然可读`() {
        assertFalse(ChatAdaptivePolicy.isTwoPane(599f))
        assertTrue(ChatAdaptivePolicy.isTwoPane(600f))
        // 刚够双栏的窗口里列表栏取下限，把剩下的宽度全留给聊天。
        assertEquals(240f, ChatAdaptivePolicy.drawerWidthDp(600f, 1f), 0.01f)
        assertTrue(ChatAdaptivePolicy.detailPaneWidthDp(600f, 1f) >= 360f)
    }

    @Test
    fun `折叠屏展开后跨过断点即双栏`() {
        // 折叠态内屏常见 673dp 左右，展开态 700~840dp：两种都应该是双栏。
        assertTrue(ChatAdaptivePolicy.isTwoPane(673f))
        assertTrue(ChatAdaptivePolicy.isTwoPane(720f))
        assertTrue(ChatAdaptivePolicy.isTwoPane(840f))
        assertTrue(ChatAdaptivePolicy.detailPaneWidthDp(673f, 1f) >= ChatAdaptivePolicy.MIN_DETAIL_PANE_WIDTH_DP)
    }

    @Test
    fun `手机横屏双栏不会把正文挤成一条`() {
        // 800x360 这类横屏手机：列表栏按比例取 272dp，右侧还剩 528dp。
        assertTrue(ChatAdaptivePolicy.isTwoPane(800f))
        assertEquals(272f, ChatAdaptivePolicy.drawerWidthDp(800f, 1f), 0.01f)
        assertTrue(ChatAdaptivePolicy.detailPaneWidthDp(800f, 1f) >= 480f)
    }

    @Test
    fun `平板扩宽断点后列表栏按 360dp 起步`() {
        assertEquals(360f, ChatAdaptivePolicy.drawerWidthDp(840f, 1f), 0.01f)
        assertEquals(360f, ChatAdaptivePolicy.drawerWidthDp(1024f, 1f), 0.01f)
        assertEquals(360f, ChatAdaptivePolicy.drawerWidthDp(1280f, 1f), 0.01f)
    }

    @Test
    fun `200% 字号下列表栏适度加宽但不挤掉聊天区`() {
        val drawer = ChatAdaptivePolicy.drawerWidthDp(1280f, 2f)
        assertEquals(480f, drawer, 0.01f)
        assertTrue(ChatAdaptivePolicy.detailPaneWidthDp(1280f, 2f) >= 800f)

        // 840dp 平板放大字体时不能超过窗口 45%，否则正文只剩一半。
        val narrow = ChatAdaptivePolicy.drawerWidthDp(840f, 2f)
        assertEquals(378f, narrow, 0.01f)
        assertTrue(ChatAdaptivePolicy.detailPaneWidthDp(840f, 2f) >= ChatAdaptivePolicy.MIN_DETAIL_PANE_WIDTH_DP)
    }

    @Test
    fun `字体缩放异常时收敛到合法范围`() {
        assertEquals(360f, ChatAdaptivePolicy.drawerWidthDp(1024f, 0.5f), 0.01f)
        assertEquals(480f, ChatAdaptivePolicy.drawerWidthDp(1600f, 3f), 0.01f)
    }

    @Test
    fun `layoutFor 一次给出三种结果且互相自洽`() {
        for (width in listOf(360f, 599f, 600f, 673f, 720f, 800f, 840f, 1024f, 1280f, 1600f)) {
            for (fontScale in listOf(1f, 1.5f, 2f)) {
                val layout = ChatAdaptivePolicy.layoutFor(width, fontScale)
                assertEquals(ChatAdaptivePolicy.isTwoPane(width), layout.twoPane)
                assertEquals(ChatAdaptivePolicy.drawerWidthDp(width, fontScale), layout.drawerWidthDp, 0.01f)
                assertEquals(ChatAdaptivePolicy.detailPaneWidthDp(width, fontScale), layout.detailWidthDp, 0.01f)
                if (layout.twoPane) {
                    // 双栏：列表栏 + 正文区 = 窗口宽度，中间不会凭空多出或少掉一截
                    val sum = layout.drawerWidthDp + layout.detailWidthDp
                    assertTrue(
                        "width=$width fontScale=$fontScale list+detail=$sum",
                        kotlin.math.abs(sum - width) <= 0.01f,
                    )
                } else {
                    // 单栏：列表栏在模态抽屉里，正文区就是整个窗口
                    assertEquals(width, layout.detailWidthDp, 0.01f)
                }
            }
        }
    }

    @Test
    fun `跨过断点时布局连续变化而不是跳变`() {
        val before = ChatAdaptivePolicy.layoutFor(599f, 1f)
        val after = ChatAdaptivePolicy.layoutFor(600f, 1f)
        assertFalse(before.twoPane)
        assertTrue(after.twoPane)
        // 形态切换时列表栏从模态抽屉宽度换成双栏比例宽度；两条路径都不允许把正文挤没。
        assertTrue(before.detailWidthDp >= ChatAdaptivePolicy.MIN_DETAIL_PANE_WIDTH_DP)
        assertTrue(after.detailWidthDp >= ChatAdaptivePolicy.MIN_DETAIL_PANE_WIDTH_DP)
        // 跨断点后列表栏不应该突然比单栏时更宽（否则展开瞬间正文会缩水）
        assertTrue("599dp->600dp list pane grew from ${before.drawerWidthDp} to ${after.drawerWidthDp}",
            after.drawerWidthDp <= before.drawerWidthDp)
    }

    private data class DeviceProfile(
        val name: String,
        val widthDp: Float,
        val heightDp: Float,
        val expectTwoPane: Boolean,
    )

    @Test
    fun `phone foldable tablet and landscape profiles keep a readable detail pane`() {
        val profiles = listOf(
            DeviceProfile("手机竖屏", 360f, 800f, false),
            DeviceProfile("折叠屏合上", 300f, 650f, false),
            DeviceProfile("折叠屏展开", 673f, 780f, true),
            DeviceProfile("手机横屏", 800f, 360f, true),
            DeviceProfile("平板竖屏", 800f, 1280f, true),
            DeviceProfile("平板横屏", 1280f, 800f, true),
        )
        profiles.forEach { profile ->
            val layout = ChatAdaptivePolicy.layoutFor(profile.widthDp, 1f)
            assertEquals(
                "${profile.name} 双栏判定应为 ${profile.expectTwoPane}",
                profile.expectTwoPane,
                layout.twoPane,
            )
            if (layout.twoPane) {
                // 双栏才需要守正文可读下限；单栏正文就是整个窄屏宽度，不套用双栏下限。
                assertTrue(
                    "${profile.name} 正文区不能小于 ${ChatAdaptivePolicy.MIN_DETAIL_PANE_WIDTH_DP}dp，实际 ${layout.detailWidthDp}",
                    layout.detailWidthDp >= ChatAdaptivePolicy.MIN_DETAIL_PANE_WIDTH_DP,
                )
            }
            if (layout.twoPane) {
                assertEquals(
                    "${profile.name} 列表栏 + 正文区 = 窗口宽度",
                    profile.widthDp,
                    layout.drawerWidthDp + layout.detailWidthDp,
                    0.01f,
                )
            } else {
                assertEquals(
                    "${profile.name} 单栏正文区就是窗口宽度",
                    profile.widthDp,
                    layout.detailWidthDp,
                    0.01f,
                )
            }
        }
    }

    @Test
    fun `widening from phone to tablet keeps the detail pane above the readable floor`() {
        // Phone → Foldable → Tablet：逐级变宽，正文区始终不低于可读下限；
        // 跨断点从单栏切双栏时正文区会让出列表栏宽度，但不允许被挤到下限以下。
        val widths = listOf(360f, 599f, 600f, 673f, 800f, 1024f, 1280f)
        widths.forEach { width ->
            val detail = ChatAdaptivePolicy.detailPaneWidthDp(width, 1f)
            assertTrue(
                "width=$width detail=$detail 不应小于正文下限 ${ChatAdaptivePolicy.MIN_DETAIL_PANE_WIDTH_DP}",
                detail >= ChatAdaptivePolicy.MIN_DETAIL_PANE_WIDTH_DP,
            )
        }
    }

    @Test
    fun `单栏时详情宽度就是窗口宽度`() {
        assertEquals(360f, ChatAdaptivePolicy.detailPaneWidthDp(360f, 1f), 0.01f)
        assertEquals(599f, ChatAdaptivePolicy.detailPaneWidthDp(599f, 2f), 0.01f)
    }

    @Test
    fun `600dp 以上任意宽度都留够正文`() {
        var width = ChatAdaptivePolicy.TWO_PANE_MIN_WIDTH_DP
        while (width <= 1600f) {
            for (fontScale in listOf(0.85f, 1f, 1.3f, 1.5f, 2f)) {
                val drawer = ChatAdaptivePolicy.drawerWidthDp(width, fontScale)
                val detail = ChatAdaptivePolicy.detailPaneWidthDp(width, fontScale)
                assertTrue(
                    "width=$width fontScale=$fontScale drawer=$drawer",
                    drawer >= ChatAdaptivePolicy.MIN_LIST_PANE_WIDTH_DP,
                )
                assertTrue(
                    "width=$width fontScale=$fontScale detail=$detail",
                    detail >= ChatAdaptivePolicy.MIN_DETAIL_PANE_WIDTH_DP,
                )
                assertEquals(
                    "width=$width fontScale=$fontScale",
                    width.toDouble(),
                    (drawer + detail).toDouble(),
                    0.01,
                )
            }
            width += 7f
        }
    }
}
