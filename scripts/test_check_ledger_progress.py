#!/usr/bin/env python3
"""check_ledger_progress 的单测：只喂字符串，不读仓库文件、不联网。"""

from __future__ import annotations

import unittest

from scripts.ci.check_ledger_progress import check, newest_section, parse_plan, ratio_claims

PLAN = """# 计划

当前进度：正式勾选 **2 / 3（66.7%）**，说明。

## 任务与验收清单

- [x] RM-001 **甲** — 完成
- [x] RM-002 **乙** — 完成
- [ ] RM-003 **丙** — 未完成
"""


def ledger(*sections: str) -> str:
    return "# 质量与需求台账\n\n" + "\n\n".join(sections) + "\n"


def section(title: str, body: str) -> str:
    return f"## {title}\n\n{body}\n"


class ParsePlanTest(unittest.TestCase):
    def test_counts_rows_and_header(self):
        plan = parse_plan(PLAN)
        self.assertEqual((plan["checked"], plan["total"]), (2, 3))
        self.assertEqual(plan["header"], (2, 3))

    def test_rejects_plan_without_rows(self):
        with self.assertRaises(ValueError):
            parse_plan("# 空计划\n")


class NewestSectionTest(unittest.TestCase):
    def test_picks_first_dated_section_only(self):
        text = ledger(
            section("2026-12-04 · 新", "- 计划书勾选数 2 / 3。"),
            section("2026-12-03 · 旧", "- 计划书勾选数 1 / 3。"),
        )
        title, body = newest_section(text)
        self.assertTrue(title.startswith("2026-12-04"))
        self.assertIn("2 / 3", body)
        self.assertNotIn("1 / 3", body)

    def test_ignores_undated_heading_before_dated_one(self):
        text = ledger(
            section("临时笔记", "- 计划书勾选数 1 / 3。"),
            section("2026-12-04 · 新", "- 计划书勾选数 2 / 3。"),
        )
        title, body = newest_section(text)
        self.assertTrue(title.startswith("2026-12-04"))
        self.assertNotIn("1 / 3", body)

    def test_returns_empty_without_dated_section(self):
        self.assertEqual(newest_section(ledger(section("笔记", "无"))), ("", ""))


class RatioClaimsTest(unittest.TestCase):
    def test_only_claims_with_plan_total(self):
        claims = ratio_claims("- 33 / 85 与 5/85，另见 #165 与 4712/4713", 85)
        self.assertEqual([claim["checked"] for claim in claims], [33, 5])

    def test_ignores_other_denominators(self):
        self.assertEqual(ratio_claims("- 2 / 3 完成，3 / 12 文件", 85), [])


class CheckTest(unittest.TestCase):
    def test_ok_when_ledger_matches_plan(self):
        result = check(PLAN, ledger(section("2026-12-04 · 核对", "- 计划书 2 / 3 项已勾选。")))
        self.assertEqual(result["state"], "ok")
        self.assertEqual(result["problems"], [])

    def test_drift_when_ledger_is_stale(self):
        result = check(PLAN, ledger(section("2026-12-04 · 核对", "- 计划书勾选数仍为 1 / 3。")))
        self.assertEqual(result["state"], "drift")
        self.assertEqual(len(result["problems"]), 1)
        self.assertIn("1 / 3", result["problems"][0])

    def test_historical_sections_are_not_judged(self):
        result = check(
            PLAN,
            ledger(
                section("2026-12-04 · 新", "- 计划书 2 / 3 项已勾选。"),
                section("2026-12-03 · 旧", "- 当时计划书 1 / 3 项。"),
            ),
        )
        self.assertEqual(result["state"], "ok")

    def test_no_claim_is_not_drift(self):
        result = check(PLAN, ledger(section("2026-12-04 · 核对", "- 只有叙述，没有计数。")))
        self.assertEqual(result["state"], "no-claim")
        self.assertEqual(result["problems"], [])

    def test_header_mismatch_is_reported_even_without_ledger_claim(self):
        broken = PLAN.replace("**2 / 3（66.7%）**", "**1 / 3（33.3%）**")
        result = check(broken, ledger(section("2026-12-04 · 核对", "- 只有叙述。")))
        self.assertEqual(len(result["problems"]), 1)
        self.assertIn("计划书头部写 1/3", result["problems"][0])


if __name__ == "__main__":
    unittest.main()
