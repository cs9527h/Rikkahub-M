package me.rerere.rikkahub.ui.pages.chat

/**
 * 标记参加 chat-window-regression 门禁（真实 LazyColumn）的用例类。
 *
 * 门禁脚本按本注解自动发现类，不再维护静态列表：此前每新增一个窗口用例都要同时改
 * `scripts/ci/run_chat_window_regression.sh` 与 `.github/workflows/chat-window-regression.yml`，
 * 这两个文件是并行 PR 的冲突热点（#508 / #511 / #516 都因此反复 rebase）。
 * 现在新增用例只在自己的新文件里加注解，不再触碰共享文件。
 */
@Retention(AnnotationRetention.SOURCE)
@Target(AnnotationTarget.CLASS)
annotation class ChatWindowGate
