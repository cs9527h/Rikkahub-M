"""技术诊断（RM-638）的采集与聚合。

与 /v1/ping 的差别是隐私边界更硬：诊断批次**没有任何实例标识**，不存 IP、UA、
请求头、安装 ID，只留一个 UTC 接收时间与聚合后的窗口数据。表结构见 db.SCHEMA。

这里的校验是白名单式的：

- 任意层级 `extra="forbid"`，未知字段直接 400；
- 指标 id、错误码、abi 都是固定枚举，未知值整体拒绝；
- 没有自由文本字段；唯一接近文本的 `app_version` 有正则与长度上限；
- `count` / `sum` 的上限按**指标单位**分两类（耗时类是样本数/毫秒，计数类是一天的
  总量），两者共用一套毫秒口径会把正常设备载荷判 400（RM-821）；
- `null` 一律拒绝（strict 模式 + 无 Optional 字段）；
- 隐私字段名（install_id / device_id / ip / ua …）出现时不只是“未知字段”，
  而是单独的 rejection reason，方便在拒收计数里看出有人在试着上报标识。
"""

from __future__ import annotations

import json
import re
import sqlite3
from datetime import date, datetime, timedelta, timezone
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, ValidationError, field_validator, model_validator

SCHEMA_NAME = Literal["rm-diag-1"]

APP_VERSION = re.compile(r"^[0-9]+(\.[0-9]+){1,3}(-(alpha|beta|rc)[0-9]+)?$")
DAY = re.compile(r"^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
# 崩溃指纹由客户端对「类名.方法名」前 5 帧做 sha256 取前 8 字节；拿不到帧时写 none。
CRASH_FP = re.compile(r"^([0-9a-f]{16}|none)$")
CRASH_CODES = ("crash_java", "crash_native", "oom", "anr")

ABIS = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64", "unknown")

METRIC_IDS = (
    "startup_cold_ms",
    "startup_warm_ms",
    "startup_first_frame_ms",
    "frame_time_ms",
    "jank_count",
    "anr_count",
    "crash_count",
    "heap_java_kb",
    "heap_native_kb",
    "pss_kb",
    "bg_wakeup_count",
    "cpu_time_ms",
    "api_first_token_ms",
    "api_gen_speed_tps",
    "api_timeout_count",
    "api_error_count",
    "tokens_input",
    "tokens_output",
    "tokens_cache_read",
    "tokens_cache_write",
    "memory_recall_ms",
    "memory_recall_candidates",
    "memory_recall_injected_tokens",
    "memory_cache_hit",
    "memory_cache_miss",
    "chat_messages_bucket",
    "chat_page_load_ms",
    "markdown_render_ms",
    "image_decode_ms",
    "db_query_ms",
    "db_migration_ms",
    "backup_ms",
    "restore_ms",
    "tool_exec_success",
    "tool_exec_failure",
    "feature_use_count",
    "update_install_result",
)

ERROR_CODES = (
    "api_timeout",
    "api_rate_limited",
    "api_auth",
    "api_network",
    "api_server",
    "api_bad_response",
    "db_error",
    "db_migration_failed",
    "oom",
    "anr",
    "crash_java",
    "crash_native",
    "tool_error",
    "mcp_error",
    "skill_error",
    "backup_error",
    "restore_error",
    "update_download_error",
    "update_install_error",
    "unknown_classified",
)

# 耗时类指标（客户端 `MetricId.latency == true`）：`count` 是样本数，一天最多 86 400 个，
# 因此能沿用按「样本数」设计的 MAX_COUNT。其余指标（tokens_*、*_count、heap/pss KB、
# feature_use_count …）的 `count` 是总量，改用 MAX_COUNT_TOTAL。
DURATION_METRIC_IDS = frozenset(
    {
        "startup_cold_ms",
        "startup_warm_ms",
        "startup_first_frame_ms",
        "frame_time_ms",
        "api_first_token_ms",
        "memory_recall_ms",
        "chat_page_load_ms",
        "markdown_render_ms",
        "image_decode_ms",
        "db_query_ms",
        "db_migration_ms",
        "backup_ms",
        "restore_ms",
    }
)
COUNTER_METRIC_IDS = frozenset(METRIC_IDS) - DURATION_METRIC_IDS

# 这些字段名一出现就单独计数：不是“拼错的字段”，而是有人想把设备标识带上来。
PRIVACY_FIELD_NAMES = frozenset(
    {"install_id", "device_id", "deviceid", "ip", "ip_address", "ua", "user_agent", "idfa", "oaid", "android_id", "imei"}
)

MAX_BODY_BYTES = 32 * 1024
MAX_METRICS = 40
MAX_ERRORS = 20
MAX_DAY_MS = 86_400_000
# `count` / `sum` 的单位随指标而变，上限必须跟着单位走（RM-821）：
#
# - 耗时类（见 DURATION_METRIC_IDS）：`count` 是样本数，一天最多 86 400 个（1 秒 1 个），
#   `MAX_COUNT` 就是这条「样本数」上限；`sum` 是累积毫秒，允许超过一天（一天内累积
#   采样时长可以比窗口长，例如每 5 分钟一次的 PSS 采样累加）。
# - 计数/容量类（token 数、命中次数、KB 采样和）：`count` 本身是**总量**，
#   一天几千次请求 × 上万 prompt token 就会越过 10 万；旧口径按样本数设限，
#   真实设备载荷会被整批判 400（`字段 metrics.N.count 不合法`）。
#   这里单独给 `MAX_COUNT_TOTAL`，并为两类共用一个放得下「一天真实用量 + 长窗口重传」
#   的 `MAX_SUM`：1e9 毫秒 ≈ 11.5 天累积时长，也够 1e9 token。
MAX_COUNT = 100_000
MAX_COUNT_TOTAL = 10_000_000
MAX_SUM = 1_000_000_000
MAX_STRING = 40
MAX_VERSION = 20
MAX_WINDOW_SPAN_DAYS = 1
MAX_ROWS_PER_VERSION_DAY = 50_000


class Rejected(Exception):
    """校验失败；`reason` 进拒收计数，`detail` 只回给调用方，不含原值。"""

    def __init__(self, reason: str, detail: str = "") -> None:
        super().__init__(detail or reason)
        self.reason = reason
        self.detail = detail or reason


class MetricIn(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    id: str
    # 上限取两类的并集，具体到指标再加一道分类校验（见 _limits）：Field 只表达
    # 「任何指标都不可能超过」的天花板，分类上限放在 model_validator 里，
    # 这样耗时类仍然拒绝一天 10 万个样本这种不可能的值。
    count: int = Field(ge=1, le=MAX_COUNT_TOTAL)
    sum: int = Field(ge=0, le=MAX_SUM)
    p50: int = Field(ge=0, le=MAX_DAY_MS)
    p95: int = Field(ge=0, le=MAX_DAY_MS)
    max: int = Field(ge=0, le=MAX_DAY_MS)

    @field_validator("id")
    @classmethod
    def _whitelisted(cls, value: str) -> str:
        if value not in METRIC_IDS:
            raise ValueError("未知指标 id")
        return value

    @model_validator(mode="after")
    def _ordering(self) -> "MetricIn":
        if not (self.p50 <= self.p95 <= self.max):
            raise ValueError("分位数顺序必须 p50<=p95<=max")
        if self.p95 > self.sum:
            raise ValueError("p95 不能大于 sum")
        return self

    @model_validator(mode="after")
    def _limits(self) -> "MetricIn":
        """耗时类指标的 count 是样本数，一天不可能超过 86 400 个。"""
        if self.id in DURATION_METRIC_IDS and self.count > MAX_COUNT:
            raise ValueError("耗时类指标一天样本数超上限")
        return self


class ErrorIn(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    code: str
    # 错误码的 count 同样是「一天发生了多少次」，不是样本数：沿用同一条总量上限。
    count: int = Field(ge=1, le=MAX_COUNT_TOTAL)

    @field_validator("code")
    @classmethod
    def _whitelisted(cls, value: str) -> str:
        if value not in ERROR_CODES:
            raise ValueError("未知错误码")
        return value


class DiagnosticsIn(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    # 协议字段名是 `schema`，但 Pydantic 基类自带同名属性，这里用别名避开遮蔽警告；
    # populate_by_name=False，因此客户端只能写 `schema`，写 `schema_name` 会被当未知字段拒绝。
    schema_name: SCHEMA_NAME = Field(alias="schema")
    app_version: str = Field(min_length=3, max_length=MAX_VERSION)
    sdk_major: int = Field(ge=21, le=99)
    abi: Literal["arm64-v8a", "armeabi-v7a", "x86", "x86_64", "unknown"]
    device_tier: int = Field(ge=0, le=3)
    window_start: str = Field(min_length=10, max_length=10)
    window_end: str = Field(min_length=10, max_length=10)
    metrics: list[MetricIn] = Field(min_length=1, max_length=MAX_METRICS)
    errors: list[ErrorIn] = Field(default_factory=list, max_length=MAX_ERRORS)
    # 安全模式手动上传崩溃栈时附带：只收归一化指纹与固定分类，不收堆栈原文。
    # 2.1.0 客户端一直在发这两个字段，服务端缺字段导致整批 400（用户看到「上传失败：HTTP 400」）。
    crash: str | None = None
    crash_code: str | None = None

    @field_validator("crash")
    @classmethod
    def _crash_fp(cls, value: str | None) -> str | None:
        if value is None:
            return None
        if not CRASH_FP.match(value):
            raise ValueError("崩溃指纹必须是 16 位十六进制或 none")
        return value

    @field_validator("crash_code")
    @classmethod
    def _crash_code(cls, value: str | None) -> str | None:
        if value is None:
            return None
        if value not in CRASH_CODES:
            raise ValueError("未知崩溃分类")
        return value

    @field_validator("app_version")
    @classmethod
    def _version(cls, value: str) -> str:
        if not APP_VERSION.match(value):
            raise ValueError("app_version 格式不符")
        return value

    @field_validator("window_start", "window_end")
    @classmethod
    def _day(cls, value: str) -> str:
        if not DAY.match(value):
            raise ValueError("窗口必须是 YYYY-MM-DD")
        try:
            date.fromisoformat(value)
        except ValueError as exc:  # 2026-02-31 这类格式对但不存在的日期
            raise ValueError("窗口日期不存在") from exc
        return value

    @model_validator(mode="after")
    def _window(self) -> "DiagnosticsIn":
        start = date.fromisoformat(self.window_start)
        end = date.fromisoformat(self.window_end)
        if start > end:
            raise ValueError("window_start 不能晚于 window_end")
        if (end - start).days > MAX_WINDOW_SPAN_DAYS:
            raise ValueError("窗口跨度最多 1 天")
        if end > datetime.now(timezone.utc).date() + timedelta(days=1):
            raise ValueError("不接受未来窗口")
        return self


def _scan_keys(node: object, depth: int = 0) -> str | None:
    """递归找隐私字段名与非法嵌套；返回 reason。只扫 key，不看 value。"""
    if depth > 4:
        return "too_deep"
    if isinstance(node, dict):
        for key, value in node.items():
            if str(key).lower() in PRIVACY_FIELD_NAMES:
                return "privacy_field"
            found = _scan_keys(value, depth + 1)
            if found:
                return found
        return None
    if isinstance(node, list):
        for item in node:
            found = _scan_keys(item, depth + 1)
            if found:
                return found
    return None


def parse_payload(body: bytes) -> DiagnosticsIn:
    """从原始字节校验到模型；所有失败都收敛成 [Rejected]，不把异常原文回给客户端。"""
    if len(body) > MAX_BODY_BYTES:
        raise Rejected("too_large", "请求体超过 32KB")
    try:
        raw = json.loads(body)
    except (json.JSONDecodeError, UnicodeDecodeError) as exc:
        raise Rejected("bad_json", "请求体不是合法 JSON") from exc
    if not isinstance(raw, dict):
        raise Rejected("bad_json", "顶层必须是对象")

    blocked = _scan_keys(raw)
    if blocked:
        raise Rejected(blocked, "请求包含不允许的字段或层级")

    try:
        payload = DiagnosticsIn.model_validate(raw)
    except ValidationError as exc:
        first = exc.errors()[0]
        field = ".".join(str(part) for part in first.get("loc", ()))
        reason = "schema" if first.get("type") in {"literal_error", "missing"} else "invalid_value"
        raise Rejected(reason, f"字段 {field or '?'} 不合法") from exc

    return payload


# ---------------------------------------------------------------------------
# 存储
# ---------------------------------------------------------------------------


def record_batch(
    connection: sqlite3.Connection,
    payload: DiagnosticsIn,
    *,
    received_at: str | None = None,
    daily_cap: int = MAX_ROWS_PER_VERSION_DAY,
) -> bool:
    """写一行诊断批次。返回 False 表示该版本当天已到上限，被丢弃。"""
    day = payload.window_end
    rows = connection.execute(
        "SELECT COUNT(*) AS n FROM diagnostics_batches WHERE app_version = ? AND day = ?",
        (payload.app_version, day),
    ).fetchone()["n"]
    if rows >= daily_cap:
        return False
    stamp = received_at or datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    connection.execute(
        """
        INSERT INTO diagnostics_batches
            (received_at, day, app_version, sdk_major, abi, device_tier,
             window_start, window_end, metrics, errors, crash, crash_code)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        (
            stamp,
            day,
            payload.app_version,
            payload.sdk_major,
            payload.abi,
            payload.device_tier,
            payload.window_start,
            payload.window_end,
            json.dumps([m.model_dump() for m in payload.metrics], ensure_ascii=False, separators=(",", ":")),
            json.dumps([e.model_dump() for e in payload.errors], ensure_ascii=False, separators=(",", ":")),
            payload.crash,
            payload.crash_code,
        ),
    )
    return True


def purge_older_than(connection: sqlite3.Connection, days: int = 30, dry_run: bool = False) -> int:
    """删掉窗口结束日早于 `days` 天前的诊断批次。返回（将要）删除的行数。"""
    cutoff = (datetime.now(timezone.utc).date() - timedelta(days=days)).isoformat()
    count = connection.execute(
        "SELECT COUNT(*) AS n FROM diagnostics_batches WHERE day < ?", (cutoff,)
    ).fetchone()["n"]
    if count and not dry_run:
        connection.execute("DELETE FROM diagnostics_batches WHERE day < ?", (cutoff,))
    return count


def crash_ranking(
    connection: sqlite3.Connection, start: str, end: str, limit: int = 50
) -> list[dict[str, object]]:
    """按崩溃指纹聚合：只给指纹、分类与批次计数，不含任何设备或用户信息。"""
    rows = connection.execute(
        """
        SELECT crash AS fingerprint, crash_code, COUNT(*) AS batches
        FROM diagnostics_batches
        WHERE day BETWEEN ? AND ? AND crash IS NOT NULL
        GROUP BY crash, crash_code
        ORDER BY batches DESC, fingerprint ASC
        LIMIT ?
        """,
        (start, end, max(1, min(limit, 200))),
    ).fetchall()
    return [dict(row) for row in rows]


def count_batches(connection: sqlite3.Connection) -> int:
    return connection.execute("SELECT COUNT(*) AS n FROM diagnostics_batches").fetchone()["n"]


def bump_rejection(connection: sqlite3.Connection, reason: str) -> None:
    key = f"diag_reject:{reason}"
    row = connection.execute("SELECT value FROM meta WHERE key = ?", (key,)).fetchone()
    value = (int(row["value"]) if row else 0) + 1
    connection.execute(
        "INSERT INTO meta (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
        (key, str(value)),
    )


def rejection_counts(connection: sqlite3.Connection) -> dict[str, int]:
    rows = connection.execute(
        "SELECT key, value FROM meta WHERE key LIKE 'diag_reject:%' ORDER BY key"
    ).fetchall()
    return {row["key"].split(":", 1)[1]: int(row["value"]) for row in rows}


# ---------------------------------------------------------------------------
# 聚合
# ---------------------------------------------------------------------------

SUPPRESS_BELOW_BATCHES = 5
KEY_METRICS = (
    "startup_cold_ms",
    "frame_time_ms",
    "api_first_token_ms",
    "memory_recall_ms",
    "db_query_ms",
)

METHOD = (
    "分位数是近似值：每批上报自带 p50/p95 与该批样本数 count，聚合时把每批的 p50（或 p95）"
    "当作该批中位（或 95 分位）代表值，按 count 加权后取加权中位数/加权 95 分位。"
    "该口径在批内分布未知时有误差，只用来看趋势与版本对比，不能当作精确分位数。"
)


def _weighted_percentile(pairs: list[tuple[int, int]], fraction: float) -> int | None:
    """pairs = (value, weight)；返回按权重累计到 fraction 时的 value。"""
    if not pairs:
        return None
    total = sum(weight for _, weight in pairs)
    if total <= 0:
        return None
    pairs = sorted(pairs, key=lambda item: item[0])
    target = total * fraction
    seen = 0
    for value, weight in pairs:
        seen += weight
        if seen >= target:
            return value
    return pairs[-1][0]


def _mean_batches(pairs: list[tuple[int, int]]) -> int | None:
    if not pairs:
        return None
    total = sum(weight for _, weight in pairs)
    if total <= 0:
        return None
    return round(sum(value * weight for value, weight in pairs) / total)


def _change(current: int | None, baseline: int | None) -> float | None:
    if current is None or baseline in (None, 0):
        return None
    return round((current - baseline) * 100.0 / baseline, 2)


def _distribution(rows: list[sqlite3.Row], key: str) -> tuple[dict[str, int], int]:
    """按批次数统计分布；批次数 < SUPPRESS_BELOW_BATCHES 的桶丢弃并计数。"""
    counts: dict[str, int] = {}
    for row in rows:
        k = str(row[key])
        counts[k] = counts.get(k, 0) + 1
    kept = {k: v for k, v in sorted(counts.items()) if v >= SUPPRESS_BELOW_BATCHES}
    suppressed = len(counts) - len(kept)
    return kept, suppressed


def _metric_block(rows: list[sqlite3.Row], metric_id: str) -> dict[str, object] | None:
    p50_pairs: list[tuple[int, int]] = []
    p95_pairs: list[tuple[int, int]] = []
    total_count = 0
    max_value = 0
    batches = 0
    sums: list[tuple[int, int]] = []
    for row in rows:
        for metric in json.loads(row["metrics"]):
            if metric["id"] != metric_id:
                continue
            batches += 1
            total_count += metric["count"]
            max_value = max(max_value, metric["max"])
            p50_pairs.append((metric["p50"], metric["count"]))
            p95_pairs.append((metric["p95"], metric["count"]))
            sums.append((metric["sum"], metric["count"]))
    if batches == 0:
        return None
    return {
        "count": total_count,
        "p50": _weighted_percentile(p50_pairs, 0.50),
        "p95": _weighted_percentile(p95_pairs, 0.95),
        "max": max_value,
        "batches": batches,
        "count_per_batch": round(total_count / batches, 2),
        "suppressed": batches < SUPPRESS_BELOW_BATCHES,
    }


def build_report(
    connection: sqlite3.Connection,
    *,
    start: str,
    end: str,
    version: str | None = None,
    baseline: str | None = None,
) -> dict[str, object]:
    """聚合视图。只返回分组统计，任何逐行/逐设备信息都不出这个函数。"""
    sql = "SELECT * FROM diagnostics_batches WHERE day BETWEEN ? AND ?"
    params: list[object] = [start, end]
    if version:
        sql += " AND app_version = ?"
        params.append(version)
    rows = connection.execute(sql, params).fetchall()

    suppressed = 0
    versions: list[dict[str, object]] = []
    for ver in sorted({row["app_version"] for row in rows}):
        subset = [row for row in rows if row["app_version"] == ver]
        if len(subset) < SUPPRESS_BELOW_BATCHES:
            suppressed += 1
            continue
        tier, s1 = _distribution(subset, "device_tier")
        sdk, s2 = _distribution(subset, "sdk_major")
        abi, s3 = _distribution(subset, "abi")
        suppressed += s1 + s2 + s3
        first = min(row["window_start"] for row in subset)
        last = max(row["window_end"] for row in subset)
        versions.append(
            {
                "version": ver,
                "samples": len(subset),
                "first_window": first,
                "last_window": last,
                "device_tier": tier,
                "sdk": sdk,
                "abi": abi,
            }
        )

    metrics: dict[str, dict[str, object]] = {}
    suppressed_metrics = 0
    for metric_id in METRIC_IDS:
        block = _metric_block(rows, metric_id)
        if block is None:
            continue
        if block["suppressed"]:
            suppressed_metrics += 1
            continue
        block.pop("suppressed", None)
        metrics[metric_id] = block

    error_counts: dict[str, int] = {}
    error_versions: dict[str, set[str]] = {}
    for row in rows:
        for err in json.loads(row["errors"]):
            error_counts[err["code"]] = error_counts.get(err["code"], 0) + err["count"]
            error_versions.setdefault(err["code"], set()).add(row["app_version"])
    errors = [
        {"code": code, "count": count, "versions": len(error_versions[code])}
        for code, count in sorted(error_counts.items(), key=lambda item: (-item[1], item[0]))
    ]

    comparison = None
    if version and baseline:
        comparison = _compare(connection, start, end, version=version, baseline=baseline)

    return {
        "range": {"from": start, "to": end},
        "samples": len(rows),
        "versions": versions,
        "metrics": metrics,
        "errors": errors,
        "comparison": comparison,
        "suppressed_groups": suppressed + suppressed_metrics,
        "suppress_threshold_batches": SUPPRESS_BELOW_BATCHES,
        "rejections": rejection_counts(connection),
        "method": METHOD,
        "privacy": "仅聚合值：不含 IP、UA、请求头、安装 ID，也不返回任何逐行记录",
    }


def _compare(
    connection: sqlite3.Connection,
    start: str,
    end: str,
    *,
    version: str,
    baseline: str,
) -> dict[str, object] | None:
    def collect(ver: str) -> list[sqlite3.Row]:
        return connection.execute(
            "SELECT * FROM diagnostics_batches WHERE day BETWEEN ? AND ? AND app_version = ?",
            (start, end, ver),
        ).fetchall()

    current_rows = collect(version)
    baseline_rows = collect(baseline)
    if len(current_rows) < SUPPRESS_BELOW_BATCHES or len(baseline_rows) < SUPPRESS_BELOW_BATCHES:
        return {"suppressed": True, "reason": "对比双方样本批数不足"}

    out: dict[str, object] = {"version": version, "baseline": baseline, "metrics": {}}
    for metric_id in KEY_METRICS:
        cur = _metric_block(current_rows, metric_id)
        base = _metric_block(baseline_rows, metric_id)
        if cur is None or base is None:
            continue
        out["metrics"][metric_id] = {
            "p50": cur["p50"],
            "p50_baseline": base["p50"],
            "p50_change_pct": _change(cur["p50"], base["p50"]),
            "p95": cur["p95"],
            "p95_baseline": base["p95"],
            "p95_change_pct": _change(cur["p95"], base["p95"]),
        }
    return out
