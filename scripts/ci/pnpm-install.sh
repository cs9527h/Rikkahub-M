#!/usr/bin/env bash
# 安装 web-ui 依赖，并把「网络抖动」与「lockfile/依赖冲突」分开。
#
# 背景：instrumented / APK / 截图等作业都先跑 `pnpm --dir web-ui install --frozen-lockfile`，
# 这一步直接走 npm registry。实测出现过
#   TypeError: terminated
#       at Fetch.onAborted (node:internal/deps/undici/undici)
#       at TLSSocket.<anonymous>
# 整个作业在真正跑测试之前就红了（run 47131670136，job 144342737485），
# 与代码无关，却会让 PR 永远拿不到模拟器证据。
#
# 这里只对「拿不到包」重试：registry 5xx/429、TLS/连接被截断、超时。
# lockfile 不一致（ERR_PNPM_OUTDATED_LOCKFILE）、依赖解析冲突、脚本执行失败一律保留原退出码。
#   PNPM_RETRY_ATTEMPTS（默认 3）  PNPM_RETRY_BACKOFF（默认 "20 60" 秒）
set -uo pipefail

LOG="$(mktemp)"
trap 'rm -f "$LOG"' EXIT

attempts="${PNPM_RETRY_ATTEMPTS:-3}"
read -r -a sleeps <<< "${PNPM_RETRY_BACKOFF:-20 60}"

transport_error='ERR_PNPM_META_FETCH_FAIL|ERR_PNPM_FETCH_404.*ETIMEDOUT|ECONNRESET|ETIMEDOUT|EAI_AGAIN|ENOTFOUND|socket hang up|TypeError: terminated|UND_ERR_SOCKET|UND_ERR_CONNECT_TIMEOUT|fetch failed|502 Bad Gateway|503 Service Unavailable|429 Too Many Requests|CERT_HAS_EXPIRED'
deterministic_error='ERR_PNPM_OUTDATED_LOCKFILE|ERR_PNPM_PEER_DEP_ISSUES|ERR_PNPM_NO_LOCKFILE|ERR_PNPM_UNSUPPORTED_ENGINE|Cannot find module|ERR_PNPM_WORKSPACE_PKG_NOT_FOUND'

attempt=0
while :; do
  attempt=$((attempt + 1))
  status=0
  pnpm --dir web-ui install --frozen-lockfile --reporter=append-only 2>&1 | tee "$LOG"
  status="${PIPESTATUS[0]}"
  if [ "$status" -eq 0 ]; then
    exit 0
  fi

  if grep -Eq "$deterministic_error" "$LOG"; then
    echo "::error title=web-ui 依赖失败::lockfile 或依赖声明有问题，保留原始退出码"
    exit "$status"
  fi
  if ! grep -Eq "$transport_error" "$LOG"; then
    echo "::error title=web-ui 依赖失败::未报告可重试的传输故障，保留原始退出码"
    exit "$status"
  fi

  if [ "$attempt" -ge "$attempts" ]; then
    echo "::error title=基础设施失败::pnpm 安装重试 ${attempt} 次仍失败，属于 registry 网络故障，请重跑"
    exit "$status"
  fi

  index=$((attempt - 1))
  [ "$index" -ge "${#sleeps[@]}" ] && index=$((${#sleeps[@]} - 1))
  delay="${sleeps[$index]}"
  echo "::warning title=web-ui 依赖下载失败::第 ${attempt} 次失败，${delay}s 后重试（上限 ${attempts} 次）；这不是代码失败"
  sleep "$delay"
done
