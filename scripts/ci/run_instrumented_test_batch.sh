#!/usr/bin/env bash
set -euo pipefail

batch=${1:?batch name required}
target=${2:?test package or class required}
shift 2

case "$batch" in
  memory|dao|schema|fts|files|sync|chat-message) selector=package ;;
  file-catalog|chat-window|chat-anchor|page-leak|feedback-paging) selector=class ;;
  *) echo "Unknown instrumented test batch: $batch" >&2; exit 1 ;;
esac

results=app/build/outputs/androidTest-results
reports=app/build/reports/androidTests
artifact="app/build/instrumented-evidence/$batch"
# Archive each batch before the next Gradle invocation replaces its output.
# Keep reports on failed runs too, but never let them pass the evidence gate.
rm -rf -- "$results" "$reports" "$artifact"
mkdir -p "$artifact"
gradle_status=0
bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
  "-Pandroid.testInstrumentationRunnerArguments.$selector=$target" \
  --stacktrace --no-daemon || gradle_status=$?

for directory in "$results" "$reports"; do
  if [[ -d "$directory" ]]; then
    cp -a -- "$directory" "$artifact/"
  fi
done
if (( gradle_status != 0 )); then
  exit "$gradle_status"
fi

# 没有显式期望用例时，退回校验传入的类/包本身；避免“过滤条件对了但证据校验没参数”而失败。
if (( $# > 0 )); then
  python3 scripts/ci/verify_android_test_results.py "$artifact/androidTest-results" "$@"
else
  python3 scripts/ci/verify_android_test_results.py "$artifact/androidTest-results" "$target"
fi
