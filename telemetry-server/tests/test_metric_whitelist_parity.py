"""双端诊断白名单一致性（#638 / P1-A）。

客户端 `DiagnosticsMetrics.MetricId` / `ErrorCode` 与服务端 `diagnostics.METRIC_IDS` /
`ERROR_CODES` 必须完全相同：客户端多发一个服务端不认识的 id，整批诊断会被 422 丢掉；
服务端留着客户端早已不发的 id，则说明口径没跟着收敛。这里直接读 Kotlin 源码比对，
任一侧单独改动都会在 CI 里红。
"""

from __future__ import annotations

import re
from pathlib import Path

import pytest

from app import diagnostics

REPO = Path(__file__).resolve().parents[2]
METRICS_KT = REPO / "app/src/main/java/me/rerere/rikkahub/utils/DiagnosticsMetrics.kt"


def _kotlin_enum_wires(source: str, enum_name: str, next_marker: str | None) -> list[str]:
    start = source.index(f"enum class {enum_name}(")
    end = source.index(next_marker, start) if next_marker else len(source)
    return re.findall(r'"([a-z0-9_]+)"', source[start:end])


@pytest.mark.skipif(not METRICS_KT.exists(), reason="只跑服务端的检出里没有 Android 源码")
def test_metric_ids_match_server_whitelist():
    source = METRICS_KT.read_text(encoding="utf-8")
    client = _kotlin_enum_wires(source, "MetricId", "enum class ErrorCode(")
    assert sorted(client) == sorted(diagnostics.METRIC_IDS)
    assert len(client) == len(set(client)), "客户端 MetricId 有重复 wire 值"


@pytest.mark.skipif(not METRICS_KT.exists(), reason="只跑服务端的检出里没有 Android 源码")
def test_error_codes_match_server_whitelist():
    source = METRICS_KT.read_text(encoding="utf-8")
    # ErrorCode 是文件里最后一个枚举块，取到文件末尾即可；注释与 JSON key 不会被
    # 这个正则匹配，因为它们不是 `XXX("wire"` 形式。
    start = source.index("enum class ErrorCode(")
    block = source[start:]
    client = re.findall(r'^\s+[A-Z0-9_]+\("([a-z0-9_]+)"', block, re.M)
    assert sorted(client) == sorted(diagnostics.ERROR_CODES)


@pytest.mark.skipif(not METRICS_KT.exists(), reason="只跑服务端的检出里没有 Android 源码")
def test_duration_metric_class_matches_client_latency_flag():
    """RM-821：`count`/`sum` 的上限按单位分成两类，分类必须跟客户端 `latency` 标志一致。

    客户端 `latency=true` 表示「值是毫秒样本」，服务端 `DURATION_METRIC_IDS` 是同一组；
    一旦某侧新增指标时忘了同步，上限就会用错口径（这正是真实设备被整批判 400 的原因）。
    """
    source = METRICS_KT.read_text(encoding="utf-8")
    start = source.index("enum class MetricId(")
    block = source[start : source.index("enum class ErrorCode(", start)]
    pairs = re.findall(r'\(\s*"([a-z0-9_]+)"\s*,\s*(true|false)\s*\)', block)
    assert pairs, "没解析到 MetricId 条目"
    client_duration = {wire for wire, latency in pairs if latency == "true"}
    assert client_duration == set(diagnostics.DURATION_METRIC_IDS)
    assert set(diagnostics.COUNTER_METRIC_IDS) == set(diagnostics.METRIC_IDS) - client_duration
