"""SQLite 存取层：帮助与反馈（#695）。

与 telemetry-server 的约定保持一致，但数据完全分开：

- 独立进程、独立容器、独立数据卷（``/data/feedback.db``、``/data/images``）。
- 反馈表里没有 IP、没有 UA、没有请求头；身份只有客户端持有的凭证的 sha256。
- 删除是真删：行、时间线、磁盘上的图片一起清掉，不留「删了又活」的 tombstone。
"""

from __future__ import annotations

import os
import sqlite3
from contextlib import contextmanager
from pathlib import Path
from typing import Iterator

DATA_DIR = Path(os.environ.get("FEEDBACK_DATA_DIR", "/data"))
DB_PATH = Path(os.environ.get("FEEDBACK_DB_PATH", str(DATA_DIR / "feedback.db")))
IMAGE_DIR = Path(os.environ.get("FEEDBACK_IMAGE_DIR", str(DATA_DIR / "images")))

SCHEMA = """
-- 一台设备（准确说是客户端本地保存的一份凭证）一行；公开编号与凭证互相不可推导
CREATE TABLE IF NOT EXISTS devices (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    cred_hash   TEXT NOT NULL UNIQUE,
    nickname    TEXT,
    created_at  TEXT NOT NULL,
    last_seen   TEXT NOT NULL
);

-- 反馈主表。visibility 是用户选择，public_state 是审核状态：
-- private 永远进不了公开信息流，public 也必须 approved 才对外。
CREATE TABLE IF NOT EXISTS feedback (
    id               INTEGER PRIMARY KEY AUTOINCREMENT,
    public_no        TEXT NOT NULL UNIQUE,
    device_id        INTEGER NOT NULL,
    type             TEXT NOT NULL,
    title            TEXT NOT NULL,
    body             TEXT NOT NULL,
    contact          TEXT,
    visibility       TEXT NOT NULL DEFAULT 'private',
    public_state     TEXT NOT NULL DEFAULT 'none',
    status           TEXT NOT NULL DEFAULT 'pending',
    app_version      TEXT,
    sdk_major        INTEGER,
    abi              TEXT,
    device_tier      INTEGER,
    diagnostics      TEXT,
    resolved_version TEXT,
    pinned           INTEGER NOT NULL DEFAULT 0,
    helpful          INTEGER NOT NULL DEFAULT 0,
    reports          INTEGER NOT NULL DEFAULT 0,
    created_at       TEXT NOT NULL,
    updated_at       TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_feedback_feed
    ON feedback(public_state, status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_feedback_device ON feedback(device_id, created_at DESC);

-- 附件只留随机文件名，真实路径不进 API；EXIF 在上传时已被重编码抹掉
CREATE TABLE IF NOT EXISTS feedback_image (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    feedback_id INTEGER NOT NULL,
    name        TEXT NOT NULL UNIQUE,
    mime        TEXT NOT NULL,
    bytes       INTEGER NOT NULL,
    width       INTEGER NOT NULL,
    height      INTEGER NOT NULL,
    sort_order  INTEGER NOT NULL DEFAULT 0,
    created_at  TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_feedback_image_feedback ON feedback_image(feedback_id);

-- 时间线：用户补充、开发者回复、状态变更（system）
CREATE TABLE IF NOT EXISTS feedback_message (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    feedback_id INTEGER NOT NULL,
    author      TEXT NOT NULL,
    body        TEXT NOT NULL,
    public      INTEGER NOT NULL DEFAULT 1,
    created_at  TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_feedback_message_feedback
    ON feedback_message(feedback_id, id);

-- 官方公告 / 帮助 / 常见问题：管理端发布，客户端只读
CREATE TABLE IF NOT EXISTS announcement (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    public_no    TEXT NOT NULL UNIQUE,
    kind         TEXT NOT NULL DEFAULT 'announcement',
    title        TEXT NOT NULL,
    body         TEXT NOT NULL,
    version      TEXT,
    url          TEXT,
    pinned       INTEGER NOT NULL DEFAULT 0,
    published    INTEGER NOT NULL DEFAULT 1,
    created_at   TEXT NOT NULL,
    updated_at   TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS meta (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
);
"""

DEFAULT_META = {
    "retention_days": "180",
    "retention_days_unresolved": "365",
    "seq": "10254",
}


def _connect() -> sqlite3.Connection:
    DB_PATH.parent.mkdir(parents=True, exist_ok=True)
    IMAGE_DIR.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(DB_PATH, timeout=15, isolation_level=None)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA journal_mode=WAL")
    conn.execute("PRAGMA synchronous=NORMAL")
    conn.execute("PRAGMA foreign_keys=ON")
    conn.execute("PRAGMA busy_timeout=15000")
    return conn


@contextmanager
def connect() -> Iterator[sqlite3.Connection]:
    conn = _connect()
    try:
        yield conn
    finally:
        conn.close()


@contextmanager
def transaction() -> Iterator[sqlite3.Connection]:
    conn = _connect()
    try:
        conn.execute("BEGIN IMMEDIATE")
        yield conn
        conn.execute("COMMIT")
    except Exception:
        try:
            conn.execute("ROLLBACK")
        except sqlite3.Error:
            pass
        raise
    finally:
        conn.close()


def init() -> None:
    IMAGE_DIR.mkdir(parents=True, exist_ok=True)
    DB_PATH.parent.mkdir(parents=True, exist_ok=True)
    with connect() as conn:
        conn.executescript(SCHEMA)
        for key, value in DEFAULT_META.items():
            conn.execute(
                "INSERT OR IGNORE INTO meta(key, value) VALUES(?, ?)", (key, value)
            )


def get_meta(conn: sqlite3.Connection, key: str) -> str | None:
    row = conn.execute("SELECT value FROM meta WHERE key = ?", (key,)).fetchone()
    return row["value"] if row else None


def set_meta(conn: sqlite3.Connection, key: str, value: str) -> None:
    conn.execute(
        "INSERT INTO meta(key, value) VALUES(?, ?) "
        "ON CONFLICT(key) DO UPDATE SET value = excluded.value",
        (key, value),
    )


def next_public_no(conn: sqlite3.Connection) -> str:
    """公开编号：单调递增的 F+5 位数字。可枚举但没有凭证读不到任何私密内容。"""
    current = int(get_meta(conn, "seq") or "10254") + 1
    set_meta(conn, "seq", str(current))
    return f"F{current}"
