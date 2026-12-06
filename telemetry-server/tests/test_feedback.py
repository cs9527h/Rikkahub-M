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


def test_static_routes_are_registered_before_parameterized_routes(tmp_path, monkeypatch):
    """静态路径（policy/public/announcements/archive）必须注册在同名前缀的动态路径之前，
    否则会被 `{public_id}` / `{feedback_id}` 遮蔽：archive 列表会被当成不存在的编号 404/422。
    这是路由顺序契约，后续新增同类静态路由时一并受此约束。"""
    client = make_client(tmp_path, monkeypatch)
    paths = [getattr(route, "path", "") for route in client.app.routes]

    def index(path: str) -> int:
        assert path in paths, f"路由缺失: {path}"
        return paths.index(path)

    for static in ("/admin/api/feedback/archive", "/admin/api/feedback/archive/{archive_id}/restore"):
        assert index(static) < index("/admin/api/feedback/{feedback_id}"), static
    for static in ("/v1/feedback/policy", "/v1/feedback/public", "/v1/feedback/announcements"):
        assert index(static) < index("/v1/feedback/{public_id}"), static


def test_feedback_diagnostics_strip_identifiers_secrets_and_private_content(tmp_path, monkeypatch):
    """反馈附带的诊断快照必须在服务端剥掉标识/凭据/联系方式与私人内容键。

    客户端虽然只发白名单快照，服务端仍是最后一道防线：与 /v1/diagnostics 同一口径，
    不能因为反馈通道的校验较宽松就把 install_id、api_key、聊天正文或记忆写进库里。
    """
    client = make_client(tmp_path, monkeypatch)
    created = submit(
        client,
        diagnostics={
            "app_version": "2.1.0",
            "device_tier": 2,
            "install_id": "00000000-0000-4000-8000-000000000000",
            "api_key": "sk-leak-123",
            "chat_message": "用户原话，不该入库",
            "memory": "记住用户住址",
            "personality": "人格设定",
            "attachment_name": "screenshot.png",
            "user_contact": "me@example.com",
            "device_model": "Pixel 8",
        },
    )
    listing = client.get("/admin/api/feedback", headers=admin_headers()).json()
    item = next(i for i in listing["items"] if i["public_id"] == created["public_id"])
    detail = client.get(f"/admin/api/feedback/{item['id']}", headers=admin_headers()).json()
    stored = json.loads(detail["diagnostics"])
    # 白名单标量保留
    assert stored["app_version"] == "2.1.0"
    assert stored["device_tier"] == 2
    for banned in (
        "install_id", "api_key", "chat_message", "memory", "personality",
        "attachment_name", "user_contact", "device_model",
    ):
        assert banned not in stored, f"敏感键 {banned} 泄漏进反馈诊断: {stored}"


def test_public_feed_respects_opt_in_and_resolution(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    public = submit(client, visibility="public", body="希望增加导出为 Markdown 的选项。")
    private = submit(client, body="这条是私密的，不该出现。")

    items = client.get("/v1/feedback/public").json()["items"]
    assert [item["public_id"] for item in items] == [public["public_id"]]

    items = client.get("/admin/api/feedback", headers=admin_headers()).json()["items"]
    feedback_id = next(item["id"] for item in items if item["public_id"] == public["public_id"])
    client.patch(f"/admin/api/feedback/{feedback_id}", json={"status": "resolved"}, headers=admin_headers())
    # 2.2.0 起已解决不再立刻消失：留在公开流 180 天，可看到开发者回复，之后由清理任务归档
    items = client.get("/v1/feedback/public").json()["items"]
    assert [item["public_id"] for item in items] == [public["public_id"]]
    assert items[0]["status"] == "resolved"

    # 任何人可匿名点开公开条目，看不到联系方式与截图
    anon = client.get(f"/v1/feedback/{public['public_id']}")
    assert anon.status_code == 200
    assert anon.json()["contact"] is None
    assert anon.json()["attachments"] == []
    assert anon.json()["read_only"] is True

    # 私有条目匿名拿不到内容
    assert client.get(f"/v1/feedback/{private['public_id']}").status_code == 403


def test_public_feed_can_search(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    submit(client, visibility="public", body="深色模式下输入框看不清占位文字。")
    submit(client, visibility="public", body="希望增加导出为 Markdown 的选项。")
    items = client.get("/v1/feedback/public", params={"q": "输入框"}).json()["items"]
    assert len(items) == 1


def _pin(client: TestClient, public_id: str) -> None:
    items = client.get("/admin/api/feedback", headers=admin_headers()).json()["items"]
    feedback_id = next(item["id"] for item in items if item["public_id"] == public_id)
    response = client.patch(
        f"/admin/api/feedback/{feedback_id}", json={"pinned": True}, headers=admin_headers()
    )
    assert response.status_code == 200, response.text


def _collect_pages(client: TestClient, limit: int) -> list[dict]:
    seen: list[dict] = []
    before = None
    before_pinned = None
    for _ in range(50):
        params: dict[str, object] = {"limit": limit}
        if before is not None:
            params["before"] = before
            params["before_pinned"] = str(before_pinned).lower()
        page = client.get("/v1/feedback/public", params=params).json()
        seen.extend(page["items"])
        if not page["has_more"]:
            return seen
        before = page["next_cursor"]
        before_pinned = page["items"][-1]["pinned"]
    raise AssertionError("分页没有在 50 页内结束，游标没有前进")


def test_public_feed_single_item_reports_no_next_page(tmp_path, monkeypatch):
    """2.1.0 闪退的现场：只有一条反馈仍然显示「加载更多」。"""
    client = make_client(tmp_path, monkeypatch)
    only = submit(client, visibility="public", body="只有这一条公开反馈。")

    page = client.get("/v1/feedback/public").json()
    assert [item["public_id"] for item in page["items"]] == [only["public_id"]]
    assert page["has_more"] is False
    assert page["next_cursor"] == page["items"][0]["cursor"]

    nxt = client.get(
        "/v1/feedback/public",
        params={"before": page["next_cursor"], "before_pinned": "false"},
    ).json()
    assert nxt["items"] == []
    assert nxt["has_more"] is False


def test_public_feed_pinned_item_never_repeats_across_pages(tmp_path, monkeypatch):
    """置顶行必须只出现一次；旧实现 pinned DESC + id < before 会每页重复。"""
    client = make_client(tmp_path, monkeypatch)
    ids = [submit(client, visibility="public", body=f"公开反馈 {i}，正文足够长。")["public_id"] for i in range(6)]
    _pin(client, ids[0])

    seen = _collect_pages(client, limit=2)
    collected = [item["public_id"] for item in seen]

    assert len(collected) == len(set(collected)), f"分页出现重复条目: {collected}"
    assert set(collected) == set(ids)
    assert seen[0]["pinned"] is True, "置顶条目仍应排在首页最前"


def test_public_feed_legacy_cursor_does_not_repeat_pinned(tmp_path, monkeypatch):
    """已发布的 2.1.0 客户端只传 before=<id>，服务端也不能再返回置顶重复项。"""
    client = make_client(tmp_path, monkeypatch)
    ids = [submit(client, visibility="public", body=f"旧客户端反馈 {i}，正文足够长。")["public_id"] for i in range(4)]
    _pin(client, ids[0])

    first = client.get("/v1/feedback/public", params={"limit": 2}).json()
    second = client.get(
        "/v1/feedback/public",
        params={"limit": 2, "before": first["next_cursor"]},
    ).json()

    first_ids = {item["public_id"] for item in first["items"]}
    second_ids = {item["public_id"] for item in second["items"]}
    assert first_ids & second_ids == set(), "旧协议分页出现重复"


def test_admin_list_paginates_without_duplicates(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    ids = [submit(client, visibility="public", body=f"管理端反馈 {i}，正文足够长。")["public_id"] for i in range(5)]
    _pin(client, ids[0])

    seen: list[str] = []
    before = None
    before_pinned = None
    for _ in range(20):
        params: dict[str, object] = {"limit": 2}
        if before is not None:
            params["before"] = before
            params["before_pinned"] = str(before_pinned).lower()
        page = client.get("/admin/api/feedback", params=params, headers=admin_headers()).json()
        seen.extend(item["public_id"] for item in page["items"])
        if not page["has_more"]:
            break
        before = page["next_cursor"]
        before_pinned = page["items"][-1]["pinned"]
    assert len(seen) == len(set(seen)) == len(ids)


def _walk_public(client: TestClient, limit: int) -> list[dict]:
    """按新客户端的方式翻完整个公开流，返回所有条目（含重复项）。"""
    collected: list[dict] = []
    before = None
    before_pinned: bool | None = None
    for _ in range(200):
        params: dict[str, object] = {"limit": limit}
        if before is not None:
            params["before"] = before
            params["before_pinned"] = str(before_pinned).lower()
        page = client.get("/v1/feedback/public", params=params).json()
        collected.extend(page["items"])
        if not page["has_more"]:
            return collected
        before = page["next_cursor"]
        before_pinned = page["items"][-1]["pinned"]
    raise AssertionError("分页没有在 200 页内结束，游标没有前进")


@pytest.mark.parametrize("total", [0, 1, 2, 5])
@pytest.mark.parametrize("pinned_count", [0, 1, 2, 4])
@pytest.mark.parametrize("limit", [1, 2, 5])
def test_public_feed_cursor_is_complete_and_unique_for_any_limit(
    tmp_path, monkeypatch, total: int, pinned_count: int, limit: int
) -> None:
    """复合游标 (pinned, id) 的穷举回归：置顶数超过一页、limit=1 的边界最容易丢行/重复。"""
    client = make_client(tmp_path, monkeypatch)
    ids = [
        submit(client, visibility="public", body=f"游标回归 {i}，正文足够长。")["public_id"]
        for i in range(total)
    ]
    for public_id in ids[:pinned_count]:
        _pin(client, public_id)

    collected = [item["public_id"] for item in _walk_public(client, limit)]

    assert len(collected) == len(set(collected)), f"分页出现重复条目: {collected}"
    assert set(collected) == set(ids), f"分页丢行: 差集={set(ids) ^ set(collected)}"


def test_public_feed_legacy_cursor_only_skips_pinned_rows(tmp_path, monkeypatch) -> None:
    """旧客户端只传 before：置顶行只出现在第一页，后续页不得重复（宁可少给，不可重复）。"""
    client = make_client(tmp_path, monkeypatch)
    ids = [submit(client, visibility="public", body=f"旧协议 {i}，正文足够长。")["public_id"] for i in range(5)]
    _pin(client, ids[0])

    seen: list[str] = []
    before = None
    for _ in range(50):
        params = {"limit": 2}
        if before is not None:
            params["before"] = before
        page = client.get("/v1/feedback/public", params=params).json()
        seen.extend(item["public_id"] for item in page["items"])
        if not page["has_more"]:
            break
        before = page["next_cursor"]

    assert len(seen) == len(set(seen)), f"旧协议分页出现重复: {seen}"
    assert ids[0] in seen, "置顶行（最高 id）必须出现在第一页"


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
    blob = base64.b64encode(b"\x89PNG\r\n\x1a\n" + b"0" * (20 * 1024 * 1024)).decode()
    response = client.post("/v1/feedback", json=body(attachments=[{"mime": "image/png", "data_base64": blob}]))
    assert response.status_code == 413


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


def jpeg_bytes() -> bytes:
    app0 = b"\xff\xe0" + struct.pack(">H", 16) + b"JFIF\x00\x01\x01\x00\x00\x01\x00\x01\x00\x00"
    exif = b"\xff\xe1" + struct.pack(">H", 2 + 6 + 4) + b"Exif\x00\x00GPS!"
    sos = b"\xff\xda" + struct.pack(">H", 2) + b"\x00\x11\x22\x33"[:4]
    filler = b"\x00" * 128
    return b"\xff\xd8" + app0 + exif + sos + filler + b"\xff\xd9"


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
        connection.execute(
            "UPDATE feedback SET status = 'resolved', resolved_at = ?", (old,)
        )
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


def test_title_round_trip_and_public_feed_carries_it(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = submit(client, title="导出卡在 99%", visibility="public")
    assert created["public_id"]
    detail = client.get(
        f"/v1/feedback/{created['public_id']}",
        headers={"X-Feedback-Token": created["query_token"]},
    ).json()
    assert detail["title"] == "导出卡在 99%"
    assert detail["pinned"] is False
    feed = client.get("/v1/feedback/public").json()["items"]
    assert feed[0]["title"] == "导出卡在 99%"
    assert feed[0]["pinned"] is False


def test_blank_title_is_stored_as_null(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = submit(client, title="   ")
    detail = client.get(
        f"/v1/feedback/{created['public_id']}",
        headers={"X-Feedback-Token": created["query_token"]},
    ).json()
    assert detail["title"] is None


def test_admin_pin_moves_item_to_top_of_public_feed(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    first = submit(client, body="较早的一条公开反馈", visibility="public")
    second = submit(client, body="较新的一条公开反馈", visibility="public")
    feed = client.get("/v1/feedback/public").json()["items"]
    assert [i["public_id"] for i in feed] == [second["public_id"], first["public_id"]]

    listed = client.get("/admin/api/feedback", headers=admin_headers()).json()["items"]
    target = next(i for i in listed if i["public_id"] == first["public_id"])
    response = client.patch(
        f"/admin/api/feedback/{target['id']}", json={"pinned": True}, headers=admin_headers()
    )
    assert response.status_code == 200, response.text
    assert response.json() == {"id": target["id"], "status": "open", "pinned": True}

    feed = client.get("/v1/feedback/public").json()["items"]
    assert feed[0]["public_id"] == first["public_id"]
    assert feed[0]["pinned"] is True


def test_admin_patch_without_fields_is_rejected(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = submit(client)
    listed = client.get("/admin/api/feedback", headers=admin_headers()).json()["items"]
    target = next(i for i in listed if i["public_id"] == created["public_id"])
    response = client.patch(
        f"/admin/api/feedback/{target['id']}", json={}, headers=admin_headers()
    )
    assert response.status_code == 422


def test_admin_search_matches_title(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    submit(client, title="只有标题里有这个词")
    hits = client.get(
        "/admin/api/feedback", params={"q": "只有标题里"}, headers=admin_headers()
    ).json()["items"]
    assert len(hits) == 1


def test_init_db_migrates_old_feedback_table(tmp_path, monkeypatch):
    """线上库是旧结构（没有 title/pinned），init_db 要能原地补列且旧行可读。"""
    import sqlite3

    path = tmp_path / "old.db"
    connection = sqlite3.connect(path)
    connection.executescript(
        """
        CREATE TABLE feedback (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            public_id TEXT NOT NULL UNIQUE,
            token_hash TEXT NOT NULL,
            category TEXT NOT NULL,
            body TEXT NOT NULL,
            contact TEXT,
            app_version TEXT NOT NULL,
            sdk_major INTEGER NOT NULL,
            locale TEXT,
            diagnostics TEXT,
            visibility TEXT NOT NULL DEFAULT 'private',
            status TEXT NOT NULL DEFAULT 'open',
            created_at TEXT NOT NULL,
            updated_at TEXT NOT NULL
        );
        INSERT INTO feedback (public_id, token_hash, category, body, app_version,
                              sdk_major, visibility, status, created_at, updated_at)
        VALUES ('FB-OLD-1', 'x', 'bug', '旧库里的反馈', '2.0.0', 34, 'public', 'open',
                '2026-12-01T00:00:00+00:00', '2026-12-01T00:00:00+00:00');
        """
    )
    connection.commit()
    connection.close()

    db.init_db(str(path))
    with db.connect(str(path)) as opened:
        row = opened.execute("SELECT * FROM feedback WHERE public_id = 'FB-OLD-1'").fetchone()
        assert row["title"] is None
        assert row["pinned"] == 0


def test_purge_archives_before_delete_and_restore(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = submit(
        client,
        visibility="public",
        body="归档前的正文，恢复后要能原样看到。",
        contact="me@example.com",
    )
    feedback_id = next(
        item["id"]
        for item in client.get("/admin/api/feedback", headers=admin_headers()).json()["items"]
    )
    client.post(
        f"/admin/api/feedback/{feedback_id}/reply",
        json={"body": "开发者回复：下个版本修。"},
        headers=admin_headers(),
    )
    client.patch(
        f"/admin/api/feedback/{feedback_id}",
        json={"status": "resolved"},
        headers=admin_headers(),
    )

    from app import db, feedback

    with db.connect() as connection:
        assert feedback.purge_older_than(connection, days=-1, dry_run=False) >= 1
        assert connection.execute("SELECT COUNT(*) AS n FROM feedback").fetchone()["n"] == 0
        archived = feedback.list_archive(connection)
        assert [item["public_id"] for item in archived] == [created["public_id"]]
        assert archived[0]["excerpt"].startswith("归档前的正文")

        # 恢复：正文、状态、回复都在，编号不变，归档记录清掉
        row = feedback.restore_archive(connection, archived[0]["archive_id"])
        assert row["public_id"] == created["public_id"]
        detail = feedback.feedback_detail(connection, row)
        assert detail["contact"] == "me@example.com"
        assert [message["role"] for message in detail["messages"]] == ["admin"]
        assert feedback.list_archive(connection) == []

    # 恢复后原凭证仍然能查到自己的反馈
    own = client.get(
        f"/v1/feedback/{created['public_id']}",
        headers={"X-Feedback-Token": created["query_token"]},
    )
    assert own.status_code == 200
    assert own.json()["body"].startswith("归档前的正文")


def test_unresolved_feedback_is_not_purged(tmp_path, monkeypatch):
    """未解决反馈不归档：只有已解决才进入 180 天保留期。"""
    client = make_client(tmp_path, monkeypatch)
    created = submit(client)
    old = (datetime.now(timezone.utc) - timedelta(days=400)).isoformat(timespec="seconds")
    with db.connect() as connection:
        connection.execute("UPDATE feedback SET created_at = ?", (old,))
        assert feedback.purge_older_than(connection, 180) == 0
    own = client.get(
        f"/v1/feedback/{created['public_id']}",
        headers={"X-Feedback-Token": created["query_token"]},
    )
    assert own.status_code == 200


def test_restored_feedback_gets_a_fresh_retention_window(tmp_path, monkeypatch):
    """恢复后不能在下一次清理时被立刻再次归档。"""
    client = make_client(tmp_path, monkeypatch)
    created = submit(client, visibility="public", body="恢复后不要立刻又消失。")
    feedback_id = next(
        item["id"]
        for item in client.get("/admin/api/feedback", headers=admin_headers()).json()["items"]
    )
    client.patch(
        f"/admin/api/feedback/{feedback_id}",
        json={"status": "resolved"},
        headers=admin_headers(),
    )
    with db.connect() as connection:
        assert feedback.purge_older_than(connection, days=-1) == 1
        archived = feedback.list_archive(connection)
        assert len(archived) == 1
        row = feedback.restore_archive(connection, archived[0]["archive_id"])
        assert row["retention_started_at"] is not None
        # 刚恢复，180 天内不应再次归档
        assert feedback.purge_older_than(connection, 180) == 0
        assert feedback.get_by_public_id(connection, created["public_id"]) is not None


def test_admin_archive_search_by_id_and_text(tmp_path, monkeypatch):
    client = make_client(tmp_path, monkeypatch)
    created = submit(client, visibility="public", title="设置页闪退", body="打开设置就闪退")
    feedback_id = next(
        item["id"]
        for item in client.get("/admin/api/feedback", headers=admin_headers()).json()["items"]
    )
    client.patch(
        f"/admin/api/feedback/{feedback_id}",
        json={"status": "resolved"},
        headers=admin_headers(),
    )
    with db.connect() as connection:
        feedback.purge_older_than(connection, days=-1)
    response = client.get(
        "/admin/api/feedback/archive",
        params={"q": created["public_id"]},
        headers=admin_headers(),
    )
    assert response.status_code == 200, response.text
    by_id = response.json()["items"]
    assert [item["public_id"] for item in by_id] == [created["public_id"]]
    by_text = client.get(
        "/admin/api/feedback/archive",
        params={"q": "闪退"},
        headers=admin_headers(),
    ).json()["items"]
    assert [item["public_id"] for item in by_text] == [created["public_id"]]
