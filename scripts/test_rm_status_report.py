"""巡检脚本自身的单测：停滞红灯、阻塞归类、证据缺口都要被识别，且不能误判绿。"""

import json
import sys
import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from ci.rm_status_report import plan_truth, render, stale_red_prs  # noqa: E402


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
            "latest_v2_tag": "v2.0.0", "latest_release": None}, truth={"checked": 55, "total": 85})
        self.assertIn("55/85", text)
        self.assertIn("RM-046", text)
        self.assertIn("v2.0.0", text)

    def test_evidence_gap_is_flagged(self):
        text = render(self.status(55, [], ["RM-027"]), ("abc1234", "now"), [], {
            "latest_v2_tag": "无", "latest_release": None}, truth={"checked": 55, "total": 85})
        self.assertIn("已勾选但缺证据", text)
        self.assertIn("RM-027", text)

    def test_ready_and_draft_pr_are_distinguished(self):
        text = render(self.status(55, []), ("abc1234", "now"),
                      [pr(40, [], 1, draft=True), pr(41, [], 1)], {
                          "latest_v2_tag": "无", "latest_release": None}, truth={"checked": 55, "total": 85})
        self.assertIn("#40 [draft]", text)
        self.assertIn("#41 [ready]", text)

    def test_manifest_behind_plan_is_called_out(self):
        # 巡检只读 manifest 时，旧分支上跑出来的进度会比计划书小；这种「少报」必须显式告警
        text = render(self.status(56, ["RM-011"]), ("abc1234", "now"), [], {
            "latest_v2_tag": "无", "latest_release": None}, truth={"checked": 67, "total": 85})
        self.assertIn("67/85", text)
        self.assertIn("manifest 停在 56/85", text)
        self.assertIn("acceptance_manifest.py import", text)

    def test_consistent_manifest_has_no_warning(self):
        text = render(self.status(67, []), ("abc1234", "now"), [], {
            "latest_v2_tag": "无", "latest_release": None}, truth={"checked": 67, "total": 85})
        self.assertNotIn("manifest 停在", text)


class PlanTruthTest(unittest.TestCase):
    def test_plan_truth_matches_the_shipped_plan(self):
        # 真仓库里计划书与 manifest 必须一致；不一致说明有人改了勾选没重生成 manifest。
        # 期望值从 manifest 读，不写死具体数字：写死 67 会让每次正常推进勾选都变成红灯，
        # 那种红灯只能靠又一次改测试来消掉，等于把「计划书与 manifest 一致」这条不变量删了。
        truth = plan_truth()
        manifest = json.loads(
            (Path(__file__).resolve().parent.parent / "docs" / "acceptance" / "rm85-manifest.json")
            .read_text(encoding="utf-8")
        )
        self.assertEqual(85, truth["total"])
        self.assertEqual(85, manifest["total"])
        self.assertEqual(truth["total"], len(manifest["items"]))
        checked_items = sum(1 for item in manifest["items"] if item["checked"])
        # 三处计数必须相等：计划书勾选数 == manifest 头部计数 == manifest 里实际勾选的条目数。
        self.assertEqual(truth["checked"], manifest["checked"])
        self.assertEqual(truth["checked"], checked_items)
        self.assertEqual(truth["checked"], manifest["plan_header_count"])


if __name__ == "__main__":
    unittest.main()
