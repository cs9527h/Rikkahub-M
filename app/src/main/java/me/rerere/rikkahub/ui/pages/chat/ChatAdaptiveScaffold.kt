package me.rerere.rikkahub.ui.pages.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DrawerState
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch

/**
 * 聊天页的自适应外壳：单栏用模态抽屉，双栏用常驻抽屉。
 *
 * 会话列表和聊天内容两个槽位都从这里进出，旋转、折叠屏展开/合拢、分屏缩放引起的
 * 单栏↔双栏切换只发生在这一个组件里，页面本身不再各写一份
 * `PermanentNavigationDrawer` / `ModalNavigationDrawer`——两份写法最容易出现
 * 「一种形态修了、另一种形态还是老样子」。
 *
 * 状态保留的前提是「状态比这个外壳更高」：
 * - 选中会话、消息窗口、输入草稿在 ViewModel 里；
 * - 滚动位置（`LazyListState`）、多选、概览与附件面板等界面状态由 [ChatPage] 在调用
 *   本组件之前创建并传进来（`rememberLazyListState()` / `ChatPageUiState` / `rememberChatSelectionState()`）。
 *
 * 所以跨断点切换会重建两个槽位的 Compose 子树，但重建用的是同一份状态对象，
 * 选中会话、滚动位置、草稿和面板开关都不会回滚。
 *
 * @param content 收到当前是否为双栏；两个槽位的内容一致，不需要按形态各渲染一遍。
 */
@Composable
internal fun ChatAdaptiveScaffold(
    twoPane: Boolean,
    drawerState: DrawerState,
    drawerContent: @Composable () -> Unit,
    content: @Composable (twoPane: Boolean) -> Unit,
) {
    if (twoPane) {
        // 双栏：会话列表常驻在左侧，不能再被当作模态抽屉盖住聊天区。
        PermanentNavigationDrawer(
            drawerContent = drawerContent,
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                content(true)
            }
        }
    } else {
        // 单栏：抽屉是模态的，返回键先关抽屉再退页面。
        val scope = rememberCoroutineScope()
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = drawerContent,
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                content(false)
            }
            BackHandler(enabled = drawerState.isOpen) {
                scope.launch { drawerState.close() }
            }
        }
    }
}
