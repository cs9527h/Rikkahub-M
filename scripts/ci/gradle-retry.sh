#!/usr/bin/env bash
# 在 CI 里包一层 Gradle 调用：把「拉依赖失败」和「代码/测试失败」分开，只对前者重试。
#
# 依赖解析失败（Maven 429/502/超时）与真实编译或断言失败在日志上可区分：
# 前者常出现 Could not resolve / Could not GET / Read timed out / Connection reset，
# 后者是 Kotlin 编译错误、FAILED 用例或 lint 报错。重试用尽仍失败就按真实失败上报，
# 不会靠重试把代码问题刷绿。
#
# Maven Central 的 429 是网关限流，单次 15 秒退避经常还在限流窗口里：默认按
# 75s → 150s → 300s 递增退避，最多 4 次尝试。可用环境变量覆盖：
#   GRADLE_RETRY_RATE_BACKOFF / GRADLE_RETRY_NETWORK_BACKOFF（空格分隔的秒数）
#   GRADLE_RETRY_RATE_ATTEMPTS / GRADLE_RETRY_NETWORK_ATTEMPTS
set -uo pipefail

LOG="$(mktemp)"
trap 'rm -f "$LOG"' EXIT

run_once() {
  "$@" 2>&1 | tee "$LOG"
  return "${PIPESTATUS[0]}"
}

is_network_failure() {
  # 插件解析失败也算基础设施问题：runner 第一次下载 Gradle 发行版时，
  # org.gradle.kotlin.kotlin-dsl 这类插件会从 Plugin Portal 拉，仓库抖动时表现为
  # "Plugin [...] was not found in any of the following sources"，和代码无关。
  grep -Eq 'Could not resolve|Could not GET|Could not HEAD|Could not download|Read timed out|Connection reset|Connection refused|429 Too Many Requests|Received status code 429|502 Bad Gateway|503 Service Unavailable|UnknownHostException|No route to host|could not resolve plugin artifact|was not found in any of the following sources' "$LOG"
}

is_rate_limited() {
  grep -Eq '429 Too Many Requests|Received status code 429' "$LOG"
}

attempt=0
rate_attempts="${GRADLE_RETRY_RATE_ATTEMPTS:-4}"
network_attempts="${GRADLE_RETRY_NETWORK_ATTEMPTS:-2}"
rate_backoff="${GRADLE_RETRY_RATE_BACKOFF:-75 150 300}"
network_backoff="${GRADLE_RETRY_NETWORK_BACKOFF:-15}"

while :; do
  attempt=$((attempt + 1))
  status=0
  run_once "$@" || status=$?
  if [ "$status" -eq 0 ]; then
    exit 0
  fi

  if ! is_network_failure; then
    echo "::error title=代码失败::Gradle 因编译/测试/lint 失败，非网络问题"
    exit "$status"
  fi

  if is_rate_limited; then
    limit="$rate_attempts"
    read -r -a sleeps <<< "$rate_backoff"
    reason="Maven 限流(429)"
  else
    limit="$network_attempts"
    read -r -a sleeps <<< "$network_backoff"
    reason="依赖下载/仓库不可达"
  fi

  if [ "$attempt" -ge "$limit" ]; then
    echo "::error title=基础设施失败::重试 ${attempt} 次后仍无法下载依赖（${reason}），本次失败与代码无关，请重跑"
    exit "$status"
  fi

  index=$((attempt - 1))
  if [ "$index" -ge "${#sleeps[@]}" ]; then
    index=$((${#sleeps[@]} - 1))
  fi
  delay="${sleeps[$index]}"
  echo "::warning title=依赖下载失败::${reason}，第 ${attempt} 次失败，${delay}s 后重试（上限 ${limit} 次）；这不是代码失败"
  sleep "$delay"
done
