#!/usr/bin/env python3
"""Validate and export the formal RM checklist; never infer status from prose.

Examples:
    python3 scripts/ci/check_optimization_plan.py
    python3 scripts/ci/check_optimization_plan.py --check-header
    python3 scripts/ci/check_optimization_plan.py --format json
    python3 scripts/ci/check_optimization_plan.py --format markdown
"""
from __future__ import annotations

import argparse
from dataclasses import asdict, dataclass
from hashlib import sha256
import json
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[2]
PLAN = ROOT / "docs" / "OPTIMIZATION_PLAN.md"
HEADING = "## 任务与验收清单"
EXPECTED = tuple(f"RM-{number:03d}" for number in range(1, 86))
# Accept only the canonical lowercase checkbox markers used by the plan.
TASK = re.compile(
    r"- \[(?P<marker>[ x])\]\s+(?P<id>RM-[0-9]{3})\s+"
    r"\*\*(?P<title>.+?)\*\*\s+—\s+(?P<criteria>\S.*)"
)
# Catch recognizable but incorrectly formatted task rows within the formal section.
TASK_LIKE = re.compile(r"^(?:[-*+]|[0-9]+[.)])\s*(?:\[|\**RM-)|^\[|^RM-")
# Only the progress line above the formal checklist is authoritative.
PROGRESS_LABEL = re.compile(r"^当前进度\s*[：:]")
PROGRESS = re.compile(
    r"当前进度：正式勾选 \*\*(?P<checked>0|[1-9][0-9]*) / "
    r"(?P<total>[1-9][0-9]*)（(?P<percentage>[0-9]+\.[0-9]%)）\*\*"
    r"(?:[，。].*)?"
)
UNCHECKED_NOTE = "Unchecked records only the absence of formal acceptance; it does not mean unstarted."


@dataclass(frozen=True)
class WorkItem:
    id: str
    checked: bool
    title: str
    criteria_and_notes: str
    line: int


def load_tasks(source: str) -> list[WorkItem]:
    lines = source.splitlines()
    headings = [index for index, line in enumerate(lines) if line.strip() == HEADING]
    if len(headings) != 1:
        raise ValueError(f"Expected exactly one formal checklist heading {HEADING!r}; found {len(headings)}.")

    tasks: dict[str, WorkItem] = {}
    errors: list[str] = []
    start = headings[0] + 1
    for number, line in enumerate(lines[start:], start + 1):
        line = line.strip()
        if re.match(r"^#{1,2}\s", line):
            break
        entry = TASK.fullmatch(line)
        if entry is None:
            if TASK_LIKE.match(line):
                errors.append(f"line {number}: malformed task; expected '- [ ] RM-001 **title** — criteria' or '- [x] …'.")
            continue
        task_id = entry["id"]
        if task_id not in EXPECTED:
            errors.append(f"line {number}: unexpected ID {task_id}; expected RM-001 through RM-085.")
            continue
        if task_id in tasks:
            errors.append(f"line {number}: duplicate {task_id}; first occurrence at line {tasks[task_id].line}.")
            continue
        tasks[task_id] = WorkItem(
            task_id, entry["marker"] == "x", entry["title"], entry["criteria"], number
        )

    missing = [task_id for task_id in EXPECTED if task_id not in tasks]
    if missing:
        errors.append("missing: " + ", ".join(missing))
    if errors:
        raise ValueError("\n".join(errors))
    return [tasks[task_id] for task_id in EXPECTED]


def check_progress_header(source: str, checked: int, total: int) -> None:
    headers = []
    for number, line in enumerate(source.splitlines(), 1):
        line = line.strip()
        if line == HEADING:
            break
        if PROGRESS_LABEL.match(line):
            headers.append((number, line))

    expected_percentage = f"{checked * 100 / total:.1f}%"
    expected = f"当前进度：正式勾选 **{checked} / {total}（{expected_percentage}）**"
    if len(headers) != 1:
        raise ValueError(
            f"Expected exactly one progress summary above {HEADING!r}; found {len(headers)}. "
            f"Expected: {expected}"
        )

    number, line = headers[0]
    match = PROGRESS.fullmatch(line)
    if not match:
        raise ValueError(f"line {number}: malformed progress summary. Expected: {expected}")
    if (match["checked"], match["total"], match["percentage"]) != (
        str(checked), str(total), expected_percentage
    ):
        raise ValueError(
            f"line {number}: progress summary does not match the formal checkboxes "
            f"(found {match['checked']}/{match['total']} = {match['percentage']}). "
            f"Expected: {expected}"
        )


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--plan", type=Path, default=PLAN, help="Read-only input (defaults to the canonical repository plan).")
    parser.add_argument("--format", choices=("summary", "json", "markdown"), default="summary")
    parser.add_argument(
        "--check-header", action="store_true",
        help="Require the canonical progress summary to match the formal checkboxes.",
    )
    args = parser.parse_args()
    try:
        raw = args.plan.read_bytes()
        source = raw.decode("utf-8")
        tasks = load_tasks(source)
        checked = sum(item.checked for item in tasks)
        if args.check_header:
            check_progress_header(source, checked, len(tasks))
    except (OSError, ValueError) as error:
        print(f"{args.plan}: {error}", file=sys.stderr)
        return 1

    unchecked = len(tasks) - checked
    totals = {"total": len(tasks), "checked": checked, "unchecked": unchecked}
    summary = f"{checked}/{len(tasks)} checked, {unchecked} unchecked."
    if args.format == "json":
        print(json.dumps({
            "source_sha256": sha256(raw).hexdigest(),
            "summary": totals,
            "interpretation": UNCHECKED_NOTE,
            "items": [asdict(item) for item in tasks],
        }, ensure_ascii=False, indent=2))
    elif args.format == "markdown":
        print(f"# RM formal checklist snapshot\n\n{summary} {UNCHECKED_NOTE}\n")
        for item in tasks:
            marker = "x" if item.checked else " "
            print(f"- [{marker}] {item.id} **{item.title}** — {item.criteria_and_notes}")
    else:
        print(f"Valid RM checklist: {summary} {UNCHECKED_NOTE}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
