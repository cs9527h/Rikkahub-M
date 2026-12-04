"""验收清单校验器自身的单测：计数不一致、缺条目、证据缺口、头部重写都要被抓住。"""

import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from ci.acceptance_manifest import (  # noqa: E402
    Item,
    build_manifest,
    check,
    classify_evidence,
    load_upstream_allowlist,
    parse_plan,
    render_header,
    render_matrix,
)

HEADER = "当前进度：正式勾选 **{n} / 85（{p:.1f}%）**，2026-12-03 复核。"


def plan_text(checked: set[str], header_n: int | None = None, bodies: dict[str, str] | None = None) -> str:
    bodies = bodies or {}
    n = len(checked) if header_n is None else header_n
    lines = ["# 计划", "", HEADER.format(n=n, p=n / 85 * 100), ""]
    for i in range(1, 86):
        rid = f"RM-{i:03d}"
        body = bodies.get(rid, f"**条目** — 说明。")
        if rid in checked:
            body += " [#12](https://github.com/cs9527h/Rikkahub-M/pull/12) 合入 `abcdef1234`。"
        lines.append(f"- [{'x' if rid in checked else ' '}] {rid} {body}")
    return "\n".join(lines) + "\n"


class ParseTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.path = Path(self.tmp.name) / "plan.md"

    def tearDown(self):
        self.tmp.cleanup()

    def write(self, text):
        self.path.write_text(text, encoding="utf-8")
        return parse_plan(self.path)

    def test_extracts_ids_marks_and_evidence(self):
        items, header, _ = self.write(plan_text({"RM-001", "RM-085"}))
        self.assertEqual(header, 2)
        self.assertEqual([i.id for i in items], [f"RM-{n:03d}" for n in range(1, 86)])
        self.assertTrue(items[0].checked)
        self.assertEqual(items[0].evidence["prs"], [12])
        self.assertEqual(items[0].evidence["commits"], ["abcdef1234"])
        self.assertFalse(items[1].checked)

    def test_out_of_range_id_is_reported_by_check(self):
        text = plan_text({"RM-001"}).replace("RM-085", "RM-086")
        items, header, _ = self.write(text)
        problems = check(items, header, build_manifest(items, header))
        self.assertTrue(any("缺条目" in p for p in problems))

    def test_duplicate_id_is_reported_by_check(self):
        text = plan_text({"RM-001"}).replace("- [ ] RM-003", "- [x] RM-002", 1)
        items, header, _ = self.write(text)
        problems = check(items, header, build_manifest(items, header))
        self.assertTrue(any("重复条目" in p for p in problems))


class CheckTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.path = Path(self.tmp.name) / "plan.md"

    def tearDown(self):
        self.tmp.cleanup()

    def plan(self, checked, header_n=None, bodies=None):
        self.path.write_text(plan_text(set(checked), header_n, bodies), encoding="utf-8")
        return parse_plan(self.path)

    def test_header_count_mismatch_fails(self):
        items, header, _ = self.plan({"RM-001", "RM-002"}, header_n=1)
        problems = check(items, header, build_manifest(items, header))
        self.assertTrue(any("头部计数 1/85 与实际勾选 2" in p for p in problems))

    def test_manifest_drift_is_detected(self):
        items, header, _ = self.plan({"RM-001"})
        m = build_manifest(items, header)
        m["items"][0]["checked"] = False
        problems = check(items, header, m)
        self.assertTrue(any("RM-001 勾选态不一致" in p for p in problems))

    def test_checked_without_evidence_is_gap_only_in_strict_mode(self):
        text = plan_text({"RM-003"}).replace(
            " [#12](https://github.com/cs9527h/Rikkahub-M/pull/12) 合入 `abcdef1234`。", "")
        self.path.write_text(text, encoding="utf-8")
        items, header, _ = parse_plan(self.path)
        m = build_manifest(items, header)
        self.assertEqual([i.id for i in items if i.evidence_gap], ["RM-003"])
        self.assertFalse(any("证据" in p for p in check(items, header, m)))
        self.assertTrue(any("没有任何 PR/commit/CI 证据" in p for p in check(items, header, m, strict=True)))

    def test_unchecked_item_keeps_blocker_classification(self):
        items, _, _ = self.plan({"RM-001"}, bodies={"RM-002": "**长对话** — 真机万条未测。"})
        item = {i.id: i for i in items}["RM-002"]
        self.assertEqual(item.blockers, ["device"])


class PolicyDeferralTest(unittest.TestCase):
    """2.1.0 政策结项：标记只能落在已勾选条目上，矩阵必须与真机验收区分。"""

    MARK = " 〔2.1.0 政策结项：device,benchmark；真机/基准验收转发布后跟踪，见 docs/acceptance/POLICY_2.1.0.md〕"

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.path = Path(self.tmp.name) / "plan.md"

    def tearDown(self):
        self.tmp.cleanup()

    def load(self, checked, bodies=None):
        self.path.write_text(plan_text(set(checked), bodies=bodies), encoding="utf-8")
        return parse_plan(self.path)

    def test_marker_is_parsed_only_for_checked_item(self):
        items, _, _ = self.load({"RM-001"}, bodies={"RM-001": "**冷启动** — 说明。" + self.MARK})
        item = {i.id: i for i in items}["RM-001"]
        self.assertTrue(item.checked)
        self.assertEqual(set(item.deferred), {"device", "benchmark"})

    def test_marker_on_unchecked_item_is_reported(self):
        items, header, _ = self.load(set(), bodies={"RM-001": "**冷启动** — 说明。" + self.MARK})
        problems = check(items, header, build_manifest(items, header))
        self.assertTrue(any("带 2.1.0 政策结项标记但未勾选" in p for p in problems))

    def test_unknown_deferral_category_is_reported(self):
        mark = " 〔2.1.0 政策结项：device,holodeck；真机验收转发布后跟踪，见 docs/acceptance/POLICY_2.1.0.md〕"
        items, header, _ = self.load({"RM-001"}, bodies={"RM-001": "**冷启动** — 说明。" + mark})
        problems = check(items, header, build_manifest(items, header))
        self.assertTrue(any("政策结项类别未知" in p and "holodeck" in p for p in problems))

    def test_matrix_distinguishes_policy_deferral_from_device_verified(self):
        items, header, _ = self.load({"RM-001", "RM-002"}, bodies={
            "RM-001": "**冷启动** — 说明。" + self.MARK,
            "RM-002": "**长对话** — 说明。",
        })
        md = render_matrix(self.path, build_manifest(items, header))
        self.assertIn("| RM-001 | 冷启动 | 已结项（真机/基准验收转发布后跟踪） |", md)
        self.assertIn("| RM-002 | 长对话 | 最终验收完成 |", md)
        self.assertIn("按 2.1.0 政策结项：1 项", md)

class RenderTest(unittest.TestCase):
    def test_only_progress_line_is_rewritten(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / "plan.md"
            body = plan_text({"RM-001"}, header_n=9) + "\n> 历史快照：正式勾选 **9 / 85**\n"
            p.write_text(body, encoding="utf-8")
            out = render_header(p, 50)
            self.assertIn("正式勾选 **50 / 85（58.8%）**", out)
            self.assertIn("历史快照：正式勾选 **9 / 85**", out)
            self.assertIn("2026-12-03 复核。", out)


class ManifestFileTest(unittest.TestCase):
    def test_repo_manifest_is_complete(self):
        root = Path(__file__).resolve().parent.parent
        m = json.loads((root / "docs/acceptance/rm85-manifest.json").read_text(encoding="utf-8"))
        self.assertEqual(m["total"], 85)
        self.assertEqual([i["id"] for i in m["items"]], [f"RM-{n:03d}" for n in range(1, 86)])
        for i in m["items"]:
            self.assertIn("checked", i)
            self.assertIsInstance(i["evidence"], dict)


if __name__ == "__main__":
    unittest.main()

class EvidenceMergeTest(unittest.TestCase):
    """证据提交必须在 baseline 分支上：拿 open PR 的 SHA 冒充分完成要被抓住。"""

    def item(self, rid: str, sha: str) -> Item:
        return Item(id=rid, checked=True, evidence={"commits": [sha]})

    def test_branch_only_commit_is_reported_as_unmerged(self):
        items = [self.item("RM-010", "aaaabbbb")]
        branch_only, unknown = classify_evidence(
            items,
            master={"11112222"},
            upstream={"99990000"},
            known={"11112222", "aaaabbbb"},
        )
        self.assertEqual([("RM-010", "aaaabbbb")], branch_only)
        self.assertEqual([], unknown)

    def test_upstream_commit_is_accepted(self):
        # 计划书会引用 rikkahub/rikkahub 的提交说明「上游修复我方已有等效实现」
        items = [self.item("RM-054", "496c6311")]
        branch_only, unknown = classify_evidence(items, master={"11112222"},
                                                  upstream={"496c631133"}, known={"11112222"})
        self.assertEqual([], branch_only)
        self.assertEqual([], unknown)

    def test_merged_commit_is_accepted(self):
        items = [self.item("RM-002", "c3179b87d")]
        branch_only, unknown = classify_evidence(items, master={"c3179b87d00"},
                                                  upstream=set(), known={"c3179b87d00"})
        self.assertEqual([], branch_only)
        self.assertEqual([], unknown)

    def test_unknown_commit_is_reported_separately(self):
        items = [self.item("RM-046", "deadbeef")]
        branch_only, unknown = classify_evidence(items, master={"11112222"},
                                                  upstream=set(), known={"11112222"})
        self.assertEqual([], branch_only)
        self.assertEqual([("RM-046", "deadbeef")], unknown)


class UpstreamAllowlistTest(unittest.TestCase):
    """CI 里没有 upstream remote：白名单只能放行上游对照引用，不能放行自己分支的提交。"""

    def item(self, rid: str, sha: str) -> Item:
        return Item(id=rid, checked=True, evidence={"commits": [sha]})

    def test_allowlisted_upstream_sha_is_accepted(self):
        branch_only, unknown = classify_evidence(
            [self.item("RM-052", "496c6311")], master=set(), upstream=set(),
            known={"496c6311aa"}, allowlisted={"496c6311"},
        )
        self.assertEqual([], branch_only)
        self.assertEqual([], unknown)

    def test_allowlist_does_not_cover_branch_only_commit(self):
        branch_only, unknown = classify_evidence(
            [self.item("RM-010", "aaaabbbb")], master=set(), upstream=set(),
            known={"aaaabbbb"}, allowlisted={"496c6311"},
        )
        self.assertEqual([("RM-010", "aaaabbbb")], branch_only)
        self.assertEqual([], unknown)


class AcceptanceMatrixTest(unittest.TestCase):
    """RM-085：状态矩阵必须从 manifest 生成，85 项一条不漏，且不能手写成另一套口径。"""

    def _plan(self, text: str) -> Path:
        handle = tempfile.NamedTemporaryFile("w", suffix=".md", delete=False, encoding="utf-8")
        handle.write(text)
        handle.close()
        return Path(handle.name)

    def _manifest(self, items: list[Item]) -> dict:
        from dataclasses import asdict

        return {"items": [asdict(i) for i in items]}

    def test_matrix_lists_every_item_with_its_state(self):
        plan = self._plan(
            "# 计划\n\n### 性能与流畅度（3项）\n\n"
            "- [x] RM-001 **冷启动** — 说明\n"
            "- [ ] RM-002 **长对话** — 说明\n"
            "- [ ] RM-003 **流式** — 说明\n"
        )
        manifest = self._manifest([
            Item(id="RM-001", checked=True, evidence={"prs": [11], "commits": ["abc1234"]}),
            Item(id="RM-002", checked=False, blockers=["device"], evidence={"prs": [12]}),
            Item(id="RM-003", checked=False, blockers=["benchmark"]),
        ])

        md = render_matrix(plan, manifest)

        self.assertIn("| RM-001 | 冷启动 | 最终验收完成 | PR #11；commit `abc1234` | — |", md)
        self.assertIn("| RM-002 | 长对话 | 代码/自动化有证据，待阻塞项验收 | PR #12 | 真机/物理设备 |", md)
        self.assertIn("| RM-003 | 流式 | 未开发或没有验收记录 | — | 基准数据", md)
        self.assertIn("## 性能与流畅度", md)

    def test_matrix_counts_match_the_items(self):
        plan = self._plan(
            "# 计划\n\n### 性能与流畅度（2项）\n\n"
            "- [x] RM-001 **冷启动** — 说明\n"
            "- [ ] RM-002 **长对话** — 说明\n"
        )
        manifest = self._manifest([
            Item(id="RM-001", checked=True, evidence={"prs": [11]}),
            Item(id="RM-002", checked=False, blockers=["device"]),
        ])

        md = render_matrix(plan, manifest)

        self.assertIn("条目：2 条，计划书勾选：1", md)
        self.assertIn("最终验收完成 1", md)
        self.assertIn("真机/物理设备 1", md)

    def test_matrix_is_byte_identical_for_the_same_input(self):
        plan = self._plan("# 计划\n\n### 测试（1项）\n\n- [ ] RM-001 **冷启动** — 说明\n")
        manifest = self._manifest([Item(id="RM-001", checked=False, blockers=["benchmark"])])

        self.assertEqual(render_matrix(plan, manifest), render_matrix(plan, manifest))

    def test_unknown_blocker_falls_back_to_the_raw_key(self):
        plan = self._plan("# 计划\n\n### 测试（1项）\n\n- [ ] RM-001 **冷启动** — 说明\n")
        manifest = self._manifest([Item(id="RM-001", checked=False, blockers=["brand-new-blocker"])])

        self.assertIn("brand-new-blocker", render_matrix(plan, manifest))
