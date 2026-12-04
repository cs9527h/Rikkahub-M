"""RM-638 技术诊断服务端的契约测试。

覆盖：正常入库、各层级未知字段、白名单枚举、自由文本与超长、p50/p95 顺序、
32KB 上限、限流、schema 版本不匹配、30 天保留期、聚合口径手算对照、
稀有组合抑制、管理员鉴权、报告不含实例标识。
"""

from __future__ import annotations

import importlib.util
import json
from datetime import datetime, timedelta, timezone
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app import cleanup, db, diagnostics
from app.main import create_app


DAY_ONE = {
    "schema": "rm-diag-1",
    "app_version": "2.1.0",
    "sdk_major": 33,
    "abi": "arm64-v8a",
    "device_tier": 2,
    "window_start": "2026-12-04",
    "window_end": "2026-12-04",
    "metrics": [{"id": "startup_cold_ms", "count": 3, "sum": 1234, "p50": 420, "p95": 610, "max": 650}],
    "errors": [{"code": "api_timeout", "count": 2}],
}


def payload(**overrides) -> dict:
    body = json.loads(json.dumps(DAY_ONE))
    for key, value in overrides.items():
        body[key] = value
    return body


@pytest.fixture()
def client(tmp_path, monkeypatch):
    db_file = tmp_path / "telemetry.db"
    monkeypatch.setenv("TELEMETRY_DB", str(db_file))
    monkeypatch.setenv("TELEMETRY_ADMIN_TOKEN", "test-admin-token")
    monkeypatch.setenv("TELEMETRY_RATE_LIMIT", "100")
    monkeypatch.setenv("TELEMETRY_DIAG_RATE_LIMIT", "1000")
    with TestClient(create_app()) as test_client:
        yield test_client


def _rows() -> list:
    with db.connect() as connection:
        return connection.execute("SELECT * FROM diagnostics_batches ORDER BY id").fetchall()


def test_accepts_valid_batch_and_stores_no_identity(client):
    response = client.post("/v1/diagnostics", json=payload())
    assert response.status_code == 204

    rows = _rows()
    assert len(rows) == 1
    row = rows[0]
    assert row["app_version"] == "2.1.0"
    assert row["abi"] == "arm64-v8a"
    assert row["device_tier"] == 2
    # 表里只有窗口数据：没有任何实例标识、地址、UA 列
    columns = set(row.keys())
    assert not columns & {"install_id", "device_id", "ip", "ua", "user_agent"}


def test_rejects_unknown_field(client):
    response = client.post("/v1/diagnostics", json=payload(surprise="x"))
    assert response.status_code == 400
    assert _rows() == []


def test_rejects_unknown_metric_id(client):
    bad = payload(metrics=[{"id": "cpu_usage_pct", "count": 1, "sum": 1, "p50": 1, "p95": 1, "max": 1}])
    assert client.post("/v1/diagnostics", json=bad).status_code == 400
    assert _rows() == []


def test_rejects_unknown_error_code(client):
    bad = payload(errors=[{"code": "java.lang.NullPointerException", "count": 1}])
    assert client.post("/v1/diagnostics", json=bad).status_code == 400


def test_rejects_privacy_field_explicitly(client, tmp_path):
    bad = payload(install_id="3f2a9c1e-0000-4000-8000-000000000000")
    assert client.post("/v1/diagnostics", json=bad).status_code == 400
    with db.connect() as connection:
        counters = diagnostics.rejection_counts(connection)
    assert counters.get("privacy_field") == 1


def test_rejects_long_string_and_free_text(client):
    long_version = "2.1.0-" + "x" * 30
    assert client.post("/v1/diagnostics", json=payload(app_version=long_version)).status_code == 400
    assert client.post("/v1/diagnostics", json=payload(app_version="2.1.0 内测版")).status_code == 400


def test_rejects_bad_enum_and_tier_and_schema(client):
    assert client.post("/v1/diagnostics", json=payload(abi="riscv64")).status_code == 400
    assert client.post("/v1/diagnostics", json=payload(device_tier=5)).status_code == 400
    assert client.post("/v1/diagnostics", json=payload(schema="rm-diag-2")).status_code == 400


def test_rejects_quantile_ordering(client):
    bad = payload(metrics=[{"id": "startup_cold_ms", "count": 3, "sum": 900, "p50": 620, "p95": 610, "max": 650}])
    assert client.post("/v1/diagnostics", json=bad).status_code == 400


def test_rejects_null_and_nested_objects(client):
    bad = payload(errors=[{"code": "api_timeout", "count": None}])
    assert client.post("/v1/diagnostics", json=bad).status_code == 400


def test_rejects_window_span_and_order(client):
    assert client.post("/v1/diagnostics", json=payload(window_start="2026-12-03", window_end="2026-12-01")).status_code == 400
    assert client.post("/v1/diagnostics", json=payload(window_start="2026-11-30", window_end="2026-12-04")).status_code == 400


def test_rejects_oversized_body_413(client):
    big = payload(metrics=[{"id": "startup_cold_ms", "count": 3, "sum": 9, "p50": 3, "p95": 4, "max": 5}] * 39)
    body = json.dumps(big, ensure_ascii=False).encode()
    body = big and body + b" " * (33 * 1024 - len(body))
    response = client.post(
        "/v1/diagnostics", content=body, headers={"Content-Type": "application/json"}
    )
    assert response.status_code == 413


def test_rate_limit_429(tmp_path, monkeypatch):
    monkeypatch.setenv("TELEMETRY_DB", str(tmp_path / "rate.db"))
    monkeypatch.setenv("TELEMETRY_DIAG_RATE_LIMIT", "2")
    with TestClient(create_app()) as c:
        assert c.post("/v1/diagnostics", json=payload()).status_code == 204
        assert c.post("/v1/diagnostics", json=payload()).status_code == 204
        response = c.post("/v1/diagnostics", json=payload())
        assert response.status_code == 429
        assert "Retry-After" in response.headers


def test_paused_service_rejects(client):
    client.post("/admin/api/pause", json={"paused": True}, headers={"Authorization": "Bearer test-admin-token"})
    assert client.post("/v1/diagnostics", json=payload()).status_code == 503


def test_daily_cap_drops_batch(tmp_path, monkeypatch):
    monkeypatch.setenv("TELEMETRY_DB", str(tmp_path / "cap.db"))
    monkeypatch.setenv("TELEMETRY_DIAG_DAILY_CAP", "1")
    with TestClient(create_app()) as c:
        assert c.post("/v1/diagnostics", json=payload()).status_code == 204
        assert c.post("/v1/diagnostics", json=payload()).status_code == 204  # 超限静默丢弃
    with db.connect() as connection:
        assert len(connection.execute("SELECT * FROM diagnostics_batches").fetchall()) == 1
        assert diagnostics.rejection_counts(connection).get("daily_cap") == 1


def _seed(version: str, batches: int, *, tier: int = 2, p50: int = 400, p95: int = 600, day: str | None = None) -> None:
    day = day or datetime.now(timezone.utc).date().isoformat()
    with db.connect() as connection:
        for _ in range(batches):
            parsed = diagnostics.parse_payload(
                json.dumps(
                    payload(
                        app_version=version,
                        device_tier=tier,
                        window_start=day,
                        window_end=day,
                        metrics=[
                            {"id": "startup_cold_ms", "count": 10, "sum": p50 * 10, "p50": p50, "p95": p95, "max": p95}
                        ],
                    )
                ).encode()
            )
            diagnostics.record_batch(connection, parsed)


def test_report_requires_admin(client):
    assert client.get("/v1/diagnostics/report").status_code == 401
    assert client.get("/v1/diagnostics/report", headers={"Authorization": "Bearer wrong"}).status_code == 401


def test_report_disabled_without_token(tmp_path, monkeypatch):
    monkeypatch.setenv("TELEMETRY_DB", str(tmp_path / "noadmin.db"))
    monkeypatch.delenv("TELEMETRY_ADMIN_TOKEN", raising=False)
    with TestClient(create_app()) as c:
        assert c.get("/v1/diagnostics/report").status_code == 403


def test_report_aggregation_handchecked(client):
    _seed("2.1.0", 5, p50=400, p95=600)
    response = client.get(
        "/v1/diagnostics/report",
        headers={"Authorization": "Bearer test-admin-token"},
    )
    assert response.status_code == 200
    report = response.json()
    assert report["samples"] == 5
    block = report["metrics"]["startup_cold_ms"]
    # 5 批、每批 count=10、p50 全 400：加权 P50 必然是 400，count 合计 50
    assert block["count"] == 50
    assert block["p50"] == 400
    assert block["p95"] == 600
    assert block["batches"] == 5
    assert block["count_per_batch"] == 10.0
    assert "install_id" not in json.dumps(report)
    assert "privacy" in report


def test_report_weighted_percentile_across_batches(client):
    _seed("2.1.0", 3, p50=400, p95=500)
    _seed("2.1.0", 2, p50=800, p95=900)
    report = client.get(
        "/v1/diagnostics/report",
        headers={"Authorization": "Bearer test-admin-token"},
    ).json()
    block = report["metrics"]["startup_cold_ms"]
    # 3 批 p50=400 / p95=500，2 批 p50=800 / p95=900，每批 weight=10：
    # 总权重 50。P50 目标 25 → 累计 30 时取 400；P95 目标 47.5 → 累计 50 时取 900。
    assert block["p50"] == 400
    assert block["p95"] == 900
    assert block["count"] == 50


def test_report_csv_export_has_no_rows(client):
    _seed("2.1.0", 5)
    response = client.get(
        "/v1/diagnostics/report?format=csv",
        headers={"Authorization": "Bearer test-admin-token"},
    )
    assert response.status_code == 200
    assert response.headers["content-type"].startswith("text/csv")
    body = response.text
    assert "metric,startup_cold_ms,p50,400" in body
    assert "install_id" not in body
    assert client.get("/v1/diagnostics/report?format=xml", headers={"Authorization": "Bearer test-admin-token"}).status_code == 400


def test_report_suppresses_rare_groups(client):
    _seed("2.1.0", 5)
    _seed("2.2.0", 2)  # 批数 < 5，整版本抑制
    report = client.get(
        "/v1/diagnostics/report",
        headers={"Authorization": "Bearer test-admin-token"},
    ).json()
    versions = [v["version"] for v in report["versions"]]
    assert versions == ["2.1.0"]
    assert report["suppressed_groups"] >= 1


def test_report_version_comparison(client):
    _seed("2.1.0", 6, p50=400, p95=600)
    _seed("2.2.0", 6, p50=500, p95=750)
    report = client.get(
        "/v1/diagnostics/report?version=2.2.0&baseline=2.1.0",
        headers={"Authorization": "Bearer test-admin-token"},
    ).json()
    compare = report["comparison"]
    assert compare["version"] == "2.2.0"
    assert compare["metrics"]["startup_cold_ms"]["p50_change_pct"] == 25.0
    assert compare["metrics"]["startup_cold_ms"]["p95_change_pct"] == 25.0


def test_cleanup_purges_batches_older_than_30_days(tmp_path, monkeypatch):
    db_file = tmp_path / "cleanup.db"
    monkeypatch.setenv("TELEMETRY_DB", str(db_file))
    old_day = (datetime.now(timezone.utc).date() - timedelta(days=40)).isoformat()
    today = datetime.now(timezone.utc).date().isoformat()
    _seed("2.1.0", 1, day=today)
    _seed("2.1.0", 1, day=old_day)
    with db.connect() as connection:
        assert len(connection.execute("SELECT * FROM diagnostics_batches").fetchall()) == 2

    dry = cleanup.run(dry_run=True)
    assert dry["diagnostics_batches"] == 1
    with db.connect() as connection:
        assert len(connection.execute("SELECT * FROM diagnostics_batches").fetchall()) == 2

    removed = cleanup.run(dry_run=False)
    assert removed["diagnostics_batches"] == 1
    with db.connect() as connection:
        assert len(connection.execute("SELECT * FROM diagnostics_batches").fetchall()) == 1


def test_report_markdown_script_smoke(tmp_path, monkeypatch, capsys):
    """报告脚本：样本不足时必须明说「样本不足，待真实数据」。"""
    import importlib.util

    db_file = tmp_path / "report.db"
    monkeypatch.setenv("TELEMETRY_DB", str(db_file))
    _seed("2.1.0", 3)

    spec = importlib.util.spec_from_file_location(
        "diagnostics_report",
        str(Path(__file__).resolve().parents[2] / "scripts" / "diagnostics_report.py"),
    )
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)

    with db.connect() as connection:
        report = diagnostics.build_report(
            connection,
            start=(datetime.now(timezone.utc).date() - timedelta(days=6)).isoformat(),
            end=datetime.now(timezone.utc).date().isoformat(),
        )
    markdown = module.render_markdown(report, since="2026-11-28", until="2026-12-04")
    assert "样本不足，待真实数据" in markdown
    assert "采样偏差" in markdown
