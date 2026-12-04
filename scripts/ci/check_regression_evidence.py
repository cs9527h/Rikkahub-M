#!/usr/bin/env python3
"""RM-072：改生产代码必须带可复核的回归证据。

为什么要有这个脚本：85 项里反复出现「生产代码改了、测试没动」或「只有一句已完成」的验收，
靠人记不住，也没有任何机器门禁。这个检查只回答一个问题：

    这次改动是否动了生产 Kotlin/Java 源码，却没有同时改测试（也没有显式豁免）？

规则：

  R001  生产源码（`*/src/main/**/*.kt|java`）有改动时，必须同时改到测试
        （`*/src/test/**` 或 `*/src/androidTest/**`，任意语言/文件）。
  R002  没有测试时，PR 描述里必须写明 `[no-test]` 并给出一句（≥30 字符）可复核理由，
        例如「只改 CI 脚本」「纯文档」「同义重命名，行为不变，已由既有用例覆盖 X」。

明确不拦：纯文档、纯 CI、纯资源、只改测试的 PR。豁免是**显式**的，不写就红；
这个检查不替代单测/仪器测试本身，只阻止「悄悄不带测试」。

用法：
    python3 scripts/ci/check_regression_evidence.py --base <sha> --head <sha> \
        --pr-body-file pr_body.md
    python3 scripts/ci/check_regression_evidence.py --files a.kt b.kt --pr-body "..."
退出码：0 通过（含豁免/不适用），1 缺少回归证据，2 参数或 git 失败。
"""
from __future__ import annotations

import argparse
import re
import subprocess
import sys
from dataclasses import dataclass, field
from pathlib import Path

# 生产源码不止 src/main：github/play 渠道源码、debug/release 源集同样是会进包的 Kotlin/Java。
# 只排除 test/androidTest（含 testGithub 这类变体），否则改渠道代码可以绕过回归证据门禁。
PRODUCTION_RE = re.compile(
    r"^(?:[A-Za-z0-9._-]+/)+src/(?!test[^/]*/|androidTest[^/]*/)"
    r"[A-Za-z0-9._-]+/(?:java|kotlin)/.*\.(?:kt|java)$"
)
TEST_RE = re.compile(r"^(?:[A-Za-z0-9._-]+/)+src/(?:test[^/]*|androidTest[^/]*)/")
WAIVER_TOKEN = "[no-test]"
MIN_WAIVER_CHARS = 30

# 生成物与构建脚本不在「生产源码」语义里，避免误判。
IGNORED_SUFFIXES = ("/build/",)


@dataclass
class Verdict:
    ok: bool
    reason: str
    production: list[str] = field(default_factory=list)
    tests: list[str] = field(default_factory=list)
    waiver: bool = False

    def render(self) -> str:
        lines = [f"结果: {'PASS' if self.ok else 'FAIL'} — {self.reason}"]
        for path in self.production:
            lines.append(f"  生产源码: {path}")
        for path in self.tests:
            lines.append(f"  测试: {path}")
        return "\n".join(lines)


def _normalize(path: str) -> str:
    return path.strip().replace("\\", "/").lstrip("./")


def waiver_reason(body: str) -> str | None:
    """返回 `[no-test]` 之后的豁免理由；没有标记或理由太短时返回 None。"""
    if not body:
        return None
    index = body.lower().find(WAIVER_TOKEN)
    if index < 0:
        return None
    rest = body[index + len(WAIVER_TOKEN):].strip()
    # 只取紧跟标记的一段，避免把整篇 PR 描述都算成理由。
    paragraph = re.split(r"\n\s*\n", rest, maxsplit=1)[0].strip()
    paragraph = re.sub(r"^[：:，,\-—\s]+", "", paragraph)
    if len(paragraph) < MIN_WAIVER_CHARS:
        return None
    return paragraph


def evaluate(changed_paths: list[str], pr_body: str = "") -> Verdict:
    production: list[str] = []
    tests: list[str] = []
    for raw in changed_paths:
        path = _normalize(raw)
        if not path or any(marker in path for marker in IGNORED_SUFFIXES):
            continue
        if PRODUCTION_RE.match(path):
            production.append(path)
        elif TEST_RE.match(path):
            tests.append(path)

    if not production:
        return Verdict(True, "没有改动生产 Kotlin/Java 源码，不适用", production, tests)
    if tests:
        return Verdict(True, f"生产代码 {len(production)} 个文件，同时改到 {len(tests)} 个测试文件", production, tests)

    reason = waiver_reason(pr_body)
    if reason:
        return Verdict(True, f"缺少测试文件，但有显式 [no-test] 豁免：{reason}", production, tests, True)
    if pr_body and WAIVER_TOKEN in pr_body.lower():
        detail = "PR 描述里有 [no-test]，但紧接其后的理由少于 30 字符"
    else:
        detail = "改了生产代码却没有改任何测试文件，也没有 [no-test] 豁免"
    return Verdict(False, detail, production, tests)


def git_changed_files(base: str, head: str, root: Path) -> list[str]:
    completed = subprocess.run(
        ["git", "diff", "--name-only", base, head],
        cwd=str(root),
        capture_output=True,
        text=True,
        check=False,
    )
    if completed.returncode != 0:
        raise RuntimeError(completed.stderr.strip() or "git diff 失败")
    return [line for line in completed.stdout.splitlines() if line.strip()]


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="RM-072 生产代码回归证据门禁")
    parser.add_argument("--base", help="基线 SHA（pull_request 的 base.sha）")
    parser.add_argument("--head", help="目标 SHA（merge commit 或 head.sha）")
    parser.add_argument("--files", nargs="*", help="直接给出改动文件列表（调试/测试用）")
    parser.add_argument("--pr-body", default="", help="PR 描述正文")
    parser.add_argument("--pr-body-file", type=Path, help="从文件读取 PR 描述")
    parser.add_argument("--root", type=Path, default=Path("."), help="仓库根目录")
    args = parser.parse_args(argv)

    body = args.pr_body
    if args.pr_body_file:
        body = args.pr_body_file.read_text(encoding="utf-8", errors="replace")

    if args.files:
        paths = args.files
    elif args.base and args.head:
        try:
            paths = git_changed_files(args.base, args.head, args.root)
        except RuntimeError as error:
            print(f"::error::无法计算改动文件：{error}")
            return 2
    else:
        parser.error("需要 --files，或同时给出 --base/--head")

    verdict = evaluate(paths, body)
    print(verdict.render())
    if not verdict.ok:
        print("::error::RM-072 需要回归证据；补测试，或在 PR 描述写明 `[no-test]` 与理由。")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
