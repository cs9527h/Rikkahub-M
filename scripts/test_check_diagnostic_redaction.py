"""`check_diagnostic_redaction.py` 的规则测试（RM-066 / RM-072）。"""
from __future__ import annotations

from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parent.parent
SCRIPT = ROOT / "scripts" / "ci" / "check_diagnostic_redaction.py"
sys.path.insert(0, str(SCRIPT.parent))

import check_diagnostic_redaction as rule  # noqa: E402


class ScanTextTest(unittest.TestCase):
    def test_reports_print_stack_trace(self):
        problems = rule.scan_text("Sample.kt", "try {\n} catch (e: Exception) {\n    e.printStackTrace()\n}\n")
        self.assertEqual([(3, "printStackTrace() 写入完整堆栈")], problems)

    def test_reports_log_message_interpolation(self):
        text = 'Log.w(TAG, "select: ${e.message}")\n'
        problems = rule.scan_text("Sample.kt", text)
        self.assertEqual([(1, "日志插值异常 message 未脱敏")], problems)

    def test_ignores_comments_and_block_comments(self):
        text = (
            "// e.printStackTrace()\n"
            "/*\n"
            " * Log.e(TAG, \"x: ${e.message}\")\n"
            "*/\n"
            "val safe = 1\n"
        )
        self.assertEqual([], rule.scan_text("Sample.kt", text))

    def test_allows_redacted_helper(self):
        text = 'Log.w(TAG, formatExceptionForLog("op", e))\n'
        self.assertEqual([], rule.scan_text("Sample.kt", text))

    def test_trailing_comment_is_ignored(self):
        self.assertEqual([], rule.scan_text("Sample.kt", "val x = 1 // e.printStackTrace()\n"))

    def test_crash_handler_allowlisted(self):
        text = "throwable.stackTraceToString()\n"
        self.assertEqual([], rule.scan_text("app/src/main/java/me/rerere/rikkahub/utils/CrashHandler.kt", text))


class CliTest(unittest.TestCase):
    def run_cli(self, *args: str) -> subprocess.CompletedProcess[str]:
        return subprocess.run(
            [sys.executable, str(SCRIPT), *args],
            cwd=ROOT,
            capture_output=True,
            text=True,
            timeout=30,
        )

    def test_clean_tree_passes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "Clean.kt").write_text(
                'Log.w(TAG, formatExceptionForLog("op", e))\n', encoding="utf-8"
            )
            result = self.run_cli("--source-root", str(root), "--check")
            self.assertEqual(0, result.returncode, result.stderr)
            self.assertIn("ok", result.stdout)

    def test_violation_fails_with_path_and_reason(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "Dirty.kt").write_text("e.printStackTrace()\n", encoding="utf-8")
            result = self.run_cli("--source-root", str(root), "--check")
            self.assertEqual(1, result.returncode)
            self.assertIn("Dirty.kt:1", result.stdout)
            self.assertIn("printStackTrace", result.stdout)

    def test_missing_root_is_not_a_silent_pass(self):
        result = self.run_cli("--source-root", "/definitely/not/here", "--check")
        self.assertEqual(2, result.returncode)


if __name__ == "__main__":
    unittest.main()
