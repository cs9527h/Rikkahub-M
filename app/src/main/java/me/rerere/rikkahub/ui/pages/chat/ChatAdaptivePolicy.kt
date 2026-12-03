package me.rerere.rikkahub.ui.pages.chat

/**
 * 聊天页的宽度决策。
 *
 * 这里只放纯函数，方便在 JVM 单测里覆盖平板、折叠屏展开/折叠、横屏以及 200% 字号。
 * 具体 UI 仍然由 Compose 读取真实窗口宽度和字体缩放后传入，避免在 Composable 里散落魔法数字。
 *
 * 断点对齐 Material 3 的窗口宽度等级：
 * - Compact（< 600dp，手机竖屏、折叠屏合上）保持单栏 + 模态抽屉；
 * - Medium（600~839dp，折叠屏展开、手机横屏）与 Expanded（>= 840dp，平板）常驻会话列表，
 *   两者的差别只在列表栏宽度，避免同一个断点上出现「拉开一点就整页换一种布局」的跳变。
 *
 * 双栏下永远不会让列表栏把聊天区压到 [MIN_DETAIL_PANE_WIDTH_DP] 以下。
 */
internal object ChatAdaptivePolicy {
    /** Material 3 的 medium 断点；达到后会话列表常驻，聊天内容留在右侧。 */
    const val TWO_PANE_MIN_WIDTH_DP = 600f

    /** Material 3 的 expanded 断点；达到后列表栏按平板宽度取固定值。 */
    const val EXPANDED_MIN_WIDTH_DP = 840f

    /** 手机 / 折叠屏折叠态的抽屉宽度。 */
    const val COMPACT_DRAWER_WIDTH_DP = 300f

    /** 双栏时列表栏的宽度下限。 */
    const val MIN_LIST_PANE_WIDTH_DP = 240f

    /** 平板 / 折叠屏展开态的会话列表宽度。 */
    const val EXPANDED_DRAWER_WIDTH_DP = 360f

    /** 正文区最小宽度：任何宽度下都不让列表栏把聊天区压到这条线以下。 */
    const val MIN_DETAIL_PANE_WIDTH_DP = 320f

    /** 列表栏最多占窗口的 45%，保证右侧聊天区仍是主区域。 */
    private const val MAX_LIST_RATIO = 0.45f

    /** 抽屉再宽也不能挤掉聊天区；大字号下允许适当加宽，但有上限。 */
    private const val MAX_DRAWER_WIDTH_DP = 480f

    /** Medium 宽度下列表栏按窗口宽度取比例，并夹在 [MIN_LIST_PANE_WIDTH_DP, 320] 之间。 */
    private const val MEDIUM_LIST_RATIO = 0.34f
    private const val MEDIUM_LIST_MAX_WIDTH_DP = 320f

    fun isTwoPane(widthDp: Float): Boolean = widthDp >= TWO_PANE_MIN_WIDTH_DP

    /** 一次算完的布局结果，Composable 里只读结果，不再自己拼断点。 */
    data class ChatWindowLayout(
        val twoPane: Boolean,
        val drawerWidthDp: Float,
        val detailWidthDp: Float,
    )

    /**
     * 当前窗口该用哪种布局。
     *
     * 单栏/双栏、抽屉宽度、详情区宽度都从这里出，跨断点时三者的变化是连续可测的，
     * 不会出现「两边都算了一半」的中间态。
     */
    fun layoutFor(widthDp: Float, fontScale: Float): ChatWindowLayout = ChatWindowLayout(
        twoPane = isTwoPane(widthDp),
        drawerWidthDp = drawerWidthDp(widthDp, fontScale),
        detailWidthDp = detailPaneWidthDp(widthDp, fontScale),
    )

    /**
     * 会话列表宽度。
     *
     * - 单栏：固定 [COMPACT_DRAWER_WIDTH_DP]，跟着模态抽屉走；
     * - Medium：按窗口宽度取比例，保证 600dp 这种刚够双栏的窗口里正文还能读到；
     * - Expanded：从平板常用的 360dp 起步，200% 字号时按字体缩放适度加宽。
     *
     * 200% 字号时中文标题需要的横向空间明显变大，按字体缩放加宽；
     * 但最多占窗口 45%，且硬上限 480dp，并始终给正文留下 [MIN_DETAIL_PANE_WIDTH_DP]。
     */
    fun drawerWidthDp(widthDp: Float, fontScale: Float): Float {
        if (!isTwoPane(widthDp)) return COMPACT_DRAWER_WIDTH_DP
        val base = if (widthDp >= EXPANDED_MIN_WIDTH_DP) {
            EXPANDED_DRAWER_WIDTH_DP
        } else {
            (widthDp * MEDIUM_LIST_RATIO).coerceIn(MIN_LIST_PANE_WIDTH_DP, MEDIUM_LIST_MAX_WIDTH_DP)
        }
        val scaled = base * fontScale.coerceIn(1f, 2f)
        val cap = minOf(
            MAX_DRAWER_WIDTH_DP,
            widthDp * MAX_LIST_RATIO,
            widthDp - MIN_DETAIL_PANE_WIDTH_DP,
        )
        // 刚跨过断点的窄窗口里，上限可能已经低于基准宽度：这时以正文可读为先，
        // 宁可列表栏窄一点，也不让聊天区被挤成一条。
        return if (cap <= base) cap.coerceAtLeast(0f) else scaled.coerceIn(base, cap)
    }

    /**
     * 双栏时右侧聊天区实际可用的宽度，用来判断正文行宽上限是否还有意义。
     * 单栏直接返回窗口宽度。
     */
    fun detailPaneWidthDp(widthDp: Float, fontScale: Float): Float =
        if (isTwoPane(widthDp)) (widthDp - drawerWidthDp(widthDp, fontScale)).coerceAtLeast(0f) else widthDp
}
