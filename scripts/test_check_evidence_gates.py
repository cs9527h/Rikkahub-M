"""校验 scripts/ci/check_evidence_gates.py 的每条规则在违规输入上真的会失败。

只测「仓库当前是绿的」不够——脚本一旦退化成打印，红不起来就拦不住
「又把门禁写死在 PR 号上」这件事。每个用例造一份最小 workflow，断言错误码。
"""
from __future__ import annotations

from pathlib import Path
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts" / "ci"))

import check_evidence_gates as gate  # noqa: E402


def codes_for(filename: str, text: str) -> set[str]:
    """把单份 workflow 写进临时目录，返回它触发的错误码集合。"""
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp) / filename
        path.write_text(text, encoding="utf-8")
        return {problem.rule for problem in gate.check_workflow(path)}


CLEAN = """name: fixture

on:
  pull_request:
    branches: [master]

permissions:
  contents: read

jobs:
  evidence:
    if: >-
      github.event_name == 'pull_request' &&
      github.event.pull_request.head.repo.full_name == github.repository
    runs-on: ubuntu-latest
    steps:
      - run: echo ok
"""


class RuleFiresTest(unittest.TestCase):
    def test_clean_path_scoped_gate_passes(self):
        self.assertEqual(codes_for("rm999-clean.yml", CLEAN), set())

    def test_e001_hardcoded_pull_request_number(self):
        text = CLEAN.replace(
            "github.event.pull_request.head.repo.full_name == github.repository",
            "github.event.pull_request.head.repo.full_name == github.repository &&\n"
            "      github.event.pull_request.number == 152",
        )
        self.assertEqual(codes_for("rm999-pinned.yml", text), {"E001"})

    def test_e002_hardcoded_head_ref(self):
        text = CLEAN.replace(
            "github.event.pull_request.head.repo.full_name == github.repository",
            "github.head_ref == 'feat/rm999-one-off-evidence'",
        )
        self.assertEqual(codes_for("rm999-branch.yml", text), {"E002"})

    def test_e002_also_covers_pull_request_head_ref(self):
        text = CLEAN.replace(
            "github.event.pull_request.head.repo.full_name == github.repository",
            "github.event.pull_request.head.ref == 'fix/rm999-narrow-layout'",
        )
        self.assertEqual(codes_for("rm999-head-ref.yml", text), {"E002"})

    def test_e003_dispatch_that_can_never_run(self):
        # 声明了 workflow_dispatch，但 job 门禁只认 pull_request → 手动触发是空壳
        text = CLEAN.replace("on:\n  pull_request:\n    branches: [master]", "on:\n  workflow_dispatch:\n  pull_request:\n    branches: [master]")
        self.assertEqual(codes_for("rm999-noop-dispatch.yml", text), {"E003"})

    def test_dispatch_workflow_with_ungated_job_is_fine(self):
        # 有一个没有 if: 的 job，手动触发时它会跑，不算空壳
        text = (
            CLEAN.replace("on:\n  pull_request:\n    branches: [master]", "on:\n  workflow_dispatch:")
            + "\n  report:\n    runs-on: ubuntu-latest\n    steps:\n      - run: echo summary\n"
        )
        self.assertEqual(codes_for("rm999-dispatch-ok.yml", text), set())

    def test_step_level_if_does_not_count_as_job_gate(self):
        # step 级 `if: always()` 缩进 8 格，不能当成 job 门禁，否则 E003 会误报
        text = """name: fixture

on:
  workflow_dispatch:

permissions:
  contents: read

jobs:
  evidence:
    runs-on: ubuntu-latest
    steps:
      - run: echo ok
        if: always()
"""
        self.assertEqual(codes_for("rm999-step-if.yml", text), set())


class RepositoryStateTest(unittest.TestCase):
    """仓库当前状态必须干净：这条是防止有人手工把写死门禁加回来。"""

    def test_repository_has_no_pinned_gates(self):
        workflows_dir = ROOT / ".github" / "workflows"
        _, problems = gate.collect(workflows_dir)
        self.assertEqual([p.render() for p in problems], [])

    def test_deleted_one_off_gates_stay_deleted(self):
        retired = [
            "chat-avatar-layout-test.yml",
            "rm001-startup-notification-channels.yml",
            "rm002-integrated-anchor-evidence.yml",
            "rm002-paged-anchor-handshake.yml",
            "rm005-image-decode.yml",
            "rm005-preview-cache-stress.yml",
            "rm016-selection-evidence.yml",
            "rm021-chat-selection.yml",
            "rm025-usage-provenance.yml",
            "rm036-memory-source.yml",
            "rm036-source-evidence.yml",
            "rm049-managed-file-preview.yml",
            "rm051-managed-restore-evidence.yml",
        ]
        workflows_dir = ROOT / ".github" / "workflows"
        still_there = [name for name in retired if (workflows_dir / name).exists()]
        self.assertEqual(still_there, [], f"这些一次性门禁已退役（见 docs/audit/2026-12-05-retired-pr-gates.md），不要加回来: {still_there}")


if __name__ == "__main__":
    unittest.main()
