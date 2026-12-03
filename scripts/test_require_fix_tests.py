"""RM-072 门禁的契约测试：用真实 git 历史验证判定边界，而不是靠肉眼。"""
from __future__ import annotations

import json
import os
import subprocess
import tempfile
import textwrap
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SCRIPT = ROOT / "scripts" / "ci" / "require_fix_tests.py"

GIT_ENV = {
    "GIT_AUTHOR_NAME": "t", "GIT_AUTHOR_EMAIL": "t@example.com",
    "GIT_COMMITTER_NAME": "t", "GIT_COMMITTER_EMAIL": "t@example.com",
}


class RequireFixTestsTest(unittest.TestCase):
    def setUp(self) -> None:
        self._dir = tempfile.TemporaryDirectory()
        self.repo = Path(self._dir.name)
        env = dict(os.environ, **GIT_ENV)
        self.env = env
        self.git("init", "-q")
        self.git("config", "commit.gpgsign", "false")

    def tearDown(self) -> None:
        self._dir.cleanup()

    def git(self, *args: str) -> str:
        return subprocess.run(["git", *args], cwd=self.repo, check=True, capture_output=True,
                              text=True, env=self.env).stdout

    def write(self, path: str, content: str = "x\n") -> None:
        target = self.repo / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")

    def commit(self, subject: str, body: str = "") -> None:
        self.git("add", "-A")
        message = subject if not body else f"{subject}\n\n{body}"
        self.git("commit", "-q", "-m", message)

    def run_gate(self, base: str = "HEAD^1", head: str = "HEAD") -> tuple[int, str]:
        result = subprocess.run(
            ["python3", str(SCRIPT), "--base", base, "--head", head, "--format", "json"],
            cwd=self.repo, capture_output=True, text=True, timeout=60,
        )
        return result.returncode, result.stdout

    def test_fix_without_test_fails(self):
        self.write("app/src/main/java/A.kt")
        self.commit("init")
        self.write("app/src/main/java/B.kt")
        self.commit("fix(chat): 修复滚动位置")
        code, out = self.run_gate()
        self.assertEqual(code, 1, out)
        self.assertEqual(json.loads(out)[0]["subject"], "fix(chat): 修复滚动位置")

    def test_fix_with_test_passes(self):
        self.write("app/src/main/java/A.kt")
        self.commit("init")
        self.write("app/src/main/java/B.kt")
        self.write("app/src/test/java/BTest.kt")
        self.commit("fix(chat): 修复滚动位置")
        self.assertEqual(self.run_gate()[0], 0)

    def test_fix_with_python_script_test_passes(self):
        self.write("app/src/main/java/A.kt")
        self.commit("init")
        self.write("scripts/ci/new_gate.py")
        self.write("scripts/test_new_gate.py")
        self.commit("fix(ci): 新门禁")
        self.assertEqual(self.run_gate()[0], 0)

    def test_no_test_trailer_is_explicit_exemption(self):
        self.write("app/src/main/java/A.kt")
        self.commit("init")
        self.write("app/src/main/java/B.kt")
        self.commit("fix(media): 真机才复现的帧率抖动", "No-test: 需要 120Hz 真机才能复现，自动化无稳定断言")
        self.assertEqual(self.run_gate()[0], 0)

    def test_docs_only_fix_is_out_of_scope(self):
        self.write("docs/a.md")
        self.commit("init")
        self.write("docs/b.md")
        self.commit("fix(docs): 修正文档错字")
        self.assertEqual(self.run_gate()[0], 0)

    def test_non_fix_subject_is_out_of_scope(self):
        self.write("app/src/main/java/A.kt")
        self.commit("init")
        self.write("app/src/main/java/B.kt")
        self.commit("feat(chat): 新功能")
        self.assertEqual(self.run_gate()[0], 0)

    def test_merge_commit_itself_is_ignored(self):
        self.write("app/src/main/java/A.kt")
        self.commit("init")
        self.git("checkout", "-q", "-b", "side")
        self.write("app/src/main/java/S.kt")
        self.commit("feat(side): 非修复提交")
        self.git("checkout", "-q", "master")
        self.write("app/src/main/java/M.kt")
        self.commit("fix(main): 主线修复")
        self.git("merge", "-q", "--no-ff", "-m", "fix(merge): 合并 side 分支", "side")
        # 合并提交本身不以代码改动参与判定（--no-merges），即使 subject 写得像 fix 也不误判。
        code, out = self.run_gate()
        self.assertEqual(code, 0, out)
        self.assertNotIn("fix(merge): 合并 side 分支", [i["subject"] for i in json.loads(out)])


if __name__ == "__main__":
    unittest.main()
