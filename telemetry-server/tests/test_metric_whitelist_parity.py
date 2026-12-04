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
