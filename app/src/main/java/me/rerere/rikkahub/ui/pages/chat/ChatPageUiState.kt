package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.runtime.mutableStateOf

/**
 * 聊天页里「用户此刻在干什么」的界面状态，放在外层容器之外持有。
 *
 * 折叠屏展开/合上、横竖屏切换会让 [ChatPage] 在「模态抽屉」和「常驻双栏」两个容器之间互换，
 * [ChatPageContent] 的 composition 随之销毁重建。会话内容、当前分支和输入草稿都在 [ChatVM] 里，
 * 重建不会丢；但 `remember` 在页面里的这些开关会退回默认值——展开一下多选、概览、
 * 附件面板或删除确认就自己关掉了。把它们提到容器外面，切换前后保持原样。
 */
internal class ChatPageUiState {
    /** 消息概览（长会话列表）模式。 */
    val previewMode = mutableStateOf(false)

    /** 附件 / 输入面板。 */
    val showFilesSheet = mutableStateOf(false)

    /** 删除会话的二次确认。 */
    val showDeleteConfirm = mutableStateOf(false)
}
