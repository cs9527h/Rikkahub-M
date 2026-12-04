#!/usr/bin/env python3
"""把仪器测试打印的逐轮内存序列从 CI 的 logcat 归档里还原成 CSV（RM-006）。

背景：`ChatSessionMemoryPssTest` / `ConversationSessionPageEntryExitTest` 会把每轮采样
（totalPss / dalvikPss / nativePss / Java 堆容量与存活量 + 逐轮增量）按 `RM006_PERF` 打出。
仪器测试的 stdout 不进归档的 XML，但 AGP 会把每个用例的 logcat 写进
`app/build/outputs/androidTest-results/connected/.../logcat-<类>-<方法>.txt`，那份是归档的。

所以序列不靠在设备上留文件（`connectedAndroidTest` 跑完会把 APK 卸掉，事后 run-as 取不到），
而是由本脚本从 logcat 归档里重建：

    python3 scripts/ci/collect_perf_evidence.py app/build/instrumented-evidence/chat-window/perf

输出每个 series 一份 `<series>.csv`，由 `run_chat_window_regression.sh` 在每类跑完后调用，
随 `CI-chat-window-regression` artifact 一起归档。找不到序列不是失败：断言已经判过红绿，
这里只负责让数字可复核，所以只给 warning。
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

MARKER = "RM006_PERF: "
SERIES_PATTERN = re.compile(r"^series=(\S+)$")
HEADER_PREFIX = "round,"


def series_from(text: str) -> dict[str, list[str]]:
    """从一份 logcat 里取出所有序列；`series=<name>` 之后的行都属于它，直到下一个 series。"""
    series: dict[str, list[str]] = {}
    current: str | None = None
    for raw in text.splitlines():
        index = raw.find(MARKER)
        if index < 0:
            continue
        payload = raw[index + len(MARKER):].rstrip()
        match = SERIES_PATTERN.match(payload)
        if match:
            current = match.group(1)
            series.setdefault(current, [])
            continue
        if current is not None:
            series[current].append(payload)
    return series


def main(argv: list[str]) -> int:
    out_dir = Path(argv[1] if len(argv) > 1 else "app/build/instrumented-evidence/chat-window/perf")
    results = Path(argv[2] if len(argv) > 2 else "app/build/outputs/androidTest-results")
    out_dir.mkdir(parents=True, exist_ok=True)

    if not results.exists():
        print(f"::warning title=无内存序列::没有 {results}，跳过逐轮内存证据归档")
        return 0

    written: dict[str, str] = {}
    for logcat in sorted(results.rglob("logcat-*.txt")):
        try:
            text = logcat.read_text(encoding="utf-8", errors="replace")
        except OSError as error:
            print(f"::warning title=无内存序列::读取 {logcat} 失败: {error}")
            continue
        for name, lines in series_from(text).items():
            if not lines or not lines[0].startswith(HEADER_PREFIX):
                continue
            content = "\n".join(lines) + "\n"
            if written.setdefault(name, content) != content:
                print(f"::warning title=内存序列重复::{name} 在不同 logcat 里内容不一致，保留第一次的")
    for name, content in written.items():
        target = out_dir / f"{name}.csv"
        target.write_text(content, encoding="utf-8")
        print(f"== 内存序列 {target}")
        print(content, end="")

    if not written:
        print(f"::warning title=无内存序列::{results} 的 logcat 里没有 RM006_PERF 序列")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
