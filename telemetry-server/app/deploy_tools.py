"""部署运维小工具：备份 / 合成数据清理 / 行数盘点。

只给部署 workflow 用（`python -m app.deploy_tools <cmd>`），不挂任何 HTTP 路由：
生产容器里能跑的东西越少越好，这里只做三件不需要额外依赖的事。

- `backup`：用 sqlite3 的在线备份 API 复制一份一致快照，写到 `TELEMETRY_DB` 同目录；
- `cleanup-synthetic`：删掉自检用的合成版本（默认 9.9.9）批次，绝不碰真实版本；
- `counts`：打印各表行数，作为部署前后的对照证据（不含任何内容）。
"""

from __future__ import annotations

import argparse
import datetime
import os
import sqlite3
import sys

DEFAULT_DB = "/data/telemetry.db"
TABLES = (
    "installs",
    "active_days",
    "diagnostics_batches",
    "diagnostics_legacy_batches",
    "feedback",
    "feedback_messages",
    "feedback_attachments",
    "feedback_announcements",
)


def db_path() -> str:
    return os.environ.get("TELEMETRY_DB", DEFAULT_DB)


def backup(out_dir: str | None = None) -> str:
    """在线备份到 `<out_dir>/predeploy-<UTC 时间>.db`，返回目标路径。"""
    source = db_path()
    target_dir = out_dir or os.path.dirname(source) or "."
    stamp = datetime.datetime.now(datetime.timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    target = os.path.join(target_dir, f"predeploy-{stamp}.db")
    src = sqlite3.connect(source)
    try:
        dst = sqlite3.connect(target)
        try:
            src.backup(dst)
            dst.commit()
        finally:
            dst.close()
    finally:
        src.close()
    return target


def counts() -> dict[str, int]:
    """各表行数；缺表记 -1，不因为老库没有新表就失败。"""
    result: dict[str, int] = {}
    connection = sqlite3.connect(db_path())
    try:
        for table in TABLES:
            try:
                result[table] = connection.execute(f"SELECT COUNT(*) FROM {table}").fetchone()[0]
            except sqlite3.OperationalError:
                result[table] = -1
    finally:
        connection.close()
    return result


def cleanup_synthetic(version: str = "9.9.9") -> tuple[int, int]:
    """删除指定合成版本的新旧诊断批次，返回 (新表行数, 旧表行数)。"""
    connection = sqlite3.connect(db_path())
    try:
        removed_new = connection.execute(
            "DELETE FROM diagnostics_batches WHERE app_version = ?", (version,)
        ).rowcount
        try:
            removed_old = connection.execute(
                "DELETE FROM diagnostics_legacy_batches WHERE app_version = ?", (version,)
            ).rowcount
        except sqlite3.OperationalError:
            removed_old = 0
        connection.commit()
        remaining = connection.execute(
            "SELECT COUNT(*) FROM diagnostics_batches WHERE app_version = ?", (version,)
        ).fetchone()[0]
    finally:
        connection.close()
    if remaining:
        raise RuntimeError(f"清理后仍有 {remaining} 行 {version} 批次")
    return removed_new, removed_old


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="app.deploy_tools")
    sub = parser.add_subparsers(dest="command", required=True)

    backup_parser = sub.add_parser("backup", help="在线备份 SQLite")
    backup_parser.add_argument("--out-dir", default=None)

    cleanup_parser = sub.add_parser("cleanup-synthetic", help="删除合成版本批次")
    cleanup_parser.add_argument("--version", default="9.9.9")

    sub.add_parser("counts", help="打印各表行数")

    args = parser.parse_args(argv)

    if args.command == "backup":
        path = backup(args.out_dir)
        print(f"backup: {path}")
        return 0
    if args.command == "cleanup-synthetic":
        new_rows, old_rows = cleanup_synthetic(args.version)
        print(f"cleanup {args.version}: new={new_rows} legacy={old_rows} remaining=0")
        return 0
    for table, rows in counts().items():
        print(f"rows {table} {rows}")
    return 0


if __name__ == "__main__":  # pragma: no cover
    sys.exit(main())
