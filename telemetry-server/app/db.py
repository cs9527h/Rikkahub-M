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
-- 正式发布登记表。统计只接受"这里登记过"的版本，避免开发/候选/CI 构建把安装量刷高。
-- 版本一旦登记就不删：老客户端继续正常统计。
CREATE TABLE IF NOT EXISTS released_versions (
    version     TEXT PRIMARY KEY,
    released_at TEXT NOT NULL
);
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
    updated_at  TEXT NOT NULL,
    -- 进入已解决的时间：180 天保留期从这里起算，回复/访问都不改它
    resolved_at TEXT,
    -- 后台恢复后重新起算的保留期起点；优先级高于 resolved_at
    retention_started_at TEXT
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
CREATE TABLE IF NOT EXISTS feedback_archive (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    public_id   TEXT NOT NULL UNIQUE,
    payload     TEXT NOT NULL,
    reason      TEXT NOT NULL DEFAULT 'retention',
    created_at  TEXT NOT NULL,
    archived_at TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_feedback_archive_created ON feedback_archive(created_at);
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
            # 迁移必须跟着建表一起跑：测试与容器冷启动都可能只有 connect() 没有 init_db()。
            _migrate_feedback(connection)
            _migrate_diagnostics(connection)
            _migrate_installs(connection)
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
        _migrate_installs(connection)


# 线上库是 CREATE TABLE IF NOT EXISTS 建出来的，加列必须单独补，不能指望建表语句。
# (列名, 列类型)：只在缺失时 ADD COLUMN，已有数据保持不动，默认值让旧行可读。
_FEEDBACK_COLUMNS = (
    ("title", "TEXT"),
    ("pinned", "INTEGER NOT NULL DEFAULT 0"),
    ("resolved_at", "TEXT"),
    ("retention_started_at", "TEXT"),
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


# 安装表后来加了"排除原因"与"首见时间戳"：前者用于隔离有证据的测试数据（只标记不删），
# 后者让今后的审计能精确到秒，而不是只有 UTC 日期。
_INSTALLS_COLUMNS = (
    ("excluded_reason", "TEXT"),
    ("first_seen_at", "TEXT"),
)


def _migrate_installs(connection: sqlite3.Connection) -> None:
    existing = {
        row["name"] for row in connection.execute("PRAGMA table_info(installs)").fetchall()
    }
    for name, ddl in _INSTALLS_COLUMNS:
        if name not in existing:
            connection.execute(f"ALTER TABLE installs ADD COLUMN {name} {ddl}")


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
        INSERT INTO installs (install_id, delete_token_hash, first_seen, last_seen, app_version, sdk_major, first_seen_at)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT(install_id) DO UPDATE SET
            last_seen = excluded.last_seen,
            app_version = excluded.app_version,
            sdk_major = excluded.sdk_major
        """,
        (install_id, token_hash, day, day, app_version, sdk_major, _now_iso()),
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


def _now_iso() -> str:
    from datetime import datetime, timezone

    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def register_release(connection: sqlite3.Connection, version: str, released_at: str) -> bool:
    """登记一个正式发布版本。重复登记返回 False，已登记的发布时间不会被旧值覆盖。"""
    existing = connection.execute(
        "SELECT 1 FROM released_versions WHERE version = ?", (version,)
    ).fetchone()
    if existing:
        return False
    connection.execute(
        "INSERT INTO released_versions (version, released_at) VALUES (?, ?)",
        (version, released_at),
    )
    return True


def released_versions(connection: sqlite3.Connection) -> list[dict[str, str]]:
    rows = connection.execute(
        "SELECT version, released_at FROM released_versions ORDER BY released_at"
    ).fetchall()
    return [{"version": row["version"], "released_at": row["released_at"]} for row in rows]


def is_released_version(connection: sqlite3.Connection, version: str) -> bool:
    """只有登记过的版本才允许写统计。未登记 = 开发/候选/CI 构建，静默丢弃。"""
    return connection.execute(
        "SELECT 1 FROM released_versions WHERE version = ?", (version,)
    ).fetchone() is not None


def bump_unreleased(
    connection: sqlite3.Connection, version: str, day: str, channel: str = "ping"
) -> None:
    """记一笔被丢弃的未发布版本上报，只用于观测，不落任何实例信息。

    channel 只是"这条上报从哪个端点来的"，用来区分 ping 与 diagnostics 的量级。
    """
    key = f"unreleased_{channel}:{day}"
    current = get_meta(connection, key, "0")
    try:
        value = int(current)
    except ValueError:
        value = 0
    set_meta(connection, key, str(value + 1))
    _ = version  # 版本只用于日志语义，不落库，避免变成设备画像


def bump_unreleased_ping(connection: sqlite3.Connection, version: str, day: str) -> None:
    """向后兼容的旧名字。"""
    bump_unreleased(connection, version, day, "ping")


def quarantine_pre_release(connection: sqlite3.Connection) -> int:
    """把"首见日期早于该版本发布时间"的安装标记为 pre_release_build。

    只改 excluded_reason，不删行、不动 active_days，可随时取消。这是唯一
    不需要猜测的判据：版本发布前不可能有真实用户装到这个版本。
    """
    rows = connection.execute(
        "SELECT version, released_at FROM released_versions"
    ).fetchall()
    marked = 0
    for row in rows:
        released_day = row["released_at"][:10]
        cursor = connection.execute(
            """UPDATE installs SET excluded_reason = 'pre_release_build'
               WHERE app_version = ? AND first_seen < ? AND excluded_reason IS NULL""",
            (row["version"], released_day),
        )
        marked += cursor.rowcount or 0
    return marked


def quarantine_release_day_emulator(connection: sqlite3.Connection, version: str) -> int:
    """标记"发布当天、API 35、只活跃过一天"的安装为 release_day_emulator_suspected。

    适用前提写在审计文档里：该版本正式发布前，仓库 CI 的仪器测试与候选构建全是
    API 35 模拟器，且每个模拟器只活跃一天。它仍是"可疑"而不是"确证"，所以只标记、
    不删除，后台可按原因过滤查看与回滚。
    """
    row = connection.execute(
        "SELECT released_at FROM released_versions WHERE version = ?", (version,)
    ).fetchone()
    if row is None:
        return 0
    day = row["released_at"][:10]
    cursor = connection.execute(
        """UPDATE installs SET excluded_reason = 'release_day_emulator_suspected'
           WHERE app_version = ? AND first_seen = ? AND sdk_major = 35
             AND excluded_reason IS NULL
             AND install_id IN (SELECT install_id FROM active_days GROUP BY install_id HAVING COUNT(*) = 1)""",
        (version, day),
    )
    return cursor.rowcount or 0


def clear_quarantine(connection: sqlite3.Connection, reason: str) -> int:
    cursor = connection.execute(
        "UPDATE installs SET excluded_reason = NULL WHERE excluded_reason = ?", (reason,)
    )
    return cursor.rowcount or 0



def quarantine_synthetic_batches(connection: sqlite3.Connection, min_batch: int = 3) -> int:
    """隔离同一版本、同一天、同一 API 级别成批出现的单日安装。

    CI 的版本矩阵/覆盖升级会在模拟器里批量装旧包，每台只活一天；这类记录
    会把版本分布和安装量整体带偏。只标记 excluded_reason，不删除行，可回滚。
    """
    min_batch = max(3, min(int(min_batch), 100))
    groups = connection.execute(
        """SELECT app_version, first_seen, sdk_major, COUNT(*) AS n
           FROM installs i
           WHERE excluded_reason IS NULL
             AND (SELECT COUNT(*) FROM active_days a WHERE a.install_id = i.install_id) = 1
           GROUP BY app_version, first_seen, sdk_major
           HAVING COUNT(*) >= ?""",
        (min_batch,),
    ).fetchall()
    marked = 0
    for group in groups:
        cursor = connection.execute(
            """UPDATE installs SET excluded_reason = 'synthetic_batch_suspected'
               WHERE app_version = ? AND first_seen = ? AND sdk_major = ?
                 AND excluded_reason IS NULL
                 AND install_id IN (
                   SELECT install_id FROM active_days GROUP BY install_id HAVING COUNT(*) = 1
                 )""",
            (group["app_version"], group["first_seen"], group["sdk_major"]),
        )
        marked += cursor.rowcount or 0
    return marked

def data_quality(connection: sqlite3.Connection) -> dict[str, object]:
    """统计质量面板：多少被隔离、多少是 API 35、多少未发布版本被丢。"""
    excluded = {
        row["k"]: row["n"]
        for row in connection.execute(
            """SELECT COALESCE(excluded_reason, 'counted') AS k, COUNT(*) AS n
               FROM installs GROUP BY 1"""
        ).fetchall()
    }
    api35 = connection.execute(
        "SELECT COUNT(*) AS n FROM installs WHERE excluded_reason IS NULL AND sdk_major = 35"
    ).fetchone()["n"]
    counted = connection.execute(
        "SELECT COUNT(*) AS n FROM installs WHERE excluded_reason IS NULL"
    ).fetchone()["n"]
    return {
        "installs_counted": counted,
        "installs_raw": connection.execute("SELECT COUNT(*) AS n FROM installs").fetchone()["n"],
        "excluded": excluded,
        "api35_share": round(api35 / counted, 4) if counted else 0.0,
        "released_versions": len(released_versions(connection)),
    }


def count_installs(connection: sqlite3.Connection) -> int:
    return connection.execute(
        "SELECT COUNT(*) AS n FROM installs WHERE excluded_reason IS NULL"
    ).fetchone()["n"]


def new_installs_since(connection: sqlite3.Connection, since: str) -> int:
    return connection.execute(
        "SELECT COUNT(*) AS n FROM installs WHERE first_seen >= ? AND excluded_reason IS NULL",
        (since,),
    ).fetchone()["n"]


def active_on(connection: sqlite3.Connection, day: str) -> int:
    return connection.execute(
        """SELECT COUNT(DISTINCT a.install_id) AS n FROM active_days a
           JOIN installs i ON i.install_id = a.install_id
           WHERE a.day = ? AND i.excluded_reason IS NULL""",
        (day,),
    ).fetchone()["n"]


def active_between(connection: sqlite3.Connection, start: str, end: str) -> int:
    return connection.execute(
        """SELECT COUNT(DISTINCT a.install_id) AS n FROM active_days a
           JOIN installs i ON i.install_id = a.install_id
           WHERE a.day BETWEEN ? AND ? AND i.excluded_reason IS NULL""",
        (start, end),
    ).fetchone()["n"]


def version_distribution(
    connection: sqlite3.Connection, since: str, ensure_versions: list[str] | None = None
) -> dict[str, int]:
    """按最近活跃版本统计安装数。

    ensure_versions 里的版本即使 0 台也返回：刚发布的版本必须在看板上可见，
    否则用户会以为「版本分布没更新」。只补登记过的正式版本，不补乱码。
    """
    rows = connection.execute(
        """SELECT app_version AS k, COUNT(*) AS n FROM installs
           WHERE last_seen >= ? AND excluded_reason IS NULL
           GROUP BY app_version ORDER BY n DESC""",
        (since,),
    ).fetchall()
    counts = {row["k"]: row["n"] for row in rows}
    for version in ensure_versions or []:
        counts.setdefault(version, 0)

    def key(value: str):
        return tuple(int(part) if part.isdigit() else -1 for part in value.split("."))

    return {version: counts[version] for version in sorted(counts, key=key)}


def sdk_distribution(connection: sqlite3.Connection, since: str) -> dict[str, int]:
    rows = connection.execute(
        """SELECT CAST(sdk_major AS TEXT) AS k, COUNT(*) AS n FROM installs
           WHERE last_seen >= ? AND excluded_reason IS NULL
           GROUP BY sdk_major ORDER BY sdk_major""",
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
