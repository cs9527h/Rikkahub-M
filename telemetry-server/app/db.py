"""SQLite 存取层。

表结构刻意小：一张 installs（谁开始用、最后一次见、版本、Android 主版本）、
一张 active_days（安装实例 × UTC 日期，主键去重）、一张 meta（全局开关、配置版本）。
两张表都只放安装实例级数据，没有 IP、没有 UA、没有请求时间戳。

删除必须真的删：删 installs 行 + 该实例所有 active_days 行，不留 tombstone，
否则"删了又回来"在备份恢复时会复活。
"""

from __future__ import annotations

import os
import sqlite3
from contextlib import contextmanager
from datetime import date, timedelta
from typing import Iterator

SCHEMA = """
CREATE TABLE IF NOT EXISTS installs (
    install_id        TEXT PRIMARY KEY,
    delete_token_hash TEXT NOT NULL,
    first_seen        TEXT NOT NULL,
    last_seen         TEXT NOT NULL,
    app_version       TEXT NOT NULL,
    sdk_major         INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS active_days (
    install_id TEXT NOT NULL,
    day        TEXT NOT NULL,
    PRIMARY KEY (install_id, day)
);
CREATE INDEX IF NOT EXISTS idx_active_days_day ON active_days(day);
CREATE TABLE IF NOT EXISTS meta (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
);
-- RM-638 技术诊断批次。故意没有任何实例标识列：不存 install_id、IP、UA、请求头。
-- metrics/errors 是已校验过的白名单结构，整包存 JSON，读出后由聚合层展开。
CREATE TABLE IF NOT EXISTS diagnostics_batches (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    received_at  TEXT NOT NULL,
    day          TEXT NOT NULL,
    app_version  TEXT NOT NULL,
    sdk_major    INTEGER NOT NULL,
    abi          TEXT NOT NULL,
    device_tier  INTEGER NOT NULL,
    window_start TEXT NOT NULL,
    window_end   TEXT NOT NULL,
    metrics      TEXT NOT NULL,
    errors       TEXT NOT NULL,
    crash        TEXT,
    crash_code   TEXT
);
CREATE INDEX IF NOT EXISTS idx_diagnostics_day ON diagnostics_batches(day, app_version);
-- 旧客户端（2.0.0，rm-diag-1 之前的诊断体）单独一张表：带 install_id 与机型，
-- 只做兼容接收与容量观测，绝不参与聚合报表。崩溃栈只留 hash 与字符数。
CREATE TABLE IF NOT EXISTS diagnostics_legacy_batches (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    received_at  TEXT NOT NULL,
    day          TEXT NOT NULL,
    install_id   TEXT,
    app_version  TEXT,
    version_code INTEGER,
    captured_at  INTEGER,
    device_model TEXT,
    sdk_major    INTEGER,
    abi          TEXT,
    device_json  TEXT NOT NULL,
    memory_json  TEXT NOT NULL,
    storage_json TEXT NOT NULL,
    startup_json TEXT NOT NULL,
    runtime_json TEXT NOT NULL,
    crash_sha256 TEXT,
    crash_chars  INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_diagnostics_legacy_day ON diagnostics_legacy_batches(day);
-- RM-695 应用内反馈。与诊断批次完全隔离：这里存的是用户主动写的内容，
-- 只服务「用户自己查看/删除」和「管理员处理」，不进任何聚合报表。
-- token_hash 是查询凭证的 sha256；public_id 可以公开，但单独拿它换不到内容。
CREATE TABLE IF NOT EXISTS feedback (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    public_id   TEXT NOT NULL UNIQUE,
    token_hash  TEXT NOT NULL,
    category    TEXT NOT NULL,
    title       TEXT,
    body        TEXT NOT NULL,
    contact     TEXT,
    app_version TEXT NOT NULL,
    sdk_major   INTEGER NOT NULL,
    locale      TEXT,
    diagnostics TEXT,
    visibility  TEXT NOT NULL DEFAULT 'private',
    status      TEXT NOT NULL DEFAULT 'open',
    pinned      INTEGER NOT NULL DEFAULT 0,
    created_at  TEXT NOT NULL,
    updated_at  TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_feedback_created ON feedback(created_at);
CREATE INDEX IF NOT EXISTS idx_feedback_status ON feedback(status, created_at);
CREATE TABLE IF NOT EXISTS feedback_messages (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    feedback_id INTEGER NOT NULL REFERENCES feedback(id) ON DELETE CASCADE,
    role        TEXT NOT NULL,
    body        TEXT NOT NULL,
    created_at  TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_feedback_messages ON feedback_messages(feedback_id, id);
CREATE TABLE IF NOT EXISTS feedback_attachments (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    feedback_id INTEGER NOT NULL REFERENCES feedback(id) ON DELETE CASCADE,
    mime        TEXT NOT NULL,
    size        INTEGER NOT NULL,
    sha256      TEXT NOT NULL,
    bytes       BLOB NOT NULL,
    created_at  TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_feedback_attachments ON feedback_attachments(feedback_id);
CREATE TABLE IF NOT EXISTS feedback_announcements (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    title      TEXT NOT NULL,
    body       TEXT NOT NULL,
    pinned     INTEGER NOT NULL DEFAULT 0,
    published  INTEGER NOT NULL DEFAULT 1,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);
"""


def database_path() -> str:
    return os.environ.get("TELEMETRY_DB", "telemetry.db")


_PREPARED: set[str] = set()


@contextmanager
def connect(path: str | None = None) -> Iterator[sqlite3.Connection]:
    """每次请求一条短连接；SQLite 单文件 + WAL 足够，不引入连接池。"""
    target = path or database_path()
    connection = sqlite3.connect(target, timeout=10)
    connection.row_factory = sqlite3.Row
    try:
        connection.execute("PRAGMA journal_mode=WAL")
        connection.execute("PRAGMA foreign_keys=ON")
        # 懒建表：容器刚起来、或测试直接构造 app 时都不该因为缺表 500
        if target not in _PREPARED:
            connection.executescript(SCHEMA)
            _PREPARED.add(target)
        yield connection
        connection.commit()
    except Exception:
        connection.rollback()
        raise
    finally:
        connection.close()


def init_db(path: str | None = None) -> None:
    with connect(path) as connection:
        connection.executescript(SCHEMA)
        _migrate_feedback(connection)
        _migrate_diagnostics(connection)


# 线上库是 CREATE TABLE IF NOT EXISTS 建出来的，加列必须单独补，不能指望建表语句。
# (列名, 列类型)：只在缺失时 ADD COLUMN，已有数据保持不动，默认值让旧行可读。
_FEEDBACK_COLUMNS = (
    ("title", "TEXT"),
    ("pinned", "INTEGER NOT NULL DEFAULT 0"),
)


def _migrate_feedback(connection: sqlite3.Connection) -> None:
    existing = {
        row["name"] for row in connection.execute("PRAGMA table_info(feedback)").fetchall()
    }
    for name, ddl in _FEEDBACK_COLUMNS:
        if name not in existing:
            connection.execute(f"ALTER TABLE feedback ADD COLUMN {name} {ddl}")


# 诊断批次后来加了崩溃指纹两列：线上库靠 CREATE TABLE IF NOT EXISTS 建表，必须单独补。
_DIAGNOSTICS_COLUMNS = (
    ("crash", "TEXT"),
    ("crash_code", "TEXT"),
)


def _migrate_diagnostics(connection: sqlite3.Connection) -> None:
    existing = {
        row["name"] for row in connection.execute("PRAGMA table_info(diagnostics_batches)").fetchall()
    }
    for name, ddl in _DIAGNOSTICS_COLUMNS:
        if name not in existing:
            connection.execute(f"ALTER TABLE diagnostics_batches ADD COLUMN {name} {ddl}")


def record_ping(
    connection: sqlite3.Connection,
    *,
    install_id: str,
    token_hash: str,
    day: str,
    app_version: str,
    sdk_major: int,
) -> bool:
    """写入一次活跃。返回 False 表示这次是重复上报（幂等命中）。"""
    row = connection.execute(
        "SELECT 1 FROM active_days WHERE install_id = ? AND day = ?", (install_id, day)
    ).fetchone()
    duplicate = row is not None
    connection.execute(
        """
        INSERT INTO installs (install_id, delete_token_hash, first_seen, last_seen, app_version, sdk_major)
        VALUES (?, ?, ?, ?, ?, ?)
        ON CONFLICT(install_id) DO UPDATE SET
            last_seen = excluded.last_seen,
            app_version = excluded.app_version,
            sdk_major = excluded.sdk_major
        """,
        (install_id, token_hash, day, day, app_version, sdk_major),
    )
    connection.execute(
        "INSERT OR IGNORE INTO active_days (install_id, day) VALUES (?, ?)", (install_id, day)
    )
    return not duplicate


def delete_install(connection: sqlite3.Connection, install_id: str, token_hash: str) -> bool:
    """按安装 ID + 删除凭证删除。凭证不符与不存在都返回 False，避免枚举。"""
    row = connection.execute(
        "SELECT delete_token_hash FROM installs WHERE install_id = ?", (install_id,)
    ).fetchone()
    if row is None or row["delete_token_hash"] != token_hash:
        return False
    connection.execute("DELETE FROM active_days WHERE install_id = ?", (install_id,))
    connection.execute("DELETE FROM installs WHERE install_id = ?", (install_id,))
    return True


def count_installs(connection: sqlite3.Connection) -> int:
    return connection.execute("SELECT COUNT(*) AS n FROM installs").fetchone()["n"]


def new_installs_since(connection: sqlite3.Connection, since: str) -> int:
    return connection.execute(
        "SELECT COUNT(*) AS n FROM installs WHERE first_seen >= ?", (since,)
    ).fetchone()["n"]


def active_on(connection: sqlite3.Connection, day: str) -> int:
    return connection.execute(
        "SELECT COUNT(DISTINCT install_id) AS n FROM active_days WHERE day = ?", (day,)
    ).fetchone()["n"]


def active_between(connection: sqlite3.Connection, start: str, end: str) -> int:
    return connection.execute(
        "SELECT COUNT(DISTINCT install_id) AS n FROM active_days WHERE day BETWEEN ? AND ?",
        (start, end),
    ).fetchone()["n"]


def version_distribution(connection: sqlite3.Connection, since: str) -> dict[str, int]:
    rows = connection.execute(
        """SELECT app_version AS k, COUNT(*) AS n FROM installs
           WHERE last_seen >= ? GROUP BY app_version ORDER BY n DESC""",
        (since,),
    ).fetchall()
    return {row["k"]: row["n"] for row in rows}


def sdk_distribution(connection: sqlite3.Connection, since: str) -> dict[str, int]:
    rows = connection.execute(
        """SELECT CAST(sdk_major AS TEXT) AS k, COUNT(*) AS n FROM installs
           WHERE last_seen >= ? GROUP BY sdk_major ORDER BY sdk_major""",
        (since,),
    ).fetchall()
    return {row["k"]: row["n"] for row in rows}


def daily_series(connection: sqlite3.Connection, end: date, days: int) -> list[dict[str, object]]:
    series = []
    for offset in range(days - 1, -1, -1):
        day = end - timedelta(days=offset)
        key = day.isoformat()
        series.append({"day": key, "active": active_on(connection, key)})
    return series


def get_meta(connection: sqlite3.Connection, key: str, default: str) -> str:
    row = connection.execute("SELECT value FROM meta WHERE key = ?", (key,)).fetchone()
    return row["value"] if row else default


def set_meta(connection: sqlite3.Connection, key: str, value: str) -> None:
    connection.execute(
        "INSERT INTO meta (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
        (key, value),
    )


def is_paused(connection: sqlite3.Connection) -> bool:
    return get_meta(connection, "paused", "0") == "1"


def purge(connection: sqlite3.Connection) -> None:
    connection.execute("DELETE FROM active_days")
    connection.execute("DELETE FROM installs")
