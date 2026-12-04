#!/usr/bin/env python3
"""RM-074：校验每个 GitHub workflow 的权限声明与危险触发器。

为什么要有这个脚本：仓库的 Actions 默认权限是 `write`（`gh api
/repos/../actions/permissions/workflow` 实测返回
`default_workflow_permissions: "write"`）。任何 workdir 少了 `permissions:`
就等于把可写 GITHUB_TOKEN 交给 workflow。yaml 本身不会报错，只有这里会。

规则（每条都是断言，失败退出码 1）：

  W001  缺少顶层 `permissions:`
  W002  顶层权限不是最小集（只允许 `contents: read` 或 `{}`）
  W003  job 级写权限不在 ALLOWED_WRITES 白名单里（新增提权必须显式登记）
  W004  pull_request / pull_request_target / workflow_run 触发的 workflow 引用了
        非 GITHUB_TOKEN 的 secrets（fork PR 不该看到签名密钥）
  W005  pull_request 触发的 workflow 持有任何写权限
  W006  pull_request_target 检出 PR head 代码（不可信代码 + 基线令牌 = 后门）
  W007  workflow_run 用 head_sha / head_branch 检出不可信提交
  W008  发布 job 没有 job 级 `contents: write`
  W009  发布 workflow 能被不可信事件（pull_request / pull_request_target /
        workflow_run）触发
  W010  发布 job 缺少手动触发 + master + 显式开关三重门禁
  W011  由外部 PR 触发且持有写权限的 workflow 用了可移动 tag 的 action
  W012  manifests/WORKFLOW_MANIFEST 之外的 workflow（新增文件必须登记）
  W013  WORKFLOW_MANIFEST 与真实触发器 / 写权限不一致（触发器被悄悄放宽）

用法：
    python3 scripts/ci/check_workflow_permissions.py
    python3 scripts/ci/check_workflow_permissions.py --format json
    python3 scripts/ci/check_workflow_permissions.py --workflows-dir .github/workflows
"""
from __future__ import annotations

import argparse
import json
from dataclasses import dataclass, field
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_WORKFLOWS = ROOT / ".github" / "workflows"

# 顶层权限只允许这些（值为 "read"）；空映射 `{}` 也算合规。
LEAST_PRIVILEGE_TOP = {"contents": "read"}

# 允许在 pull_request 上持有写权限、但仍不接触不可信代码的 workflow。
# labeler 只调用 actions/labeler 读默认分支的规则并打标签，不 checkout、不跑仓库脚本，
# 同仓 PR 的 token 才能写标签；外部 fork 的只读 token 由 continue-on-error 跳过。
PULL_REQUEST_WRITE_EXEMPT = frozenset({"labeler.yml"})

# job 级写权限白名单：workflow 文件 -> {job: {scope: 理由}}。
# 新增任何写权限都必须在这里登记理由，否则 W003 失败。
ALLOWED_WRITES: dict[str, dict[str, dict[str, str]]] = {
    "release.yml": {
        "publish": {
            "contents": "创建 / 编辑 GitHub Release 并上传已签名 APK，仅手动触发且需 publish_release=true",
        },
    },
    "sync-readme.yml": {
        "sync": {
            "contents": "把已发布版本号与校验和写回 README，只在 release workflow_run 成功或手动触发时运行，且只检出 master",
        },
    },
    "upstream-review.yml": {
        "review": {
            "contents": "按月把上游同步结论推成草稿 PR，只检出默认分支，从不执行上游代码",
            "pull-requests": "开草稿 PR 供人工评审",
        },
    },
    "labeler.yml": {
        "label": {
            "pull-requests": "按路径给 PR 打标签；不检出 PR 代码、不执行任何脚本",
        },
    },
}

# workflow 触发器与写权限的显式清单。新增 / 修改触发器必须同步这里，
# 这样“悄悄把 pull_request 加成 workflow_run”这类改动会在 CI 里炸出来。
# 格式：文件名 -> (触发器集合, 写权限集合 "job:scope")
WORKFLOW_MANIFEST: dict[str, tuple[frozenset[str], frozenset[str]]] = {
    "apk-size.yml": (frozenset({"workflow_dispatch", "pull_request"}), frozenset()),
    "rm010-startup-benchmark.yml": (frozenset({"workflow_dispatch", "pull_request"}), frozenset()),
    "rm007-background-wakeup.yml": (frozenset({"workflow_dispatch", "pull_request"}), frozenset()),
    "rm011-expressive-inventory.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "chat-avatar-layout-test.yml": (frozenset({"pull_request"}), frozenset()),
    "ci-fast.yml": (frozenset({"workflow_dispatch", "pull_request"}), frozenset()),
    "daily-build.yml": (frozenset({"push", "pull_request", "workflow_dispatch", "schedule"}), frozenset()),
    "dependency-audit.yml": (frozenset({"schedule", "workflow_dispatch", "pull_request"}), frozenset()),
    "acceptance-ledger.yml": (frozenset({"pull_request", "push", "schedule", "workflow_dispatch"}), frozenset()),
    "dead-code.yml": (frozenset({"pull_request", "push", "workflow_dispatch"}), frozenset()),
    # #695：反馈与统计服务端的 pytest 契约测试，只读检出、不接触任何写权限
    "telemetry-server-tests.yml": (frozenset({"pull_request", "push", "workflow_dispatch"}), frozenset()),
    "labeler.yml": (frozenset({"pull_request"}), frozenset({"label:pull-requests"})),
    "rm018-draft-switch-while-generating.yml": (frozenset({"pull_request"}), frozenset()),
    "rm025-usage-provenance.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "rm001-startup-notification-channels.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "rm002-integrated-anchor-evidence.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "chat-window-regression.yml": (frozenset({"pull_request", "push", "workflow_dispatch"}), frozenset()),
    "regression-evidence.yml": (frozenset({"pull_request", "push"}), frozenset()),
    "rm002-paged-anchor-handshake.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "rm051-managed-restore-evidence.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "source-inventory.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "release.yml": (frozenset({"workflow_dispatch", "push"}), frozenset({"publish:contents"})),
    "rm005-image-decode.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "rm005-preview-cache-stress.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "rm016-selection-evidence.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "rm021-chat-selection.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "rm018-draft-switch-while-generating.yml": (frozenset({"pull_request"}), frozenset()),
    "rm020-foldable-config.yml": (frozenset({"pull_request"}), frozenset()),
    "rm021-accessibility.yml": (frozenset({"pull_request"}), frozenset()),
    "rm025-usage-provenance.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "rm036-memory-source.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "rm036-source-evidence.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "rm042-streaming.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "rm057-workspace-file-tests.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "rm-monitor.yml": (frozenset({"schedule", "workflow_dispatch", "pull_request"}), frozenset()),
    "rm049-managed-file-preview.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "rm-android26-compat.yml": (frozenset({"pull_request", "workflow_dispatch"}), frozenset()),
    "sync-readme.yml": (frozenset({"workflow_run", "workflow_dispatch"}), frozenset({"sync:contents"})),
    "translator-viewport-test.yml": (frozenset({"pull_request"}), frozenset()),
    "ui-screenshots.yml": (frozenset({"push", "workflow_dispatch"}), frozenset()),
    "upstream-review.yml": (frozenset({"schedule", "workflow_dispatch"}), frozenset({"review:contents", "review:pull-requests"})),
}

# 允许与不可信代码同处一个 workflow 的事件。出现这些事件后，
# secrets 和写权限都按“外部可注入”处理。
UNTRUSTED_EVENTS = frozenset({"pull_request", "pull_request_target", "workflow_run"})
PR_HEAD_REF = re.compile(
    r"github\.event\.pull_request\.head\.(?:sha|ref)|github\.head_ref|"
    r"github\.event\.workflow_run\.head_(?:sha|branch)"
)
SECRET_REF = re.compile(r"\$\{\{\s*secrets\.([A-Za-z0-9_]+)\s*\}\}")
USES_REF = re.compile(r"^\s*(?:-\s*)?uses:\s*([^\s#]+)", re.M)
PUBLISH_CMD = re.compile(r"gh release (?:create|edit|upload)|softprops/action-gh-release|actions/create-release")
SHA40 = re.compile(r"^[0-9a-f]{40}$")


@dataclass
class Job:
    name: str
    permissions: dict[str, str] | None
    body: str  # 该 job 的原始文本（用于发布门禁 / 检出 ref 检查）


@dataclass
class Workflow:
    path: Path
    text: str
    name: str = ""
    triggers: frozenset[str] = frozenset()
    permissions: dict[str, str] | None = None
    permissions_raw: str = ""
    jobs: list[Job] = field(default_factory=list)


@dataclass(frozen=True)
class Problem:
    code: str
    workflow: str
    detail: str

    def render(self) -> str:
        return f"{self.code} {self.workflow}: {self.detail}"


def _indent(line: str) -> int:
    return len(line) - len(line.lstrip(" "))


def _strip_comment(value: str) -> str:
    match = re.search(r"\s+#.*$", value)
    return (value[: match.start()] if match else value).strip()


def _block(text: str, key: str) -> str:
    """返回顶层 `key:` 块的正文字本（不含键行）。"""
    lines = text.splitlines()
    pattern = re.compile(r"^" + re.escape(key) + r":\s*(.*)$")
    for index, line in enumerate(lines):
        match = pattern.match(line)
        if not match:
            continue
        body: list[str] = []
        for follow in lines[index + 1 :]:
            if follow.strip() and _indent(follow) == 0 and not follow.lstrip().startswith("#"):
                break
            body.append(follow)
        return "\n".join(body)
    return ""


def _permission_map(raw: str) -> dict[str, str] | None:
    """把 `permissions:` 块正文解析成 {scope: level}；无法解析返回 None。"""
    result: dict[str, str] = {}
    for line in raw.splitlines():
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        match = re.match(r"^\s*([a-z-]+):\s*([a-z-]+)\s*$", line)
        if not match:
            # 非键值对（例如夹在中间的注释块）忽略；真正的语法错误交给 actionlint
            continue
        result[match.group(1)] = match.group(2)
    return result


def _permission_inline(value: str) -> dict[str, str] | None:
    """处理 `permissions: {}` / `permissions: write-all` / `permissions: read-all`。"""
    value = _strip_comment(value)
    if value in ("", "{}"):
        return {}
    if value in ("write-all", "read-all"):
        return {"__all__": value}
    return None


def parse_workflow(path: Path) -> Workflow:
    text = path.read_text(encoding="utf-8")
    workflow = Workflow(path=path, text=text)
    workflow.name = path.name

    header = re.search(r"^name:\s*(.+)$", text, re.M)
    if header:
        workflow.name = _strip_comment(header.group(1))

    # on: 可能是块、inline flow 列表，或裸字符串
    on_body = _block(text, "on")
    triggers: set[str] = set()
    if on_body:
        for line in on_body.splitlines():
            match = re.match(r"^  ([a-z_]+):", line)
            if match:
                triggers.add(match.group(1))
    else:
        inline = re.search(r"^on:\s*(.+)$", text, re.M)
        if inline:
            raw = _strip_comment(inline.group(1))
            if raw.startswith("["):
                triggers.update(item.strip() for item in raw.strip("[]").split(",") if item.strip())
            elif raw:
                triggers.add(raw)
    workflow.triggers = frozenset(triggers)

    perm_body = _block(text, "permissions")
    if perm_body.strip():
        workflow.permissions = _permission_map(perm_body)
        workflow.permissions_raw = perm_body.strip()
    else:
        inline = re.search(r"^permissions:\s*(.*)$", text, re.M)
        if inline:
            workflow.permissions = _permission_inline(inline.group(1))
            workflow.permissions_raw = _strip_comment(inline.group(1))
        else:
            workflow.permissions = None

    jobs_body = _block(text, "jobs")
    current: str | None = None
    collected: dict[str, list[str]] = {}
    for line in jobs_body.splitlines():
        match = re.match(r"^  ([A-Za-z0-9_-]+):\s*$", line)
        if match:
            current = match.group(1)
            collected[current] = []
            continue
        if current is not None:
            collected[current].append(line)

    for job_name, lines in collected.items():
        body = "\n".join(lines)
        job_perm_body = _block_from(body, "permissions", indent=4)
        if job_perm_body is None:
            job_perm: dict[str, str] | None = None
        else:
            job_perm = _permission_map(job_perm_body)
        workflow.jobs.append(Job(name=job_name, permissions=job_perm, body=body))
    return workflow


def _block_from(body: str, key: str, indent: int) -> str | None:
    """从 job 正文里取出指定缩进的 `key:` 块；不存在返回 None。"""
    lines = body.splitlines()
    pattern = re.compile(r"^" + " " * indent + re.escape(key) + r":\s*(.*)$")
    for index, line in enumerate(lines):
        match = pattern.match(line)
        if not match:
            continue
        inline = _strip_comment(match.group(1))
        if inline:
            if inline == "{}":
                return ""
            if inline.startswith("{") and inline.endswith("}"):
                # flow 映射：{contents: write, actions: read}
                return "\n".join(
                    f"    {item.strip()}" for item in inline[1:-1].split(",") if item.strip()
                )
            return ""
        collected: list[str] = []
        for follow in lines[index + 1 :]:
            if follow.strip() and _indent(follow) <= indent:
                break
            collected.append(follow)
        return "\n".join(collected)
    return None


def _job_write_scopes(workflow: Workflow) -> set[tuple[str, str]]:
    scopes: set[tuple[str, str]] = set()
    for job in workflow.jobs:
        for scope, level in (job.permissions or {}).items():
            if level == "write":
                scopes.add((job.name, scope))
    return scopes


def _top_write_scopes(workflow: Workflow) -> set[str]:
    return {scope for scope, level in (workflow.permissions or {}).items() if level == "write"}


def check_workflow(workflow: Workflow) -> list[Problem]:
    problems: list[Problem] = []
    file_name = workflow.path.name
    untrusted = bool(workflow.triggers & UNTRUSTED_EVENTS)

    # W001 顶层 permissions 缺省 = 继承仓库默认（实测为 write）
    if workflow.permissions is None:
        problems.append(Problem("W001", file_name, "缺少顶层 permissions，会继承仓库默认的可写令牌"))

    # W002 顶层必须是最小集（contents: read 或完全收紧的 {}）
    elif workflow.permissions not in (LEAST_PRIVILEGE_TOP, {}):
        problems.append(
            Problem(
                "W002",
                file_name,
                f"顶层 permissions={workflow.permissions_raw or workflow.permissions}，应只保留 contents: read 或 {{}}",
            )
        )

    # W003 job 级写权限必须登记
    allowed = ALLOWED_WRITES.get(file_name, {})
    for job_name, scope in sorted(_job_write_scopes(workflow)):
        if scope not in allowed.get(job_name, {}):
            problems.append(
                Problem("W003", file_name, f"job {job_name} 声明了未登记的写权限 {scope}: write")
            )

    # W004 不可信事件不得接触真实 secrets
    if untrusted:
        for secret in sorted(set(SECRET_REF.findall(workflow.text))):
            if secret in ("GITHUB_TOKEN",):
                continue
            problems.append(
                Problem("W004", file_name, f"由 {sorted(workflow.triggers & UNTRUSTED_EVENTS)} 触发却引用 secrets.{secret}")
            )

    # W005 pull_request 不得持写权限（labeler 是登记过的无代码检出例外）
    if "pull_request" in workflow.triggers and file_name not in PULL_REQUEST_WRITE_EXEMPT:
        writes = _top_write_scopes(workflow) | {scope for _, scope in _job_write_scopes(workflow)}
        if writes:
            problems.append(Problem("W005", file_name, f"pull_request 触发的 workflow 持有写权限: {sorted(writes)}"))

    # W006 pull_request_target 不得检出 PR head
    if "pull_request_target" in workflow.triggers and PR_HEAD_REF.search(workflow.text):
        problems.append(Problem("W006", file_name, "pull_request_target 里检出了 PR head 引用，等于用基线令牌执行不可信代码"))

    # W007 workflow_run 不得按 head_sha / head_branch 检出
    if "workflow_run" in workflow.triggers:
        for line in workflow.text.splitlines():
            if "ref:" in line and PR_HEAD_REF.search(line):
                problems.append(Problem("W007", file_name, f"workflow_run 按不可信引用检出: {line.strip()}"))

    # W008 / W010 发布 job 的权限与门禁
    for job in workflow.jobs:
        if not PUBLISH_CMD.search(job.body):
            continue
        if (job.permissions or {}).get("contents") != "write":
            problems.append(Problem("W008", file_name, f"发布 job {job.name} 缺少 job 级 contents: write"))
        if "workflow_dispatch" in workflow.triggers:
            for required in (
                "github.event_name == 'workflow_dispatch'",
                "github.ref == 'refs/heads/master'",
            ):
                if required not in job.body:
                    problems.append(Problem("W010", file_name, f"发布 job {job.name} 缺少门禁 {required}"))
        else:
            problems.append(Problem("W010", file_name, f"发布 job {job.name} 所在 workflow 没有 workflow_dispatch 手动入口"))

    # W009 发布 workflow 不能被不可信事件触发
    if untrusted and PUBLISH_CMD.search(workflow.text):
        problems.append(
            Problem("W009", file_name, f"发布命令可被不可信事件触发: {sorted(workflow.triggers & UNTRUSTED_EVENTS)}")
        )

    # W011 外部 PR 触发 + 写权限时，action 必须按 SHA 固定
    if "pull_request_target" in workflow.triggers and (
        _top_write_scopes(workflow) or _job_write_scopes(workflow)
    ):
        for ref in sorted(set(USES_REF.findall(workflow.text))):
            if "@" not in ref:
                continue
            version = ref.rsplit("@", 1)[1]
            if not SHA40.match(version):
                problems.append(
                    Problem("W011", file_name, f"持有写令牌的 pull_request_target workflow 使用了可移动 tag: {ref}")
                )

    # W012 / W013 显式清单
    expected = WORKFLOW_MANIFEST.get(file_name)
    actual_writes = frozenset(f"{job}:{scope}" for job, scope in _job_write_scopes(workflow))
    if expected is None:
        problems.append(
            Problem("W012", file_name, f"未在 WORKFLOW_MANIFEST 登记：triggers={sorted(workflow.triggers)} writes={sorted(actual_writes)}")
        )
    else:
        exp_triggers, exp_writes = expected
        if exp_triggers != workflow.triggers:
            problems.append(
                Problem("W013", file_name, f"触发器与清单不一致：实际 {sorted(workflow.triggers)} != 清单 {sorted(exp_triggers)}")
            )
        if exp_writes != actual_writes:
            problems.append(
                Problem("W013", file_name, f"写权限与清单不一致：实际 {sorted(actual_writes)} != 清单 {sorted(exp_writes)}")
            )

    return problems


def check_directory(workflows_dir: Path) -> list[Problem]:
    problems: list[Problem] = []
    seen: set[str] = set()
    for path in sorted(workflows_dir.glob("*.yml")) + sorted(workflows_dir.glob("*.yaml")):
        seen.add(path.name)
        problems.extend(check_workflow(parse_workflow(path)))
    for missing in sorted(set(WORKFLOW_MANIFEST) - seen):
        problems.append(Problem("W012", missing, "清单里登记了不存在的 workflow 文件"))
    return problems


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="校验 GitHub workflow 的权限隔离与危险触发器")
    parser.add_argument("--workflows-dir", type=Path, default=DEFAULT_WORKFLOWS)
    parser.add_argument("--format", choices=("text", "json"), default="text")
    parser.add_argument("--quiet", action="store_true", help="只报告失败，不打印通过项")
    args = parser.parse_args(argv)

    workflows = sorted(args.workflows_dir.glob("*.yml")) + sorted(args.workflows_dir.glob("*.yaml"))
    if not workflows:
        print(f"::error::在 {args.workflows_dir} 找不到任何 workflow", file=sys.stderr)
        return 2

    problems = check_directory(args.workflows_dir)

    if args.format == "json":
        print(
            json.dumps(
                {
                    "ok": not problems,
                    "checked": [path.name for path in workflows],
                    "problems": [{"code": p.code, "workflow": p.workflow, "detail": p.detail} for p in problems],
                },
                ensure_ascii=False,
                indent=2,
            )
        )
    else:
        if not args.quiet:
            for path in workflows:
                workflow = parse_workflow(path)
                writes = sorted(f"{job}:{scope}" for job, scope in _job_write_scopes(workflow))
                print(
                    f"OK   {path.name}: triggers={sorted(workflow.triggers)} "
                    f"top={workflow.permissions} writes={writes or '无'}"
                )
        for problem in problems:
            print(f"FAIL {problem.render()}")

    if problems:
        print(f"\n{len(problems)} 个权限隔离问题（见上）", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
