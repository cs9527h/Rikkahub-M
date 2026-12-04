#!/usr/bin/env bash
set -euo pipefail

device=emulator-5554
evidence=rm-api26-evidence
results=app/build/outputs/androidTest-results
rm -rf -- "$evidence/shards"
rm -f -- "$evidence/verified-cases.txt"
mkdir -p "$evidence/shards"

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
run_shard() {
    local shard=$1 class=$2 status=0
    shift 2
    local archive="$evidence/shards/$shard"
    mkdir -p "$archive" || return $?
    rm -rf -- "$results" || return $?
    # The first API 26 run only executed the first class of the comma-separated
    # selector. Keep one class per Gradle invocation and archive before the next.
    bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
        "-Pandroid.testInstrumentationRunnerArguments.class=$class" \
        --stacktrace --no-daemon || status=$?
    if [[ -d "$results" ]]; then
        cp -a -- "$results" "$archive/androidTest-results" || return $?
    fi
    if (( status != 0 )); then
        return "$status"
    fi
    python3 scripts/ci/verify_android_test_results.py "$archive/androidTest-results" "$class" "$@" |
        tee "$archive/verified-cases.txt"
}

status=0
run_shard migration "$migration" \
    "$migration#everyHistoricalVersionMigratesToLatestWithoutLosingData" \
    "$migration#usageRecordKeepsRowsAndDefaultsReasoningTokenFromEveryVersionThatHasIt" || status=1
run_shard chat-project-tools "$tools" \
    "$tools#existingProjectToolsAreRevokedWithoutRedirectingToAnotherLibrary" \
    "$tools#workspaceDeletionWaitsForInFlightBoundedAccess" || status=1
run_shard project-library "$library" \
    "$library#projectEditorWritesOnlyTheAssignedLiveLibraryAndRecallRespectsTheBoundary" || status=1
if (( status != 0 )); then
    exit "$status"
fi
cat "$evidence"/shards/*/verified-cases.txt | tee "$evidence/verified-cases.txt"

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
