#!/usr/bin/env bash
# 长会话窗口/分页/锚点的真实 LazyColumn 回归（模拟器）：窗口换全量、流式追加、读历史不被拽回、
# 锚点跨窗口、万条会话发送与“加载更早”视口、发送→流式→裁剪→再发送、反复开合的 PSS 采样等。
#
# 参加的用例类**不在本脚本里维护**，由 `@ChatWindowGate` 注解自动发现（见
# app/src/androidTest/java/me/rerere/rikkahub/ui/pages/chat/ChatWindowGate.kt）。新增用例只在自己
# 的新文件上加注解即可进门禁，不需要改本脚本或 workflow——“每加一个测试就要改两个共享门禁文件”
# 曾是并行 PR 反复冲突的根源（#508 / #511 / #516）。
#
# 只由 chat-window-regression.yml 在相关文件变化时调用。
#
# 每个类单独跑一次 connectedAndroidTest：实测把多个类用逗号塞进 class 过滤时，runner 只执行
# 第一个类（XML 恒为 cases=4），其余类从未真正进入门禁，校验必然报 “required class not
# executed”。逐类执行、逐类存档 XML，再统一校验每个类都真实跑过。
set -euo pipefail

# 参加的类由 @ChatWindowGate 注解自动发现（见 ChatWindowGate.kt）：新增用例只在新文件里
# 加注解，不再改本脚本与 workflow，避免并行 PR 在这两个共享文件上反复冲突。
test_sources=app/src/androidTest/java/me/rerere/rikkahub/ui/pages/chat
classes=()
while IFS= read -r source; do
  package=$(awk '/^package[[:space:]]/{print $2; exit}' "$source" | tr -d '\r')
  [[ -n "$package" ]] || { echo "::error title=门禁用例缺 package::$source"; exit 1; }
  classes+=("$package.$(basename "$source" .kt)")
done < <(grep -rl --include='*.kt' -- '@ChatWindowGate' "$test_sources" | sort)

if (( ${#classes[@]} == 0 )); then
  echo "::error title=门禁用例自动发现为空::在 $test_sources 下没有找到带 @ChatWindowGate 的类"
  exit 1
fi
echo "== discovered ${#classes[@]} gate classes:"
printf '  %s\n' "${classes[@]}"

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
  # 逐轮内存序列（RM-006）：从这一类的 logcat 归档里还原成 CSV。每跑完一类就做一次，
  # connectedAndroidTest 会卸掉 APK，事后再去设备上取就没得取了；红了也要留证据。
  python3 scripts/ci/collect_perf_evidence.py "$artifact/perf" || true
  if (( run_status != 0 )) && grep -Fqx 'shared-classpath-maven-429-exhausted' "$failure_marker"; then
    echo "::error title=Chat window infrastructure failure::Shared build-logic classpath is rate limited after retries; remaining batches cannot start. Re-run this job."
    exit "$run_status"
  fi
done

# 逐轮内存序列（RM-006）：用例写在设备 app 私有目录，每类跑完就拉一次进 artifact。

if (( gradle_status != 0 )); then
  exit "$gradle_status"
fi

python3 scripts/ci/verify_android_test_results.py "$artifact/androidTest-results" "${classes[@]}"
