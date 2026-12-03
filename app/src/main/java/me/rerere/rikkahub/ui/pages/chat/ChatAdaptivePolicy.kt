package me.rerere.rikkahub.ui.pages.chat

/**
 * 聊天页的宽度决策。
 *
 * 这里只放纯函数，方便在 JVM 单测里覆盖平板、折叠屏展开/折叠、横屏以及 200% 字号。
 * 具体 UI 仍然由 Compose 读取真实窗口宽度和字体缩放后传入，避免在 Composable 里散落魔法数字。
 */
internal object ChatAdaptivePolicy {
    /** Material 3 的 expanded 断点；达到后会话列表常驻，聊天内容留在右侧。 */
    const val TWO_PANE_MIN_WIDTH_DP = 840f

    /** 手机 / 折叠屏折叠态的抽屉宽度。 */
    const val COMPACT_DRAWER_WIDTH_DP = 300f

    /** 平板 / 折叠屏展开态的会话列表宽度。 */
    const val EXPANDED_DRAWER_WIDTH_DP = 360f

    /** 抽屉再宽也不能挤掉聊天区；大字号下允许适当加宽，但有上限。 */
    private const val MAX_DRAWER_WIDTH_DP = 480f

    fun isTwoPane(widthDp: Float): Boolean = widthDp >= TWO_PANE_MIN_WIDTH_DP

    /**
     * 会话列表宽度。
     *
     * 200% 字号时中文标题需要的横向空间明显变大，按字体缩放适度加宽；
     * 但最多占窗口 42%，且硬上限 480dp，保证右侧聊天区仍是主要区域。
     */
    fun drawerWidthDp(widthDp: Float, fontScale: Float): Float {
        if (!isTwoPane(widthDp)) return COMPACT_DRAWER_WIDTH_DP
        val scaled = EXPANDED_DRAWER_WIDTH_DP * fontScale.coerceIn(1f, 2f)
        val byWindow = widthDp * 0.42f
        val cap = minOf(MAX_DRAWER_WIDTH_DP, byWindow)
        return if (cap <= EXPANDED_DRAWER_WIDTH_DP) {
            EXPANDED_DRAWER_WIDTH_DP
        } else {
            scaled.coerceIn(EXPANDED_DRAWER_WIDTH_DP, cap)
        }
    }

    /**
     * 双栏时右侧聊天区实际可用的宽度，用来判断正文行宽上限是否还有意义。
     * 单栏直接返回窗口宽度。
     */
    fun detailPaneWidthDp(widthDp: Float, fontScale: Float): Float =
        if (isTwoPane(widthDp)) (widthDp - drawerWidthDp(widthDp, fontScale)).coerceAtLeast(0f) else widthDp
}
