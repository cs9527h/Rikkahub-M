#!/usr/bin/env python3
"""退役的一次性证据门禁 → 现在怎么复跑（单一事实来源）。

2026-12-05 退役了 13 条按 PR 号 / 分支名写死的一次性证据 workflow
（见 `docs/audit/2026-12-05-retired-pr-gates.md`）。删掉的是**已经不可能为真**的
触发器，用例本身都还在 `app/src/androidTest` 里。

问题在于：只在文档里留一段 shell 命令，等于「能力还在、入口没了」——没人知道类名、
没人知道要跑哪条 gradle、跑完怎么算通过。这个文件把「哪条退役门禁 → 哪些测试类」
写成代码，`.github/workflows/evidence-rerun.yml` 按它一键复跑，
`scripts/ci/rerun_evidence_test.sh` 按它逐类跑并校验 XML 证据。

约定：
- `classes` 里写的是**全限定类名**，整类跑（比当年只钉一个方法更强，也不会因为
  方法改名就让入口失效）。
- `automated` 非空表示这条能力另有保留的 workflow 自动跑；空表示只能按需复跑。

用法：
    python3 scripts/ci/evidence_targets.py --list
    python3 scripts/ci/evidence_targets.py --json
    python3 scripts/ci/evidence_targets.py --resolve rm002-send-anchor
    python3 scripts/ci/evidence_targets.py --resolve me.rerere.rikkahub.ui.pages.chat.LongChatSendAnchorTest
"""
from __future__ import annotations

import argparse
import json
from dataclasses import dataclass
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
ANDROID_TEST_ROOT = ROOT / "app" / "src" / "androidTest" / "java"


@dataclass(frozen=True)
class RetiredGate:
    """一条已退役的一次性证据门禁。"""

    key: str
    workflow: str
    summary: str
    classes: tuple[str, ...]
    # 保留 workflow 里的等价自动入口；None 表示只能按需复跑。
    automated: str | None = None


GATES: tuple[RetiredGate, ...] = (
    RetiredGate(
        key="rm013-avatar-layout",
        workflow="chat-avatar-layout-test.yml",
        summary="RM-013 头像 / 窄栏布局（超大昵称、200% 字号、文档 chip 换行）",
        classes=(
            "me.rerere.rikkahub.ui.components.message.ChatMessageUserAvatarLayoutTest",
            "me.rerere.rikkahub.ui.components.message.ChatMessageAssistantAvatarLayoutTest",
        ),
    ),
    RetiredGate(
        key="rm002-peek-anchor",
        workflow="chat-window-regression.yml（仅改动 ui/pages/chat 窗口文件时才自动跑，此处提供按需复跑）",
        summary="RM-002 流式增长期间的 Peek 锚点（偏移重算 ≤48px、仍是同一条消息）",
        classes=(
            "me.rerere.rikkahub.ui.pages.chat.LongMessagePeekAnchorTest",
        ),
        automated="chat-window-regression.yml（paths 命中 ui/pages/chat 或 ChatService 时跑）",
    ),
    RetiredGate(
        key="rm015-message-time-single-line",
        workflow="（2.3.4 新增：消息时间必须单行，等价的自动入口是 daily-build 的 chat-message 批次）",
        summary="时间戳单行（今天/昨天/跨年 × 100%/200% × LTR/RTL × 用户/助手，行数=1、图标中线对齐、命中框 48dp）",
        classes=(
            "me.rerere.rikkahub.ui.components.message.ChatMessageTimeStampLayoutTest",
        ),
        automated="daily-build.yml 的 chat-message 批次（package me.rerere.rikkahub.ui.components.message，push/dispatch 必跑，PR 改 ui/components/message 时跑）",
    ),
    RetiredGate(
        key="rm014-message-reasoning-overlap",
        workflow="（2.3.3 新增：思考条不得压住正文，等价的自动入口是 daily-build 的 chat-message 批次）",
        summary="思考条与正文不相交（用户/助手 × 100%/200% × LTR/RTL × 折叠/展开，含流式追加）",
        classes=(
            "me.rerere.rikkahub.ui.components.message.ChatMessageReasoningOverlapTest",
        ),
        automated="daily-build.yml 的 chat-message 批次（package me.rerere.rikkahub.ui.components.message，push/dispatch 必跑，PR 改 ui/components/message 时跑）",
    ),
    RetiredGate(
        key="rm013-message-meta-rhythm",
        workflow="（2.3.2 新增：元信息垂直节奏，等价的自动入口是 daily-build 的 chat-message 批次）",
        summary="元信息垂直节奏（正文→操作行、操作行→用量行 同档，用户/助手 × 100%/200% × LTR/RTL）",
        classes=(
            "me.rerere.rikkahub.ui.components.message.ChatMessageMetaSpacingLayoutTest",
        ),
        automated="daily-build.yml 的 chat-message 批次（package me.rerere.rikkahub.ui.components.message，push/dispatch 必跑，PR 改 ui/components/message 时跑）",
    ),
    RetiredGate(
        key="rm001-startup",
        workflow="rm001-startup-notification-channels.yml",
        summary="RM-001 启动通知渠道六渠道注册 + 首帧时间戳语义",
        classes=(
            "me.rerere.rikkahub.StartupNotificationChannelsTest",
            "me.rerere.rikkahub.startup.AfterFirstContentDrawTest",
        ),
    ),
    RetiredGate(
        key="rm002-send-anchor",
        workflow="rm002-integrated-anchor-evidence.yml / rm002-paged-anchor-handshake.yml",
        summary="RM-002 长会话发送锚点与分页握手",
        classes=("me.rerere.rikkahub.ui.pages.chat.LongChatSendAnchorTest",),
        automated="chat-window-regression.yml（@ChatWindowGate 自动发现，改动 ui/pages/chat 或 ChatService 时跑）",
    ),
    RetiredGate(
        key="rm005-image-decode",
        workflow="rm005-image-decode.yml",
        summary="RM-005 图片解码 / 预览",
        classes=("me.rerere.rikkahub.ui.components.ui.ImagePreviewDecodeTest",),
    ),
    RetiredGate(
        key="rm005-preview-cache",
        workflow="rm005-preview-cache-stress.yml",
        summary="RM-005 预览缓存压测（重复多轮后缓存仍有界且复用最近文件）",
        classes=("me.rerere.rikkahub.ui.components.ui.ImagePreviewCacheStressTest",),
    ),
    RetiredGate(
        key="rm016-selection-quote",
        workflow="rm016-selection-evidence.yml",
        summary="RM-016 跨 part 选区引用",
        classes=("me.rerere.rikkahub.ui.components.message.ChatMessageSelectionQuoteTest",),
    ),
    RetiredGate(
        key="rm021-chat-selection",
        workflow="rm021-chat-selection.yml",
        summary="RM-021 聊天选区无障碍",
        classes=("me.rerere.rikkahub.ui.pages.chat.ChatSelectionAccessibilityTest",),
    ),
    RetiredGate(
        key="rm025-usage-provenance",
        workflow="rm025-usage-provenance.yml",
        summary="RM-025 助手用量来源标注",
        classes=("me.rerere.rikkahub.ui.components.message.ChatMessageUsageProvenanceTest",),
    ),
    RetiredGate(
        key="rm036-memory-source",
        workflow="rm036-memory-source.yml",
        summary="RM-036 记忆来源详情",
        classes=("me.rerere.rikkahub.ui.pages.memory.MemoryFileSourceDetailTest",),
    ),
    RetiredGate(
        key="rm036-history-source",
        workflow="rm036-source-evidence.yml",
        summary="RM-036 历史记忆候选来源可追溯",
        classes=("me.rerere.rikkahub.data.ai.memory.HistoryMemoryCandidateScopeTest",),
        automated="daily-build.yml instrumented「memory」批次（包过滤 me.rerere.rikkahub.data.ai.memory）",
    ),
    RetiredGate(
        key="rm049-managed-file-preview",
        workflow="rm049-managed-file-preview.yml",
        summary="RM-049 托管文件预览（PNG / DOCX / Markdown）",
        classes=("me.rerere.rikkahub.ui.components.file.ManagedFilePreviewDialogTest",),
    ),
    RetiredGate(
        key="rm051-managed-restore",
        workflow="rm051-managed-restore-evidence.yml",
        summary="RM-051 / RM-046 备份恢复后引用完整性（含独立安装恢复）",
        classes=(
            "me.rerere.rikkahub.data.sync.BackupManagerTest",
            "me.rerere.rikkahub.data.sync.IndependentInstallBackupRestoreTest",
        ),
    ),
)

GATES_BY_KEY = {gate.key: gate for gate in GATES}
ALL_CLASSES = tuple(dict.fromkeys(cls for gate in GATES for cls in gate.classes))


def source_path(class_name: str) -> Path:
    """全限定类名 → androidTest 源文件路径。"""
    return ANDROID_TEST_ROOT.joinpath(*class_name.split(".")).with_suffix(".kt")


def resolve(target: str) -> RetiredGate:
    """按门禁 key 或测试类名找到对应门禁；找不到时报出可用取值。"""
    if target in GATES_BY_KEY:
        return GATES_BY_KEY[target]
    for gate in GATES:
        if target in gate.classes:
            return gate
    available = ", ".join(GATES_BY_KEY)
    raise SystemExit(f"未知目标 {target!r}；可用门禁：{available}")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--list", action="store_true", help="列出全部退役门禁与复跑类")
    parser.add_argument("--json", action="store_true", help="以 JSON 输出")
    parser.add_argument("--resolve", metavar="GATE_OR_CLASS", help="打印该门禁要跑的测试类（每行一个）")
    args = parser.parse_args(argv)

    if args.resolve:
        for class_name in resolve(args.resolve).classes:
            print(class_name)
        return 0

    if args.json:
        print(
            json.dumps(
                [
                    {
                        "key": gate.key,
                        "retired_workflow": gate.workflow,
                        "summary": gate.summary,
                        "classes": list(gate.classes),
                        "automated": gate.automated,
                    }
                    for gate in GATES
                ],
                ensure_ascii=False,
                indent=2,
            )
        )
        return 0

    for gate in GATES:
        auto = gate.automated or "仅按需复跑"
        print(f"{gate.key:26} {gate.summary}")
        print(f"{'':26} 退役自 {gate.workflow}；自动入口：{auto}")
        for class_name in gate.classes:
            print(f"{'':26} - {class_name}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
