#!/usr/bin/env python3
"""台账进度漂移检查：`docs/QUALITY_LEDGER.md` 写的勾选数必须等于计划书里真实的勾选数。

背景：计划书头部那一行（`当前进度：正式勾选 **55 / 85（64.7%）**`）由
`scripts/ci/check_optimization_plan.py` + `acceptance-ledger.yml` 管着，
改了勾选不重算就会红；但 `docs/QUALITY_LEDGER.md` 是人写的叙述，
里面「计划书勾选数仍为 33 / 85」这类句子没有任何机器校验。

结果就是同一份仓库里两个数字各说各话：计划书 55 项、台账仍然写着 33 项，
而两边都「绿」。本脚本把台账**最新一节**里的 `/ 85` 计数抓出来跟计划书核对。

用法：
    python3 scripts/ci/check_ledger_progress.py            # 只报告，退出码 0
    python3 scripts/ci/check_ledger_progress.py --strict   # 有漂移就退出 1
    python3 scripts/ci/check_ledger_progress.py --format json

口径（刻意保守，避免误伤历史记录）：
  * 只比较**最新一节**（文件按时间倒序，第一节日期最大的 `## YYYY-MM-DD`），
    历史节里的旧数字是当时的真实状态，不回溯判错。
  * 只认分母等于计划书总项数的写法（`33 / 85`、`33/85`），
    `#165`、`4712/4713` 这类不参与比较。
  * 最新一节完全没写计数 → 不算漂移，只在输出里标注 `no-claim`。
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PLAN = ROOT / "docs" / "OPTIMIZATION_PLAN.md"
LEDGER = ROOT / "docs" / "QUALITY_LEDGER.md"

ROW = re.compile(r"^- \[(?P<mark>[ x])\] RM-(?P<id>\d{3}) ", re.M)
HEADER = re.compile(r"当前进度：正式勾选 \*\*(?P<checked>\d+) / (?P<total>\d+)")
SECTION = re.compile(r"^## (?P<title>\S.*)$", re.M)
DATED = re.compile(r"^(?P<date>\d{4}-\d{2}-\d{2})")
RATIO = re.compile(r"(?<![\d./])(?P<checked>\d{1,3})\s*/\s*(?P<total>\d{1,3})(?![\d.])")


def parse_plan(text: str) -> dict:
    rows = list(ROW.finditer(text))
    if not rows:
        raise ValueError("计划书里找不到任何 `- [ ] RM-nnn` 行")
    checked = sum(1 for row in rows if row["mark"] == "x")
    header = HEADER.search(text)
    return {
        "checked": checked,
        "total": len(rows),
        "header": (int(header["checked"]), int(header["total"])) if header else None,
    }


def newest_section(text: str) -> tuple[str, str]:
    """返回 (标题, 正文)；没有 dated 小节时返回 ('', '')。"""
    marks = list(SECTION.finditer(text))
    dated = [mark for mark in marks if DATED.match(mark["title"].strip())]
    if not dated:
        return "", ""
    start = dated[0]
    end = marks[marks.index(start) + 1].start() if marks.index(start) + 1 < len(marks) else len(text)
    return start["title"].strip(), text[start.end():end]


def ratio_claims(body: str, total: int) -> list[dict]:
    claims = []
    for line_number, line in enumerate(body.splitlines(), 1):
        for match in RATIO.finditer(line):
            if int(match["total"]) != total:
                continue
            claims.append(
                {
                    "checked": int(match["checked"]),
                    "raw": match.group(0).strip(),
                    "line": line_number,
                    "text": line.strip()[:160],
                }
            )
    return claims


def check(plan_text: str, ledger_text: str) -> dict:
    plan = parse_plan(plan_text)
    title, body = newest_section(ledger_text)
    claims = ratio_claims(body, plan["total"]) if title else []
    drift = [claim for claim in claims if claim["checked"] != plan["checked"]]
    problems = []
    if plan["header"] and plan["header"] != (plan["checked"], plan["total"]):
        problems.append(
            f"计划书头部写 {plan['header'][0]}/{plan['header'][1]}，"
            f"实际勾选 {plan['checked']}/{plan['total']}；"
            "跑 scripts/ci/check_optimization_plan.py 或用 acceptance_manifest.py render-header 重算"
        )
    for claim in drift:
        problems.append(
            f"台账最新一节（{title}）第 {claim['line']} 行写 {claim['raw']}，"
            f"计划书实际 {plan['checked']}/{plan['total']}：{claim['text']}"
        )
    return {
        "plan": plan,
        "section": title,
        "state": "no-claim" if (title and not claims) else ("drift" if drift else "ok"),
        "claims": claims,
        "problems": problems,
    }


def render(result: dict) -> str:
    plan = result["plan"]
    lines = [
        f"计划书：{plan['checked']} / {plan['total']} 项勾选"
        + (f"（头部 {plan['header'][0]} / {plan['header'][1]}）" if plan["header"] else ""),
        f"台账最新一节：{result['section'] or '（找不到带日期的 `##` 小节）'}",
    ]
    if result["state"] == "no-claim":
        lines.append("台账最新一节没有写 `/ 总项数` 形式的计数，无漂移可判（no-claim）。")
    for claim in result["claims"]:
        lines.append(f"  - 第 {claim['line']} 行：{claim['raw']}")
    if result["problems"]:
        lines.append("漂移：")
        lines.extend(f"  - {problem}" for problem in result["problems"])
    elif result["state"] == "ok":
        lines.append("一致：台账与计划书的勾选数相同。")
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--plan", type=Path, default=PLAN)
    parser.add_argument("--ledger", type=Path, default=LEDGER)
    parser.add_argument("--format", choices=("text", "json"), default="text")
    parser.add_argument("--strict", action="store_true", help="有漂移时以非零码退出")
    args = parser.parse_args(argv)

    result = check(args.plan.read_text(encoding="utf-8"), args.ledger.read_text(encoding="utf-8"))
    if args.format == "json":
        print(json.dumps(result, ensure_ascii=False, indent=2))
    else:
        print(render(result))
    if args.strict and result["problems"]:
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
