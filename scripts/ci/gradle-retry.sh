#!/usr/bin/env bash
# 在 CI 里包一层 Gradle 调用：把「拉依赖失败」和「代码/测试失败」分开，只对前者重试。
#
# 只重试 Gradle 在失败摘要中报告的瞬时传输错误。缺少依赖、编译、Lint
# 与测试失败保留原退出码，即使并行任务也出现网络故障。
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

read_failure_details() {
  # Include every numbered failure block when Gradle executes tasks in parallel.
  # Test output and stack traces can echo HTTP errors that did not fail the build.
  if grep -Fqx '* What went wrong:' "$LOG"; then
    awk '/^\* What went wrong:$/ {summary = 1; next} /^\* / {summary = 0} summary' "$LOG"
  else
    # Gradle Wrapper may fail to download Gradle before it can print a summary.
    cat "$LOG"
  fi
}

has_deterministic_failure() {
  grep -Eq 'Compilation error|There were failing tests|Lint found ([1-9][0-9]* )?errors?|Could not find [^[:space:]:]+:[^[:space:]:]+:[^[:space:]]+' <<< "$failure_details" ||
    grep -Eq '^e: .*:[0-9]+:|^[[:space:]]*[0-9]+ tests? (completed, [1-9][0-9]* failed|failed)' "$LOG"
}

rate_error='Received status code 429|429 Too Many Requests|Server returned HTTP response code: 429'
other_transport_error='(Received status code |Server returned HTTP response code: )(500|502|503|504)|502 Bad Gateway|503 Service Unavailable|Read timed out|Connect timed out|Connection (reset|refused)|UnknownHostException|SocketTimeoutException|No route to host'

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

  failure_details="$(read_failure_details)"
  if has_deterministic_failure; then
    echo "::error title=Gradle 失败::检测到编译、测试、Lint 或依赖配置错误，保留原始退出码"
    exit "$status"
  fi

  if grep -Eq "$rate_error" <<< "$failure_details"; then
    limit="$rate_attempts"
    read -r -a sleeps <<< "$rate_backoff"
    reason="Maven 限流(429)"
  elif grep -Eq "$other_transport_error" <<< "$failure_details"; then
    limit="$network_attempts"
    read -r -a sleeps <<< "$network_backoff"
    reason="依赖下载/仓库不可达"
  else
    echo "::error title=Gradle 失败::未报告可重试的传输故障，保留原始退出码"
    exit "$status"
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
