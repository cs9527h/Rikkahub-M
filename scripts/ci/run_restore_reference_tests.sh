#!/usr/bin/env bash
set -euo pipefail

: "${RESTORE_TEST_CLASS:?RESTORE_TEST_CLASS is required}"
: "${RESTORE_CASES:?RESTORE_CASES is required}"

results=app/build/outputs/androidTest-results
reports=app/build/reports/androidTests
evidence=app/build/restore-reference-evidence
status=0

# AGP's connected runner in CI returned only the first of a comma-separated method filter.
# Use one selector per invocation and retain each run before Gradle replaces its output files.
IFS=, read -r -a cases <<< "$RESTORE_CASES"
for name in "${cases[@]}"; do
  [[ "$name" =~ ^[A-Za-z][A-Za-z0-9_]*$ ]] || exit 2
  target="$evidence/$name"
  rm -rf -- "$results" "$reports" "$target"
  mkdir -p "$target"
  echo "SYNTHETIC_RESTORE_START $RESTORE_TEST_CLASS#$name"
  if ! bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.class=$RESTORE_TEST_CLASS#$name" --stacktrace --no-daemon; then
    status=1
  fi
  if [[ -d "$results" ]]; then cp -R "$results" "$target/xml"; fi
  if [[ -d "$reports" ]]; then cp -R "$reports" "$target/html"; fi
done
exit "$status"
