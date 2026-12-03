import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

from verify_android_test_results import verify


CLASS = "me.rerere.rikkahub.data.ai.memory.UsageReasoningMigrationTest"
CASE = "addsReasoningColumnAndKeepsExistingRows"
SPEC = f"{CLASS}#{CASE}"
SCRIPT_DIR = Path(__file__).resolve().parent


@unittest.skipUnless(shutil.which("bash"), "requires Bash")
class BatchTests(unittest.TestCase):
    def test_archives_memory_and_dao_separately_even_on_gradle_failure(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            scripts = root / "scripts/ci"
            scripts.mkdir(parents=True)
            for name in ("run_instrumented_test_batch.sh", "verify_android_test_results.py"):
                shutil.copy(SCRIPT_DIR / name, scripts / name)
            (scripts / "gradle-retry.sh").write_text("""
set -eu
mkdir -p app/build/outputs/androidTest-results
cat > app/build/outputs/androidTest-results/TEST-device.xml <<EOF
<testsuite><testcase classname="example" name="$3"/></testsuite>
EOF
case "$3" in *dao) exit 7;; esac
""")
            command = ["bash", "scripts/ci/run_instrumented_test_batch.sh"]
            memory = subprocess.run(
                [*command, "memory", "memory", "example"], cwd=root, capture_output=True, text=True
            )
            dao = subprocess.run(
                [*command, "dao", "dao", "example"], cwd=root, capture_output=True, text=True
            )
            self.assertEqual(0, memory.returncode, memory.stderr)
            self.assertEqual(7, dao.returncode, dao.stderr)
            archive = root / "app/build/instrumented-evidence"
            self.assertEqual(
                ["example#-Pandroid.testInstrumentationRunnerArguments.package=memory"],
                verify(archive / "memory/androidTest-results", ["example"]),
            )
            self.assertEqual(
                ["example#-Pandroid.testInstrumentationRunnerArguments.package=dao"],
                verify(archive / "dao/androidTest-results", ["example"]),
            )


class VerifierTests(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)

    def report(self, body="", *, name=CASE, status="", filename="TEST-device.xml"):
        (self.root / filename).write_text(
            f'<testsuite><testcase classname="{CLASS}" name="{name}" {status}>'
            f"{body}</testcase></testsuite>"
        )

    def test_pass_and_exact_method(self):
        self.report()
        self.assertEqual([SPEC], verify(self.root, [CLASS, SPEC]))

    def test_other_method_does_not_count(self):
        self.report(name="other")
        with self.assertRaisesRegex(ValueError, "not executed"):
            verify(self.root, [SPEC])

    def test_failure_error_skip_and_notrun_are_not_passes(self):
        for body, status in [
            ("<failure/>", ""),
            ("<error/>", ""),
            ("<skipped/>", ""),
            ("", 'status="notrun"'),
        ]:
            with self.subTest(body=body, status=status):
                self.report(body, status=status)
                with self.assertRaisesRegex(ValueError, SPEC):
                    verify(self.root, [SPEC])

    def test_pass_does_not_hide_a_second_reported_failure(self):
        self.report()
        self.report("<failure/>", filename="TEST-other-device.xml")
        with self.assertRaisesRegex(ValueError, "failure"):
            verify(self.root, [SPEC])

    def test_missing_and_invalid_reports_fail(self):
        with self.assertRaisesRegex(ValueError, "no JUnit XML"):
            verify(self.root, [SPEC])
        (self.root / "TEST-device.xml").write_text("bad xml")
        with self.assertRaisesRegex(ValueError, "cannot read"):
            verify(self.root, [SPEC])


if __name__ == "__main__":
    unittest.main()
