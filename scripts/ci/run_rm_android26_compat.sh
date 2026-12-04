#!/usr/bin/env bash
set -euo pipefail

device=emulator-5554
evidence=rm-api26-evidence
results=app/build/outputs/androidTest-results
mkdir -p "$evidence"

property() { adb -s "$device" shell getprop "$1" | tr -d '\r'; }
api=$(property ro.build.version.sdk)
abi=$(property ro.product.cpu.abi)
fingerprint=$(property ro.build.fingerprint)
printf 'device=%s\napi=%s\nabi=%s\nfingerprint=%s\n' "$device" "$api" "$abi" "$fingerprint" |
    tee "$evidence/device.txt"
if [[ "$api" != 26 || "$abi" != x86_64 || -z "$fingerprint" ]]; then
    echo "Expected a booted Android 8.0 (API 26) x86_64 emulator." >&2
    exit 1
fi

migration=me.rerere.rikkahub.data.db.migrations.FullMigrationMatrixTest
tools=me.rerere.rikkahub.data.ai.memory.ChatProjectMemoryToolTest
library=me.rerere.rikkahub.data.ai.memory.ProjectMemoryLibraryTest
rm -rf -- "$results"
bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.class=$migration,$tools,$library" \
    --stacktrace --no-daemon

# Check every selected class for failing/skipped cases and every current test by name so an
# accidentally narrowed runner filter cannot stand in for the full migration or isolation case.
python3 scripts/ci/verify_android_test_results.py "$results" \
    "$migration" \
    "$migration#everyHistoricalVersionMigratesToLatestWithoutLosingData" \
    "$migration#usageRecordKeepsRowsAndDefaultsReasoningTokenFromEveryVersionThatHasIt" \
    "$tools" \
    "$tools#existingProjectToolsAreRevokedWithoutRedirectingToAnotherLibrary" \
    "$tools#workspaceDeletionWaitsForInFlightBoundedAccess" \
    "$library" \
    "$library#projectEditorWritesOnlyTheAssignedLiveLibraryAndRecallRespectsTheBoundary" |
    tee "$evidence/verified-cases.txt"

if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
    {
        printf '### Android 8.0 x86_64 emulator evidence\n\n'
        printf -- '- Checkout: `%s`\n' "$(git rev-parse HEAD)"
        printf -- '- Actual emulator API: `%s`; ABI: `%s`\n\n' "$api" "$abi"
        printf '```text\n'
        cat "$evidence/verified-cases.txt"
        printf '```\n'
    } >> "$GITHUB_STEP_SUMMARY"
fi
