#!/usr/bin/env bash
# 在 CI 里包一层 Gradle 调用：把「拉依赖失败」和「代码/测试失败」分开，只对前者重试一次。
#
# 依赖解析失败（Maven 502/超时/缺 launcher）与真实编译或断言失败在日志上可区分：
# 前者常出现 Could not resolve / Could not GET / Read timed out / Connection reset，
# 后者是 Kotlin 编译错误、FAILED 用例或 lint 报错。重试后仍失败就按真实失败上报，
# 不会靠重试把代码问题刷绿。
set -uo pipefail

LOG="$(mktemp)"
trap 'rm -f "$LOG"' EXIT

run_once() {
  "$@" 2>&1 | tee "$LOG"
  return "${PIPESTATUS[0]}"
}

is_network_failure() {
  grep -Eq 'Could not resolve|Could not GET|Could not HEAD|Read timed out|Connection reset|Connection refused|502 Bad Gateway|503 Service Unavailable|UnknownHostException|No route to host' "$LOG"
}

status=0
run_once "$@" || status=$?
if [ "$status" -eq 0 ]; then
  exit 0
fi

if is_network_failure; then
  echo "::warning title=依赖下载失败::Gradle 因网络/仓库不可达而失败，重试一次；这不是代码失败"
  sleep 15
  status=0
  run_once "$@" || status=$?
  if [ "$status" -ne 0 ] && is_network_failure; then
    echo "::error title=基础设施失败::重试后仍无法下载依赖，本次失败与代码无关，请重跑"
    exit "$status"
  fi
  exit "$status"
fi

echo "::error title=代码失败::Gradle 因编译/测试/lint 失败，非网络问题"
exit "$status"
