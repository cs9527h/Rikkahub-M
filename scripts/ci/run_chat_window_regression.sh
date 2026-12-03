#!/usr/bin/env bash
# 长会话窗口/分页/锚点的真实 LazyColumn 回归（模拟器）：
# 1) ChatWindowScrollRegressionTest：窗口换全量、流式追加、读历史不被拽回、锚点跨窗口；
# 2) LongChatSendAnchorTest：万/两万条会话发送、流式、结束与“加载更早”视口。
#
# 只由 chat-window-regression.yml 在相关文件变化时调用；两个类分两次调用、各自留存 XML，
# 再逐条校验，避免“任务被跳过也算绿”。
set -euo pipefail

results=app/build/outputs/androidTest-results
reports=app/build/reports/androidTests
artifact=app/build/instrumented-evidence/chat-window

rm -rf -- "$results" "$reports" "$artifact"
mkdir -p "$artifact"

classes=(
  me.rerere.rikkahub.ui.pages.chat.ChatWindowScrollRegressionTest
  me.rerere.rikkahub.ui.pages.chat.LongChatSendAnchorTest
)

gradle_status=0
# 两次独立调用：同一个 `-e class=A,B` 名单在这套 AGP/runner 上只执行了第一个类，
# 第二个类既不报错也不留 XML，门禁却把它当成“未执行”。分开跑才能各自留下证据。
for class in "${classes[@]}"; do
  rm -rf -- "$results" "$reports"
  bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.class=$class" \
    --stacktrace --no-daemon || gradle_status=$?

  target="$artifact/${class##*.}"
  mkdir -p "$target"
  for directory in "$results" "$reports"; do
    if [[ -d "$directory" ]]; then
      cp -a -- "$directory" "$target/"
    fi
  done
done

if (( gradle_status != 0 )); then
  exit "$gradle_status"
fi

python3 scripts/ci/verify_android_test_results.py "$artifact" "${classes[@]}"
