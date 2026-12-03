#!/usr/bin/env python3
"""把 lint XML 汇总成 GitHub Step Summary 里的一张表。

只做统计，不判断该不该修：CI 的职责是让数量可见，修复在代码里做。
用法：python3 scripts/ci/lint_summary.py app/build/reports/lint-results-githubDebug.xml
"""
from __future__ import annotations

import collections
import sys
import xml.etree.ElementTree as ET


def main(path: str) -> int:
    try:
        root = ET.parse(path).getroot()
    except (OSError, ET.ParseError) as exc:
        print(f"lint 报告读取失败：{exc}")
        return 1

    severity = collections.Counter()
    by_id = collections.Counter()
    by_file = collections.Counter()
    for issue in root.iter("issue"):
        sev = issue.get("severity", "Unknown")
        severity[sev] += 1
        by_id[issue.get("id", "?")] += 1
        location = issue.find("location")
        if location is not None and location.get("file"):
            by_file[location.get("file")] += 1

    total = sum(severity.values())
    print("### Lint 结果")
    print()
    print(f"总计 **{total}** 条：" + "，".join(f"{k} {v}" for k, v in severity.most_common()))
    print()
    if by_id:
        print("| Issue | 数量 |")
        print("| --- | --- |")
        for issue_id, count in by_id.most_common(10):
            print(f"| `{issue_id}` | {count} |")
        print()
    if by_file:
        print("| 文件 | 数量 |")
        print("| --- | --- |")
        for file_name, count in by_file.most_common(10):
            print(f"| `{file_name}` | {count} |")
    return 0


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("用法：lint_summary.py <lint-results.xml>")
        raise SystemExit(2)
    raise SystemExit(main(sys.argv[1]))
