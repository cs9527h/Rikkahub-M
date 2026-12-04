#!/usr/bin/env python3
"""RM-072：核对「新增修复均有测试」在已合入 master 的历史里是否真的成立。

逐 PR 的门禁（`check_regression_evidence.py` + `Regression evidence (RM-072)` 检查）
只能挡住之后进入的改动，管不了已经合进来的历史。本脚本补上这一段：

    在 `base..head` 的可达历史里，凡是「修复型」且改了生产 Kotlin/Java 源码的提交，
    必须同时改到测试（`*/src/test/**` 或 `*/src/androidTest/**`），
    或在提交说明里写明 `[no-test]` 并给出 ≥30 字符的可复核理由。

判定口径：

  * 修复型：主题以 `fix` / `bugfix` / `hotfix` 开头（`fix(scope): ...` / `fix: ...`），
    或中文主题以「修复」开头。`docs(rm053/054/055)`、`test(...)`、`feat(...)` 不算修复型。
  * 生产源码：`<module>/src/main/**/*.kt|java`。只改资源、只改 CI 脚本、纯文档不进入判定。
  * 合并提交（merge commit）跳过：squash 后的单提交与分支内提交各自按同一规则核对，
    合并提交自身没有 diff 语义。
  * 豁免只认提交说明里的 `[no-test]`，理由必须 ≥30 字符；没有豁免就判违规。

用法：
    python3 scripts/ci/audit_fix_coverage.py                      # 相对最新 v2 tag
    python3 scripts/ci/audit_fix_coverage.py --base v2.0.0 --head origin/master
    python3 scripts/ci/audit_fix_coverage.py --format json
    python3 scripts/ci/audit_fix_coverage.py --strict             # 有违规退出 1

退出码：0 通过（或无违规），1 `--strict` 下有违规，2 参数/git 失败。
"""
from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from dataclasses import dataclass, field

PRODUCTION_RE = re.compile(r"^(?:[A-Za-z0-9._-]+/)+src/main/(?:java|kotlin)/.*\.(?:kt|java)$")
TEST_RE = re.compile(r"^(?:[A-Za-z0-9._-]+/)+src/(?:test|androidTest)/")
FIX_SUBJECT_RE = re.compile(r"^(?:fix|bugfix|hotfix)(?:\([^)]*\))?!?:", re.IGNORECASE)
FIX_CJK_RE = re.compile(r"^修复")
WAIVER_TOKEN = "[no-test]"
MIN_WAIVER_CHARS = 30
SEPARATOR = "\x1f"
EXCEPTIONS_FILE = "scripts/ci/rm072_exceptions.tsv"


@dataclass
class Commit:
    sha: str
    subject: str
    body: str
    files: list[str] = field(default_factory=list)

    @property
    def is_fix(self) -> bool:
        return bool(FIX_SUBJECT_RE.match(self.subject) or FIX_CJK_RE.match(self.subject))

    @property
    def production_files(self) -> list[str]:
        return [f for f in self.files if PRODUCTION_RE.match(f) and "/build/" not in f]

    @property
    def test_files(self) -> list[str]:
        return [f for f in self.files if TEST_RE.match(f)]


@dataclass
class Verdict:
    ok: bool
    reason: str
    checked: int = 0
    fixes: int = 0
    violations: list[Commit] = field(default_factory=list)
    exemptions: list[str] = field(default_factory=list)


def load_exceptions(path: str) -> dict[str, str]:
    """读取人工复核过的历史豁免：`<sha>\t<date>\t<reason>`，理由必须 ≥30 字符。"""
    result: dict[str, str] = {}
    try:
        with open(path, encoding="utf-8") as handle:
            for line in handle:
                line = line.strip()
                if not line or line.startswith("#"):
                    continue
                parts = line.split("\t")
                if len(parts) < 3:
                    continue
                sha, _, reason = parts[0].strip(), parts[1], parts[2].strip()
                if len(reason) >= MIN_WAIVER_CHARS:
                    result[sha] = reason
    except FileNotFoundError:
        return result
    return result


def waiver_reason(body: str) -> str | None:
    """返回 `[no-test]` 后的豁免理由；没有标记或理由太短返回 None。"""
    index = body.find(WAIVER_TOKEN)
    if index < 0:
        return None
    reason = body[index + len(WAIVER_TOKEN):].strip().splitlines()
    text = reason[0].strip() if reason else ""
    return text if len(text) >= MIN_WAIVER_CHARS else None


def evaluate(commits: list[Commit], exceptions: dict[str, str] | None = None) -> Verdict:
    exceptions = exceptions or {}
    violations: list[Commit] = []
    exemptions: list[str] = []
    fixes = 0
    for commit in commits:
        if not commit.is_fix:
            continue
        if not commit.production_files:
            continue
        fixes += 1
        if commit.test_files:
            continue
        if waiver_reason(commit.body):
            exemptions.append(commit.sha)
            continue
        if any(commit.sha.startswith(sha) for sha in exceptions):
            exemptions.append(commit.sha)
            continue
        violations.append(commit)
    if violations:
        return Verdict(
            False,
            f"{fixes} 个修复型提交改了生产源码，其中 {len(violations)} 个没有测试也没有 [no-test] 豁免",
            len(commits),
            fixes,
            violations,
            exemptions,
        )
    return Verdict(True, f"{fixes} 个修复型提交均带测试或显式豁免", len(commits), fixes, [], exemptions)


def _git(root: str, *args: str) -> str:
    return subprocess.run(
        ["git", "-C", root, *args], check=True, capture_output=True, text=True
    ).stdout


def collect(root: str, base: str, head: str) -> list[Commit]:
    """读取 base..head 的非合并提交；只对修复型提交取改动文件与说明。"""
    listing = _git(root, "log", "--no-merges", "--format=%H%x1f%s", f"{base}..{head}")
    commits: list[Commit] = []
    for line in listing.splitlines():
        if not line.strip():
            continue
        sha, _, subject = line.partition(SEPARATOR)
        commit = Commit(sha, subject, "")
        if not commit.is_fix:
            commits.append(commit)
            continue
        files = _git(root, "show", "--no-renames", "--name-only", "--format=", sha)
        body = _git(root, "show", "-s", "--format=%b", sha)
        commits.append(Commit(sha, subject, body, [f.strip() for f in files.splitlines() if f.strip()]))
    return commits


def latest_release_tag(root: str) -> str:
    try:
        return _git(root, "describe", "--tags", "--abbrev=0", "--match", "v2.*").strip()
    except subprocess.CalledProcessError:
        return ""


def render_text(verdict: Verdict, base: str, head: str) -> str:
    lines = [
        f"RM-072 修复覆盖审计：{base}..{head}",
        f"结果: {'PASS' if verdict.ok else 'FAIL'} — {verdict.reason}",
    ]
    for commit in verdict.violations:
        lines.append(f"  违规 {commit.sha[:9]} {commit.subject}")
        for path in commit.production_files[:5]:
            lines.append(f"    生产源码: {path}")
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="RM-072 修复型提交的测试覆盖审计")
    parser.add_argument("--base", default="", help="起始 ref，默认取最新 v2 tag")
    parser.add_argument("--head", default="HEAD", help="结束 ref，默认 HEAD")
    parser.add_argument("--root", default=".", help="仓库根目录")
    parser.add_argument("--format", choices=("text", "json"), default="text")
    parser.add_argument("--strict", action="store_true", help="有违规时退出 1")
    parser.add_argument(
        "--exceptions",
        default=EXCEPTIONS_FILE,
        help="人工复核过的历史豁免表（sha<TAB>date<TAB>reason）",
    )
    args = parser.parse_args(argv)

    base = args.base or latest_release_tag(args.root)
    if not base:
        print("::error::没有找到 v2 起始 tag，请显式传 --base", file=sys.stderr)
        return 2
    try:
        commits = collect(args.root, base, args.head)
    except subprocess.CalledProcessError as exc:
        print(f"::error::git 读取失败：{exc}", file=sys.stderr)
        return 2

    verdict = evaluate(commits, load_exceptions(args.exceptions))
    if args.format == "json":
        print(
            json.dumps(
                {
                    "base": base,
                    "head": args.head,
                    "ok": verdict.ok,
                    "reason": verdict.reason,
                    "checked": verdict.checked,
                    "fixes": verdict.fixes,
                    "exemptions": verdict.exemptions,
                    "violations": [
                        {"sha": c.sha, "subject": c.subject, "production_files": c.production_files}
                        for c in verdict.violations
                    ],
                },
                ensure_ascii=False,
                indent=2,
            )
        )
    else:
        print(render_text(verdict, base, args.head))

    if not verdict.ok:
        print("::error::RM-072 要求修复型提交带测试；补测试或在提交说明写明 `[no-test]` 与理由。")
        return 1 if args.strict else 0
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
