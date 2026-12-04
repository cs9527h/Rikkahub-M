"""Run the real class runner and retry helper against fake Gradle outcomes."""

import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

CI = Path(__file__).resolve().parent / "ci"


def classes_from_script() -> list[str]:
    """直接读批次脚本的 `classes`，别在用例里再抄一份清单。

    这份清单被抄成常量后已经漂移两次（#511 加 Composition 用例、#508 加
    LongChatEditDeleteBranchStressTest 都只改了脚本），master 上 `pytest scripts`
    随之红掉。批次脚本才是唯一来源。
    """
    text = (CI / "run_chat_window_regression.sh").read_text(encoding="utf-8")
    block = text.split("classes=(", 1)[1].split("\n)", 1)[0]
    return [line.strip() for line in block.splitlines()
            if line.strip().startswith("me.rerere.rikkahub.")]


CLASSES = classes_from_script()

FAKE = """#!/usr/bin/env bash
set -eu
class=${2#*=}
printf '%s\n' "$class" >> attempts
count=$(grep -Fxc "$class" attempts)
if [[ "$class" == *.ChatWindowScrollRegressionTest ]]; then
  if [[ "$CASE" == shared || "$CASE" == generic || "$CASE" == mixed ||
        ( "$CASE" == recover && "$count" == 1 ) ]]; then
    echo '* What went wrong:'
    if [[ "$CASE" != generic ]]; then
      echo "A problem occurred configuring project ':build-logic'."
      echo "> Could not resolve all artifacts for configuration 'classpath'."
    fi
    echo "Could not GET 'https://repo.maven.apache.org/maven2/example.jar'. Received status code 429 from server: Too Many Requests"
    if [[ "$CASE" == mixed ]]; then echo '> There were failing tests'; fi
    echo '* Try:'
    exit 17
  fi
fi
mkdir -p app/build/outputs/androidTest-results
if [[ "$CASE" != missing || "$class" != *.__MISSING_CLASS__ ]]; then
  printf '<testsuite><testcase classname="%s" name="fakeCase"/></testsuite>\n' "$class" \
    > app/build/outputs/androidTest-results/TEST-fake.xml
else
  rm -f app/build/outputs/androidTest-results/TEST-fake.xml
fi
"""


class ChatWindowSharedClasspathTest(unittest.TestCase):
    def run_batch(self, case):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            scripts = root / "scripts/ci"
            scripts.mkdir(parents=True)
            for name in (
                "run_chat_window_regression.sh",
                "gradle-retry.sh",
                "verify_android_test_results.py",
            ):
                shutil.copy(CI / name, scripts / name)
            gradle = root / "gradlew"
            gradle.write_text(FAKE.replace("__MISSING_CLASS__", CLASSES[-1].split(".")[-1]))
            gradle.chmod(0o755)
            result = subprocess.run(
                ["bash", "scripts/ci/run_chat_window_regression.sh"],
                cwd=root,
                capture_output=True,
                text=True,
                timeout=20,
                env={
                    **os.environ,
                    "CASE": case,
                    "GRADLE_RETRY_RATE_ATTEMPTS": "4",
                    "GRADLE_RETRY_RATE_BACKOFF": "0 0 0",
                },
            )
            return result, (root / "attempts").read_text().splitlines()

    def test_exhausted_shared_classpath_stops_redundant_batches_and_stays_red(self):
        result, attempts = self.run_batch("shared")
        self.assertEqual(17, result.returncode)
        self.assertEqual([CLASSES[0]] * 4, attempts)
        self.assertIn("remaining batches cannot start", result.stdout)
        self.assertNotIn("INSTRUMENTED_TEST_PASSED", result.stdout)

    def test_429_without_shared_context_does_not_skip_remaining_batches(self):
        result, attempts = self.run_batch("generic")
        self.assertEqual(17, result.returncode)
        self.assertEqual([CLASSES[0]] * 4 + CLASSES[1:], attempts)

    def test_ordinary_test_failure_even_with_429_keeps_all_batches(self):
        result, attempts = self.run_batch("mixed")
        self.assertEqual(17, result.returncode)
        self.assertEqual(CLASSES, attempts)

    def test_recovered_shared_429_and_success_runs_all_four_and_verifies_evidence(self):
        result, attempts = self.run_batch("recover")
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual([CLASSES[0]] + CLASSES, attempts)
        self.assertEqual(len(CLASSES), result.stdout.count("INSTRUMENTED_TEST_PASSED"))

    def test_missing_class_still_fails_strict_evidence(self):
        result, attempts = self.run_batch("missing")
        self.assertEqual(1, result.returncode)
        self.assertEqual(CLASSES, attempts)
        self.assertIn(CLASSES[-1], result.stderr)


if __name__ == "__main__":
    unittest.main()
