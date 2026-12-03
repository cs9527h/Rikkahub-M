#!/usr/bin/env python3
"""门禁：数据库版本提升时必须有对应 schema 文件，且迁移版本必须连续。

2026-12-03 真实事故：#102 把 AppDatabase 提到 43，但 app/schemas 只到 42.json，
所有 PR 的仪器化用例都报 `FileNotFoundException: .../43.json`，和被测代码无关。
这个脚本把这件事提前到编译前，1 秒内失败并说清楚缺哪个文件。

用法：python3 scripts/ci/check_db_schemas.py
"""
from __future__ import annotations

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
DB_DIR = ROOT / "app" / "schemas" / "me.rerere.rikkahub.data.db.AppDatabase"
APP_DATABASE = ROOT / "app" / "src" / "main" / "java" / "me" / "rerere" / "rikkahub" / "data" / "db" / "AppDatabase.kt"


def declared_version() -> int:
    source = APP_DATABASE.read_text(encoding="utf-8")
    match = re.search(r"version\s*=\s*(\d+)", source)
    if not match:
        raise SystemExit("AppDatabase.kt 里找不到 version = N")
    return int(match.group(1))


def schema_versions() -> list[int]:
    versions = []
    for path in DB_DIR.glob("*.json"):
        if path.stem.isdigit():
            versions.append(int(path.stem))
    return sorted(versions)


def main() -> int:
    version = declared_version()
    versions = schema_versions()
    problems: list[str] = []

    if not versions:
        problems.append(f"{DB_DIR.relative_to(ROOT)} 下没有任何 schema")
    else:
        missing = [v for v in range(min(versions), version + 1) if v not in versions]
        if missing:
            problems.append(
                "缺少 schema："
                + ", ".join(f"{v}.json" for v in missing)
                + f"（AppDatabase 当前 version={version}）"
            )
        unexpected = [v for v in versions if v > version]
        if unexpected:
            problems.append(f"存在高于当前版本的 schema：{unexpected}")

        # 每个 schema 自己写的 version 必须和文件名一致，避免复制粘贴改错
        for v in versions:
            try:
                data = json.loads((DB_DIR / f"{v}.json").read_text(encoding="utf-8"))
            except json.JSONDecodeError as exc:
                problems.append(f"{v}.json 不是合法 JSON：{exc}")
                continue
            declared = data.get("database", {}).get("version")
            if declared != v:
                problems.append(f"{v}.json 内部 version={declared}，与文件名不一致")

    if problems:
        print("数据库 schema 门禁失败：")
        for item in problems:
            print(f"- {item}")
        print()
        print("版本提升后请用真实构建产物补齐 schema（Room 在编译时生成），不要手写。")
        return 1

    print(f"数据库 schema 门禁通过：version={version}，schema 覆盖 {min(versions)}..{version}，共 {len(versions)} 个。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
