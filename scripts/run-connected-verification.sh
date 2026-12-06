#!/usr/bin/env bash
# Preserve the Gradle result while collecting only the synthetic database-query benchmark tag.
set -uo pipefail
# CI 模拟器绝不能污染生产统计：起飞前断网，应用启动时的 ping 会自然失败。
adb shell svc wifi disable >/dev/null 2>&1 || true
adb shell svc data disable >/dev/null 2>&1 || true
adb shell settings put global airplane_mode_on 1 >/dev/null 2>&1 || true
adb shell am broadcast -a android.intent.action.AIRPLANE_MODE --ez state true >/dev/null 2>&1 || true
status=0
bash "$(dirname "${BASH_SOURCE[0]}")/ci/gradle-retry.sh" ./gradlew :app:connectedGithubDebugAndroidTest --stacktrace --no-daemon || status=$?
mkdir -p evidence
if ! adb logcat -d -s RkmLongChatPerf:I '*:S' > evidence/long-chat-database-perf.log; then
  echo 'ERROR: cannot collect database-query benchmark evidence'
  if [ "$status" -eq 0 ]; then status=1; fi
fi
# opt-in 用例用 Assume 退出时 AGP 会把该用例写成 failure，整个 connected 任务随之非零。
# 这不是回归，只是这次没开跑；真正的 failure / error 仍然照常判红。
if [ "$status" -ne 0 ] && python3 scripts/ci/assumption_only_failures.py app/build/outputs/androidTest-results/connected; then
  echo 'NOTE: connected run stopped only on opt-in assumptions; treated as skipped, not failed'
  status=0
fi
if [ "$status" -eq 0 ] && ! grep -Fq LONG_CHAT_DB_PERF evidence/long-chat-database-perf.log; then
  echo 'ERROR: full instrumented run did not produce the required database-query benchmark'
  status=1
fi
exit "$status"
