#!/usr/bin/env bash
# RM-021 无障碍门禁的真实执行器（模拟器）：48dp 命中区域、可点整行的按钮语义、
# 200% 字号下标题换行。
#
# 为什么逐类跑：把多个类用逗号塞进 `-Pandroid.testInstrumentationRunnerArguments.class`
# 时，AGP 只把第一个类名交给 AndroidJUnitRunner，后面的类静默不执行——本门禁第一次
# 真跑就是 cases=9（只有 LargeFontAccessibilityTest），`LargeFontPageCoverageTest`
# 一条都没跑，校验报「required class not executed」。这里逐类调用、逐类归档。
#
# 只由 rm021-accessibility.yml 在相关文件变化时调用。
set -euo pipefail

classes_csv="${A11Y_TEST_CLASSES:-me.rerere.rikkahub.ui.a11y.LargeFontAccessibilityTest,me.rerere.rikkahub.ui.a11y.LargeFontPageCoverageTest}"

IFS=',' read -r -a classes <<< "$classes_csv"
for index in "${!classes[@]}"; do
  classes[index]="${classes[index]//[[:space:]]/}"
  [[ -n "${classes[index]}" ]] || { echo "::error title=无障碍门禁用例清单为空::第 $((index + 1)) 项是空字符串"; exit 1; }
done

echo "== accessibility gate classes (${#classes[@]}):"
printf '  %s\n' "${classes[@]}"

results=app/build/outputs/androidTest-results
reports=app/build/reports/androidTests
artifact=rm021-evidence

rm -rf -- "$artifact"
mkdir -p "$artifact/results" "$artifact/reports"

gradle_status=0
for class_name in "${classes[@]}"; do
  echo "== connected test: $class_name"
  run_status=0
  bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.class=$class_name" \
    --stacktrace --no-daemon || run_status=$?
  if (( run_status != 0 )); then
    gradle_status=$run_status
    echo "::error title=无障碍门禁失败::$class_name 未通过"
  fi
  # Gradle 每次调用都会重写 outputs；逐类归档后再统一校验。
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

echo "== archived evidence under $artifact"
