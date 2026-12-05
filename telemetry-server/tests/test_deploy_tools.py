"""部署运维小工具的测试：备份可用、清理只动合成版本。"""

from __future__ import annotations

import os
import sqlite3
import tempfile

from app import db, deploy_tools


def _seed(path: str) -> None:
    db.init_db(path)
    connection = sqlite3.connect(path)
    connection.execute(
        """INSERT INTO diagnostics_batches
           (received_at, day, app_version, sdk_major, abi, device_tier,
            window_start, window_end, metrics, errors)
           VALUES ('2026-12-05T00:00:00Z','2026-12-05','2.1.0',34,'arm64-v8a',2,
                   '2026-12-05','2026-12-05','[]','[]')"""
    )
    connection.execute(
        """INSERT INTO diagnostics_batches
           (received_at, day, app_version, sdk_major, abi, device_tier,
            window_start, window_end, metrics, errors)
           VALUES ('2026-12-05T00:00:00Z','2026-12-05','9.9.9',34,'arm64-v8a',2,
                   '2026-12-05','2026-12-05','[]','[]')"""
    )
    connection.commit()
    connection.close()


def test_backup_copies_all_rows(monkeypatch):
    with tempfile.TemporaryDirectory() as tmp:
        path = os.path.join(tmp, "telemetry.db")
        _seed(path)
        monkeypatch.setenv("TELEMETRY_DB", path)
        target = deploy_tools.backup(tmp)
        assert os.path.exists(target)
        copy = sqlite3.connect(target)
        assert copy.execute("SELECT COUNT(*) FROM diagnostics_batches").fetchone()[0] == 2
        copy.close()


def test_cleanup_only_removes_synthetic(monkeypatch):
    with tempfile.TemporaryDirectory() as tmp:
        path = os.path.join(tmp, "telemetry.db")
        _seed(path)
        monkeypatch.setenv("TELEMETRY_DB", path)
        removed, _ = deploy_tools.cleanup_synthetic("9.9.9")
        assert removed == 1
        connection = sqlite3.connect(path)
        left = [row[0] for row in connection.execute("SELECT app_version FROM diagnostics_batches")]
        connection.close()
        assert left == ["2.1.0"]


def test_counts_reports_missing_tables_as_minus_one(monkeypatch):
    with tempfile.TemporaryDirectory() as tmp:
        path = os.path.join(tmp, "empty.db")
        sqlite3.connect(path).close()
        monkeypatch.setenv("TELEMETRY_DB", path)
        result = deploy_tools.counts()
        assert result["diagnostics_batches"] == -1
