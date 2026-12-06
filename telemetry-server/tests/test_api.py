"""汇总报告接口的行为测试：上报幂等、删除授权、停用、限流、后台聚合。"""

from __future__ import annotations

import json
import uuid
from datetime import datetime, timedelta, timezone
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

import sys

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import db  # noqa: E402
from app.main import create_app  # noqa: E402

ADMIN = "admin-test-token"


def today() -> str:
    return datetime.now(timezone.utc).date().isoformat()


def make_client(tmp_path, monkeypatch, rate_limit: int = 1000) -> TestClient:
    monkeypatch.setenv("TELEMETRY_DB", str(tmp_path / "t.db"))
    monkeypatch.setenv("TELEMETRY_ADMIN_TOKEN", ADMIN)
    monkeypatch.setenv("TELEMETRY_RATE_LIMIT", str(rate_limit))
    # #817 之后只有登记过的正式版本才写统计：这些用例测的是聚合与删除语义，
    # 所以先把它们用到的版本按"已发布"登记，和真实生产一致。
    with db.connect() as connection:
        for version in ("1.1.9", "1.2.0", "1.2.22", "2.0.0", "2.1.0", "2.1.1"):
            db.register_release(connection, version, "2026-01-01T00:00:00Z")
    return TestClient(create_app())


def ping_body(**overrides):
    body = {
        "install_id": str(uuid.uuid4()),
        "app_version": "1.2.0",
        "sdk_major": 34,
        "active_date": today(),
        "delete_token": uuid.uuid4().hex,
    }
    body.update(overrides)
    return body


def admin(client: TestClient, path: str, **kwargs):
    headers = {"Authorization": f"Bearer {ADMIN}"}
    return client.get(path, headers=headers, **kwargs)


def test_ping_records_one_active_day(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    body = ping_body()
    assert client.post("/v1/ping", json=body).status_code == 204
    stats = admin(client, "/admin/api/stats").json()
    assert stats["installs_total"] == 1
    assert stats["dau"] == 1


def test_repeat_ping_same_day_is_idempotent(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    body = ping_body()
    for _ in range(3):
        assert client.post("/v1/ping", json=body).status_code == 204
    stats = admin(client, "/admin/api/stats").json()
    assert stats["installs_total"] == 1
    assert stats["dau"] == 1


def test_two_devices_counted_separately(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    client.post("/v1/ping", json=ping_body())
    client.post("/v1/ping", json=ping_body())
    assert admin(client, "/admin/api/stats").json()["dau"] == 2


def test_yesterday_accepted_for_offline_queue(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    yesterday = (datetime.now(timezone.utc).date() - timedelta(days=1)).isoformat()
    assert client.post("/v1/ping", json=ping_body(active_date=yesterday)).status_code == 204
    # 昨天的活跃不能算进今天的 DAU
    assert admin(client, "/admin/api/stats").json()["dau"] == 0


def test_future_date_is_clamped_to_today(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    body = ping_body(active_date="2099-01-01")
    assert client.post("/v1/ping", json=body).status_code == 204
    assert admin(client, "/admin/api/stats").json()["dau"] == 1


def test_rejects_non_uuid_install_id(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    response = client.post("/v1/ping", json=ping_body(install_id="not-a-uuid"))
    assert response.status_code == 422


def test_rejects_malformed_version(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    assert client.post("/v1/ping", json=ping_body(app_version="最新版")).status_code == 422


def test_rejects_sdk_out_of_range(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    assert client.post("/v1/ping", json=ping_body(sdk_major=8)).status_code == 422


def test_paused_server_refuses_writes(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    assert client.post("/admin/api/pause", json={"paused": True},
                       headers={"Authorization": f"Bearer {ADMIN}"}).status_code == 200
    assert client.post("/v1/ping", json=ping_body()).status_code == 503
    assert client.get("/v1/health").json()["paused"] is True
    assert admin(client, "/admin/api/stats").json()["installs_total"] == 0


def test_delete_requires_matching_token(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    body = ping_body()
    client.post("/v1/ping", json=body)
    wrong = client.post("/v1/delete", json={"install_id": body["install_id"], "delete_token": "x" * 32})
    assert wrong.status_code == 403
    assert admin(client, "/admin/api/stats").json()["installs_total"] == 1


def test_delete_with_token_removes_everything(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    body = ping_body()
    client.post("/v1/ping", json=body)
    response = client.post(
        "/v1/delete", json={"install_id": body["install_id"], "delete_token": body["delete_token"]}
    )
    assert response.status_code == 204
    stats = admin(client, "/admin/api/stats").json()
    assert stats["installs_total"] == 0
    assert stats["dau"] == 0


def test_delete_unknown_install_does_not_leak_existence(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    response = client.post("/v1/delete", json={"install_id": str(uuid.uuid4()), "delete_token": "y" * 32})
    assert response.status_code == 403


def test_delete_works_while_paused(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    body = ping_body()
    client.post("/v1/ping", json=body)
    client.post("/admin/api/pause", json={"paused": True},
                headers={"Authorization": f"Bearer {ADMIN}"})
    response = client.post(
        "/v1/delete", json={"install_id": body["install_id"], "delete_token": body["delete_token"]}
    )
    assert response.status_code == 204, "停用期间用户仍必须能删掉自己的数据"


def test_reinstalled_app_counts_as_new_install(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    body = ping_body()
    client.post("/v1/ping", json=body)
    client.post("/v1/delete", json={"install_id": body["install_id"], "delete_token": body["delete_token"]})
    client.post("/v1/ping", json=ping_body())
    stats = admin(client, "/admin/api/stats").json()
    assert stats["installs_total"] == 1
    assert stats["new_installs_30d"] == 1


def test_rate_limit_returns_retry_after(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch, rate_limit=2)
    for _ in range(2):
        assert client.post("/v1/ping", json=ping_body()).status_code == 204
    response = client.post("/v1/ping", json=ping_body())
    assert response.status_code == 429
    assert int(response.headers["Retry-After"]) >= 1


def test_admin_requires_token(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    assert client.get("/admin/api/stats").status_code == 401
    assert client.get("/admin/api/stats", headers={"Authorization": "Bearer wrong"}).status_code == 401


def test_admin_disabled_without_configured_token(tmp_path, monkeypatch):
    monkeypatch.setenv("TELEMETRY_DB", str(tmp_path / "t.db"))
    monkeypatch.setenv("TELEMETRY_ADMIN_TOKEN", "")
    client = TestClient(create_app())
    assert client.get("/admin/api/stats", headers={"Authorization": "Bearer anything"}).status_code == 403


def test_version_and_sdk_distribution(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    client.post("/v1/ping", json=ping_body(app_version="1.1.9", sdk_major=34))
    client.post("/v1/ping", json=ping_body(app_version="1.1.9", sdk_major=33))
    client.post("/v1/ping", json=ping_body(app_version="1.2.0", sdk_major=34))
    stats = admin(client, "/admin/api/stats").json()
    # 新契约：登记过的最新版本即使 0 台也会补进分布，所以只断言实际安装的计数。
    assert stats["versions"]["1.1.9"] == 2
    assert stats["versions"]["1.2.0"] == 1
    assert stats["sdk"] == {"33": 1, "34": 2}


def test_stats_never_expose_install_ids(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    body = ping_body()
    client.post("/v1/ping", json=body)
    payload = json.dumps(admin(client, "/admin/api/stats").json())
    assert body["install_id"] not in payload
    assert body["delete_token"] not in payload


def test_export_is_aggregate_only(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    body = ping_body()
    client.post("/v1/ping", json=body)
    response = admin(client, "/admin/api/export")
    assert response.status_code == 200
    text = response.text
    assert body["install_id"] not in text
    assert "delete_token" not in text
    assert json.loads(text)["installs_total"] == 1


def test_purge_requires_confirmation_and_clears(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    client.post("/v1/ping", json=ping_body())
    headers = {"Authorization": f"Bearer {ADMIN}"}
    assert client.post("/admin/api/purge", json={"confirm": "no"}, headers=headers).status_code == 400
    assert client.post("/admin/api/purge", json={"confirm": "DELETE"}, headers=headers).status_code == 200
    assert admin(client, "/admin/api/stats").json()["installs_total"] == 0


def test_database_has_no_ip_or_user_agent_columns(tmp_path, monkeypatch):
    """隐私约束的回归测试：谁往表里加 IP 字段，这条就红。"""
    import sqlite3

    client = make_client(tmp_path, monkeypatch)
    client.post("/v1/ping", json=ping_body())
    connection = sqlite3.connect(tmp_path / "t.db")
    columns = {
        row[1]
        for row in connection.execute("PRAGMA table_info(installs)").fetchall()
        + connection.execute("PRAGMA table_info(active_days)").fetchall()
    }
    connection.close()
    for forbidden in ("ip", "user_agent", "ua", "remote_addr", "geo", "device_id"):
        assert forbidden not in {c.lower() for c in columns}


@pytest.mark.parametrize("path", ["/v1/health"])
def test_health_is_data_free(tmp_path, monkeypatch, path):
    client = make_client(tmp_path, monkeypatch)
    payload = client.get(path).json()
    assert set(payload) == {"status", "paused"}
