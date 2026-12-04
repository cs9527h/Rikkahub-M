#!/usr/bin/env bash
# RM-018 草稿门禁：把 DRAFT_TEST_CLASSES 里的三个类逐类跑一遍，结果合并到同一目录。
#
# 为什么不是一次跑三类：AGP 只把 android.testInstrumentationRunnerArguments.class 的
# 第一个类名交给 AndroidJUnitRunner，逗号列表里后面的类会被静默丢掉。6086e2fc 那次
# 三合一写法实测只执行了 1 个用例（CONNECTED_TEST_EVIDENCE cases=1），门禁随即报
# 「required case or class not executed: ChatDraftStopLifecycleTest#...」。
#
# 为什么不是写在 workflow 的 script: 里：reactivecircus/android-emulator-runner 把
# script 逐行交给 sh -c，多行 for 会被截断成语法错误（见
# scripts/test_workflow_contracts.py::test_emulator_script_lines_are_self_contained）。
#
# 用法：bash scripts/ci/run-rm018-draft-gate.sh [结果目录]
#   DRAFT_TEST_CLASSES 由 workflow 的 env 提供，逗号分隔的 类名 列表。
set -uo pipefail

out="${1:-rm018-evidence/results}"
classes="${DRAFT_TEST_CLASSES:?DRAFT_TEST_CLASSES 未设置}"

rm -rf "$out"
mkdir -p "$out"

for class in $(printf '%s' "$classes" | tr ',' ' '); do
  echo "::group::draft cases $class"
  # 每次只保留本次结果，否则上一类的 XML 会被这一类的目录替换掉看不出来。
  rm -rf app/build/outputs/androidTest-results
  if ! bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
      "-Pandroid.testInstrumentationRunnerArguments.class=$class" \
      --stacktrace --no-daemon; then
    echo "::error title=RM-018 草稿门禁用例失败::${class} 未通过，见上面 Gradle 输出"
    exit 1
  fi
  mkdir -p app/build/outputs/androidTest-results
  # AGP 每次运行都写同一个文件名（TEST-<device>.xml），平铺合并会把上一类的报告覆盖掉：
  # 上一轮平铺后 verify 报「required case or class not executed: ChatDraftSwitchWhileGeneratingTest#...」，
  # 而三次运行的 cases 其实是 1 + 1 + 7。按类名分目录保存，rglob 仍能一次找全。
  mkdir -p "$out/$class"
  cp -R app/build/outputs/androidTest-results/. "$out/$class/"
  echo "::endgroup::"
done

echo "合并后的用例报告："
find "$out" -name 'TEST-*.xml' -print
