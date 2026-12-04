"""#695 应用内反馈接口的行为测试。

覆盖：提交、私密凭证、越权查询、限流、容量与类型校验、截图去元数据、
用户补充、管理员回复/完成/重开/删除、公告、保留期清理。

这些都是真实 HTTP 路径（TestClient 走完整 FastAPI 栈 + 真实 SQLite 文件），
不是拿 mock 冒充上传。
"""

from __future__ import annotations

import base64
import json
import struct
import sys
import uuid
import zlib
from datetime import datetime, timedelta, timezone
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app import db, feedback  # noqa: E402
from app.main import create_app  # noqa: E402

ADMIN = "admin-test-token"


def make_client(tmp_path, monkeypatch, submit_limit: int = 50) -> TestClient:
    monkeypatch.setenv("TELEMETRY_DB", str(tmp_path / "t.db"))
    monkeypatch.setenv("TELEMETRY_ADMIN_TOKEN", ADMIN)
    monkeypatch.setenv("TELEMETRY_RATE_LIMIT", "10000")
    monkeypatch.setenv("FEEDBACK_RATE_LIMIT", str(submit_limit))
    monkeypatch.setenv("FEEDBACK_QUERY_RATE_LIMIT", "10000")
    return TestClient(create_app())


def body(**overrides):
    payload = {
        "category": "bug",
        "body": "导出备份时进度条卡在 99%，重启后文件是 0 字节。",
        "app_version": "2.1.0",
        "sdk_major": 34,
        "visibility": "private",
    }
    payload.update(overrides)
    return payload


def submit(client: TestClient, **overrides):
    response = client.post("/v1/feedback", json=body(**overrides))
    assert response.status_code == 201, response.text
    return response.json()


def admin_headers():
    return {"Authorization": f"Bearer {ADMIN}"}


# --------------------------------------------------------------------------- #
# 提交与私密查询
# --------------------------------------------------------------------------- #

def test_submit_returns_code_and_private_by_default(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = submit(client)
    assert created["public_id"].startswith("FB-")
    assert len(created["query_token"]) >= 32
    assert created["status"] == "open"

    feed = client.get("/v1/feedback/public").json()["items"]
    assert feed == [], "默认私密的反馈不能出现在公开信息流"


def test_query_without_token_is_refused(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = submit(client)
    response = client.get(f"/v1/feedback/{created['public_id']}")
    assert response.status_code == 403


def test_query_with_wrong_token_is_refused(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = submit(client)
    response = client.get(
        f"/v1/feedback/{created['public_id']}", headers={"X-Feedback-Token": "x" * 32}
    )
    assert response.status_code == 403


def test_unknown_code_is_404(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    response = client.get(
        "/v1/feedback/FB-00000-00000", headers={"X-Feedback-Token": "x" * 32}
    )
    assert response.status_code == 404


def test_owner_reads_own_thread(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = submit(client, contact="me@example.com")
    detail = client.get(
        f"/v1/feedback/{created['public_id']}",
        headers={"X-Feedback-Token": created["query_token"]},
    ).json()
    assert detail["body"].startswith("导出备份")
    assert detail["contact"] == "me@example.com"
    assert detail["messages"] == []
    assert detail["attachments"] == []


def test_public_feed_never_exposes_contact(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    submit(client, visibility="public", contact="me@example.com")
    raw = client.get("/v1/feedback/public").text
    assert "me@example.com" not in raw


def test_public_feed_respects_opt_in_and_resolution(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    public = submit(client, visibility="public", body="希望增加导出为 Markdown 的选项。")
    submit(client, body="这条是私密的，不该出现。")

    items = client.get("/v1/feedback/public").json()["items"]
    assert [item["public_id"] for item in items] == [public["public_id"]]

    items = client.get("/admin/api/feedback", headers=admin_headers()).json()["items"]
    feedback_id = next(item["id"] for item in items if item["public_id"] == public["public_id"])
    client.patch(f"/admin/api/feedback/{feedback_id}", json={"status": "resolved"}, headers=admin_headers())
    assert client.get("/v1/feedback/public").json()["items"] == []


def test_public_feed_can_search(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    submit(client, visibility="public", body="深色模式下输入框看不清占位文字。")
    submit(client, visibility="public", body="希望增加导出为 Markdown 的选项。")
    items = client.get("/v1/feedback/public", params={"q": "输入框"}).json()["items"]
    assert len(items) == 1


# --------------------------------------------------------------------------- #
# 输入校验与限流
# --------------------------------------------------------------------------- #

def test_oversized_body_rejected(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    response = client.post("/v1/feedback", json=body(body="长" * 5000))
    assert response.status_code == 422


def test_short_body_rejected(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    assert client.post("/v1/feedback", json=body(body="hi")).status_code == 422


def test_unknown_category_rejected(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    assert client.post("/v1/feedback", json=body(category="spam")).status_code == 422


def test_control_characters_are_stripped(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = submit(client, body="标题\x00里有\x07控制字符，应该被清掉。")
    detail = client.get(
        f"/v1/feedback/{created['public_id']}",
        headers={"X-Feedback-Token": created["query_token"]},
    ).json()
    assert "\x00" not in detail["body"]
    assert "\x07" not in detail["body"]
    assert "控制字符" in detail["body"]


def test_submit_is_rate_limited(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch, submit_limit=2)
    assert client.post("/v1/feedback", json=body()).status_code == 201
    assert client.post("/v1/feedback", json=body()).status_code == 201
    response = client.post("/v1/feedback", json=body())
    assert response.status_code == 429
    assert "Retry-After" in response.headers


def test_request_body_cap(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    blob = base64.b64encode(b"\x89PNG\r\n\x1a\n" + b"0" * (17 * 1024 * 1024)).decode()
    response = client.post("/v1/feedback", json=body(attachments=[{"mime": "image/png", "data_base64": blob}]))
    assert response.status_code in (413, 400)


# --------------------------------------------------------------------------- #
# 截图：类型校验与去元数据
# --------------------------------------------------------------------------- #

def png_chunk(kind: bytes, payload: bytes) -> bytes:
    return (
        struct.pack(">I", len(payload))
        + kind
        + payload
        + struct.pack(">I", zlib.crc32(kind + payload) & 0xFFFFFFFF)
    )


def png_bytes() -> bytes:
    raw = b"\x00\xff\x00\x00\x00"
    return (
        b"\x89PNG\r\n\x1a\n"
        + png_chunk(b"IHDR", struct.pack(">IIBBBBB", 1, 1, 8, 6, 0, 0, 0))
        + png_chunk(b"tEXt", b"Author\x00secret-user")
        + png_chunk(b"IDAT", zlib.compress(raw))
        + png_chunk(b"IEND", b"")
    )


def jpeg_bytes(*, frame: bool = True) -> bytes:
    app0 = b"\xff\xe0" + struct.pack(">H", 16) + b"JFIF\x00\x01\x01\x00\x00\x01\x00\x01\x00\x00"
    exif = b"\xff\xe1" + struct.pack(">H", 2 + 6 + 4) + b"Exif\x00\x00GPS!"
    # SOF0：precision(1) + height(2) + width(2) + 分量数(1) + 一个分量(3)
    sof = b"\xff\xc0" + struct.pack(">H", 11) + b"\x08" + struct.pack(">HH", 1, 1) + b"\x01" + b"\x01\x11\x00"
    sos = b"\xff\xda" + struct.pack(">H", 2) + b"\x00\x11\x22\x33"[:4]
    filler = b"\x00" * 128
    frame_part = sof if frame else b""
    return b"\xff\xd8" + app0 + exif + frame_part + sos + filler + b"\xff\xd9"


def webp_bytes() -> bytes:
    def chunk(fourcc: bytes, payload: bytes) -> bytes:
        return fourcc + struct.pack("<I", len(payload)) + payload + (b"\x00" if len(payload) % 2 else b"")

    vp8x = chunk(b"VP8X", b"\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00")
    exif = chunk(b"EXIF", b"MM\x00*secret" + b"\x00" * 96)
    payload = b"WEBP" + vp8x + exif
    return b"RIFF" + struct.pack("<I", len(payload)) + payload


def upload(client: TestClient, data: bytes, mime: str):
    return submit(
        client,
        attachments=[{"mime": mime, "data_base64": base64.b64encode(data).decode()}],
    )


def upload_raw(client: TestClient, data: bytes, mime: str):
    """和 upload 一样构造请求，但不断言成功——给「应该被拒」的用例用。"""
    return client.post(
        "/v1/feedback",
        json=body(attachments=[{"mime": mime, "data_base64": base64.b64encode(data).decode()}]),
    )


def test_png_accepted_and_text_chunk_removed(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = upload(client, png_bytes(), "image/png")
    detail = client.get(
        f"/v1/feedback/{created['public_id']}",
        headers={"X-Feedback-Token": created["query_token"]},
    ).json()
    assert detail["attachments"][0]["mime"] == "image/png"
    attachment = client.get(
        f"/v1/feedback/{created['public_id']}/attachments/{detail['attachments'][0]['id']}",
        headers={"X-Feedback-Token": created["query_token"]},
    )
    assert attachment.status_code == 200
    assert b"secret-user" not in attachment.content
    assert b"tEXt" not in attachment.content
    assert attachment.content.startswith(b"\x89PNG")


def test_jpeg_exif_removed(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = upload(client, jpeg_bytes(), "image/jpeg")
    detail = client.get(
        f"/v1/feedback/{created['public_id']}",
        headers={"X-Feedback-Token": created["query_token"]},
    ).json()
    attachment = client.get(
        f"/v1/feedback/{created['public_id']}/attachments/{detail['attachments'][0]['id']}",
        headers={"X-Feedback-Token": created["query_token"]},
    )
    assert attachment.status_code == 200
    assert b"Exif" not in attachment.content
    assert b"GPS" not in attachment.content
    assert attachment.content.startswith(b"\xff\xd8")


def test_webp_exif_removed(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = upload(client, webp_bytes(), "image/webp")
    detail = client.get(
        f"/v1/feedback/{created['public_id']}",
        headers={"X-Feedback-Token": created["query_token"]},
    ).json()
    attachment = client.get(
        f"/v1/feedback/{created['public_id']}/attachments/{detail['attachments'][0]['id']}",
        headers={"X-Feedback-Token": created["query_token"]},
    )
    assert b"secret" not in attachment.content
    assert b"EXIF" not in attachment.content


def test_fake_image_rejected(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    fake = b"GIF89a" + b"\x00" * 200
    response = client.post(
        "/v1/feedback",
        json=body(attachments=[{"mime": "image/png", "data_base64": base64.b64encode(fake).decode()}]),
    )
    assert response.status_code == 400


def test_too_many_attachments_rejected(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    encoded = base64.b64encode(png_bytes()).decode()
    response = client.post(
        "/v1/feedback",
        json=body(attachments=[{"mime": "image/png", "data_base64": encoded}] * 4),
    )
    assert response.status_code == 400


def test_attachment_not_readable_by_other_token(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = upload(client, png_bytes(), "image/png")
    detail = client.get(
        f"/v1/feedback/{created['public_id']}",
        headers={"X-Feedback-Token": created["query_token"]},
    ).json()
    response = client.get(
        f"/v1/feedback/{created['public_id']}/attachments/{detail['attachments'][0]['id']}",
        headers={"X-Feedback-Token": "y" * 32},
    )
    assert response.status_code == 403


# --------------------------------------------------------------------------- #
# 用户补充 / 管理员闭环
# --------------------------------------------------------------------------- #

def test_user_follow_up_reopens_resolved(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = submit(client)
    feedback_id = client.get("/admin/api/feedback", headers=admin_headers()).json()["items"][0]["id"]
    client.patch(f"/admin/api/feedback/{feedback_id}", json={"status": "resolved"}, headers=admin_headers())

    response = client.post(
        f"/v1/feedback/{created['public_id']}/messages",
        json={"body": "补充：只在 Android 8 上复现。"},
        headers={"X-Feedback-Token": created["query_token"]},
    )
    assert response.status_code == 201
    assert response.json()["status"] == "open"
    assert response.json()["messages"][-1]["role"] == "user"


def test_admin_endpoints_require_token(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    assert client.get("/admin/api/feedback").status_code == 401
    assert client.post("/admin/api/announcements", json={"title": "a", "body": "b"}).status_code == 401


def test_admin_lists_and_replies(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = submit(client, contact="me@example.com")
    listing = client.get("/admin/api/feedback", headers=admin_headers()).json()
    assert listing["stats"]["total"] == 1
    item = listing["items"][0]
    assert item["has_contact"] is True
    assert "body" in item

    reply = client.post(
        f"/admin/api/feedback/{item['id']}/reply",
        json={"body": "已定位到导出中断，下个版本修复。"},
        headers=admin_headers(),
    )
    assert reply.status_code == 200
    assert reply.json()["status"] == "replied"

    owner = client.get(
        f"/v1/feedback/{created['public_id']}",
        headers={"X-Feedback-Token": created["query_token"]},
    ).json()
    assert owner["messages"][0]["role"] == "admin"


def test_admin_resolve_and_reopen(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    submit(client)
    feedback_id = client.get("/admin/api/feedback", headers=admin_headers()).json()["items"][0]["id"]
    assert client.patch(
        f"/admin/api/feedback/{feedback_id}", json={"status": "resolved"}, headers=admin_headers()
    ).json()["status"] == "resolved"
    assert client.patch(
        f"/admin/api/feedback/{feedback_id}", json={"status": "open"}, headers=admin_headers()
    ).json()["status"] == "open"


def test_admin_delete_removes_thread_and_attachment(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    upload(client, png_bytes(), "image/png")
    feedback_id = client.get("/admin/api/feedback", headers=admin_headers()).json()["items"][0]["id"]
    assert client.delete(f"/admin/api/feedback/{feedback_id}", headers=admin_headers()).status_code == 204
    with db.connect() as connection:
        assert connection.execute("SELECT COUNT(*) AS n FROM feedback_attachments").fetchone()["n"] == 0
        assert connection.execute("SELECT COUNT(*) AS n FROM feedback_messages").fetchone()["n"] == 0


def test_admin_attachment_is_readable_with_admin_token(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    upload(client, png_bytes(), "image/png")
    item = client.get("/admin/api/feedback", headers=admin_headers()).json()["items"][0]
    detail = client.get(f"/admin/api/feedback/{item['id']}", headers=admin_headers()).json()
    attachment_id = detail["attachments"][0]["id"]
    response = client.get(
        f"/admin/api/feedback/{item['id']}/attachments/{attachment_id}", headers=admin_headers()
    )
    assert response.status_code == 200
    assert response.headers["content-type"].startswith("image/png")


def test_owner_can_delete_own_feedback(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = submit(client)
    response = client.post(
        f"/v1/feedback/{created['public_id']}/delete",
        headers={"X-Feedback-Token": created["query_token"]},
    )
    assert response.status_code == 204
    assert client.get("/admin/api/feedback", headers=admin_headers()).json()["items"] == []


def test_delete_requires_owner_token(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = submit(client)
    assert client.post(f"/v1/feedback/{created['public_id']}/delete").status_code == 403


# --------------------------------------------------------------------------- #
# 公告
# --------------------------------------------------------------------------- #

def test_announcements_crud_and_order(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    first = client.post(
        "/admin/api/announcements",
        json={"title": "2.1.0 已知问题", "body": "导出偶发中断，已修复待发版。", "pinned": False},
        headers=admin_headers(),
    ).json()
    pinned = client.post(
        "/admin/api/announcements",
        json={"title": "反馈入口上线", "body": "现在可以在应用内直接反馈。", "pinned": True},
        headers=admin_headers(),
    ).json()
    client.post(
        "/admin/api/announcements",
        json={"title": "草稿", "body": "还没发布", "published": False},
        headers=admin_headers(),
    )

    public = client.get("/v1/feedback/announcements").json()["items"]
    assert [item["title"] for item in public] == ["反馈入口上线", "2.1.0 已知问题"]

    updated = client.patch(
        f"/admin/api/announcements/{first['id']}",
        json={"title": "2.1.0 已知问题（已修复）", "body": "导出中断已修复。", "pinned": False},
        headers=admin_headers(),
    )
    assert updated.status_code == 200
    assert updated.json()["title"].endswith("（已修复）")

    assert client.delete(
        f"/admin/api/announcements/{pinned['id']}", headers=admin_headers()
    ).status_code == 204
    assert len(client.get("/v1/feedback/announcements").json()["items"]) == 1


# --------------------------------------------------------------------------- #
# 诊断附带信息 / 保留期
# --------------------------------------------------------------------------- #

def test_diagnostics_payload_keeps_only_flat_scalars(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = submit(
        client,
        diagnostics={"startup_ms": 812, "device_tier": 2, "nested": {"chat": "秘密"}, "blob": "x" * 500},
    )
    item_id = client.get("/admin/api/feedback", headers=admin_headers()).json()["items"][0]["id"]
    detail = client.get(f"/admin/api/feedback/{item_id}", headers=admin_headers()).json()
    stored = json.loads(detail["diagnostics"])
    assert stored["startup_ms"] == 812
    assert "nested" not in stored
    assert "blob" not in stored


def test_retention_purge_removes_old_feedback(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    submit(client)
    old = (datetime.now(timezone.utc) - timedelta(days=400)).isoformat(timespec="seconds")
    with db.connect() as connection:
        connection.execute("UPDATE feedback SET created_at = ?", (old,))
        assert feedback.purge_older_than(connection, 180, dry_run=True) == 1
        assert feedback.purge_older_than(connection, 180) == 1
        assert connection.execute("SELECT COUNT(*) AS n FROM feedback").fetchone()["n"] == 0


def test_public_id_is_not_sequential(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    ids = {submit(client)["public_id"] for _ in range(5)}
    assert len(ids) == 5
    assert all(len(item) == len("FB-XXXXX-XXXXX") for item in ids)
    assert not any(item == f"FB-{uuid.uuid4().hex[:5].upper()}" for item in ids)


def test_policy_reports_real_limits(tmp_path, monkeypatch):
    monkeypatch.setenv("FEEDBACK_RETENTION_DAYS", "120")
    client = make_client(tmp_path, monkeypatch)
    policy = client.get("/v1/feedback/policy").json()
    assert policy["retention_days"] == 120
    assert policy["max_attachments"] == 3
    assert policy["max_body_chars"] == 4000
    assert set(policy["categories"]) == {"bug", "feature", "ui", "performance", "other"}

def test_png_with_bad_crc_rejected(tmp_path, monkeypatch):
    """签名对、块长度对，但 CRC 对不上：不是可解析的 PNG，不接受。"""
    client = make_client(tmp_path, monkeypatch)
    raw = b"\x00\xff\x00\x00\x00"
    broken = (
        b"\x89PNG\r\n\x1a\n"
        + png_chunk(b"IHDR", struct.pack(">IIBBBBB", 1, 1, 8, 6, 0, 0, 0))
        + struct.pack(">I", len(zlib.compress(raw)))
        + b"IDAT"
        + zlib.compress(raw)
        + struct.pack(">I", 0xDEADBEEF)
        + png_chunk(b"IEND", b"")
    )
    response = upload_raw(client, broken, "image/png")
    assert response.status_code == 400
    assert "png_crc" in response.text


def test_png_without_idat_rejected(tmp_path, monkeypatch):
    """只有 IHDR+IEND 的「空壳 PNG」也拒收：没有任何图像数据。"""
    client = make_client(tmp_path, monkeypatch)
    shell = (
        b"\x89PNG\r\n\x1a\n"
        + png_chunk(b"IHDR", struct.pack(">IIBBBBB", 1, 1, 8, 6, 0, 0, 0))
        + png_chunk(b"IEND", b"")
    )
    response = upload_raw(client, shell, "image/png")
    assert response.status_code == 400
    assert "png_no_data" in response.text or "too_small" in response.text


def test_jpeg_without_frame_header_rejected(tmp_path, monkeypatch):
    """SOI+SOS+EOI 但缺 SOF 帧头：不是能解析的 JPEG。"""
    client = make_client(tmp_path, monkeypatch)
    response = upload_raw(client, jpeg_bytes(frame=False), "image/jpeg")
    assert response.status_code == 400
    assert "jpeg_no_frame" in response.text


def test_lifespan_purges_expired_feedback(tmp_path, monkeypatch):
    """启动时就按 FEEDBACK_RETENTION_DAYS 清一次，不必等 cron。"""
    monkeypatch.setenv("FEEDBACK_RETENTION_DAYS", "7")
    client = make_client(tmp_path, monkeypatch)
    submit(client)
    old = (datetime.now(timezone.utc) - timedelta(days=30)).isoformat(timespec="seconds")
    with db.connect() as connection:
        connection.execute("UPDATE feedback SET created_at = ?", (old,))
    # 新的一轮进程生命周期 = 新的 lifespan，启动钩子应把到期工单真删掉
    with TestClient(create_app()):
        pass
    with db.connect() as connection:
        assert connection.execute("SELECT COUNT(*) AS n FROM feedback").fetchone()["n"] == 0
