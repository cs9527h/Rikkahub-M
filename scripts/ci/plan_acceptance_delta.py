#!/usr/bin/env python3
"""Compare formal RM acceptance between two actual Git commits."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import subprocess
import sys

from check_optimization_plan import PLAN, ROOT, WorkItem, load_tasks


def read_snapshot(repo: Path, ref: str) -> tuple[str, dict[str, WorkItem]]:
    def git(*args: str) -> str:
        result = subprocess.run(
            ["git", "-C", str(repo), *args], capture_output=True, encoding="utf-8", check=False
        )
        if result.returncode:
            raise ValueError(result.stderr.strip() or f"git {args[0]} failed")
        return result.stdout

    commit = git("rev-parse", "--verify", "--end-of-options", f"{ref}^{{commit}}").strip()
    path = PLAN.relative_to(ROOT).as_posix()
    try:
        tasks = load_tasks(git("show", f"{commit}:{path}"))
    except ValueError as error:
        raise ValueError(f"{commit}:{path}: {error}") from error
    return commit, {task.id: task for task in tasks}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("before", help="Baseline commit, for example HEAD^1 on a synthetic merge")
    parser.add_argument("after", help="Candidate commit, for example HEAD on a synthetic merge")
    parser.add_argument("--repo", type=Path, default=ROOT)
    parser.add_argument(
        "--fail-on-withdrawal", action="store_true",
        help="Reject withdrawn acceptance when the reviewed change is expected to preserve it",
    )
    args = parser.parse_args()
    try:
        before_sha, before = read_snapshot(args.repo, args.before)
        after_sha, after = read_snapshot(args.repo, args.after)
    except (OSError, ValueError) as error:
        print(error, file=sys.stderr)
        return 2

    changes = {"accepted": [], "withdrawn": []}
    for task_id, old in before.items():
        new = after[task_id]
        if old.checked == new.checked:
            continue
        changes["accepted" if new.checked else "withdrawn"].append({
            "id": task_id, "title": new.title, "before_line": old.line, "after_line": new.line,
        })

    print(json.dumps({
        "before": {"sha": before_sha, "checked": sum(task.checked for task in before.values())},
        "after": {"sha": after_sha, "checked": sum(task.checked for task in after.values())},
        **changes,
    }, ensure_ascii=False, indent=2))
    return int(args.fail_on_withdrawal and bool(changes["withdrawn"]))


if __name__ == "__main__":
    raise SystemExit(main())
