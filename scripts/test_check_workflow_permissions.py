"""RM-074：校验 scripts/ci/check_workflow_permissions.py 的每一条断言都真的会失败。

只测「仓库当前通过」是不够的——必须证明每条规则在违规输入上会报错，
否则脚本退化成打印。每个用例写一份最小 workflow，断言对应错误码出现。
"""
from __future__ import annotations

import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts" / "ci"))

import check_workflow_permissions as gate  # noqa: E402


def problems_for(filename: str, text: str) -> set[str]:
    """把单份 workflow 写进临时目录，返回它触发的错误码集合。"""
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp) / filename
        path.write_text(text, encoding="utf-8")
        return {problem.code for problem in gate.check_workflow(gate.parse_workflow(path))}


MINIMAL = """name: fixture

on:
  workflow_dispatch:

permissions:
  contents: read

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - run: echo ok
"""


class RuleFiresTest(unittest.TestCase):
    def test_clean_minimal_workflow_is_registered_and_passes(self):
        # 用已登记的文件名 + 与清单一致的结构，应当零问题
        text = MINIMAL.replace("name: fixture", "name: CI build").replace(
            "on:\n  workflow_dispatch:",
            "on:\n  push:\n    branches: [master]\n  pull_request:\n    branches: [master]\n  workflow_dispatch:\n  schedule:\n    - cron: '30 19 * * *'",
        )
        self.assertEqual(problems_for("daily-build.yml", text), set())

    def test_w001_missing_top_level_permissions(self):
        codes = problems_for("daily-build.yml", MINIMAL.replace("permissions:\n  contents: read\n\n", ""))
        self.assertIn("W001", codes)

    def test_w002_top_level_write_permission(self):
        codes = problems_for(
            "daily-build.yml",
            MINIMAL.replace("permissions:\n  contents: read", "permissions:\n  contents: write"),
        )
        self.assertIn("W002", codes)

    def test_w003_unregistered_job_write(self):
        text = MINIMAL.replace(
            "  build:\n    runs-on: ubuntu-latest",
            "  build:\n    runs-on: ubuntu-latest\n    permissions:\n      issues: write",
        )
        codes = problems_for("daily-build.yml", text)
        self.assertIn("W003", codes)

    def test_w004_pr_workflow_referencing_real_secret(self):
        text = MINIMAL.replace("      - run: echo ok", "      - run: echo ${{ secrets.MATE_KEYSTORE_BASE64 }}")
        text = text.replace("on:\n  workflow_dispatch:", "on:\n  pull_request:\n    branches: [master]\n  workflow_dispatch:")
        codes = problems_for("daily-build.yml", text)
        self.assertIn("W004", codes)

    def test_w005_pull_request_holding_write(self):
        text = MINIMAL.replace("on:\n  workflow_dispatch:", "on:\n  pull_request:\n    branches: [master]")
        text = text.replace(
            "  build:\n    runs-on: ubuntu-latest",
            "  build:\n    runs-on: ubuntu-latest\n    permissions:\n      contents: write",
        )
        codes = problems_for("daily-build.yml", text)
        self.assertIn("W005", codes)

    def test_w006_pull_request_target_checking_out_pr_head(self):
        text = MINIMAL.replace("on:\n  workflow_dispatch:", "on:\n  pull_request_target:\n    types: [opened]")
        text = text.replace(
            "      - run: echo ok",
            "      - uses: actions/checkout@v4\n        with:\n          ref: ${{ github.event.pull_request.head.sha }}",
        )
        codes = problems_for("labeler.yml", text)
        self.assertIn("W006", codes)

    def test_w007_workflow_run_using_head_sha(self):
        text = MINIMAL.replace(
            "on:\n  workflow_dispatch:",
            "on:\n  workflow_run:\n    workflows: [\"Rikkahub-M release\"]\n    types: [completed]\n  workflow_dispatch:",
        )
        text = text.replace(
            "      - run: echo ok",
            "      - uses: actions/checkout@v4\n        with:\n          ref: ${{ github.event.workflow_run.head_sha }}",
        )
        codes = problems_for("daily-build.yml", text)
        self.assertIn("W007", codes)

    def test_w008_publish_job_without_contents_write(self):
        text = MINIMAL.replace("      - run: echo ok", "      - run: gh release create v1 dist/*.apk")
        text = text.replace("on:\n  workflow_dispatch:", "on:\n  workflow_dispatch:\n  push:\n    tags: ['v*']")
        codes = problems_for("release.yml", text)
        self.assertIn("W008", codes)

    def test_w009_publish_reachable_from_pull_request(self):
        text = MINIMAL.replace(
            "      - run: echo ok",
            "      - run: gh release create v1 dist/*.apk",
        )
        text = text.replace("on:\n  workflow_dispatch:", "on:\n  workflow_dispatch:\n  pull_request:\n    branches: [master]")
        codes = problems_for("release.yml", text)
        self.assertIn("W009", codes)

    def test_w010_publish_job_without_manual_master_gate(self):
        text = MINIMAL.replace(
            "  build:\n    runs-on: ubuntu-latest",
            "  build:\n    runs-on: ubuntu-latest\n    if: true",
        ).replace("      - run: echo ok", "      - run: gh release create v1 dist/*.apk")
        text = text.replace("on:\n  workflow_dispatch:", "on:\n  workflow_dispatch:\n  push:\n    tags: ['v*']")
        text = text.replace("permissions:\n  contents: read", "permissions:\n  contents: read")
        codes = problems_for("release.yml", text)
        self.assertIn("W010", codes)

    def test_w011_mutable_action_tag_in_privileged_pull_request_target(self):
        text = MINIMAL.replace("on:\n  workflow_dispatch:", "on:\n  pull_request_target:\n    types: [opened]")
        text = text.replace(
            "  build:\n    runs-on: ubuntu-latest",
            "  label:\n    runs-on: ubuntu-latest\n    permissions:\n      pull-requests: write",
        ).replace(
            "      - run: echo ok",
            "      - uses: actions/labeler@v5",
        )
        codes = problems_for("labeler.yml", text)
        self.assertIn("W011", codes)

    def test_w012_unregistered_workflow_file(self):
        with tempfile.TemporaryDirectory() as tmp:
            (Path(tmp) / "brand-new.yml").write_text(MINIMAL, encoding="utf-8")
            codes = {problem.code for problem in gate.check_directory(Path(tmp))}
        self.assertIn("W012", codes)

    def test_w013_manifest_drift_when_trigger_is_widened(self):
        # apk-size.yml 清单登记的是 {workflow_dispatch, pull_request}；
        # 少一个触发器就必须报 drift，不能静默改掉。
        text = MINIMAL.replace("name: fixture", "name: APK size")
        codes = problems_for("apk-size.yml", text)
        self.assertIn("W013", codes)


class RepositoryTest(unittest.TestCase):
    def test_all_repository_workflows_pass_the_gate(self):
        problems = gate.check_directory(ROOT / ".github" / "workflows")
        self.assertEqual([p.render() for p in problems], [])

    def test_manifest_covers_every_workflow_file(self):
        names = {path.name for path in (ROOT / ".github" / "workflows").glob("*.yml")}
        self.assertEqual(names, set(gate.WORKFLOW_MANIFEST))

    def test_cli_exit_codes_and_json_output(self):
        passing = subprocess.run(
            [sys.executable, "scripts/ci/check_workflow_permissions.py", "--format", "json"],
            cwd=ROOT,
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertEqual(passing.returncode, 0, passing.stderr)
        payload = json.loads(passing.stdout)
        self.assertTrue(payload["ok"])
        self.assertEqual(payload["problems"], [])
        self.assertIn("release.yml", payload["checked"])

        with tempfile.TemporaryDirectory() as tmp:
            (Path(tmp) / "broken.yml").write_text(MINIMAL.replace("permissions:\n  contents: read\n\n", ""), encoding="utf-8")
            failing = subprocess.run(
                [sys.executable, "scripts/ci/check_workflow_permissions.py", "--workflows-dir", tmp],
                cwd=ROOT,
                capture_output=True,
                text=True,
                check=False,
            )
        self.assertEqual(failing.returncode, 1)
        self.assertIn("W001", failing.stdout)

    def test_actions_default_permission_is_documented_as_write(self):
        """仓库默认权限是 write，这正是必须逐 workflow 声明 permissions 的理由。"""
        source = (ROOT / "scripts/ci/check_workflow_permissions.py").read_text(encoding="utf-8")
        self.assertIn("default_workflow_permissions", source)


if __name__ == "__main__":
    unittest.main()
