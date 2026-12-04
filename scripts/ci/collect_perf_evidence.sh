#!/usr/bin/env bash
# RM-006：把仪器测试写在设备上的逐轮内存序列拉回宿主，落进 CI artifact。
#
# 背景：`ChatSessionMemoryPssTest` 的序列以前只有一行 println，仪器测试的 stdout 不进
# CI 归档的 XML，所以「逐轮 PSS 序列 + 每轮增量」在 CI 里根本读不到，只能靠 PR 里贴数字。
# 现在用例把 CSV 写在 app 私有目录（files/perf/），这里用 run-as 拉回来：
#   CI-chat-window-regression -> instrumented-evidence/chat-window/perf/*.csv
#
# 目标包名从已安装的 instrumentation 推导，不在这里写死 applicationId 与 debug 后缀。
# 采集失败不改变用例结论：断言已经判过红绿，这里只负责让数字可复核。
set -euo pipefail

out_dir="${1:-app/build/instrumented-evidence/chat-window/perf}"
device_dir=files/perf

mkdir -p "$out_dir"

if ! command -v adb >/dev/null 2>&1; then
  echo "::warning title=无内存序列::adb 不在 PATH 上，跳过逐轮内存证据采集"
  exit 0
fi

target_package=$(
  adb shell pm list instrumentation 2>/dev/null | tr -d '\r' \
    | sed -n 's/.*(target=\([^)]*\)).*/\1/p' | head -n 1 || true
)
if [[ -z "$target_package" ]]; then
  echo "::warning title=无内存序列::没有找到已安装的 instrumentation，跳过逐轮内存证据采集"
  exit 0
fi

names=$(adb shell "run-as $target_package ls $device_dir" 2>/dev/null | tr -d '\r' || true)
if [[ -z "$names" ]]; then
  echo "::warning title=无内存序列::设备上没有 $device_dir（用例可能没走到写证据的步骤）"
  exit 0
fi

for name in $names; do
  # 只取 CSV：目录里不应有别的文件，多出来的东西不要混进 artifact
  [[ "$name" == *.csv ]] || continue
  if ! adb exec-out run-as "$target_package" cat "$device_dir/$name" > "$out_dir/$name" 2>/dev/null; then
    rm -f -- "$out_dir/$name"
    echo "::warning title=无内存序列::拉取 $name 失败"
    continue
  fi
  if [[ ! -s "$out_dir/$name" ]]; then
    rm -f -- "$out_dir/$name"
    continue
  fi
  echo "== 内存序列 $out_dir/$name"
  cat "$out_dir/$name"
done

if ! ls "$out_dir"/*.csv >/dev/null 2>&1; then
  echo "::warning title=无内存序列::$out_dir 里没有取到任何 CSV"
fi
