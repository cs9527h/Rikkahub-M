#!/usr/bin/env bash
# 单类仪器化用例重复跑：连续的日志与报告用于判断「偶发超时」是环境还是代码。
set -uo pipefail
CLASS="${1:?test class required}"
REPEATS="${2:-5}"
mkdir -p evidence
: > evidence/canary.log
for run in $(seq 1 "$REPEATS"); do
  echo "== repeat $run ==" | tee -a evidence/canary.log
  adb logcat -c || true
  if bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
      -Pandroid.testInstrumentationRunnerArguments.class="$CLASS" --no-daemon --stacktrace; then
    echo "repeat $run PASSED" | tee -a evidence/canary.log
  else
    echo "repeat $run FAILED" | tee -a evidence/canary.log
  fi
  adb logcat -d > "evidence/logcat-$run.txt" 2>/dev/null || true
  cp -r app/build/reports/androidTests "evidence/reports-$run" 2>/dev/null || true
  adb shell am force-stop com.rikkahub.mate || true
done
