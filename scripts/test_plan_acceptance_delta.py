import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "scripts" / "ci" / "plan_acceptance_delta.py"


class PlanAcceptanceDeltaTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.repo = Path(temporary.name)
        self.git("init", "-q", "-b", "master")
        self.git("config", "user.name", "Acceptance Test")
        self.git("config", "user.email", "acceptance-test@example.invalid")
        self.plan = self.repo / "docs" / "OPTIMIZATION_PLAN.md"
        self.plan.parent.mkdir()

    def git(self, *args):
        return subprocess.run(
            ["git", "-C", str(self.repo), *args], check=True, capture_output=True, text=True
        ).stdout.strip()

    def write_plan(self, accepted=(), omitted=()):
        tasks = [
            f"- [{'x' if n in accepted else ' '}] RM-{n:03d} **任务 {n}** — 验收条件"
            for n in range(1, 86) if n not in omitted
        ]
        self.plan.write_text("## 任务与验收清单\n\n" + "\n".join(tasks) + "\n", encoding="utf-8")

    def commit_plan(self, accepted=(), omitted=()):
        self.write_plan(accepted, omitted)
        self.git("add", ".")
        self.git("commit", "-qm", "Update checklist")
        return self.git("rev-parse", "HEAD")

    def compare(self, *args):
        return subprocess.run(
            [sys.executable, str(SCRIPT), "--repo", str(self.repo), *args],
            capture_output=True, encoding="utf-8", check=False,
        )

    def test_equal_counts_still_report_changed_ids_and_exact_shas(self):
        before = self.commit_plan((19,))
        after = self.commit_plan((21,))
        audit = self.compare("HEAD^1", "HEAD")
        self.assertEqual(audit.returncode, 0, audit.stderr)
        data = json.loads(audit.stdout)
        self.assertEqual(data["before"], {"sha": before, "checked": 1})
        self.assertEqual(data["after"], {"sha": after, "checked": 1})
        self.assertEqual([item["id"] for item in data["accepted"]], ["RM-021"])
        self.assertEqual([item["id"] for item in data["withdrawn"]], ["RM-019"])
        self.assertEqual(self.compare("HEAD^1", "HEAD", "--fail-on-withdrawal").returncode, 1)

    def test_pr_candidate_is_compared_with_current_base_instead_of_stale_head(self):
        self.commit_plan()
        self.git("branch", "candidate")
        current_master = self.commit_plan((39,))
        self.git("switch", "candidate")
        self.commit_plan((40,))
        self.git("switch", "master")
        # Leave a pending merge so that the candidate has a first parent and a PR head.
        self.git("merge", "--no-commit", "-s", "ours", "candidate")
        # Simulate resolving the checklist by copying the outdated branch's version.
        self.write_plan((40,))
        self.git("add", ".")
        self.git("commit", "-qm", "Synthetic candidate")
        result = self.compare("HEAD^1", "HEAD", "--fail-on-withdrawal")
        self.assertEqual(result.returncode, 1, result.stderr)
        data = json.loads(result.stdout)
        self.assertEqual(data["before"]["sha"], current_master)
        self.assertEqual([item["id"] for item in data["withdrawn"]], ["RM-039"])

    def test_malformed_entry_cannot_be_reported_as_withdrawn(self):
        self.commit_plan((3,))
        malformed = self.commit_plan(omitted=(3,))
        result = self.compare("HEAD^1", "HEAD")
        self.assertEqual(result.returncode, 2)
        self.assertIn(malformed, result.stderr)
        self.assertIn("missing: RM-003", result.stderr)
        self.assertEqual(result.stdout, "")


if __name__ == "__main__":
    unittest.main()
