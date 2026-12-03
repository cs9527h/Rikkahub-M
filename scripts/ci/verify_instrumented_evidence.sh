#!/usr/bin/env bash
# The emulator runner's teardown can fail after every test has already run, so the job
# gate lives here instead: read the archived JUnit XML and fail on any missing or
# unsuccessful case. A boot failure leaves no evidence and therefore still fails the job.
set -euo pipefail

verify_batch() {
  local batch=$1
  shift
  local results="app/build/instrumented-evidence/$batch/androidTest-results"
  if [[ ! -d "$results" ]]; then
    echo "missing instrumented evidence for batch: $batch ($results)" >&2
    exit 1
  fi
  python3 scripts/ci/verify_android_test_results.py "$results" "$@"
}

verify_batch memory \
  me.rerere.rikkahub.data.ai.memory.HistoryMemoryMigrationTest \
  me.rerere.rikkahub.data.ai.memory.HistoryMemoryIntegrationTest \
  'me.rerere.rikkahub.data.ai.memory.UsageReasoningMigrationTest#addsReasoningColumnAndKeepsExistingRows'
verify_batch dao me.rerere.rikkahub.data.db.dao.MessageNodePagingTest

if [[ "${RUN_CODE_BLOCK_INTERACTION:-false}" == "true" ]]; then
  results="app/build/code-block-interaction-evidence/androidTest-results"
  [[ -d "$results" ]] || { echo "missing code-block evidence: $results" >&2; exit 1; }
  python3 scripts/ci/verify_android_test_results.py "$results" \
    me.rerere.rikkahub.ui.components.richtext.CodeBlockInteractionTest
fi

echo "instrumented evidence verified"
