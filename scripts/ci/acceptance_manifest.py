#!/usr/bin/env python3
"""RM-85 验收清单的机器校验（P0：计划书计数回退与并行覆盖）。

问题背景：85 项靠人手勾选、手写计数，多个 AI 并行改同一份 markdown 时会出现
「代码回退被撤回勾选」「勾选被覆盖」「头部写 42 而实际勾了 50」这类无法自查的偏差。

做法：
  * `import` 从 `docs/OPTIMIZATION_PLAN.md` 生成 `docs/acceptance/rm85-manifest.json`，
    每条记 id / 勾选态 / 证据（PR、commit、CI 链接）/ 原文备注 / 未完成阻塞类别。
  * `check` 校验清单与计划书一致，并检查「勾选但没有任何证据」的条目：
      - 85 个 id 恰好各出现一次（不允许重复、缺失、错号）
      - manifest 与计划书的勾选态逐条一致（防止一边改了另一边没改）
      - 头部计数必须等于实际勾选数（计数不再手写可信）
      - 已勾选条目必须有至少一条证据（PR / commit / CI 运行）
  * `render-header` 按实际勾选数重写头部那行，避免手工算错。

只读本地文件，不联网；证据 SHA 是否真在历史里由 `--verify-git` 在有完整历史时额外查。
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
from dataclasses import dataclass, field, asdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
PLAN = ROOT / "docs" / "OPTIMIZATION_PLAN.md"
MANIFEST = ROOT / "docs" / "acceptance" / "rm85-manifest.json"

ITEM_RE = re.compile(r"^- \[(?P<mark>[ xX])\] (?P<id>RM-\d{3})\s*(?P<body>.*)$")
HEADER_COUNT_RE = re.compile(r"\*\*(\d+)\s*/\s*85")
PR_RE = re.compile(r"\[#(\d+)\]|#(\d{3,5})")
SHA_RE = re.compile(r"`([0-9a-f]{7,40})`")
CI_RE = re.compile(r"https://github\.com/cs9527h/Rikkahub-M/actions/runs/(\d+)")
# 2.1.0 政策结项：生产代码完成 + 自动化通过，真机/基准证据转发布后跟踪。
# 标记必须机器可读，矩阵据此把「已结项」与「真机已验」区分开。
DEFER_RE = re.compile(r"〔2\.1\.0 政策结项：([a-z,]+)[；;]")

# 未完成条目的阻塞分类：用于“为什么没勾”可查询，而不是一句“待办”
BLOCKERS = [
    ("device", ("真机", "设备", "录屏", "平板", "折叠屏", "横屏", "键盘", "模拟器外")),
    ("benchmark", ("帧率", "Perfetto", "Macrobenchmark", "P50", "P95", "基准", "掉帧", "耗电", "内存压力", "PSS")),
    ("credentials", ("真实接口", "凭据", "API key", "扣费", "供应商接口", "真实 API")),
    ("corpus", ("标注", "语料", "Recall@", "留出", "数据集")),
    ("upstream", ("上游", "RikkaHub", "移植", "差异")),
    ("release", ("发布", "Tag", "APK 签名", "versionCode", "候选构建")),
    ("uiflow", ("点击", "交互", "动画", "布局", "视觉")),
]


@dataclass
class Item:
    id: str
    checked: bool
    evidence: dict = field(default_factory=dict)
    limits: list = field(default_factory=list)
    blockers: list = field(default_factory=list)
    evidence_gap: bool = False
    deferred: list = field(default_factory=list)
    note: str = ""


def parse_plan(path: Path = PLAN) -> tuple[list[Item], int | None, str]:
    text = path.read_text(encoding="utf-8")
    header = HEADER_COUNT_RE.search(text)
    header_count = int(header.group(1)) if header else None
    items: list[Item] = []
    for line in text.splitlines():
        m = ITEM_RE.match(line)
        if not m:
            continue
        body = m.group("body")
        checked = m.group("mark").lower() == "x"
        prs = sorted({a or b for a, b in PR_RE.findall(body)})
        # 纯数字的「反引号数字」是 CI 运行号，不是 commit SHA：RM-010 的 `46617332176` 就是这样被误记成提交的
        shas = sorted({sha for sha in SHA_RE.findall(body) if not sha.isdigit()})
        runs = sorted(set(CI_RE.findall(body)))
        evidence = {}
        if prs:
            evidence["prs"] = [int(p) for p in prs]
        if shas:
            evidence["commits"] = shas
        if runs:
            evidence["ci_runs"] = [int(r) for r in runs]
        # 原文里的“待…/未测/未做/仍未”就是已知限制，单独留下来给验收人看
        limits = []
        for chunk in re.split(r"；|。", body):
            if re.search(r"未(测|做|验|覆盖|合入|能)|待[^，。]{0,12}|尚未", chunk):
                cleaned = re.sub(r"[（(][^）)]*[）)]", "", chunk).strip()
                if cleaned:
                    limits.append(cleaned[:120])
        blockers = [name for name, keys in BLOCKERS if any(k in body for k in keys)]
        defer = DEFER_RE.search(body)
        deferred = sorted(set(defer.group(1).split(","))) if defer else []
        gap = checked and not any(evidence.get(k) for k in ("prs", "commits", "ci_runs"))
        items.append(Item(
            id=m.group("id"),
            checked=checked,
            evidence=evidence,
            limits=limits[:4],
            blockers=[] if checked else blockers,
            evidence_gap=gap,
            deferred=deferred,
            note=re.sub(r"[（(][^）)]*[）)]", "", body).strip()[:160],
        ))
    return items, header_count, text


def load_manifest(path: Path = MANIFEST) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def build_manifest(items: list[Item], header_count: int | None) -> dict:
    return {
        "schema": 1,
        "source": "docs/OPTIMIZATION_PLAN.md",
        "total": 85,
        "checked": sum(1 for i in items if i.checked),
        "plan_header_count": header_count,
        "items": [asdict(i) for i in items],
    }


def check(plan_items: list[Item], header_count: int | None, manifest: dict,
          verify_git: bool = False, strict: bool = False,
          base_ref: str = "origin/master") -> list[str]:
    problems: list[str] = []
    expected_ids = [f"RM-{n:03d}" for n in range(1, 86)]

    ids = [i.id for i in plan_items]
    if ids != expected_ids:
        missing = sorted(set(expected_ids) - set(ids))
        dup = sorted({x for x in ids if ids.count(x) > 1})
        extra = sorted(set(ids) - set(expected_ids))
        if missing:
            problems.append(f"计划书缺条目：{missing}")
        if dup:
            problems.append(f"计划书重复条目：{dup}")
        if extra:
            problems.append(f"计划书越界编号：{extra}")
        if not (missing or dup or extra):
            problems.append("计划书条目顺序应与 RM-001..RM-085 一致")

    m_items = manifest.get("items", [])
    if [i.get("id") for i in m_items] != ids:
        problems.append("manifest 与计划书的条目序列不一致（有人只改了一边）")

    plan_map = {i.id: i for i in plan_items}
    for m in m_items:
        rid = m.get("id")
        p = plan_map.get(rid)
        if p is None:
            continue
        if bool(m.get("checked")) != p.checked:
            problems.append(f"{rid} 勾选态不一致：manifest={m.get('checked')} 计划书={p.checked}")

    checked = [i for i in plan_items if i.checked]
    if header_count is not None and header_count != len(checked):
        problems.append(f"头部计数 {header_count}/85 与实际勾选 {len(checked)} 不一致")
    if manifest.get("checked") != len(checked):
        problems.append(f"manifest 计数 {manifest.get('checked')} 与实际勾选 {len(checked)} 不一致")

    gaps = [i.id for i in checked if i.evidence_gap]
    if gaps and strict:
        problems.append(f"{len(gaps)} 项已勾选但没有任何 PR/commit/CI 证据：{', '.join(gaps)}")

    # 政策结项标记只允许出现在已勾选条目上，且类别必须是已知阻塞类别：
    # 反过来（未完成却打了结项标记）会让矩阵把没做的事说成已结项。
    for item in plan_items:
        if item.deferred and not item.checked:
            problems.append(f"{item.id} 带 2.1.0 政策结项标记但未勾选")
        unknown_cats = sorted(set(item.deferred) - {name for name, _ in BLOCKERS})
        if unknown_cats:
            problems.append(f"{item.id} 的政策结项类别未知：{unknown_cats}")

    if verify_git:
        problems.extend(verify_merges_into(checked, base_ref))
    return problems


def reachable_commits(ref: str) -> set[str] | None:
    """某分支可达的提交集合；ref 不存在时返回 None（由调用方报错，不静默放过）。"""
    import subprocess
    result = subprocess.run(
        ["git", "-C", str(ROOT), "log", ref, "--format=%H"], capture_output=True, text=True,
    )
    if result.returncode != 0:
        return None
    return set(result.stdout.split())


def all_known_commits() -> set[str]:
    import subprocess
    result = subprocess.run(["git", "-C", str(ROOT), "log", "--all", "--format=%H"],
                            capture_output=True, text=True)
    return set(result.stdout.split()) if result.returncode == 0 else set()


UPSTREAM_LIST = ROOT / "docs" / "acceptance" / "upstream-evidence.txt"


def load_upstream_allowlist(path: Path = UPSTREAM_LIST) -> set[str]:
    """上游提交的显式白名单：CI 里没有 upstream remote，靠网络拉整段上游历史不现实。

    每行 `sha前7位  # 说明`；只用来放行「计划书引用上游提交说明我方已有等效实现」这一种，
    不能拿来放行自己分支上的提交——那类必须判红。
    """
    if not path.exists():
        return set()
    entries: set[str] = set()
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.split("#", 1)[0].strip()
        if line:
            entries.add(line.lower())
    return entries


def classify_evidence(items, master: set[str], upstream: set[str],
                      known: set[str],
                      allowlisted: set[str] | None = None) -> tuple[list[tuple[str, str]], list[tuple[str, str]]]:
    """把证据提交分三类：可接受 / 只在分支上（未合入）/ 仓库里查不到。

    上游提交（`rikkahub/rikkahub`）在计划书里会被引用来说明「这条上游修复我方已有更稳实现」，
    它们本来就不该出现在我方 master 上；但分支上未合并的提交必须报出来——用户口径是
    「只有合入 master 才算完成」，不能拿 open PR 的 SHA 当证据。
    """
    allowlisted = allowlisted or set()
    branch_only: list[tuple[str, str]] = []
    unknown: list[tuple[str, str]] = []
    for item in items:
        for sha in item.evidence.get("commits", []):
            prefix_ok = lambda pool: any(h.startswith(sha) for h in pool)  # noqa: E731
            if prefix_ok(master) or prefix_ok(upstream) or prefix_ok(allowlisted):
                continue
            (branch_only if prefix_ok(known) else unknown).append((item.id, sha))
    return branch_only, unknown


def verify_merges_into(checked, base_ref: str, upstream_ref: str = "upstream/master") -> list[str]:
    master = reachable_commits(base_ref)
    if master is None:
        return [f"无法读取基线 ref `{base_ref}`，证据是否合入无法校验（先 fetch 该分支）"]
    upstream = reachable_commits(upstream_ref) or set()
    branch_only, unknown = classify_evidence(
        checked, master, upstream, all_known_commits(), load_upstream_allowlist()
    )
    problems: list[str] = []
    for rid, sha in branch_only:
        problems.append(f"{rid} 的证据提交 {sha} 不在 `{base_ref}` 上（只有 PR 没有合入）")
    for rid, sha in unknown:
        problems.append(f"{rid} 的证据提交 {sha} 在当前仓库和上游历史里都查不到")
    return problems


def render_header(plan_path: Path, count: int) -> str:
    """按实际勾选数重写“当前进度”那一行，保留其后的“最后更新”等后缀。"""
    text = plan_path.read_text(encoding="utf-8")
    pct = count / 85 * 100
    lines, replaced = [], False
    for line in text.splitlines():
        if not replaced and line.startswith("当前进度"):
            close = line.find("）")
            suffix = line[close + 1:] if close >= 0 else ""
            # 旧行是 **42 / 85（49.4%）**，右括号后面还带一个闭合的 **，不剥掉会渲染成 ****。
            while suffix.startswith("**"):
                suffix = suffix[2:]
            lines.append(f"当前进度：正式勾选 **{count} / 85（{pct:.1f}%）**" + suffix)
            replaced = True
        else:
            lines.append(line)
    if not replaced:
        raise SystemExit("找不到“当前进度”那一行，拒绝猜测位置")
    return "\n".join(lines) + ("\n" if text.endswith("\n") else "")


MATRIX = ROOT / "docs" / "acceptance" / "rm85-status-matrix.md"

SECTION_RE = re.compile(r"^###\s+(?P<name>.+?)（\d+项）")
ITEM_LINE_RE = re.compile(r"^- \[(?P<mark>[ xX])\] (?P<id>RM-\d{3})\s*\*\*(?P<title>.+?)\*\*")

# 阻塞类别 -> 人能读懂的说法。出现新类别时必须补这里，否则矩阵里显示原始 key。
BLOCKER_LABELS = {
    "device": "真机/物理设备",
    "benchmark": "基准数据（P50/P95、帧率、耗电）",
    "credentials": "真实服务凭据",
    "corpus": "真实标注集",
    "upstream": "上游全量复核",
    "release": "发布形态/产品决策",
    "uiflow": "交互/UI 流程未实测",
}


def plan_sections(plan_path: Path = PLAN) -> dict[str, tuple[str, str]]:
    """id -> (分组名, 任务名)。分组名来自 `### 性能与流畅度（10项）` 这类小标题。"""
    out: dict[str, tuple[str, str]] = {}
    section = "未分组"
    for line in plan_path.read_text(encoding="utf-8").splitlines():
        m = SECTION_RE.match(line)
        if m:
            section = m.group("name").strip()
            continue
        m = ITEM_LINE_RE.match(line)
        if m:
            out[m.group("id")] = (section, m.group("title").strip())
    return out


def acceptance_state(item: dict) -> str:
    """六态的粗粒度归并：矩阵只用三种可机器判定的状态，真机/真实服务明细放「阻塞」列。"""
    if item.get("checked"):
        if item.get("deferred"):
            return "已结项（真机/基准验收转发布后跟踪）"
        return "最终验收完成"
    evidence = item.get("evidence") or {}
    if any(evidence.get(key) for key in ("prs", "commits", "ci_runs")):
        return "代码/自动化有证据，待阻塞项验收"
    return "未开发或没有验收记录"


def _cell(text: str) -> str:
    return text.replace("|", "\\|").replace("\n", " ").strip()


def render_matrix(plan_path: Path = PLAN, manifest: dict | None = None) -> str:
    """把 manifest 渲染成人能读的 85 项状态矩阵；同一份输入必须得到同一份输出。"""
    manifest = load_manifest() if manifest is None else manifest
    sections = plan_sections(plan_path)
    items = manifest.get("items", [])

    lines: list[str] = [
        "# RM-85 状态矩阵（机器生成）",
        "",
        "本文件由 `python3 scripts/ci/acceptance_manifest.py matrix` 从 "
        "`docs/acceptance/rm85-manifest.json` 生成，**不要手改**：改计划书 → 重新 `import` → 重新生成矩阵。",
        "",
        f"- 条目：{len(items)} 条，计划书勾选：{sum(1 for i in items if i.get('checked'))}",
    ]
    states: dict[str, int] = {}
    blockers: dict[str, int] = {}
    for item in items:
        state = acceptance_state(item)
        states[state] = states.get(state, 0) + 1
        for blocker in item.get("blockers") or []:
            blockers[blocker] = blockers.get(blocker, 0) + 1

    lines.append("- 状态分布：" + "，".join(f"{k} {v}" for k, v in states.items()))
    deferred_count = sum(1 for i in items if i.get("deferred"))
    if deferred_count:
        lines.append(
            f"- 按 2.1.0 政策结项：{deferred_count} 项（生产代码完成 + 自动化通过；"
            "真机/基准证据转发布后跟踪，见 `docs/acceptance/POLICY_2.1.0.md`）"
        )
    if blockers:
        lines.append("- 阻塞分布：" + "，".join(
            f"{BLOCKER_LABELS.get(k, k)} {v}" for k, v in sorted(blockers.items(), key=lambda kv: -kv[1])
        ))
    lines.append("")

    current_section = None
    for item in items:
        rid = item.get("id", "")
        section, title = sections.get(rid, ("未分组", ""))
        if section != current_section:
            current_section = section
            lines += ["", f"## {section}", "", "| 编号 | 任务 | 验收状态 | 证据 | 阻塞 |", "| --- | --- | --- | --- | --- |"]
        evidence = item.get("evidence") or {}
        evidence_text = []
        prs = evidence.get("prs") or []
        if prs:
            evidence_text.append("PR " + ", ".join(f"#{p}" for p in prs))
        commits = evidence.get("commits") or []
        if commits:
            evidence_text.append("commit " + ", ".join(f"`{c}`" for c in commits))
        runs = evidence.get("ci_runs") or []
        if runs:
            evidence_text.append("CI " + ", ".join(str(r) for r in runs))
        block_text = "、".join(BLOCKER_LABELS.get(b, b) for b in (item.get("blockers") or []))
        lines.append("| {id} | {title} | {state} | {evidence} | {blockers} |".format(
            id=rid,
            title=_cell(title),
            state=acceptance_state(item),
            evidence=_cell("；".join(evidence_text) or "—"),
            blockers=_cell(block_text or "—"),
        ))

    return "\n".join(lines).rstrip() + "\n"


def cmd_matrix(args) -> int:
    text = render_matrix(Path(args.plan), load_manifest(Path(args.manifest)))
    out = Path(args.out)
    if args.check:
        existing = out.read_text(encoding="utf-8") if out.exists() else ""
        if existing != text:
            print(f"{out} 与 manifest 不一致，请运行：python3 scripts/ci/acceptance_manifest.py matrix")
            return 1
        print(f"{out} 与 manifest 一致。")
        return 0
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(text, encoding="utf-8")
    print(f"写入 {out}")
    return 0


def cmd_import(args) -> int:
    items, header_count, _ = parse_plan(Path(args.plan))
    MANIFEST.parent.mkdir(parents=True, exist_ok=True)
    MANIFEST.write_text(json.dumps(build_manifest(items, header_count), ensure_ascii=False, indent=2) + "\n",
                        encoding="utf-8")
    print(f"写入 {MANIFEST.relative_to(ROOT)}：{len(items)} 条，勾选 {sum(1 for i in items if i.checked)}，"
          f"头部写 {header_count}")
    return 0


def cmd_check(args) -> int:
    items, header_count, _ = parse_plan(Path(args.plan))
    manifest = load_manifest(Path(args.manifest))
    problems = check(items, header_count, manifest, verify_git=args.verify_git,
                     strict=args.strict, base_ref=args.base_ref)
    done = sum(1 for i in items if i.checked)
    print(f"## RM-85 验收清单校验\n\n- 条目：{len(items)}/85，已勾选 {done}，头部写 {header_count}\n")
    if problems:
        print("### 需要修正\n")
        for p in problems:
            print(f"- {p}")
        return 1
    gaps = [i.id for i in items if i.evidence_gap]
    if gaps:
        print(f"### 证据缺口（{len(gaps)} 项，需补 PR/commit/CI 链接或按证据降级）\n")
        print(", ".join(gaps))
    print("清单、计划书与证据一致。")
    blocked = [i.id for i in items if not i.checked]
    if blocked:
        print(f"\n未完成 {len(blocked)} 项：{', '.join(blocked[:12])}{' …' if len(blocked) > 12 else ''}")
    return 0


def cmd_render_header(args) -> int:
    items, header_count, _ = parse_plan(Path(args.plan))
    done = sum(1 for i in items if i.checked)
    if args.fix:
        Path(args.plan).write_text(render_header(Path(args.plan), done), encoding="utf-8")
        print(f"已把头部改成 {done}/85")
        return 0
    print(f"实际勾选 {done}，头部写 {header_count}")
    return 0 if header_count == done else 1


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--plan", default=str(PLAN))
    ap.add_argument("--manifest", default=str(MANIFEST))
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("import")
    c = sub.add_parser("check")
    c.add_argument("--verify-git", action="store_true", help="额外校验证据 commit 是否在仓库历史里（需完整历史）")
    c.add_argument("--base-ref", default=os.environ.get("PLAN_BASE_REF", "origin/master"),
                   help="证据提交必须在该分支上（默认 origin/master）")
    c.add_argument("--strict", action="store_true", help="证据缺失也算失败（给定时任务/发布前用）")
    r = sub.add_parser("render-header")
    r.add_argument("--fix", action="store_true")
    m = sub.add_parser("matrix")
    m.add_argument("--out", default=str(MATRIX))
    m.add_argument("--check", action="store_true", help="只校验已提交的矩阵是否与 manifest 一致")
    args = ap.parse_args()
    return {"import": cmd_import, "check": cmd_check, "render-header": cmd_render_header,
            "matrix": cmd_matrix}[args.cmd](args)


if __name__ == "__main__":
    sys.exit(main())
