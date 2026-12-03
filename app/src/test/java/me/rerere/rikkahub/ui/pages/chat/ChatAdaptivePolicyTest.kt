package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-020 / RM-021：聊天页的宽度决策。
 *
 * 覆盖手机竖屏、手机横屏、折叠屏折叠/展开、平板竖屏/横屏以及 200% 字号，
 * 避免以后改断点时把某一形态悄悄挤回单栏，或让抽屉吃掉聊天区。
 */
class ChatAdaptivePolicyTest {

    @Test
    fun `手机竖屏保持单栏`() {
        assertFalse(ChatAdaptivePolicy.isTwoPane(360f))
        assertEquals(300f, ChatAdaptivePolicy.drawerWidthDp(360f, 1f), 0.01f)
    }

    @Test
    fun `手机横屏不因为宽度接近平板就拆成双栏`() {
        // 大多数手机横屏在 700~839dp；聊天双栏在这个宽度下正文会过窄。
        assertFalse(ChatAdaptivePolicy.isTwoPane(839f))
        assertTrue(ChatAdaptivePolicy.isTwoPane(840f))
    }

    @Test
    fun `折叠屏折叠态单栏展开态双栏`() {
        assertFalse(ChatAdaptivePolicy.isTwoPane(673f))
        assertTrue(ChatAdaptivePolicy.isTwoPane(841f))
    }

    @Test
    fun `平板竖屏从 840dp 起会话列表常驻`() {
        assertEquals(360f, ChatAdaptivePolicy.drawerWidthDp(840f, 1f), 0.01f)
        assertEquals(360f, ChatAdaptivePolicy.drawerWidthDp(1024f, 1f), 0.01f)
        assertEquals(360f, ChatAdaptivePolicy.drawerWidthDp(1280f, 1f), 0.01f)
    }

    @Test
    fun `200% 字号下抽屉适度加宽但不挤掉聊天区`() {
        val drawer = ChatAdaptivePolicy.drawerWidthDp(1280f, 2f)
        assertEquals(480f, drawer, 0.01f)
        assertTrue(ChatAdaptivePolicy.detailPaneWidthDp(1280f, 2f) >= 800f)

        // 840dp 平板放大字体时不能超过窗口 42%，否则正文只剩一半。
        val narrow = ChatAdaptivePolicy.drawerWidthDp(840f, 2f)
        assertEquals(360f, narrow, 0.01f)
        assertTrue(ChatAdaptivePolicy.detailPaneWidthDp(840f, 2f) >= 480f)
    }

    @Test
    fun `字体缩放异常时收敛到合法范围`() {
        assertEquals(360f, ChatAdaptivePolicy.drawerWidthDp(1024f, 0.5f), 0.01f)
        assertEquals(480f, ChatAdaptivePolicy.drawerWidthDp(1600f, 3f), 0.01f)
    }

    @Test
    fun `单栏时详情宽度就是窗口宽度`() {
        assertEquals(720f, ChatAdaptivePolicy.detailPaneWidthDp(720f, 1f), 0.01f)
    }
}
