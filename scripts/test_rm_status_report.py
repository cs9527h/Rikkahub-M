"""巡检脚本自身的单测：停滞红灯、阻塞归类、证据缺口都要被识别，且不能误判绿。"""

import sys
import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from ci.rm_status_report import render, stale_red_prs  # noqa: E402


def pr(number: int, failing: list[str], hours_ago: int, draft: bool = False) -> dict:
    updated = (datetime.now(timezone.utc) - timedelta(hours=hours_ago)).isoformat()
    return {"number": number, "title": f"PR {number}", "draft": draft,
            "mergeable": "MERGEABLE", "failing": failing, "pending": 0, "updated": updated}


class StaleRedTest(unittest.TestCase):
    def test_red_pr_older_than_24h_is_stale(self):
        self.assertEqual([30], [p["number"] for p in stale_red_prs([pr(30, ["Build"], 30)])])

    def test_fresh_red_pr_is_not_stale(self):
        self.assertEqual([], stale_red_prs([pr(31, ["Build"], 2)]))

    def test_green_old_pr_is_not_stale(self):
        self.assertEqual([], stale_red_prs([pr(32, [], 48)]))


class RenderTest(unittest.TestCase):
    def status(self, checked: int, unchecked: list[str], gaps: list[str] | None = None) -> dict:
        return {"checked": checked, "unchecked": unchecked,
                "blockers": {"device": ["RM-046"]}, "evidence_gaps": gaps or []}

    def test_counts_and_blockers_appear(self):
        text = render(self.status(55, ["RM-046"]), ("abc1234", "now"), [], {
            "latest_v2_tag": "v2.0.0", "latest_release": None})
        self.assertIn("55/85", text)
        self.assertIn("RM-046", text)
        self.assertIn("v2.0.0", text)

    def test_evidence_gap_is_flagged(self):
        text = render(self.status(55, [], ["RM-027"]), ("abc1234", "now"), [], {
            "latest_v2_tag": "无", "latest_release": None})
        self.assertIn("已勾选但缺证据", text)
        self.assertIn("RM-027", text)

    def test_ready_and_draft_pr_are_distinguished(self):
        text = render(self.status(55, []), ("abc1234", "now"),
                      [pr(40, [], 1, draft=True), pr(41, [], 1)], {
                          "latest_v2_tag": "无", "latest_release": None})
        self.assertIn("#40 [draft]", text)
        self.assertIn("#41 [ready]", text)


if __name__ == "__main__":
    unittest.main()
