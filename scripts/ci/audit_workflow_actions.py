#!/usr/bin/env python3
"""GitHub Actions 供应链检查（RM-071 的 Actions 侧覆盖）。

OSV 只认包坐标，不认 Actions 引用，所以 Actions 单独查两件事：

1. **必须钉住引用**：`uses: owner/repo@ref` 缺 ref、或用 `@main` / `@master` /
   `@latest` 这类可变分支，等于把 CI 交给上游随时改写的代码——直接失败。
2. **统计钉法**：40 位 commit SHA 最稳；`@v4` 这种 tag 可被上游移动，报告里单列，
   不判失败（仓库现有约定就是 tag，改 SHA 需要逐个核对上游，不能由脚本擅自替换）。

不联网、不改任何 workflow，只读 `.github/workflows/*.yml`。

用法：
    python3 scripts/ci/audit_workflow_actions.py            # 扫仓库
    python3 scripts/ci/audit_workflow_actions.py --dir DIR  # 扫指定目录（测试用）
    python3 scripts/ci/audit_workflow_actions.py --json out.json
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from dataclasses import dataclass, asdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
MUTABLE_REFS = {"main", "master", "latest", "develop", "dev", "head"}
SHA_RE = re.compile(r"^[0-9a-f]{40}$")
USES_RE = re.compile(r"^\s*(?:-\s*)?uses:\s*(?P<value>[^#\s]+)\s*(?:#.*)?$")


@dataclass
class Ref:
    workflow: str
    line: int
    value: str
    kind: str      # sha | tag | mutable | missing | local | docker
    action: str


def classify(value: str) -> tuple[str, str]:
    """返回 (kind, action)。action 用于同一条目重复出现时去重展示。"""
    if value.startswith("./"):
        return "local", value
    if value.startswith("docker://"):
        return "docker", value
    if "@" not in value:
        return "missing", value
    action, ref = value.rsplit("@", 1)
    if SHA_RE.match(ref.lower()):
        return "sha", action
    if ref.lower() in MUTABLE_REFS:
        return "mutable", action
    return "tag", action


def scan(directory: Path) -> list[Ref]:
    refs: list[Ref] = []
    # *.y*ml 已经覆盖 .yml / .yaml，再拼一次 *.yml 会让每个文件被扫两遍
    for path in sorted(set(directory.glob("*.y*ml")) | set(directory.glob("*.yml"))):
        if not path.is_file():
            continue
        for lineno, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            m = USES_RE.match(line)
            if not m:
                continue
            value = m.group("value").strip("'\"")
            kind, action = classify(value)
            refs.append(Ref(path.name, lineno, value, kind, action))
    return refs


def report(refs: list[Ref]) -> tuple[str, list[str]]:
    problems = [
        f"{r.workflow}:{r.line} `uses: {r.value}` —— "
        + ("缺少 @ref，引用会被当作默认分支" if r.kind == "missing" else "钉在可变分支上，上游可随时改写")
        for r in refs if r.kind in {"missing", "mutable"}
    ]
    counts = {k: sum(1 for r in refs if r.kind == k) for k in ("sha", "tag", "mutable", "missing", "local", "docker")}
    actions = sorted({r.action for r in refs if r.kind in {"sha", "tag"}})
    lines = [
        "## GitHub Actions 供应链检查",
        "",
        f"- 引用总数：{len(refs)}；第三方 action：{len(actions)} 个",
        f"- commit SHA 钉住：{counts['sha']}；tag 钉住：{counts['tag']}；"
        f"可变分支/缺 ref：{counts['mutable'] + counts['missing']}",
        f"- 本地 action：{counts['local']}；docker action：{counts['docker']}",
        "",
    ]
    if counts["tag"]:
        lines += [
            "tag 钉住可被上游移动，最稳的是换成 release 对应的 commit SHA（逐个核对后再改）：",
            "",
        ]
        seen: set[str] = set()
        for r in refs:
            if r.kind == "tag" and r.action not in seen:
                seen.add(r.action)
                lines.append(f"- `{r.value}`")
        lines.append("")
    if problems:
        lines += ["### 必须修", "", *[f"- {p}" for p in problems], ""]
    else:
        lines += ["所有引用都钉在具体 ref 上，没有可变分支引用。", ""]
    return "\n".join(lines), problems


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dir", default=None, help="要扫描的 workflows 目录（默认仓库 .github/workflows）")
    ap.add_argument("--json", default=None, help="同时写一份机器可读结果")
    args = ap.parse_args()

    directory = Path(args.dir) if args.dir else ROOT / ".github" / "workflows"
    if not directory.is_dir():
        print(f"找不到 workflows 目录：{directory}")
        return 2
    refs = scan(directory)
    text, problems = report(refs)
    print(text)
    if args.json:
        Path(args.json).write_text(json.dumps(
            {"refs": [asdict(r) for r in refs], "problems": problems}, indent=2, ensure_ascii=False),
            encoding="utf-8")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
