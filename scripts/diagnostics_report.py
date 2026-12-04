#!/usr/bin/env python3
"""生成供开发/其他 AI 读取的聚合诊断报告（RM-638）。

用法：
    TELEMETRY_DB=/data/telemetry.db python3 scripts/diagnostics_report.py \
        --from 2026-11-28 --to 2026-12-04 --out-dir docs/diagnostics

只读 SQLite 的聚合表，不接受任何逐设备数据。输出两个文件：
- diagnostics-report.json：机器可读，含口径、指标、错误排行、版本对比；
- diagnostics-report.md：人读摘要，先说样本量与局限，再说数字。

局限声明固定写在报告里：只覆盖主动上报的设备（采样偏差）、没有因果结论、
分位数为分桶加权近似，样本不足时明确写“样本不足，待真实数据”。
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "telemetry-server"))

from app import db, diagnostics  # noqa: E402

MIN_SAMPLES = 5
KEY_METRIC_NOTES = {
    "startup_cold_ms": "冷启动到可交互的毫秒数",
    "frame_time_ms": "单帧耗时均值",
    "api_first_token_ms": "首 token 延迟",
    "memory_recall_ms": "记忆召回耗时",
    "db_query_ms": "数据库查询耗时",
    "anr_count": "ANR 次数",
    "crash_count": "崩溃次数",
    "jank_count": "掉帧次数",
    "api_timeout_count": "API 超时次数",
    "memory_cache_hit": "记忆缓存命中次数",
}


def render_markdown(report: dict, *, since: str, until: str) -> str:
    lines: list[str] = []
    lines.append("# 技术诊断聚合报告")
    lines.append("")
    lines.append(f"- 统计区间：{since} ~ {until}")
    lines.append(f"- 生成时间：{datetime.now(timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ')}")
    lines.append(f"- 样本：{report['samples']} 批（每批是一个安装的一次窗口上报）")
    lines.append("")
    lines.append("## 统计局限（先读这段）")
    lines.append("")
    lines.append("- 只覆盖**主动开启上报**的设备，样本不是全体用户，存在采样偏差。")
    lines.append("- 只有相关性，没有因果：版本差异可能同时来自设备档位、地区、使用强度。")
    lines.append("- 分位数是**分桶加权近似**：用每批自带的 p50/p95 与 count 加权，不是精确分位数。")
    lines.append(f"- 批数 < {MIN_SAMPLES} 的分组一律不输出，避免从个位数样本得出结论。")
    if report["samples"] < MIN_SAMPLES:
        lines.append("")
        lines.append("> **样本不足，待真实数据。** 以下内容仅验证管道连通，不能用于判断版本优劣。")
    lines.append("")
    lines.append("## 版本分布与设备构成")
    lines.append("")
    if not report["versions"]:
        lines.append("_样本不足，待真实数据（版本分组均被抑制）。_")
    else:
        lines.append("| 版本 | 批数 | 窗口 | 设备档位 | SDK | ABI |")
        lines.append("|---|---|---|---|---|---|")
        for v in report["versions"]:
            lines.append(
                "| {ver} | {n} | {a}~{b} | {tier} | {sdk} | {abi} |".format(
                    ver=v["version"],
                    n=v["samples"],
                    a=v["first_window"],
                    b=v["last_window"],
                    tier=json.dumps(v["device_tier"], ensure_ascii=False),
                    sdk=json.dumps(v["sdk"], ensure_ascii=False),
                    abi=json.dumps(v["abi"], ensure_ascii=False),
                )
            )
    lines.append("")
    lines.append("## 关键指标")
    lines.append("")
    if not report["metrics"]:
        lines.append("_样本不足，待真实数据（指标批数不足被抑制）。_")
    else:
        lines.append("| 指标 | 说明 | 样本数(count) | 加权 P50 | 加权 P95 | max | 批数 |")
        lines.append("|---|---|---|---|---|---|---|")
        for metric_id, block in report["metrics"].items():
            lines.append(
                f"| `{metric_id}` | {KEY_METRIC_NOTES.get(metric_id, '')} | {block['count']} | "
                f"{block['p50']} | {block['p95']} | {block['max']} | {block['batches']} |"
            )
    lines.append("")
    lines.append("## 错误码排行")
    lines.append("")
    if not report["errors"]:
        lines.append("_区间内没有上报错误。_")
    else:
        lines.append("| 错误码 | 次数 | 涉及版本数 |")
        lines.append("|---|---|---|")
        for err in report["errors"]:
            lines.append(f"| `{err['code']}` | {err['count']} | {err['versions']} |")
    lines.append("")
    if report["comparison"]:
        lines.append("## 版本对比")
        lines.append("")
        cmp = report["comparison"]
        if cmp.get("suppressed"):
            lines.append(f"_对比被抑制：{cmp.get('reason')}_")
        else:
            lines.append(f"对比 {cmp['version']} 相对 {cmp['baseline']}：")
            lines.append("")
            lines.append("| 指标 | P50 变化 | P95 变化 |")
            lines.append("|---|---|---|")
            for metric_id, block in cmp["metrics"].items():
                lines.append(
                    f"| `{metric_id}` | {block['p50_change_pct']}% | {block['p95_change_pct']}% |"
                )
        lines.append("")
    lines.append("## 拒收计数")
    lines.append("")
    if not report["rejections"]:
        lines.append("_无拒收记录。_")
    else:
        for reason, count in sorted(report["rejections"].items()):
            lines.append(f"- `{reason}`：{count} 次")
    lines.append("")
    lines.append(f"_口径：{report['method']}_")
    lines.append("")
    lines.append(f"_隐私：{report['privacy']}_")
    lines.append("")
    return "\n".join(lines)


def main() -> int:
    parser = argparse.ArgumentParser(description="生成聚合技术诊断报告")
    parser.add_argument("--from", dest="date_from", default=None, help="起始日期 YYYY-MM-DD")
    parser.add_argument("--to", dest="date_to", default=None, help="结束日期 YYYY-MM-DD")
    parser.add_argument("--version", default=None, help="只看某个版本")
    parser.add_argument("--baseline", default=None, help="版本对比基线")
    parser.add_argument("--out-dir", default="docs/diagnostics", help="输出目录")
    args = parser.parse_args()

    today = datetime.now(timezone.utc).date()
    since = args.date_from or (today - timedelta(days=6)).isoformat()
    until = args.date_to or today.isoformat()
    if not os.path.exists(db.database_path()):
        print(f"数据库不存在：{db.database_path()}（先配置 TELEMETRY_DB）", file=sys.stderr)
        return 2

    with db.connect() as connection:
        report = diagnostics.build_report(
            connection,
            start=since,
            end=until,
            version=args.version,
            baseline=args.baseline,
        )

    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / "diagnostics-report.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8"
    )
    (out_dir / "diagnostics-report.md").write_text(
        render_markdown(report, since=since, until=until), encoding="utf-8"
    )
    print(f"已生成 {out_dir/'diagnostics-report.md'} 与 {out_dir/'diagnostics-report.json'}（样本 {report['samples']} 批）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
