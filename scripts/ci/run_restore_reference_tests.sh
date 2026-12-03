#!/usr/bin/env bash
set -euo pipefail

: "${RESTORE_TEST_CLASS:?RESTORE_TEST_CLASS is required}"
: "${RESTORE_CASES:?RESTORE_CASES is required}"

IFS=, read -r -a cases <<< "$RESTORE_CASES"
selectors=()
for name in "${cases[@]}"; do
  selectors+=("$RESTORE_TEST_CLASS#$name")
done
IFS=,
case_filter="${selectors[*]}"
unset IFS

bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
  "-Pandroid.testInstrumentationRunnerArguments.class=$case_filter" --stacktrace --no-daemon
