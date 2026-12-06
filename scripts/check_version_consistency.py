#!/usr/bin/env python3
"""跨产物版本一致性门禁。

发布链路历史上出现过版本号只改了一处、其它产物人肉同步遗漏的情况。这个脚本把
版本口径集中核对一遍，任何一处对不上就以非零退出，不依赖人工逐项比对：

- ``app/build.gradle.kts`` 的 versionName / versionCode；
- ``.github/workflows/release.yml`` 里硬编码的 ``VERSION`` 环境变量；
- ``app/src/main/assets/updates.json`` 顶部（最新）条目的 version / tag / prerelease；
- 每条 updates.json 条目的 tag 必须与自身 version 对应；
- ``docs/releases/{version}.md`` 对应说明文件存在。

只做只读核对，不修改任何版本文件。结构校验允许在 CI / 本地直接运行。
"""
from __future__ import annotations

import json
import pathlib
import re
import sys

SEMVER = re.compile(r"^\d+\.\d+\.\d+(-[0-9A-Za-z.]+)?$")
GRADLE_NAME = re.compile(r'versionName\s*=\s*"([^"]+)"')
GRADLE_CODE = re.compile(r"versionCode\s*=\s*(\d+)")
WORKFLOW_VERSION = re.compile(r"^\s*VERSION:\s*'([^']+)'", re.M)


def collect(root: pathlib.Path) -> dict[str, object]:
    gradle = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
    workflow = (root / ".github/workflows/release.yml").read_text(encoding="utf-8")
    updates = json.loads(
        (root / "app/src/main/assets/updates.json").read_text(encoding="utf-8")
    )
    name_match = GRADLE_NAME.search(gradle)
    code_match = GRADLE_CODE.search(gradle)
    wf_match = WORKFLOW_VERSION.search(workflow)
    entries = updates.get("releases", [])
    return {
        "root": root,
        "gradle_version": name_match.group(1) if name_match else None,
        "gradle_code": int(code_match.group(1)) if code_match else None,
        "workflow_version": wf_match.group(1) if wf_match else None,
        "updates_entries": entries,
    }


def check(root: pathlib.Path) -> list[str]:
    """返回不一致项的描述列表；空列表表示全部通过。"""
    problems: list[str] = []
    data = collect(root)
    gradle_version = data["gradle_version"]
    gradle_code = data["gradle_code"]
    workflow_version = data["workflow_version"]
    entries = data["updates_entries"]

    if not gradle_version:
        problems.append("app/build.gradle.kts 缺少 versionName")
        return problems
    if not SEMVER.match(gradle_version):
        problems.append(f"versionName {gradle_version!r} 不是合法三段版本号")
    if gradle_code is None or gradle_code <= 0:
        problems.append("versionCode 缺失或不是正整数")

    if workflow_version != gradle_version:
        problems.append(
            f"release.yml VERSION={workflow_version!r} 与 versionName={gradle_version!r} 不一致"
        )

    if not entries:
        problems.append("updates.json 没有任何 release 条目")
        return problems

    latest = entries[0]
    latest_version = latest.get("version")
    if latest_version != gradle_version:
        problems.append(
            f"updates.json 顶部条目 version={latest_version!r} "
            f"与 versionName={gradle_version!r} 不一致"
        )
    if latest.get("tag") != f"v{gradle_version}":
        problems.append(
            f"updates.json 顶部条目 tag={latest.get('tag')!r} 应为 v{gradle_version}"
        )
    if bool(latest.get("prerelease")):
        problems.append("updates.json 顶部条目标记为 prerelease，与正式 versionName 冲突")

    for entry in entries:
        entry_version = entry.get("version", "")
        if entry.get("tag") != f"v{entry_version}":
            problems.append(
                f"updates.json 条目 {entry_version!r} tag={entry.get('tag')!r} 不对应"
            )

    release_note = root / "docs" / "releases" / f"{gradle_version}.md"
    if not release_note.exists():
        problems.append(f"缺少 docs/releases/{gradle_version}.md 说明文件")

    return problems


def main() -> int:
    root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else pathlib.Path(__file__).resolve().parent.parent)
    problems = check(root)
    if problems:
        print("版本一致性校验失败：", file=sys.stderr)
        for problem in problems:
            print(f"  - {problem}", file=sys.stderr)
        return 1
    data = collect(root)
    print(
        f"版本一致性通过：versionName={data['gradle_version']} "
        f"versionCode={data['gradle_code']} "
        f"updates.json 条目数={len(data['updates_entries'])}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
