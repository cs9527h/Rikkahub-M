"""Contract tests for the single-source RM checklist validator and export."""
from __future__ import annotations

from hashlib import sha256
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parent.parent
SCRIPT = ROOT / "scripts" / "ci" / "check_optimization_plan.py"
PLAN = ROOT / "docs" / "OPTIMIZATION_PLAN.md"


def plan_text() -> str:
    return "## 任务与验收清单\n\n" + "\n".join(
        f"- [{'x' if i == 4 else ' '}] RM-{i:03} **Task {i}** — verified notes or requirements"
        for i in range(1, 86)
    ) + "\n"


class CheckOptimizationPlanTest(unittest.TestCase):
    def run_script(self, *args: str) -> subprocess.CompletedProcess[str]:
        return subprocess.run(
            [sys.executable, str(SCRIPT), *args], cwd=ROOT, capture_output=True,
            text=True, timeout=10,
        )

    def run_fixture(self, contents: str, format: str = "json", *args: str) -> subprocess.CompletedProcess[str]:
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "fixture.md"
            path.write_text(contents, encoding="utf-8")
            result = self.run_script("--plan", str(path), "--format", format, *args)
            self.assertEqual(path.read_text(encoding="utf-8"), contents)
            return result

    def test_real_plan_exports_every_id_and_current_checkbox_count(self):
        result = self.run_script("--format", "json")
        self.assertEqual(result.returncode, 0, result.stderr)
        data = json.loads(result.stdout)
        self.assertEqual(data["source_sha256"], sha256(PLAN.read_bytes()).hexdigest())
        self.assertEqual([row["id"] for row in data["items"]], [f"RM-{i:03}" for i in range(1, 86)])
        checked = sum(row["checked"] for row in data["items"])
        self.assertEqual(data["summary"], {"total": 85, "checked": checked, "unchecked": 85 - checked})
        for row in data["items"]:
            source_line = PLAN.read_text(encoding="utf-8").splitlines()[row["line"] - 1]
            self.assertTrue(source_line.startswith(f"- [{'x' if row['checked'] else ' '}] {row['id']} "))

    def test_ignores_historical_checkboxes_and_does_not_infer_stages(self):
        text = plan_text().replace("Task 1** — verified notes", "Task 1** — 已合并，CI通过 notes", 1)
        text += "\n## 历史审计\n- [x] RM-001 **Historical** — not canonical\n"
        result = self.run_fixture(text)
        self.assertEqual(result.returncode, 0, result.stderr)
        data = json.loads(result.stdout)
        self.assertEqual(data["summary"], {"total": 85, "checked": 1, "unchecked": 84})
        self.assertFalse(data["items"][0]["checked"])
        self.assertIn("已合并，CI通过", data["items"][0]["criteria_and_notes"])
        self.assertIn("does not mean unstarted", data["interpretation"])
        markdown = self.run_fixture(text, "markdown")
        self.assertEqual(markdown.returncode, 0, markdown.stderr)
        self.assertIn("- [ ] RM-001 **Task 1** — 已合并，CI通过", markdown.stdout)
        self.assertNotIn("Historical", markdown.stdout)

    def test_duplicate_fails_even_when_every_id_is_present(self):
        result = self.run_fixture(plan_text() + "- [x] RM-008 **Duplicate** — duplicate test\n")
        self.assertEqual(result.returncode, 1)
        self.assertIn("duplicate RM-008", result.stderr)
        self.assertEqual(result.stdout, "")

    def test_missing_and_out_of_range_are_reported(self):
        result = self.run_fixture(plan_text().replace("RM-029", "RM-086"))
        self.assertEqual(result.returncode, 1)
        self.assertIn("unexpected ID RM-086", result.stderr)
        self.assertIn("missing: RM-029", result.stderr)

    def test_malformed_rows_fail_instead_of_being_counted_or_silently_ignored(self):
        invalid = (
            "[?] RM-002", "[X] RM-002", "[  ] RM-002", "[ ] RM-02",
            "[ ] RM-002 **Task 2**", "RM-002",
        )
        for row in invalid:
            with self.subTest(row=row):
                result = self.run_fixture(plan_text() + f"- {row}\n")
                self.assertEqual(result.returncode, 1)
                self.assertIn("malformed task", result.stderr)
                self.assertEqual(result.stdout, "")

    def test_missing_or_duplicate_section_refuses_to_fall_back_to_history(self):
        for text in (plan_text().replace("验收清单", "旧清单"), plan_text() * 2):
            with self.subTest(text=text[:30]):
                result = self.run_fixture(text)
                self.assertEqual(result.returncode, 1)
                self.assertIn("Expected exactly one formal checklist heading", result.stderr)


    def test_strict_header_accepts_current_format_and_ignores_historical_summary(self):
        fixture = (
            "当前进度：正式勾选 **1 / 85（1.2%）**，最新核对。\n\n" + plan_text() +
            "\n## 历史审计\n当前进度：正式勾选 **4 / 85（4.7%）**\n"
        )
        strict = self.run_fixture(fixture, "json", "--check-header")
        self.assertEqual(strict.returncode, 0, strict.stderr)
        self.assertEqual(strict.stdout, self.run_fixture(fixture).stdout)

    def test_strict_header_reported_value_must_match_count_total_and_percentage(self):
        for summary in ("42 / 85（49.4%）", "1 / 84（1.2%）", "1 / 85（1.1%）"):
            with self.subTest(summary=summary):
                fixture = f"当前进度：正式勾选 **{summary}**\n\n" + plan_text()
                result = self.run_fixture(fixture, "markdown", "--check-header")
                self.assertEqual(result.returncode, 1)
                self.assertEqual(result.stdout, "")
                self.assertIn("**1 / 85（1.2%）**", result.stderr)
                self.assertIn("does not match the formal checkboxes", result.stderr)

    def test_strict_header_rejects_missing_duplicate_and_malformed_summaries(self):
        canonical = "当前进度：正式勾选 **1 / 85（1.2%）**\n"
        for preamble, diagnosis in (
            ("", "found 0"),
            (canonical * 2, "found 2"),
            (canonical.replace("：", ":"), "malformed progress summary"),
            (canonical.replace("1.2%", "1.20%"), "malformed progress summary"),
        ):
            with self.subTest(preamble=preamble):
                result = self.run_fixture(preamble + plan_text(), "summary", "--check-header")
                self.assertEqual(result.returncode, 1)
                self.assertIn(diagnosis, result.stderr)
                self.assertEqual(self.run_fixture(preamble + plan_text()).returncode, 0)


if __name__ == "__main__":
    unittest.main()
