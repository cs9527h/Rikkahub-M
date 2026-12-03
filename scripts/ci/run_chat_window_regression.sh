#!/usr/bin/env bash
# 长会话窗口 / 分页 / 锚点的真实 LazyColumn 回归（模拟器）：
# 1) ChatWindowScrollRegressionTest：窗口换全量、流式追加、读历史不被拽回、锚点跨窗口；
# 2) LongChatSendAnchorTest：万 / 两万条会话发送、流式、结束与“加载更早”视口。
#
# 只由 chat-window-regression.yml 在相关文件变化时调用。
# 两个用例类分开跑：Android 的 class= 过滤器一次只稳定命中一个类，写成逗号列表时
# 第二个类不会进 JUnit XML，证据校验会把它判成“未执行”。每批各自校验 XML，跳过不算通过。
set -euo pipefail

bash scripts/ci/run_instrumented_test_batch.sh chat-window me.rerere.rikkahub.ui.pages.chat.ChatWindowScrollRegressionTest
bash scripts/ci/run_instrumented_test_batch.sh chat-anchor me.rerere.rikkahub.ui.pages.chat.LongChatSendAnchorTest
