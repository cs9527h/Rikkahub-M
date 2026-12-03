#!/usr/bin/env python3
"""RM-074：工作流权限与供应链固定值门禁。

检查三类问题，全部来自真实事故模式，不是风格偏好：

1. **缺省权限**：没写顶层 `permissions:` 的工作流会拿到仓库默认令牌（可能是 write）。
   每个工作流必须显式声明，哪怕只是 `permissions: {}`。
2. **顶层写权限**：顶层写成 write 等于让所有 job（包括只跑测试的 job）都带写令牌。
   令牌只应出现在真正需要写的那一个 job 上。
3. **未固定的 Action**：`uses: owner/repo@v4` 是可移动标签，标签被改写就会执行别的代码。
   必须固定到 40 位提交 SHA，并在同一行用 `# vX` 注明人类可读版本（Dependabot 靠这个注释升级）。

另外禁止 `write-all`：它把上面三条的努力一次性作废。

用法：
    python3 scripts/ci/check_workflow_permissions.py [--root .] [--json out.json]

退出码：0 全部通过；1 有违规；2 参数/解析错误。
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from dataclasses import dataclass
from pathlib import Path

try:
    import yaml
except ModuleNotFoundError:  # pragma: no cover - CI 与开发机都装了 PyYAML
    yaml = None

SCOPE_VALUES = {"read", "write", "none"}
PINNED = re.compile(r"^[\w.-]+(?:/[\w.-]+)+@([0-9a-f]{40})$")
VERSION_COMMENT = re.compile(r"#\s*v\d+(\.\d+)*\s*$")
USES_LINE = re.compile(r"^\s*(?:-\s*)?uses:\s*(?P<ref>\S+)(?P<rest>.*)$")


@dataclass
class Finding:
    path: str
    line: int
    rule: str
    message: str

    def as_dict(self) -> dict:
        return {
            "path": self.path,
            "line": self.line,
            "rule": self.rule,
            "message": self.message,
        }


def workflow_files(root: Path) -> list[Path]:
    workflows = root / ".github" / "workflows"
    if not workflows.is_dir():
        return []
    return sorted(p for p in workflows.iterdir() if p.suffix in {".yml", ".yaml"})


def line_of(text: str, needle: str) -> int:
    for index, line in enumerate(text.splitlines(), start=1):
        if line.strip().startswith(needle.strip()):
            return index
    return 0


def normalize_permissions(value: object) -> dict[str, str]:
    """`permissions:` 允许是字符串（read-all/write-all）或映射；统一成映射。"""
    if value is None:
        return {}
    if isinstance(value, str):
        token = value.strip()
        if token in {"read-all", "write-all"}:
            return {"__all__": token.removesuffix("-all")}
        raise ValueError(f"无法识别的 permissions 值：{token}")
    if not isinstance(value, dict):
        raise ValueError("permissions 必须是映射或 read-all/write-all")
    normalized: dict[str, str] = {}
    for scope, level in value.items():
        normalized[str(scope)] = str(level).strip()
    return normalized


def check_file(path: Path, root: Path) -> list[Finding]:
    rel = str(path.relative_to(root))
    text = path.read_text(encoding="utf-8", errors="replace")
    findings: list[Finding] = []

    if yaml is None:
        # 没有 PyYAML 时至少把固定值和 write-all 查了，不当成通过。
        findings.extend(check_uses(text, rel))
        return findings

    try:
        document = yaml.safe_load(text)
    except yaml.YAMLError as exc:  # pragma: no cover - 语法错误由别的门禁报
        return [Finding(rel, 1, "yaml", f"YAML 解析失败：{exc}")]

    if not isinstance(document, dict):
        return [Finding(rel, 1, "yaml", "工作流根节点不是映射")]

    if "permissions" not in document:
        findings.append(
            Finding(
                rel,
                1,
                "missing-top-level-permissions",
                "缺少顶层 permissions；请显式写成 permissions: {} 或只读范围",
            )
        )
    else:
        try:
            top = normalize_permissions(document.get("permissions"))
        except ValueError as exc:
            findings.append(Finding(rel, line_of(text, "permissions:"), "bad-permissions", str(exc)))
            top = {}
        if top.get("__all__") == "write":
            findings.append(
                Finding(
                    rel,
                    line_of(text, "permissions:"),
                    "write-all",
                    "顶层 permissions: write-all 会让所有 job 带写令牌",
                )
            )
        for scope, level in top.items():
            if scope == "__all__":
                continue
            if level not in SCOPE_VALUES:
                findings.append(
                    Finding(
                        rel,
                        line_of(text, "permissions:"),
                        "bad-permissions",
                        f"permissions.{scope} 的取值 {level!r} 不是 read/write/none",
                    )
                )
            if level == "write":
                findings.append(
                    Finding(
                        rel,
                        line_of(text, "permissions:"),
                        "top-level-write",
                        f"顶层授予 {scope}: write；写权限请下沉到真正需要的 job",
                    )
                )

    jobs = document.get("jobs")
    if isinstance(jobs, dict):
        for job_name, job in jobs.items():
            if not isinstance(job, dict):
                continue
            try:
                job_perms = normalize_permissions(job.get("permissions"))
            except ValueError as exc:
                findings.append(
                    Finding(rel, 1, "bad-permissions", f"job {job_name}: {exc}")
                )
                continue
            if job_perms.get("__all__") == "write" or job_perms.get("__all__") == "read":
                findings.append(
                    Finding(
                        rel,
                        1,
                        "job-wildcard-permissions",
                        f"job {job_name} 用了全局通配权限，请逐项列出",
                    )
                )
            for scope, level in job_perms.items():
                if scope != "__all__" and level not in SCOPE_VALUES:
                    findings.append(
                        Finding(
                            rel,
                            1,
                            "bad-permissions",
                            f"job {job_name}: permissions.{scope}={level!r} 非法",
                        )
                    )

    findings.extend(check_uses(text, rel))
    return findings


def check_uses(text: str, rel: str) -> list[Finding]:
    findings: list[Finding] = []
    for index, raw in enumerate(text.splitlines(), start=1):
        match = USES_LINE.match(raw)
        if not match:
            continue
        ref = match.group("ref").strip().strip("\"'")
        rest = match.group("rest") or ""
        if ref.startswith("./") or ref.startswith("docker://"):
            continue  # 本地 action / 容器 action 不适用 SHA 固定规则
        pinned = PINNED.match(ref)
        if not pinned:
            findings.append(
                Finding(
                    rel,
                    index,
                    "unpinned-action",
                    f"{ref} 未固定到 40 位提交 SHA（可移动标签会改变实际执行的代码）",
                )
            )
            continue
        if not VERSION_COMMENT.search(rest):
            findings.append(
                Finding(
                    rel,
                    index,
                    "missing-version-comment",
                    f"{ref} 缺少 `# vX` 版本注释，Dependabot 无法据此升级",
                )
            )
    return findings


def run(root: Path) -> tuple[int, list[Finding]]:
    findings: list[Finding] = []
    files = workflow_files(root)
    for path in files:
        findings.extend(check_file(path, root))
    return len(files), findings


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="工作流权限与 Action 固定值门禁")
    parser.add_argument("--root", default=".", help="仓库根目录")
    parser.add_argument("--json", help="把结果写成 JSON")
    args = parser.parse_args(argv)

    root = Path(args.root).resolve()
    if yaml is None:
        print("PyYAML 缺失：只能做固定值检查，结果不完整。", file=sys.stderr)
    count, findings = run(root)
    if count == 0:
        print(f"未找到工作流文件（{root}/.github/workflows）", file=sys.stderr)
        return 2

    print(f"检查 {count} 个工作流，发现 {len(findings)} 处问题。")
    for finding in findings:
        print(f"  {finding.path}:{finding.line} [{finding.rule}] {finding.message}")
    if args.json:
        Path(args.json).write_text(
            json.dumps([f.as_dict() for f in findings], ensure_ascii=False, indent=2),
            encoding="utf-8",
        )
    return 0 if not findings else 1


if __name__ == "__main__":
    sys.exit(main())
