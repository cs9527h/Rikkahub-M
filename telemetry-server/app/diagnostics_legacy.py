"""旧诊断体（客户端 2.0.0 仍在用）的兼容入口。

`rm-diag-1` 上线后，`Diagnostics.buildPayload` 这份旧 JSON 还会继续发到同一个
`POST /v1/diagnostics`。旧体和新体的隐私等级不同：旧体带 `install_id`、厂商/机型、
屏幕参数，还可能在安全模式手动上传时带 15k 字符的崩溃栈原文。

处理原则：

- **照单全收，不让旧客户端 500**：字段缺失、类型偏差都按“可缺省/置空”处理，
  只有 JSON 坏掉或超过体积上限才 400/413；
- **单独存放**：旧体只进 `diagnostics_legacy_batches`，不进 `diagnostics_batches`，
  也不参与任何聚合报表（两套口径混在一起会让普查数字失去意义）；
- **不落原文**：崩溃栈只记 sha256 与字符数，不存栈内容——新协议同样禁止异常原文，
  旧通道没必要为一个已停更客户端开这个口子；
- 安装 ID 与机型是旧协议自带字段，按明确要求原样存放，但**不出现在任何报表**。
"""

from __future__ import annotations

import hashlib
import json
import sqlite3
from datetime import datetime, timedelta, timezone
from typing import Any

from pydantic import BaseModel, ConfigDict, ValidationError

MAX_LEGACY_BODY_BYTES = 32 * 1024
MAX_CRASH_CHARS = 15_000


class LegacyBodyRejected(Exception):
    def __init__(self, reason: str, detail: str = "") -> None:
        super().__init__(detail or reason)
        self.reason = reason
        self.detail = detail or reason


class _Device(BaseModel):
    model_config = ConfigDict(extra="ignore")

    manufacturer: str | None = None
    model: str | None = None
    sdk: int | None = None
    abi: str | None = None
    cores: int | None = None
    low_ram: bool | None = None
    screen_w: int | None = None
    screen_h: int | None = None
    density_dpi: int | None = None
    refresh_hz: int | None = None


class LegacyPayload(BaseModel):
    """宽松模型：宽容旧客户端的字段缺失，未知字段直接丢弃（绝不落原文）。"""

    model_config = ConfigDict(extra="ignore")

    install_id: str | None = None
    app_version: str | None = None
    version_code: int | None = None
    captured_at: int | None = None
    crash: str | None = None


def _clip(value: Any, limit: int) -> Any:
    if isinstance(value, str):
        return value[:limit]
    return value


def _pack(obj: Any, limit_keys: int = 24) -> str:
    """只序列化一层字典，键与值都截断，避免旧客户端的异常嵌套把库撑爆。"""
    if not isinstance(obj, dict):
        return "{}"
    small = {
        str(key)[:32]: _clip(value, 64) if not isinstance(value, (int, float, bool)) else value
        for key, value in list(obj.items())[:limit_keys]
    }
    return json.dumps(small, ensure_ascii=False, default=str)[:2048]


def parse_legacy(raw: dict) -> dict[str, Any]:
    """把旧体收敛成可落库的扁平结构；结构不合法时抛出 [LegacyBodyRejected]。"""
    try:
        base = LegacyPayload.model_validate(raw)
    except ValidationError as exc:
        raise LegacyBodyRejected("legacy_invalid", "旧诊断体结构不合法") from exc

    device_raw = raw.get("device")
    device = device_raw if isinstance(device_raw, dict) else {}
    try:
        device_model = _Device.model_validate(device)
    except ValidationError:
        device_model = _Device()

    memory = raw.get("memory")
    storage = raw.get("storage")
    startup = raw.get("startup")
    runtime = raw.get("runtime")

    crash = base.crash if isinstance(base.crash, str) else None
    crash_chars = min(len(crash), MAX_CRASH_CHARS) if crash else 0
    crash_sha = hashlib.sha256(crash.encode("utf-8")).hexdigest() if crash else None

    return {
        "install_id": _clip(base.install_id, 64),
        "app_version": _clip(base.app_version, 32),
        "version_code": base.version_code if isinstance(base.version_code, int) else None,
        "captured_at": base.captured_at if isinstance(base.captured_at, int) else None,
        "device_model": _clip(
            " ".join(part for part in [device_model.manufacturer, device_model.model] if part), 64
        )
        or None,
        "sdk_major": device_model.sdk,
        "abi": _clip(device_model.abi, 32),
        "device_json": _pack(device),
        "memory_json": _pack(memory),
        "storage_json": _pack(storage),
        "startup_json": _pack(startup),
        "runtime_json": _pack(runtime),
        "crash_sha256": crash_sha,
        "crash_chars": crash_chars,
    }


def record_legacy(
    connection: sqlite3.Connection, parsed: dict[str, Any], *, received_at: str | None = None
) -> int:
    stamp = received_at or datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    day = datetime.now(timezone.utc).date().isoformat()
    cursor = connection.execute(
        """
        INSERT INTO diagnostics_legacy_batches
            (received_at, day, install_id, app_version, version_code, captured_at,
             device_model, sdk_major, abi, device_json, memory_json, storage_json,
             startup_json, runtime_json, crash_sha256, crash_chars)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        (
            stamp,
            day,
            parsed["install_id"],
            parsed["app_version"],
            parsed["version_code"],
            parsed["captured_at"],
            parsed["device_model"],
            parsed["sdk_major"],
            parsed["abi"],
            parsed["device_json"],
            parsed["memory_json"],
            parsed["storage_json"],
            parsed["startup_json"],
            parsed["runtime_json"],
            parsed["crash_sha256"],
            parsed["crash_chars"],
        ),
    )
    return int(cursor.lastrowid or 0)


def count_legacy(connection: sqlite3.Connection) -> int:
    return connection.execute(
        "SELECT COUNT(*) AS n FROM diagnostics_legacy_batches"
    ).fetchone()["n"]


def purge_older_than(connection: sqlite3.Connection, days: int = 30, dry_run: bool = False) -> int:
    cutoff = (datetime.now(timezone.utc).date() - timedelta(days=days)).isoformat()
    count = connection.execute(
        "SELECT COUNT(*) AS n FROM diagnostics_legacy_batches WHERE day < ?", (cutoff,)
    ).fetchone()["n"]
    if count and not dry_run:
        connection.execute("DELETE FROM diagnostics_legacy_batches WHERE day < ?", (cutoff,))
    return count
