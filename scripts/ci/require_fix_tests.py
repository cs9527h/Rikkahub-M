#!/usr/bin/env python3
"""RM-072：声明为修复的提交必须带回归测试，否则不能算「自动化回归」。

判定口径（刻意窄，避免变成噪音门禁）：
- 只看 subject 以 fix/hotfix/bugfix/修复/修正 开头的提交；
- 提交必须动到代码（不是纯 docs/.github/*.md），否则跳过；
- 同一提交里出现 test/androidTest/testFixtures 路径、或 scripts/test_*.py 即视为带测试；
- 确实无法自动化时，提交正文写 `No-test: <原因>`，在 PR 里说明为什么只能真机复现。

用法：
    python3 scripts/ci/require_fix_tests.py --base HEAD^1 --head HEAD
    python3 scripts/ci/require_fix_tests.py --base origin/master --head HEAD --format json
"""
from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys

FIX_SUBJECT = re.compile(r"(?i)^(?:fix|hotfix|bugfix|fixup!|修复|修正)(?![a-z])")
EXEMPT_TRAILER = re.compile(r"(?im)^(?:no-test|no test):\s*(\S.*)$")
TEST_PATH = re.compile(
    r"(?:^|/)(?:src/(?:test|androidTest|testFixtures)/|baselineprofile/src/)"
    r"|^scripts/test_[^/]+\.py$"
)
NON_CODE_PATH = re.compile(r"^(?:docs/|\.github/|LICEN[CS]E|README)|\.md$")


def git(*args: str) -> str:
    return subprocess.run(["git", *args], check=True, capture_output=True, text=True).stdout


def commits(base: str, head: str) -> list[str]:
    return [line for line in git("log", "--no-merges", "--format=%H", f"{base}..{head}").splitlines() if line]


def commit_info(sha: str) -> tuple[str, str, list[str]]:
    raw = git("show", "-s", "--format=%s%x00%b", sha)
    subject, _, body = raw.partition("\x00")
    files = [line for line in git("show", "--name-only", "--format=", sha).splitlines() if line.strip()]
    return subject.strip(), body, files


def is_code_change(files: list[str]) -> bool:
    return any(not NON_CODE_PATH.search(path) for path in files)


def violation(subject: str, body: str, files: list[str]) -> str | None:
    if not FIX_SUBJECT.match(subject):
        return None
    if not is_code_change(files):
        return None
    if any(TEST_PATH.search(path) for path in files):
        return None
    exempt = EXEMPT_TRAILER.search(body)
    if exempt and len(exempt.group(1).strip()) >= 6:
        return None
    return "fix 提交没有回归测试，也没有 No-test 说明"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--base", default="HEAD^1")
    parser.add_argument("--head", default="HEAD")
    parser.add_argument("--format", choices=("summary", "json"), default="summary")
    args = parser.parse_args()

    problems = []
    for sha in commits(args.base, args.head):
        subject, body, files = commit_info(sha)
        reason = violation(subject, body, files)
        if reason:
            problems.append({"sha": sha[:12], "subject": subject, "reason": reason,
                             "files": files[:8]})

    if args.format == "json":
        print(json.dumps(problems, ensure_ascii=False, indent=2))
    else:
        if problems:
            print(f"RM-072 门禁失败：{len(problems)} 个修复提交缺少回归测试", file=sys.stderr)
            for item in problems:
                print(f"  {item['sha']} {item['subject']}", file=sys.stderr)
                print(f"    {item['reason']}；改动: {', '.join(item['files'])}", file=sys.stderr)
            print("  补测试，或在提交正文写 `No-test: <只能真机复现的原因>`。", file=sys.stderr)
        else:
            print("RM-072 门禁通过：范围内的修复提交都带测试或 No-test 说明。")
    return 1 if problems else 0


if __name__ == "__main__":
    raise SystemExit(main())
