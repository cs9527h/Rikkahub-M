"""RM-074 门禁脚本的自测：权限与固定值检查不能只靠肉眼看工作流。"""
from __future__ import annotations

import importlib.util
import sys
import tempfile
import textwrap
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SCRIPT = ROOT / "scripts" / "ci" / "check_workflow_permissions.py"

SHA_A = "a" * 40
SHA_B = "b" * 40


def load_checker():
    spec = importlib.util.spec_from_file_location("check_workflow_permissions", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


class WorkflowPermissionCheckTest(unittest.TestCase):
    def setUp(self) -> None:
        self.checker = load_checker()
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        (self.root / ".github" / "workflows").mkdir(parents=True)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def write(self, name: str, body: str) -> Path:
        path = self.root / ".github" / "workflows" / name
        path.write_text(textwrap.dedent(body).lstrip(), encoding="utf-8")
        return path

    def run_rules(self) -> list[str]:
        _, findings = self.checker.run(self.root)
        return [f.rule for f in findings]

    def test_read_only_workflow_with_pinned_actions_passes(self):
        self.write(
            "ok.yml",
            f"""
            name: ok
            on: push
            permissions:
              contents: read
            jobs:
              build:
                runs-on: ubuntu-latest
                steps:
                  - uses: actions/checkout@{SHA_A} # v4
            """,
        )
        self.assertEqual(self.run_rules(), [])

    def test_missing_top_level_permissions_is_reported(self):
        self.write(
            "missing.yml",
            f"""
            name: missing
            on: push
            jobs:
              build:
                runs-on: ubuntu-latest
                steps:
                  - uses: actions/checkout@{SHA_A} # v4
            """,
        )
        self.assertIn("missing-top-level-permissions", self.run_rules())

    def test_top_level_write_is_reported(self):
        self.write(
            "write.yml",
            f"""
            name: write
            on: push
            permissions:
              contents: write
            jobs:
              build:
                runs-on: ubuntu-latest
                steps:
                  - uses: actions/checkout@{SHA_A} # v4
            """,
        )
        self.assertIn("top-level-write", self.run_rules())

    def test_write_all_is_reported(self):
        self.write(
            "write-all.yml",
            f"""
            name: write all
            on: push
            permissions: write-all
            jobs:
              build:
                runs-on: ubuntu-latest
                steps:
                  - uses: actions/checkout@{SHA_A} # v4
            """,
        )
        rules = self.run_rules()
        self.assertIn("write-all", rules)

    def test_unpinned_action_is_reported(self):
        self.write(
            "unpinned.yml",
            """
            name: unpinned
            on: push
            permissions:
              contents: read
            jobs:
              build:
                runs-on: ubuntu-latest
                steps:
                  - uses: actions/checkout@v4
            """,
        )
        self.assertIn("unpinned-action", self.run_rules())

    def test_pinned_without_version_comment_is_reported(self):
        self.write(
            "nocomment.yml",
            f"""
            name: nocomment
            on: push
            permissions:
              contents: read
            jobs:
              build:
                runs-on: ubuntu-latest
                steps:
                  - uses: actions/checkout@{SHA_A}
            """,
        )
        self.assertIn("missing-version-comment", self.run_rules())

    def test_local_and_docker_actions_are_exempt(self):
        self.write(
            "local.yml",
            f"""
            name: local
            on: push
            permissions:
              contents: read
            jobs:
              build:
                runs-on: ubuntu-latest
                steps:
                  - uses: ./.github/actions/local
                  - uses: docker://alpine:3.20
                  - uses: gradle/actions/setup-gradle@{SHA_B} # v4
            """,
        )
        self.assertEqual(self.run_rules(), [])

    def test_job_wildcard_permissions_is_reported(self):
        self.write(
            "jobwild.yml",
            f"""
            name: jobwild
            on: push
            permissions: {{}}
            jobs:
              build:
                runs-on: ubuntu-latest
                permissions: read-all
                steps:
                  - uses: actions/checkout@{SHA_A} # v4
            """,
        )
        self.assertIn("job-wildcard-permissions", self.run_rules())

    def test_repository_workflows_are_clean(self):
        _, findings = self.checker.run(ROOT)
        self.assertEqual(
            [f.as_dict() for f in findings],
            [],
            "仓库现有工作流必须通过权限与固定值门禁",
        )


if __name__ == "__main__":
    unittest.main()
