"""守住「退役的一次性证据门禁仍然有可执行的复跑入口」。

退役 13 条失效 workflow 时最容易犯的错，是只在文档里留一段手敲命令：能力还在仓库里，
但没人知道类名、没人知道怎么算通过，等于丢了。这个测试盯住四件事：

1. `scripts/ci/evidence_targets.py` 里列出的每个测试类都**真的存在**（不是旧提交里的类名）；
2. 对应的退役 workflow 文件没有偷偷加回来；
3. `.github/workflows/evidence-rerun.yml` 这个 dispatch 入口还在，并且调的是复跑脚本；
4. 复跑脚本会按 JUnit XML 校验证据，不是跑完 Gradle 就算过。
"""
from __future__ import annotations

import re
from pathlib import Path
import sys
import unittest

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts" / "ci"))

import evidence_targets as targets  # noqa: E402


def trigger_block(text: str) -> str:
    """取出顶层 `on:` 到下一个顶层键之间的文本（只看触发器，不匹配注释）。"""
    lines = text.splitlines()
    try:
        start = next(i for i, line in enumerate(lines) if line.rstrip() == "on:")
    except StopIteration:
        raise AssertionError("workflow 没有 on: 触发器") from None
    block: list[str] = []
    for line in lines[start + 1:]:
        if line and not line[0].isspace():
            break
        block.append(line)
    return "\n".join(block)


class RetiredGateCoverageTest(unittest.TestCase):
    def test_every_gate_has_an_executable_class(self):
        for gate in targets.GATES:
            with self.subTest(gate=gate.key):
                self.assertTrue(gate.classes, f"{gate.key} 没有任何复跑目标")
                for class_name in gate.classes:
                    path = targets.source_path(class_name)
                    self.assertTrue(
                        path.is_file(),
                        f"{gate.key} 的复跑目标 {class_name} 在仓库里找不到（{path.relative_to(ROOT)}）",
                    )
                    simple_name = class_name.rsplit(".", 1)[-1]
                    declared = re.search(rf"^class\s+{re.escape(simple_name)}\b", path.read_text(encoding="utf-8"), re.MULTILINE)
                    self.assertIsNotNone(
                        declared,
                        f"{class_name} 源文件里没有同名测试类，复跑会 0 用例",
                    )

    def test_retired_workflows_are_not_resurrected(self):
        workflows_dir = ROOT / ".github" / "workflows"
        for gate in targets.GATES:
            for name in gate.workflow.split(" / "):
                with self.subTest(workflow=name):
                    self.assertFalse(
                        (workflows_dir / name).exists(),
                        f"{name} 已退役（见 docs/audit/2026-12-05-retired-pr-gates.md），不要加回触发器",
                    )

    def test_dispatch_entry_point_exists(self):
        workflow = ROOT / ".github" / "workflows" / "evidence-rerun.yml"
        self.assertTrue(workflow.is_file(), "退役门禁必须留一个 workflow_dispatch 入口")
        text = workflow.read_text(encoding="utf-8")
        triggers = trigger_block(text)
        self.assertIn("workflow_dispatch", triggers)
        self.assertNotIn(
            "pull_request",
            triggers,
            "一次性证据入口不能挂 PR 触发器，否则又变成恒 skipped 的灰色 check",
        )
        self.assertIn("scripts/ci/rerun_evidence_test.sh", text)

    def test_rerun_script_verifies_junit_xml(self):
        script = (ROOT / "scripts" / "ci" / "rerun_evidence_test.sh").read_text(encoding="utf-8")
        self.assertIn("verify_android_test_results.py", script, "跑完 Gradle 不算证据，必须校验用例真的执行过")
        self.assertIn("--resolve", script, "目标必须来自 evidence_targets.py，不能在脚本里再抄一份类名")

    def test_doc_lists_every_retired_workflow(self):
        doc = (ROOT / "docs" / "audit" / "2026-12-05-retired-pr-gates.md").read_text(encoding="utf-8")
        for gate in targets.GATES:
            for name in gate.workflow.split(" / "):
                with self.subTest(workflow=name):
                    self.assertIn(name, doc, f"退役记录里少了 {name}")

    def test_retired_gate_classes_still_run_somewhere(self):
        """退役门禁的用例必须仍被某个自动入口执行，不能只在登记表里挂着。

        2026-12-11 实测过：`ChatSelectionAccessibilityTest` 在 `rm021-chat-selection.yml`
        退役后落进了空档——登记表里还在，任何 workflow 都没跑它。这条断言盯住同一类问题：
        每个退役门禁类要么被 `run_instrumented_test_batch.sh` 的某个批次（按类名或按包）覆盖，
        要么带了自动发现注解、由对应脚本按注解收编。
        """
        workflow_text = "\n".join(
            path.read_text(encoding="utf-8")
            for path in sorted((ROOT / ".github" / "workflows").glob("*.yml"))
        )
        batch_targets = set(
            re.findall(r"run_instrumented_test_batch\.sh\s+(\S+)\s+'?([^'\s]+)'?", workflow_text)
        )
        batch_classes = {cls for _, target in batch_targets for cls in target.split(",") if "." in cls}
        batch_packages = {target for _, target in batch_targets if "." in target}
        discovered = " ".join(
            path.read_text(encoding="utf-8")
            for path in sorted((ROOT / "scripts" / "ci").glob("*.sh"))
        )
        annotations = set(re.findall(r"--\s*'(@\w+)'", discovered))
        self.assertTrue(annotations, "自动发现脚本里读不到任何注解，门禁发现机制可能被改坏")

        for gate in targets.GATES:
            for class_name in gate.classes:
                with self.subTest(gate=gate.key, klass=class_name):
                    path = targets.source_path(class_name)
                    if any(annotation in path.read_text(encoding="utf-8") for annotation in annotations):
                        continue
                    package = class_name.rsplit(".", 1)[0]
                    covered = class_name in batch_classes or package in batch_packages
                    self.assertTrue(
                        covered,
                        f"{class_name} 没有任何自动入口在执行：退役的 {gate.workflow} 不能是它唯一的家",
                    )


class ResolveTest(unittest.TestCase):
    def test_resolve_by_gate_key(self):
        gate = targets.resolve("rm002-send-anchor")
        self.assertEqual(
            gate.classes,
            ("me.rerere.rikkahub.ui.pages.chat.LongChatSendAnchorTest",),
        )

    def test_resolve_by_class_name(self):
        gate = targets.resolve("me.rerere.rikkahub.data.sync.BackupManagerTest")
        self.assertEqual(gate.key, "rm051-managed-restore")

    def test_resolve_unknown_target_fails_loudly(self):
        with self.assertRaises(SystemExit) as caught:
            targets.resolve("me.rerere.rikkahub.NotATest")
        self.assertIn("rm013-avatar-layout", str(caught.exception))

    def test_gate_keys_are_unique(self):
        keys = [gate.key for gate in targets.GATES]
        self.assertEqual(len(keys), len(set(keys)), "门禁 key 必须唯一，否则 dispatch 会跑错目标")


if __name__ == "__main__":
    unittest.main()
