#!/usr/bin/env bash
# Code-block interaction evidence is only meaningful when the richtext scope changed.
# Keep the decision inside a script: an inline `if ...; then ...; fi` in the emulator
# runner's `script:` block surfaces as `/usr/bin/sh: Syntax error: ... expecting "fi"`
# and fails the whole instrumented job after every real test has already passed.
set -euo pipefail

if [[ "${RUN_CODE_BLOCK_INTERACTION:-false}" != "true" ]]; then
  echo "code-block interaction evidence: skipped (richtext scope unchanged)"
  exit 0
fi

exec bash scripts/ci/run_code_block_interaction_test.sh
