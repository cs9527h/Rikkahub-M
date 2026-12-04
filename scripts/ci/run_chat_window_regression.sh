#!/usr/bin/env bash
# 长会话窗口/分页/锚点的真实 LazyColumn 回归（模拟器）：
# 1) ChatWindowScrollRegressionTest：窗口换全量、流式追加、读历史不被拽回、锚点跨窗口；
# 2) LongChatSendAnchorTest：万/两万条会话发送、流式、结束与“加载更早”视口；
# 3) LongChatSendLifecycleTest：发送→流式→生成结束裁剪→再次发送的连续回合；
# 4) ChatSessionMemoryPssTest：万条会话反复开合，PSS 不持续增长。
#
# 只由 chat-window-regression.yml 在相关文件变化时调用。
#
# 每个类单独跑一次 connectedAndroidTest：实测把三个类用逗号塞进 class 过滤时，runner 只执行
# 第一个类（XML 恒为 cases=4），后两个类从未真正进入门禁，校验必然报 “required class not
# executed”。逐类执行、逐类存档 XML，再统一校验每个类都真实跑过。
set -euo pipefail

classes=(
  me.rerere.rikkahub.ui.pages.chat.ChatWindowScrollRegressionTest
  me.rerere.rikkahub.ui.pages.chat.LongChatSendAnchorTest
  me.rerere.rikkahub.ui.pages.chat.LongChatSendLifecycleTest
  # RM-006/RM-064：万条会话反复开合的进程 PSS 采样
  me.rerere.rikkahub.ui.pages.chat.ChatSessionMemoryPssTest
  # RM-006/RM-064：Composition 卸载后会话负载可回收、反复进出 PSS 不持续上涨
  me.rerere.rikkahub.ui.pages.chat.ComposeCompositionLeakTest
  # RM-002：长会话编辑/删除/分叉/翻页的压力回归
  me.rerere.rikkahub.ui.pages.chat.LongChatEditDeleteBranchStressTest
  # RM-004：键盘弹出不遮挡输入框、反复 IME 切换列表不漂移
  me.rerere.rikkahub.ui.pages.chat.ChatComposerOcclusionTest
)

results=app/build/outputs/androidTest-results
reports=app/build/reports/androidTests
artifact=app/build/instrumented-evidence/chat-window

rm -rf -- "$results" "$reports" "$artifact"
mkdir -p "$artifact"

failure_marker="$(mktemp)"
trap 'rm -f -- "$failure_marker"' EXIT

gradle_status=0
for class_name in "${classes[@]}"; do
  echo "== connected test: $class_name"
  run_status=0
  : > "$failure_marker"
  GRADLE_RETRY_SHARED_CLASSPATH_429_MARKER="$failure_marker" \
  bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.class=$class_name" \
    --stacktrace --no-daemon || run_status=$?
  if (( run_status != 0 )); then
    gradle_status=$run_status
    echo "::error title=回归失败::$class_name 未通过"
  fi
  # 每次 Gradle 调用都会清空 outputs；逐类归档，最后统一校验每个类都执行过。
  for directory in "$results" "$reports"; do
    if [[ -d "$directory" ]]; then
      mkdir -p "$artifact/$(basename "$directory")/$class_name"
      cp -a -- "$directory"/. "$artifact/$(basename "$directory")/$class_name"/
    fi
  done
  if (( run_status != 0 )) && grep -Fqx 'shared-classpath-maven-429-exhausted' "$failure_marker"; then
    echo "::error title=Chat window infrastructure failure::Shared build-logic classpath is rate limited after retries; remaining batches cannot start. Re-run this job."
    exit "$run_status"
  fi
done

if (( gradle_status != 0 )); then
  exit "$gradle_status"
fi

python3 scripts/ci/verify_android_test_results.py "$artifact/androidTest-results" "${classes[@]}"
