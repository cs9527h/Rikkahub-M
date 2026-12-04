#!/usr/bin/env python3
"""chat-window-regression 门禁的“自动发现”契约测试。

背景：#508/#511/#516 等 PR 每新增一个窗口用例，都要同时改
`scripts/ci/run_chat_window_regression.sh` 的静态 classes 列表和
`.github/workflows/chat-window-regression.yml` 的 paths/正则，这两个共享文件因此成为
并行 PR 的冲突热点。改成 `@ChatWindowGate` 注解自动发现后，新增用例只碰自己的新文件。

本测试保证修复不会被悄悄改回静态列表，并保证被发现的类都能正确解析出全限定名。
"""
from __future__ import annotations

import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PKG_DIR = ROOT / "app/src/androidTest/java/me/rerere/rikkahub/ui/pages/chat"
SCRIPT = ROOT / "scripts/ci/run_chat_window_regression.sh"
WORKFLOW = ROOT / ".github/workflows/chat-window-regression.yml"

ANNOTATION = "@ChatWindowGate"


def gate_sources() -> list[Path]:
    return sorted(p for p in PKG_DIR.glob("*.kt") if ANNOTATION in p.read_text())


def test_annotation_file_exists() -> None:
    assert (PKG_DIR / "ChatWindowGate.kt").exists(), "ChatWindowGate 注解文件被删除"


def test_discovery_finds_classes() -> None:
    sources = gate_sources()
    assert sources, "没有任何测试类标注 @ChatWindowGate，门禁会空跑"


def test_every_gate_source_declares_package() -> None:
    for source in gate_sources():
        first_lines = source.read_text().splitlines()
        package = next((l for l in first_lines if l.startswith("package ")), None)
        assert package, f"{source.name} 缺少 package 行，脚本无法推导全限定类名"
        assert package.strip() == "package me.rerere.rikkahub.ui.pages.chat", source.name


def test_annotation_sits_on_class_declaration() -> None:
    pattern = re.compile(r"^@ChatWindowGate\n(@[A-Za-z].*\n)*((internal |private |open |abstract )?class )", re.M)
    for source in gate_sources():
        assert pattern.search(source.read_text()), f"{source.name} 的 @ChatWindowGate 不在类声明上"


def test_script_has_no_static_class_list() -> None:
    script = SCRIPT.read_text()
    assert "classes=(" in script, "脚本应仍以 classes=() 起手"
    assert "me.rerere.rikkahub.ui.pages.chat." not in script.split("results=")[0], (
        "脚本头部又出现了静态类名列表；新用例应只加注解，不再改脚本"
    )
    assert ANNOTATION in script, "脚本应通过注解发现用例"


def test_script_fails_loudly_when_discovery_is_empty() -> None:
    script = SCRIPT.read_text()
    assert "门禁用例自动发现为空" in script, "发现为空时必须报错退出，不能静默跳过"


def test_workflow_scope_matches_package_dir() -> None:
    workflow = WORKFLOW.read_text()
    assert "ui/pages/chat/" in workflow, "scope 正则应匹配 androidTest 包目录"
    assert "ChatWindowScrollRegressionTest|" not in workflow, (
        "workflow 不应再按类名逐个枚举（会重新引入冲突热点）"
    )
    assert "app/src/androidTest/java/me/rerere/rikkahub/ui/pages/chat/**" in workflow, (
        "push 侧 paths 应按包目录匹配"
    )


if __name__ == "__main__":
    failures = 0
    for name, func in sorted(globals().items()):
        if name.startswith("test_") and callable(func):
            try:
                func()
                print(f"ok   {name}")
            except AssertionError as error:  # noqa: PERF203
                failures += 1
                print(f"FAIL {name}: {error}")
    raise SystemExit(1 if failures else 0)
