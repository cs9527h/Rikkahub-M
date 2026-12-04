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
DB_SRC = ROOT / "app" / "src" / "main" / "java" / "me" / "rerere" / "rikkahub" / "data" / "db"
APP_DATABASE = DB_SRC / "AppDatabase.kt"
DB_FACTORY = DB_SRC / "AppDatabaseFactory.kt"
MIGRATION_DIR = DB_SRC / "migrations"
MATRIX_TEST = (
    ROOT / "app" / "src" / "androidTest" / "java" / "me" / "rerere" / "rikkahub"
    / "data" / "db" / "migrations" / "FullMigrationMatrixTest.kt"
)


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


def registered_steps() -> set[tuple[int, int]]:
    """把 AutoMigration 注解和手写 Migration 都解析成 (from, to) 集合。"""
    steps: set[tuple[int, int]] = set()
    auto = re.findall(
        r"AutoMigration\(\s*from\s*=\s*(\d+)\s*,\s*to\s*=\s*(\d+)",
        APP_DATABASE.read_text(encoding="utf-8"),
    )
    steps.update((int(a), int(b)) for a, b in auto)
    for name in re.findall(r"(Migration_\d+_\d+)", DB_FACTORY.read_text(encoding="utf-8")):
        _, a, b = name.split("_")
        steps.add((int(a), int(b)))
    # addMigrations() 里注册、但文件不存在的，也要算出来，后面按文件核对
    for name in re.findall(r"(Migration_\d+_\d+)", DB_FACTORY.read_text(encoding="utf-8")):
        if not (MIGRATION_DIR / f"{name}.kt").exists():
            steps.discard((int(name.split('_')[1]), int(name.split('_')[2])))
    return steps


def step_gaps(version: int) -> list[str]:
    """1..version 的每一步都必须有自动或手写迁移，缺一步旧用户就升不上来。"""
    steps = registered_steps()
    problems: list[str] = []
    for v in range(1, version):
        if (v, v + 1) not in steps:
            problems.append(f"缺少 {v}→{v + 1} 的迁移（AutoMigration 或 migrations/Migration_{v}_{v + 1}.kt）")
    # 注册了但文件不存在的手写迁移，编译期就会挂，这里提前说清楚
    factory = DB_FACTORY.read_text(encoding="utf-8")
    for name in sorted(set(re.findall(r"(Migration_\d+_\d+)", factory))):
        if not (MIGRATION_DIR / f"{name}.kt").exists():
            problems.append(f"{name} 在 AppDatabaseFactory 注册了，但 {MIGRATION_DIR.name}/{name}.kt 不存在")
    return problems


def migration_matrix_problems(version: int) -> list[str]:
    """矩阵用例必须覆盖到最新版本，表清单必须和最新 schema 一致。

    #102 的教训是「版本提了、schema 没提」；这里防的是另一半：版本提了、矩阵没提。
    矩阵本身是仪器化用例，只有设备上才会跑；版本漂移时 CI 编译能过、矩阵却只测到旧版本。
    """
    if not MATRIX_TEST.exists():
        return [f"找不到全量迁移矩阵用例：{MATRIX_TEST.relative_to(ROOT)}"]

    text = MATRIX_TEST.read_text(encoding="utf-8")
    problems: list[str] = []
    match = re.search(r"LATEST_VERSION\s*=\s*(\d+)", text)
    if not match:
        problems.append("FullMigrationMatrixTest 缺少 LATEST_VERSION 常量")
    elif int(match.group(1)) != version:
        problems.append(
            f"迁移矩阵只覆盖到 v{match.group(1)}，但 AppDatabase version={version}；"
            "抬高数据库版本时必须同步矩阵并补齐 schema"
        )

    if "for (start in 1..LATEST_VERSION)" not in text:
        problems.append("迁移矩阵没有从 1 遍历到 LATEST_VERSION")

    latest_schema = DB_DIR / f"{version}.json"
    if latest_schema.exists():
        entities = {
            entity["tableName"]
            for entity in json.loads(latest_schema.read_text(encoding="utf-8"))["database"]["entities"]
        }
        if "expectedTables = listOf(" in text:
            block = text.split("expectedTables = listOf(", 1)[1].split(")", 1)[0]
            listed = set(re.findall(r'"([^"]+)"', block))
            missing = sorted(entities - listed)
            extra = sorted(listed - entities)
            if missing or extra:
                problems.append(
                    "迁移矩阵的表清单与 v"
                    f"{version} schema 不一致：缺少 {missing or '无'}，多余 {extra or '无'}"
                )
        else:
            problems.append("迁移矩阵没有 expectedTables 表清单")
    return problems


def destructive_config_problems() -> list[str]:
    """破坏性迁移会静默清库，本产品不允许。"""
    problems = []
    for path in DB_SRC.rglob("*.kt"):
        text = path.read_text(encoding="utf-8")
        for token in ("fallbackToDestructiveMigration", "fallbackToDestructiveMigrationOnDowngrade"):
            if token in text:
                problems.append(f"{path.relative_to(ROOT)} 使用了 {token}（会静默清空用户数据库）")
    return problems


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

    if versions:
        problems.extend(step_gaps(version))
    problems.extend(migration_matrix_problems(version))
    problems.extend(destructive_config_problems())

    if problems:
        print("数据库 schema 门禁失败：")
        for item in problems:
            print(f"- {item}")
        print()
        print("版本提升后请用真实构建产物补齐 schema（Room 在编译时生成），不要手写。")
        return 1

    print(
        f"数据库 schema 门禁通过：version={version}，schema 覆盖 {min(versions)}..{version}，"
        f"共 {len(versions)} 个；1→{version} 共 {version - 1} 步迁移全部有注册，无破坏性迁移配置。"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
