"""RM-071 Actions 侧检查的单元测试：不联网，用临时 workflows 目录喂各种钉法。"""

import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from ci.audit_workflow_actions import classify, report, scan  # noqa: E402

SHA = "11bd71901bbe5b1630ceea73d27597364c9af683"


def write(tmp: str, name: str, body: str) -> Path:
    p = Path(tmp) / name
    p.write_text(body, encoding="utf-8")
    return p


class ClassifyTest(unittest.TestCase):
    def test_pinned_sha(self):
        self.assertEqual(classify(f"actions/checkout@{SHA}")[0], "sha")

    def test_tag_is_reported_but_not_fatal(self):
        self.assertEqual(classify("actions/upload-artifact@v4")[0], "tag")

    def test_mutable_branch(self):
        for ref in ("main", "master", "LATEST"):
            self.assertEqual(classify(f"owner/repo@{ref}")[0], "mutable", ref)

    def test_missing_ref(self):
        self.assertEqual(classify("owner/repo")[0], "missing")

    def test_local_and_docker_actions_ignored(self):
        self.assertEqual(classify("./.github/actions/setup")[0], "local")
        self.assertEqual(classify("docker://alpine@sha256:abc")[0], "docker")

    def test_subpath_action_keeps_action_name(self):
        kind, action = classify(f"owner/repo/sub/dir@{SHA}")
        self.assertEqual(kind, "sha")
        self.assertEqual(action, "owner/repo/sub/dir")


class ScanTest(unittest.TestCase):
    def test_reads_list_and_plain_syntax_and_skips_comments(self):
        with tempfile.TemporaryDirectory() as tmp:
            write(tmp, "a.yml", "\n".join([
                "jobs:",
                "  build:",
                "    steps:",
                "      - uses: actions/checkout@v4",
                "      - uses: 'owner/repo@" + SHA + "'",
                "      # - uses: owner/commented@main",
                "      - run: echo uses: not-an-action",
            ]))
            refs = scan(Path(tmp))
            self.assertEqual([r.value for r in refs], ["actions/checkout@v4", f"owner/repo@{SHA}"])

    def test_reports_problems_with_file_and_line(self):
        with tempfile.TemporaryDirectory() as tmp:
            write(tmp, "b.yml", "jobs:\n  x:\n    steps:\n      - uses: owner/repo@main\n      - uses: owner/noref\n")
            refs = scan(Path(tmp))
            text, problems = report(refs)
            self.assertEqual(len(problems), 2)
            self.assertIn("b.yml:4", problems[0])
            self.assertIn("可变分支", problems[0])
            self.assertIn("b.yml:5", problems[1])
            self.assertIn("缺少 @ref", problems[1])
            self.assertIn("可变分支/缺 ref：2", text)

    def test_clean_tree_has_no_problems(self):
        with tempfile.TemporaryDirectory() as tmp:
            write(tmp, "c.yml", "steps:\n  - uses: actions/checkout@" + SHA + "\n")
            text, problems = report(scan(Path(tmp)))
            self.assertEqual(problems, [])
            self.assertIn("没有可变分支引用", text)


if __name__ == "__main__":
    unittest.main()
