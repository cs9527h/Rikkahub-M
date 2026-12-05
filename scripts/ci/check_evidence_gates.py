#!/usr/bin/env python3
"""守住「一次性证据 workflow 写死在 PR 号 / 分支名上」这条老坑。

背景：RM-013/016/021/025/036/042/049/051 这批专项证据 workflow 当年是
「为某一个 PR 取证」写的，job 的 `if:` 里写死了
`github.event.pull_request.number == 152` 或 `github.head_ref == 'feat/rm016-...'`。
PR 一合、分支一删，这些 job 就永远是 skipped：

  * 每条 PR 都会把它们拉进 check 列表（几十个恒为 skipped 的灰色条目），
    真正的红/绿信号被淹掉；
  * 有人点 `workflow_dispatch` 期望复跑证据时，job 因为 `event_name` 不是
    pull_request 直接跳过，看起来「跑了」，其实什么都没跑；
  * 触发器里的 `paths:` 还会按文件继续匹配，于是「CI 明明配了用例」成了假象。

2026-12-05 已把这些失效门禁退役（见 `docs/audit/2026-12-05-retired-pr-gates.md`），
本脚本负责不让它长回来。

规则（任何一条命中即失败，退出码 1）：

  E001  job 的 `if:` 里出现 `github.event.pull_request.number == <数字>`
        —— 一次性 PR 门禁，PR 关闭后不可达。
  E002  job 的 `if:` / 环境变量里出现 `head_ref == '<字面量>'`
        —— 按分支名写死，分支删除后不可达。
  E003  workflow 声明了 `workflow_dispatch`，但所有带 `if:` 的 job 都要求
        `event_name == 'pull_request'`，且没有任何 job 在 dispatch 下可运行
        —— 手动复跑按钮是个空壳。

只有「按 PR 号/分支名」被禁止；用 `github.event_name == 'pull_request'`
做事件类型分流是正常写法，不受影响。

用法：
    python3 scripts/ci/check_evidence_gates.py
    python3 scripts/ci/check_evidence_gates.py --format json
    python3 scripts/ci/check_evidence_gates.py --workflows-dir .github/workflows
"""
from __future__ import annotations

import argparse
import json
from dataclasses import dataclass
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_WORKFLOWS = ROOT / ".github" / "workflows"

# `github.event.pull_request.number == 152`（也覆盖 head_ref 版本）
PR_NUMBER_PIN = re.compile(r"github\.event\.pull_request\.number\s*==\s*\d+")
# `github.head_ref == 'feat/rm016-quote'` / `github.event.pull_request.head.ref == '...'`
BRANCH_PIN = re.compile(r"(?:github\.head_ref|github\.event\.pull_request\.head\.ref)\s*==\s*['\"][^'\"]+['\"]")
DISPATCH_TRIGGER = re.compile(r"^\s{2}workflow_dispatch\s*:", re.MULTILINE)
PULL_REQUEST_ONLY_GATE = re.compile(r"github\.event_name\s*==\s*['\"]pull_request['\"]")
# job 级 `if:` 缩进固定 4 格；step 级 `if:` 是 8 格，不能混算
JOB_LEVEL_GATE = re.compile(r"^ {4}if:\s", re.MULTILINE)


@dataclass(frozen=True)
class Problem:
    rule: str
    path: Path
    message: str

    def render(self) -> str:
        return f"{self.rule} {self.path.name}: {self.message}"


def _job_blocks(text: str) -> list[tuple[str, str]]:
    """粗略切出 `jobs:` 下每个 job 的文本块（本仓库 workflow 没有嵌套 job）。"""
    try:
        jobs_at = text.index("\njobs:\n")
    except ValueError:
        return []
    body = text[jobs_at + len("\njobs:\n"):]
    blocks: list[tuple[str, str]] = []
    current: list[str] = []
    name = ""
    for line in body.splitlines():
        if re.match(r"^ {2}[A-Za-z0-9_-]+:\s*$", line):
            if current:
                blocks.append((name, "\n".join(current)))
            name = line.strip().rstrip(":")
            current = [line]
        else:
            current.append(line)
    if current:
        blocks.append((name, "\n".join(current)))
    return blocks


def check_workflow(path: Path) -> list[Problem]:
    text = path.read_text(encoding="utf-8")
    problems: list[Problem] = []

    for job, block in _job_blocks(text):
        for m in PR_NUMBER_PIN.finditer(block):
            problems.append(
                Problem("E001", path, f"job `{job}` 按 PR 号写死门禁：`{m.group(0)}`；PR 关闭后该 job 永远 skipped")
            )
        for m in BRANCH_PIN.finditer(block):
            problems.append(
                Problem("E002", path, f"job `{job}` 按分支名写死门禁：`{m.group(0)}`；分支删除后该 job 永远 skipped")
            )

    if DISPATCH_TRIGGER.search(text):
        gated = [(job, block) for job, block in _job_blocks(text) if JOB_LEVEL_GATE.search(block)]
        dispatch_runnable = [job for job, block in _job_blocks(text) if not JOB_LEVEL_GATE.search(block)]
        if gated and not dispatch_runnable:
            no_dispatch_branch = [
                job
                for job, block in gated
                if "workflow_dispatch" not in block and PULL_REQUEST_ONLY_GATE.search(block)
            ]
            if len(no_dispatch_branch) == len(gated):
                problems.append(
                    Problem(
                        "E003",
                        path,
                        "声明了 workflow_dispatch，但全部 job 都要求 event_name == 'pull_request'，手动触发会是空跑",
                    )
                )
    return problems


def collect(workflows_dir: Path) -> tuple[list[Path], list[Problem]]:
    paths = sorted(p for p in workflows_dir.glob("*.yml") if p.is_file())
    problems: list[Problem] = []
    for path in paths:
        problems.extend(check_workflow(path))
    return paths, problems


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="校验 workflow 里没有写死 PR 号 / 分支名的一次性门禁")
    parser.add_argument("--workflows-dir", type=Path, default=DEFAULT_WORKFLOWS)
    parser.add_argument("--format", choices=("text", "json"), default="text")
    parser.add_argument("--quiet", action="store_true")
    args = parser.parse_args(argv)

    paths, problems = collect(args.workflows_dir)

    if args.format == "json":
        print(
            json.dumps(
                {
                    "workflows_checked": [p.name for p in paths],
                    "problems": [
                        {"rule": p.rule, "file": p.path.name, "message": p.message} for p in problems
                    ],
                },
                ensure_ascii=False,
                indent=2,
            )
        )
    else:
        if not args.quiet:
            for path in paths:
                print(f"OK   {path.name}")
        for problem in problems:
            print(f"FAIL {problem.render()}")

    if problems:
        print(f"\n{len(problems)} 个一次性门禁残留（见上）", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
