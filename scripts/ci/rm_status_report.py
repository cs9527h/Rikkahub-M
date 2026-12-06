#!/usr/bin/env python3
"""RM 85 项进度巡检：把「计划书 / PR / CI / 发布状态」四份事实拼成一张可复核的表。

为什么需要它：多个 AI 并行开发时，进度只能靠人去翻 PR 和 Actions，结果是
「PR 开了但没合」「CI 红着没人看」「勾选数与代码不一致」同时存在。这里只做三件事：

1. 计划书勾选数与每条未完成项的阻塞类别（来自 rm85-manifest.json）；
2. 开放 PR 的可合并状态 + 各自最新 check 结论（红/待跑/绿）；
3. master 最近的发布与 tag 边界（防止 2.1.0 被误发）。

只读，不改仓库；没有 gh 或网络时降级为本地信息，不伪造远端结论。
"""
from __future__ import annotations

import json
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
MANIFEST = ROOT / "docs" / "acceptance" / "rm85-manifest.json"
PLAN = ROOT / "docs" / "OPTIMIZATION_PLAN.md"
REPO = "cs9527h/Rikkahub-M"
ROW = re.compile(r"^- \[(?P<mark>[ xX])\] RM-(?P<id>\d{3}) ", re.M)


def sh(cmd: list[str], cwd: Path | None = None) -> str:
    result = subprocess.run(cmd, cwd=str(cwd or ROOT), capture_output=True, text=True)
    return result.stdout.strip() if result.returncode == 0 else ""


def git_master() -> tuple[str, str]:
    sha = sh(["git", "log", "-1", "--format=%h", "origin/master"]) or sh(["git", "log", "-1", "--format=%h"])
    when = sh(["git", "log", "-1", "--format=%ci", "origin/master"])
    return sha, when


def plan_truth() -> dict:
    """计划书那一份才是勾选事实，manifest 只是它的派生缓存。

    以前只读 manifest：计划书改了、manifest 没重生成时，巡检会报一个偏小的进度
    （真实的 67 被报成 56），而且没人看得出来。这里两边都读，不一致就报出来。
    """
    text = PLAN.read_text(encoding="utf-8")
    rows = {m.group("id"): m.group("mark").strip().lower() == "x" for m in ROW.finditer(text)}
    return {"checked": sum(1 for checked in rows.values() if checked), "total": len(rows)}


def plan_status() -> dict:
    manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))
    items = manifest["items"]
    unchecked = [i for i in items if not i["checked"]]
    gaps = [i["id"] for i in items if i.get("evidence_gap")]
    blockers: dict[str, list[str]] = {}
    for item in unchecked:
        for blocker in item.get("blockers") or ["未分类"]:
            blockers.setdefault(blocker, []).append(item["id"])
    return {
        "checked": manifest["checked"],
        "unchecked": [i["id"] for i in unchecked],
        "blockers": blockers,
        "evidence_gaps": gaps,
    }


def gh_json(args: list[str]) -> list | dict | None:
    token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
    if not token:
        return None
    raw = sh(["gh"] + args + ["-R", REPO])
    if not raw:
        return None
    try:
        return json.loads(raw)
    except json.JSONDecodeError:
        return None


def open_prs() -> list[dict]:
    data = gh_json([
        "pr", "list", "--state", "open", "--limit", "40", "--json",
        "number,title,isDraft,mergeable,statusCheckRollup,updatedAt",
    ])
    if data is None:
        return []
    rows = []
    for pr in data:
        checks = pr.get("statusCheckRollup") or []
        failing = [c.get("name") or c.get("context") for c in checks
                   if (c.get("conclusion") or "").upper() in ("FAILURE", "CANCELLED", "TIMED_OUT")]
        pending = [c for c in checks if not c.get("conclusion")]
        rows.append({
            "number": pr["number"],
            "title": pr["title"],
            "draft": pr["isDraft"],
            "mergeable": pr["mergeable"],
            "failing": failing,
            "pending": len(pending),
            "updated": pr["updatedAt"],
        })
    return sorted(rows, key=lambda r: r["number"])


def latest_release() -> dict | None:
    """走 REST 取最新 Release：gh release list 在当前版本不支持 --json。"""
    import urllib.request
    token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
    if not token:
        return None
    request = urllib.request.Request(
        f"https://api.github.com/repos/{REPO}/releases/latest",
        headers={"Authorization": f"Bearer {token}", "Accept": "application/vnd.github+json"},
    )
    try:
        with urllib.request.urlopen(request, timeout=15) as response:
            data = json.loads(response.read().decode("utf-8"))
        return {"tag": data.get("tag_name"), "name": data.get("name"),
                "published": data.get("published_at")}
    except Exception:
        return None


def release_boundary() -> dict:
    tags = [t for t in sh(["git", "ls-remote", "--tags", "origin"]).splitlines() if "refs/tags/" in t]
    v2 = sorted(t.split("refs/tags/")[-1] for t in tags if "refs/tags/v2" in t)
    return {"latest_v2_tag": v2[-1] if v2 else "无", "latest_release": latest_release()}


def evidence_problems() -> list[str]:
    """证据是否都在 master/上游上：这一条会判红，因为它是「虚假完成」的直接来源。"""
    result = subprocess.run(
        [sys.executable, str(ROOT / "scripts" / "ci" / "acceptance_manifest.py"),
         "check", "--verify-git"],
        cwd=str(ROOT), capture_output=True, text=True,
    )
    if result.returncode == 0:
        return []
    return [line.strip("- ").strip() for line in result.stdout.splitlines()
            if line.startswith("- ") and "不一致" not in line and "条目" not in line]


def stale_red_prs(prs: list[dict], hours: int = 24) -> list[dict]:
    """红着超过 N 小时的 PR：CI 资源被占住但没人处理，属于需要巡检报出来的停滞。"""
    from datetime import datetime, timedelta, timezone
    cutoff = datetime.now(timezone.utc) - timedelta(hours=hours)
    stale = []
    for pr in prs:
        if not pr["failing"]:
            continue
        try:
            updated = datetime.fromisoformat(pr["updated"].replace("Z", "+00:00"))
        except ValueError:
            continue
        if updated < cutoff:
            stale.append(pr)
    return stale


def render(status: dict, master: tuple[str, str], prs: list[dict], release: dict, truth: dict) -> str:
    lines = [f"# RM 进度巡检（master {master[0]}，{master[1]}）", ""]
    lines.append(f"- 计划书：**{truth['checked']}/85** 已勾选，未完成 {truth['total'] - truth['checked']} 项")
    if truth["checked"] != status["checked"]:
        lines.append(
            f"- ⚠️ manifest 停在 {status['checked']}/85，落后于计划书 {truth['checked']}/85；"
            "`python3 scripts/ci/acceptance_manifest.py import` 重建后才有可信的阻塞归类"
        )
    if status["evidence_gaps"]:
        lines.append(f"- ⚠️ 已勾选但缺证据：{', '.join(status['evidence_gaps'])}")
    else:
        lines.append("- 已勾选项均有可解析证据")
    lines.append("")
    if status["blockers"]:
        lines.append("## 未完成项按阻塞归类")
        for blocker, ids in sorted(status["blockers"].items(), key=lambda kv: -len(kv[1])):
            lines.append(f"- **{blocker}**（{len(ids)}）：{', '.join(ids)}")
        lines.append("")
    lines.append("## 开放 PR")
    if not prs:
        lines.append("- 无（或 gh 不可用，无法判断远端）")
    for pr in prs:
        flag = "draft" if pr["draft"] else ("conflict" if pr["mergeable"] == "CONFLICTING" else "ready")
        verdict = "绿" if not pr["failing"] and pr["pending"] == 0 else (
            f"红 {','.join(str(f) for f in pr['failing'])}" if pr["failing"] else f"待跑 {pr['pending']}")
        lines.append(f"- #{pr['number']} [{flag}] {verdict} — {pr['title'][:70]}")
    lines.append("")
    lines.append("## 发布边界")
    lines.append(f"- 最新 v2 tag：`{release['latest_v2_tag']}`")
    rel = release["latest_release"]
    if rel:
        lines.append(f"- 最新公开 Release：{rel['tag']} / {rel['name'] or ''} @ {rel['published'] or ''}")
    else:
        lines.append("- 最新公开 Release：无（或 API 不可用）")
    lines.append("- 2.1.0 未获用户批准前不得建 tag / 建 Release / 改更新源；publish 只能由 "
                 "master 上的 workflow_dispatch 且 build/upgrade 全绿触发")
    return "\n".join(lines)


def main() -> int:
    status = plan_status()
    truth = plan_truth()
    master = git_master()
    prs = open_prs()
    release = release_boundary()
    problems = evidence_problems()
    if truth["checked"] != status["checked"]:
        problems = [p for p in problems if "manifest" not in p]
        problems.append(
            f"manifest 计数 {status['checked']} 与计划书实际勾选 {truth['checked']} 不一致："
            "先跑 scripts/ci/acceptance_manifest.py import"
        )
    stale = stale_red_prs(prs)
    text = render(status, master, prs, release, truth)
    if stale:
        text += "\n\n## ⚠️ 停滞的红灯 PR（超过 24h）\n" + "\n".join(
            f"- #{p['number']} 红：{', '.join(str(f) for f in p['failing'])}" for p in stale
        )
    if problems:
        text += "\n\n## ⚠️ 证据校验失败\n" + "\n".join(f"- {p}" for p in problems)
    print(text)
    out = os.environ.get("RM_STATUS_OUT")
    if out:
        Path(out).write_text(text + "\n", encoding="utf-8")
    # 只对「证据不在 master/上游上」判红：这是虚假完成的直接来源；
    # 未完成项数量、开放 PR 数属于正常开发状态，不判红。
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
