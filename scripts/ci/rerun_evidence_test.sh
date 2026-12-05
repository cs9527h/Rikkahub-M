#!/usr/bin/env bash
# 退役证据门禁的复跑执行器（模拟器侧）。由 `.github/workflows/evidence-rerun.yml` 调用。
#
# 用法：
#   bash scripts/ci/rerun_evidence_test.sh <门禁 id 或测试类全限定名>
#
# 为什么要这个脚本：13 条一次性证据 workflow 退役后（见
# docs/audit/2026-12-05-retired-pr-gates.md），文档里只剩一段手敲的 gradle 命令。
# 入口没了，能力就等于没了——这里把「跑哪个类、逐类归档、按 XML 校验真的跑过」
# 固化下来，目标清单由 scripts/ci/evidence_targets.py 提供（单一事实来源）。
#
# 逐类跑：AGP 只把 `android.testInstrumentationRunnerArguments.class` 的第一个类名交给
# AndroidJUnitRunner，逗号塞多个类只有第一个真的执行（历史坑，见 run_chat_window_regression.sh）。
set -euo pipefail

target=${1:?需要门禁 id 或测试类全限定名（python3 scripts/ci/evidence_targets.py --list）}

mapfile -t classes < <(python3 scripts/ci/evidence_targets.py --resolve "$target")
if (( ${#classes[@]} == 0 )); then
  echo "::error title=证据复跑目标为空::$target 没有解析出任何测试类"
  exit 1
fi

gate=$(python3 - "$target" <<'PY'
import sys

sys.path.insert(0, "scripts/ci")
import evidence_targets as targets  # noqa: E402

print(targets.resolve(sys.argv[1]).key)
PY
)

results=app/build/outputs/androidTest-results
reports=app/build/reports/androidTests
artifact="app/build/instrumented-evidence/$gate"

echo "== retired gate: $gate (target: $target)"
printf '== classes (%s):\n' "${#classes[@]}"
printf '   %s\n' "${classes[@]}"

rm -rf -- "$results" "$reports" "$artifact"
mkdir -p "$artifact"

gradle_status=0
for class_name in "${classes[@]}"; do
  echo "== connected test: $class_name"
  run_status=0
  bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.class=$class_name" \
    --stacktrace --no-daemon || run_status=$?
  if (( run_status != 0 )); then
    gradle_status=$run_status
    echo "::error title=证据复跑失败::$class_name 未通过"
  fi
  # 每次 Gradle 调用都会重写 outputs；逐类归档，最后统一校验。
  for directory in "$results" "$reports"; do
    if [[ -d "$directory" ]]; then
      mkdir -p "$artifact/$(basename "$directory")/$class_name"
      cp -a -- "$directory"/. "$artifact/$(basename "$directory")/$class_name"/
    fi
  done
done

if (( gradle_status != 0 )); then
  exit "$gradle_status"
fi

python3 scripts/ci/verify_android_test_results.py "$artifact/androidTest-results" "${classes[@]}"
