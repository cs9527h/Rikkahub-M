#!/usr/bin/env bash
set -euo pipefail

test_class=me.rerere.rikkahub.ui.components.message.ChatMessageMenuTest
results=app/build/outputs/androidTest-results
reports=app/build/reports/androidTests
artifact=app/build/message-menu-evidence
mkdir -p "$artifact"
backup=$(mktemp -d app/build/other-instrumented-evidence.XXXXXX)

# Gradle 每个 connected 批次都用同一份结果目录；把这批的证据单独归档，
# 校验只看本批次写出的 XML，不读上一个批次留下的报告。
archive_and_restore() {
  for directory in "$results" "$reports"; do
    name=${directory##*/}
    if [[ -d "$directory" ]]; then
      mv -- "$directory" "$artifact/$name"
    fi
    if [[ -d "$backup/$name" ]]; then
      mv -- "$backup/$name" "$directory"
    fi
  done
  rmdir -- "$backup"
}

rm -rf -- "$artifact/androidTest-results" "$artifact/androidTests"
for directory in "$results" "$reports"; do
  if [[ -d "$directory" ]]; then
    mv -- "$directory" "$backup/"
  fi
done

status=0
bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
  "-Pandroid.testInstrumentationRunnerArguments.class=$test_class" \
  --stacktrace --no-daemon || status=$?
archive_and_restore
if (( status != 0 )); then
  exit "$status"
fi

python3 - "$artifact/androidTest-results" "$test_class" <<'PY'
from collections import Counter
from pathlib import Path
import os
import sys
import xml.etree.ElementTree as ET

root, test_class = Path(sys.argv[1]), sys.argv[2]
expected_names = (
    "menuOffersFrequentActionsBeforeDangerousOnes",
    "deleteFromMenuRequiresConfirmationAndCancelKeepsTheMessage",
    "regenerateOverUserMessageAsksFirstAndCancelRunsNothing",
    "longPressOpensTheSameMenuAndQuotesThePressedBubble",
)
expected = Counter((test_class, name) for name in expected_names)
seen = Counter()
nonpassing = []
for report in sorted(root.rglob("TEST-*.xml")):
    for case in ET.parse(report).iter("testcase"):
        key = (case.get("classname"), case.get("name"))
        seen[key] += 1
        if any(case.find(tag) is not None for tag in ("failure", "error", "skipped")):
            nonpassing.append(key)
if seen != expected or nonpassing:
    raise SystemExit(
        f"Unexpected message menu test evidence: missing={dict(expected - seen)}, "
        f"unexpected or duplicate={dict(seen - expected)}, nonpassing={nonpassing!r}"
    )
lines = [
    f"### Message menu: {len(expected_names)}/{len(expected_names)} passed",
    *(f"- `{name}`" for name in expected_names),
]
message = "\n".join(lines) + "\n"
print(message)
if summary := os.environ.get("GITHUB_STEP_SUMMARY"):
    with open(summary, "a", encoding="utf-8") as stream:
        stream.write(message)
PY
