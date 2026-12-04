"""RM-072 修复覆盖审计的纯函数用例（不依赖 git 仓库）。"""

import unittest

import scripts.ci.audit_fix_coverage as audit


def commit(subject, files, body=""):
    return audit.Commit("a" * 40, subject, body, files)


class FixClassificationTest(unittest.TestCase):
    def test_fix_subjects_are_fix_type(self):
        for subject in ("fix(memory): x", "fix: x", "Fix(ci): x", "bugfix: x", "hotfix: x"):
            self.assertTrue(commit(subject, []).is_fix, subject)

    def test_non_fix_subjects_are_ignored(self):
        for subject in ("feat(rm038): x", "docs(memory): x", "test(ime): x", "chore: x", "修复召回"):
            self.assertTrue(commit(subject, []).is_fix == ("修复召回" == subject), subject)

    def test_cjk_fix_prefix(self):
        self.assertTrue(commit("修复抽屉删除确认", []).is_fix)
        self.assertFalse(commit("修正文档措辞", []).is_fix)


class EvaluateTest(unittest.TestCase):
    def test_fix_without_production_change_is_not_applicable(self):
        verdict = audit.evaluate([commit("fix(docs): 文案", ["docs/a.md"])])
        self.assertTrue(verdict.ok)
        self.assertEqual(0, verdict.fixes)

    def test_fix_with_test_passes(self):
        verdict = audit.evaluate(
            [
                commit(
                    "fix(rm014): 删除确认",
                    [
                        "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatDrawer.kt",
                        "app/src/test/java/me/rerere/rikkahub/ui/pages/chat/ChatDrawerTest.kt",
                    ],
                )
            ]
        )
        self.assertTrue(verdict.ok)
        self.assertEqual(1, verdict.fixes)

    def test_fix_with_production_only_fails(self):
        verdict = audit.evaluate(
            [commit("fix(rm014): 删除确认", ["app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatDrawer.kt"])]
        )
        self.assertFalse(verdict.ok)
        self.assertEqual(1, len(verdict.violations))

    def test_no_test_waiver_with_long_reason_passes(self):
        verdict = audit.evaluate(
            [
                commit(
                    "fix(logging): 脱敏",
                    ["app/src/main/java/me/rerere/rikkahub/utils/ImageUtils.kt"],
                    "[no-test] 只替换调用点为已由 ExceptionDiagnosticsTest 覆盖的脱敏函数，行为不变",
                )
            ]
        )
        self.assertTrue(verdict.ok)
        self.assertEqual(1, len(verdict.exemptions))

    def test_no_test_waiver_with_short_reason_fails(self):
        verdict = audit.evaluate(
            [
                commit(
                    "fix(logging): 脱敏",
                    ["app/src/main/java/me/rerere/rikkahub/utils/ImageUtils.kt"],
                    "[no-test] 不用测",
                )
            ]
        )
        self.assertFalse(verdict.ok)

    def test_reviewed_exception_by_short_sha(self):
        sha = "b" * 40
        verdict = audit.evaluate(
            [audit.Commit(sha, "fix(rm014): 删除确认", "", ["app/src/main/java/x/ChatDrawer.kt"])],
            {"b" * 9: "行为由既有用例覆盖，已在台账复核"},
        )
        self.assertTrue(verdict.ok)
        self.assertEqual([sha], verdict.exemptions)


if __name__ == "__main__":
    unittest.main()
