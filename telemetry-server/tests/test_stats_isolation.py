"""#817 安装/活跃统计隔离的服务端契约测试。

覆盖：未登记版本静默丢弃、登记版本正常入库、发布前数据可隔离可回滚、
发布当天 API 35 单日安装只做标记、统计与质量面板口径一致、管理接口鉴权。
"""

from __future__ import annotations

import uuid
from datetime import date

import pytest
from fastapi.testclient import TestClient

from app import db
from app.main import create_app

ADMIN = {"Authorization": "Bearer test-admin-token"}


def ping_body(version: str = "2.1.1", *, sdk: int = 35, day: str | None = None) -> dict:
    return {
        "install_id": str(uuid.uuid4()),
        "app_version": version,
        "sdk_major": sdk,
        "active_date": day or date.today().isoformat(),
        "delete_token": uuid.uuid4().hex,
    }


@pytest.fixture()
def client(tmp_path, monkeypatch):
    db_file = tmp_path / "telemetry.db"
    monkeypatch.setenv("TELEMETRY_DB", str(db_file))
    monkeypatch.setenv("TELEMETRY_ADMIN_TOKEN", "test-admin-token")
    monkeypatch.setenv("TELEMETRY_RATE_LIMIT", "1000")
    monkeypatch.setenv("TELEMETRY_DIAG_RATE_LIMIT", "1000")
    with TestClient(create_app()) as test_client:
        yield test_client


def _install_count() -> int:
    with db.connect() as connection:
        return connection.execute("SELECT COUNT(*) AS n FROM installs").fetchone()["n"]


def test_unreleased_version_is_dropped_silently(client):
    response = client.post("/v1/ping", json=ping_body("2.1.2"))
    # 静默丢弃：204 不给客户端重试信号，但库里不能出现这条安装
    assert response.status_code == 204
    assert _install_count() == 0
    with db.connect() as connection:
        quality = db.data_quality(connection)
    assert quality["installs_raw"] == 0
    assert quality["installs_counted"] == 0


def test_registered_version_is_recorded(client):
    assert client.post(
        "/admin/api/releases", json={"version": "2.1.1", "released_at": "2026-12-05T13:09:22Z"}, headers=ADMIN
    ).json()["registered"] is True
    assert client.post("/v1/ping", json=ping_body("2.1.1")).status_code == 204
    assert _install_count() == 1
    with db.connect() as connection:
        assert db.count_installs(connection) == 1


def test_release_registration_is_idempotent_and_validated(client):
    body = {"version": "2.1.1", "released_at": "2026-12-05T13:09:22Z"}
    assert client.post("/admin/api/releases", json=body, headers=ADMIN).json()["registered"] is True
    assert client.post("/admin/api/releases", json=body, headers=ADMIN).json()["registered"] is False
    bad_version = client.post(
        "/admin/api/releases", json={"version": "2.1.2-rc1", "released_at": "2026-12-06T00:00:00Z"}, headers=ADMIN
    )
    assert bad_version.status_code == 400
    bad_time = client.post(
        "/admin/api/releases", json={"version": "2.1.2", "released_at": "2026-12-06"}, headers=ADMIN
    )
    assert bad_time.status_code == 400


def test_pre_release_installs_are_marked_not_deleted(client):
    client.post("/admin/api/releases", json={"version": "2.1.0", "released_at": "2026-12-04T20:32:01Z"}, headers=ADMIN)
    with db.connect() as connection:
        db.record_ping(
            connection, install_id=str(uuid.uuid4()), token_hash="h", day="2026-12-03",
            app_version="2.1.0", sdk_major=35,
        )
        db.record_ping(
            connection, install_id=str(uuid.uuid4()), token_hash="h", day="2026-12-04",
            app_version="2.1.0", sdk_major=33,
        )

    result = client.post("/admin/api/quarantine", json={"action": "pre_release"}, headers=ADMIN).json()
    assert result["affected"] == 1
    # 行还在，只是被标记；活跃日也不动
    assert _install_count() == 2
    with db.connect() as connection:
        assert db.count_installs(connection) == 1
        reasons = [
            row["excluded_reason"]
            for row in connection.execute("SELECT excluded_reason FROM installs ORDER BY first_seen").fetchall()
        ]
    assert reasons == ["pre_release_build", None]

    cleared = client.post(
        "/admin/api/quarantine", json={"action": "clear", "reason": "pre_release_build"}, headers=ADMIN
    ).json()
    assert cleared["affected"] == 1
    with db.connect() as connection:
        assert db.count_installs(connection) == 2


def test_release_day_api35_single_day_installs_can_be_marked(client):
    client.post("/admin/api/releases", json={"version": "2.1.1", "released_at": "2026-12-05T13:09:22Z"}, headers=ADMIN)
    with db.connect() as connection:
        for sdk in (35, 35, 33):
            db.record_ping(
                connection, install_id=str(uuid.uuid4()), token_hash="h", day="2026-12-05",
                app_version="2.1.1", sdk_major=sdk,
            )
        # 同一天活跃过两次的 API 35 安装不算"单日模拟器"，必须留下
        repeated = str(uuid.uuid4())
        db.record_ping(connection, install_id=repeated, token_hash="h", day="2026-12-05", app_version="2.1.1", sdk_major=35)
        db.record_ping(connection, install_id=repeated, token_hash="h", day="2026-12-05", app_version="2.1.1", sdk_major=35)
        connection.execute("INSERT INTO active_days (install_id, day) VALUES (?, '2026-12-06')", (repeated,))

    result = client.post(
        "/admin/api/quarantine", json={"action": "release_day_emulator", "version": "2.1.1"}, headers=ADMIN
    ).json()
    assert result["affected"] == 2
    with db.connect() as connection:
        counted = db.count_installs(connection)
    # 四条里排除两条单日 API 35，剩下 API 33 与重复活跃的那条
    assert counted == 2


def test_stats_and_export_use_the_same_denominator(client):
    client.post("/admin/api/releases", json={"version": "2.1.1", "released_at": "2026-12-05T13:09:22Z"}, headers=ADMIN)
    with db.connect() as connection:
        for _ in range(3):
            db.record_ping(
                connection, install_id=str(uuid.uuid4()), token_hash="h", day="2026-12-05",
                app_version="2.1.1", sdk_major=35,
            )
        connection.execute("UPDATE installs SET excluded_reason = 'pre_release_build' WHERE rowid = 1")

    stats = client.get("/admin/api/stats", headers=ADMIN).json()
    export = client.get("/admin/api/export", headers=ADMIN).json()
    assert stats["installs_total"] == 2
    assert export["installs_total"] == 2
    assert stats["data_quality"]["installs_raw"] == 3
    assert stats["data_quality"]["excluded"]["pre_release_build"] == 1


def test_admin_endpoints_require_token(client):
    for path in ("/admin/api/releases", "/admin/api/data-quality"):
        assert client.get(path).status_code == 401
    assert client.post("/admin/api/quarantine", json={"action": "pre_release"}).status_code == 401


def test_diagnostics_obey_the_same_release_gate(client):
    """只挡 ping 是不够的：CI 里的包也会发诊断，崩溃数会被同样污染。"""
    body = {
        "schema": "rm-diag-1",
        "app_version": "9.9.9",
        "sdk_major": 35,
        "abi": "arm64-v8a",
        "device_tier": 2,
        "window_start": "2026-12-05",
        "window_end": "2026-12-05",
        "metrics": [{"id": "startup_cold_ms", "count": 1, "sum": 400, "p50": 400, "p95": 400, "max": 400}],
        "errors": [],
        "crash": None,
        "crash_code": None,
    }
    assert client.post("/v1/diagnostics", json=body).status_code == 204
    with db.connect() as connection:
        assert connection.execute("SELECT COUNT(*) FROM diagnostics_batches").fetchone()[0] == 0
        keys = [r[0] for r in connection.execute("SELECT key FROM meta WHERE key LIKE 'unreleased_diagnostics:%'")]
        assert len(keys) == 1 and db.get_meta(connection, keys[0], "0") == "1"

    client.post("/admin/api/releases", json={"version": "2.1.1", "released_at": "2026-12-05T13:09:22Z"}, headers=ADMIN)
    body["app_version"] = "2.1.1"
    assert client.post("/v1/diagnostics", json=body).status_code == 204
    with db.connect() as connection:
        assert connection.execute("SELECT COUNT(*) FROM diagnostics_batches").fetchone()[0] == 1


def test_version_distribution_always_shows_latest_release_even_with_zero(client):
    """刚发版时还没有安装，也必须能看板里看到这个版本（0 台），否则会被当成统计没刷新。"""
    client.post(
        "/admin/api/releases",
        json={"version": "2.2.2", "released_at": "2026-12-06T06:30:32Z"},
        headers=ADMIN,
    )
    client.post(
        "/admin/api/releases",
        json={"version": "2.1.1", "released_at": "2026-12-05T13:09:22Z"},
        headers=ADMIN,
    )
    with db.connect() as connection:
        db.record_ping(
            connection,
            install_id=str(uuid.uuid4()),
            token_hash="h",
            day=date.today().isoformat(),
            app_version="2.1.1",
            sdk_major=33,
        )

    stats = client.get("/admin/api/stats", headers=ADMIN)
    assert stats.status_code == 200
    assert stats.headers["cache-control"].startswith("no-store")
    versions = stats.json()["versions"]
    assert versions["2.2.2"] == 0
    assert versions["2.1.1"] == 1
    # 按版本号从旧到新返回，客户端再按需倒序展示
    assert list(versions) == ["2.1.1", "2.2.2"]


def test_synthetic_batches_are_marked_reversibly(client):
    """同一版本/同一天/同一 API 级别 >=3 台且只活跃一天：标记为疑似 CI 批次，不删除。"""
    client.post(
        "/admin/api/releases",
        json={"version": "2.1.1", "released_at": "2026-12-05T13:09:22Z"},
        headers=ADMIN,
    )
    with db.connect() as connection:
        for _ in range(3):
            db.record_ping(
                connection,
                install_id=str(uuid.uuid4()),
                token_hash="h",
                day="2026-12-05",
                app_version="2.1.1",
                sdk_major=35,
            )
        real = str(uuid.uuid4())
        db.record_ping(
            connection,
            install_id=real,
            token_hash="h",
            day="2026-12-05",
            app_version="2.1.1",
            sdk_major=33,
        )
        connection.execute(
            "INSERT INTO active_days (install_id, day) VALUES (?, '2026-12-06')",
            (real,),
        )

    result = client.post(
        "/admin/api/quarantine", json={"action": "synthetic_batch"}, headers=ADMIN
    ).json()
    assert result["affected"] == 3
    assert _install_count() == 4
    with db.connect() as connection:
        assert db.count_installs(connection) == 1
    # 可回滚
    client.post(
        "/admin/api/quarantine",
        json={"action": "clear", "reason": "synthetic_batch_suspected"},
        headers=ADMIN,
    )
    with db.connect() as connection:
        assert db.count_installs(connection) == 4
