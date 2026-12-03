#!/usr/bin/env bash
# Called only by the opt-in RM-042 CI emulator job. No user backups or network destinations.
set -euo pipefail

test_class=me.rerere.rikkahub.data.sync.LargeBackupStreamingTest
device="emulator-${EMULATOR_PORT:-5554}"
reports=app/build/outputs/androidTest-results
out=app/build/rm042-evidence

for size in 200 1024; do
    evidence="$out/$size"
    mkdir -p "$evidence"
    adb -s "$device" shell df -k /data | tee "$evidence/storage.txt"
    available_kib="$(awk 'END { print $4 }' "$evidence/storage.txt")"
    if [[ ! "$available_kib" =~ ^[0-9]+$ ]] || (( available_kib < (4 * size + 64) * 1024 )); then
        echo "Insufficient emulator userdata for $size MiB fixture" >&2
        exit 1
    fi
    # A previous size's XML/log must not count as evidence for the current size.
    rm -rf -- "$reports"
    adb -s "$device" logcat -c
    status=0
    timeout --kill-after=20s 24m bash scripts/ci/gradle-retry.sh ./gradlew \
        :app:connectedGithubDebugAndroidTest \
        "-Pandroid.testInstrumentationRunnerArguments.class=$test_class" \
        "-Pandroid.testInstrumentationRunnerArguments.rm042_mib=$size" \
        --stacktrace --no-daemon > "$evidence/gradle.log" 2>&1 || status=$?
    if [[ -d "$reports" ]]; then cp -R "$reports" "$evidence/xml"; fi
    adb -s "$device" logcat -d -v brief -s RM042Streaming:I '*:S' > "$evidence/timing.log"
    if (( status != 0 )); then
        tail -n 120 "$evidence/gradle.log" >&2
        exit "$status"
    fi

    python3 - "$evidence" "$test_class" "$size" <<'PY' | tee -a "${GITHUB_STEP_SUMMARY:-/dev/null}"
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

directory, test_class, size = sys.argv[1:]
root = Path(directory)
method = "generatedAttachmentRoundTrip"
cases = [
    case
    for path in (root / "xml").rglob("TEST-*.xml")
    for case in ET.parse(path).getroot().iter("testcase")
    if case.get("classname") == test_class and case.get("name") == method
]
if len(cases) != 1 or any(
    cases[0].find(tag) is not None for tag in ("failure", "error", "skipped")
):
    sys.exit(f"{size} MiB: expected one executed, passing {test_class}#{method}")

timing = re.findall(
    rf"\bmib={size} zip_bytes=([0-9]+) export_ms=([0-9]+) stage_ms=([0-9]+) apply_ms=([0-9]+)\b",
    (root / "timing.log").read_text(),
)
if len(timing) != 1 or int(timing[0][0]) < int(size) * 1024**2:
    sys.exit(f"{size} MiB: missing or invalid fixture-specific timing")
zip_bytes, export, stage, apply = timing[0]
print(f"- {size} MiB: PASS (API 35 emulator); ZIP {zip_bytes} B; export {export} ms; stage {stage} ms; apply {apply} ms")
PY
done
