#!/usr/bin/env python3
"""#638：一个诊断指标只允许一个生产写入点。

为什么要有这个脚本：并行接测量点时，同一件事很容易被两处各写一次——首 Token 既在
provider 包装层记、又在会话服务层记；帧耗时既有 Activity 采样器又有 FrameMetrics 监听器。
结果是同一个请求计两次、直方图样本翻倍，P50 看着没问题，count/sum 和错误率却是错的，
而且没有任何测试会红。

规则：
  R001  同一 `MetricId.X` 在 `*/src/main/**` 里只能出现在一个文件的写入调用中
        （`record` / `increment` / `recordSampled` / `recordGauge`）。
  R002  写入调用允许跨行，但 `record(` 与 `MetricId.X` 之间不超过 [CALL_SPAN] 个字符，
        避免把函数体里远处的另一条写入算到这次调用上。

退出码：0 通过；1 发现多写；2 参数错误。
"""
from __future__ import annotations

import argparse
import re
import sys
from collections import defaultdict
from pathlib import Path

CALL_SPAN = 80
WRITE_RE = re.compile(
    r"(?:DiagnosticsMetrics\.)?(?:record|increment|recordSampled|recordGauge)\("
    r"[\s\S]{0,%d}?MetricId\.([A-Z_0-9]+)" % CALL_SPAN
)
SKIP = ("/build/",)


def iter_sources(root: Path):
    for path in root.rglob("*.kt"):
        text = path.as_posix()
        if any(part in text for part in SKIP):
            continue
        if "/src/main/" not in text:
            continue
        yield path


def collect(root: Path) -> dict[str, set[str]]:
    sites: dict[str, set[str]] = defaultdict(set)
    for path in iter_sources(root):
        try:
            content = path.read_text(encoding="utf-8")
        except OSError:
            continue
        for match in WRITE_RE.finditer(content):
            sites[match.group(1)].add(path.as_posix())
    return sites


def report(sites: dict[str, set[str]]) -> list[str]:
    problems = []
    for metric, files in sorted(sites.items()):
        if len(files) > 1:
            problems.append(f"{metric}: {len(files)} 个写入点 -> {', '.join(sorted(files))}")
    return problems


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", default=".", help="仓库根目录")
    parser.add_argument("--check", action="store_true", help="发现多写则退出 1")
    args = parser.parse_args(argv)

    root = Path(args.root)
    if not root.is_dir():
        print(f"根目录不存在: {root}", file=sys.stderr)
        return 2

    sites = collect(root)
    problems = report(sites)
    if problems:
        print("发现同一指标有多个生产写入点（同一事件会被计两次）：")
        for line in problems:
            print("  " + line)
        print("\n每个指标只保留一个写入点：选离事件最近、覆盖最全的那一处，另一处删除并留注释说明归属。")
        return 1 if args.check else 0

    print(f"指标写入点唯一性通过：{len(sites)} 个指标，均只有一处写入。")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
