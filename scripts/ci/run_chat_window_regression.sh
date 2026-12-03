#!/usr/bin/env bash
# 长会话窗口/分页/锚点的真实 LazyColumn 回归（模拟器）：
# 1) ChatWindowScrollRegressionTest：窗口换全量、流式追加、读历史不被拽回、锚点跨窗口；
# 2) LongChatSendAnchorTest：万/两万条会话发送、流式、结束与“加载更早”视口。
#
# 只由 chat-window-regression.yml 在相关文件变化时调用；两者共用一次模拟器会话，
# 逐条校验 XML，避免“任务被跳过也算绿”。
set -euo pipefail

results=app/build/outputs/androidTest-results
reports=app/build/reports/androidTests
artifact=app/build/instrumented-evidence/chat-window

rm -rf -- "$results" "$reports" "$artifact"
mkdir -p "$artifact"

gradle_status=0
bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
  "-Pandroid.testInstrumentationRunnerArguments.class=me.rerere.rikkahub.ui.pages.chat.ChatWindowScrollRegressionTest,me.rerere.rikkahub.ui.pages.chat.LongChatSendAnchorTest" \
  --stacktrace --no-daemon || gradle_status=$?

for directory in "$results" "$reports"; do
  if [[ -d "$directory" ]]; then
    cp -a -- "$directory" "$artifact/"
  fi
done
if (( gradle_status != 0 )); then
  exit "$gradle_status"
fi

python3 scripts/ci/verify_android_test_results.py "$artifact/androidTest-results" \
  me.rerere.rikkahub.ui.pages.chat.ChatWindowScrollRegressionTest \
  me.rerere.rikkahub.ui.pages.chat.LongChatSendAnchorTest
