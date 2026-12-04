import io
import os
import tempfile

import pytest
from PIL import Image

TMP = tempfile.mkdtemp(prefix="rm-feedback-test-")
os.environ["FEEDBACK_DATA_DIR"] = TMP
os.environ["TELEMETRY_ADMIN_TOKEN"] = "test-admin-token"  # 与 #638 共用同一管理员令牌
os.environ["FEEDBACK_DB_PATH"] = os.path.join(TMP, "feedback.db")
os.environ["FEEDBACK_IMAGE_DIR"] = os.path.join(TMP, "images")

from fastapi.testclient import TestClient  # noqa: E402

from app import db, main  # noqa: E402

ADMIN = {"Authorization": "Bearer test-admin-token"}


@pytest.fixture()
def client():
    main.limiter.reset()
    with TestClient(main.app) as test_client:
        # 每个用例从干净库开始：用例之间不共享反馈，也不共享限流额度
        with db.transaction() as conn:
            for table in ("feedback_image", "feedback_message", "feedback", "devices", "announcement"):
                conn.execute(f"DELETE FROM {table}")
            conn.execute("UPDATE meta SET value = '10254' WHERE key = 'seq'")
        for stale in db.IMAGE_DIR.glob("*.jpg"):
            stale.unlink()
        yield test_client


@pytest.fixture()
def credential(client):
    response = client.post("/v1/session")
    assert response.status_code == 200
    token = response.json()["credential"]
    assert token.startswith("fbk_")
    return token


def auth(token):
    return {"X-Feedback-Token": token}


def png_bytes(size=(64, 48), color=(200, 40, 40)):
    buffer = io.BytesIO()
    Image.new("RGB", size, color).save(buffer, format="PNG")
    return buffer.getvalue()


def submit(client, token, *, title="启动闪退", body="冷启动后立即崩溃，机型小米 13", visibility="private",
           images=None, diagnostics=None, contact=None):
    data = {
        "type": "bug",
        "title": title,
        "body": body,
        "visibility": visibility,
    }
    if contact:
        data["contact"] = contact
    if diagnostics:
        data["diagnostics"] = diagnostics
    files = [("images", (f"shot{i}.png", raw, "image/png")) for i, raw in enumerate(images or [])]
    return client.post("/v1/feedback", data=data, files=files or None, headers=auth(token))


def test_health(client):
    assert client.get("/v1/health").json()["ok"] is True


def test_policy_exposes_retention(client):
    payload = client.get("/v1/policy").json()
    assert payload["resolved_days"] >= 7
    assert "公开反馈需用户主动授权" in payload["public_rule"]


def test_session_restore_reflects_feedback_count(client, credential):
    submit(client, credential)
    restored = client.post("/v1/session/restore", json={"credential": credential})
    assert restored.status_code == 200
    assert restored.json()["feedback_count"] == 1
    assert client.post("/v1/session/restore", json={"credential": "fbk_" + "x" * 40}).status_code == 404


def test_private_feedback_is_invisible_to_others_and_anonymous(client, credential):
    created = submit(client, credential).json()
    assert created["no"].startswith("F")
    assert created["public_state"] == "none"
    # 公开信息流里没有它
    feed = client.get("/v1/feedback?scope=public").json()
    assert all(item["no"] != created["no"] for item in feed["items"])
    # 别人拿编号也读不到
    assert client.get(f"/v1/feedback/{created['no']}").status_code == 404
    other = client.post("/v1/session").json()["credential"]
    assert client.get(f"/v1/feedback/{created['no']}", headers=auth(other)).status_code == 404
    # 自己能读到
    mine = client.get("/v1/feedback?scope=mine", headers=auth(credential)).json()
    assert [item["no"] for item in mine["items"]] == [created["no"]]


def test_public_requires_review_then_appears(client, credential):
    created = submit(client, credential, visibility="public", contact="me@example.com").json()
    assert created["public_state"] == "pending"
    assert client.get("/v1/feedback?scope=public").json()["total"] == 0
    approved = client.post(f"/v1/admin/feedback/{created['no']}/public", json={"action": "approve"}, headers=ADMIN)
    assert approved.json()["public_state"] == "approved"
    feed = client.get("/v1/feedback?scope=public").json()
    assert [item["no"] for item in feed["items"]] == [created["no"]]
    # 联系方式不随公开信息流下发
    assert "contact" not in feed["items"][0]
    assert "diagnostics" not in feed["items"][0]


def test_user_can_request_public_and_withdraw(client, credential):
    no = submit(client, credential).json()["no"]
    assert client.post(f"/v1/feedback/{no}/public", json={"action": "request"},
                       headers=auth(credential)).json()["public_state"] == "pending"
    assert client.post(f"/v1/feedback/{no}/public", json={"action": "withdraw"},
                       headers=auth(credential)).json()["public_state"] == "none"


def test_images_are_reencoded_and_exif_stripped(client, credential):
    created = submit(client, credential, images=[png_bytes()]).json()
    assert len(created["images"]) == 1
    image = created["images"][0]
    assert image["width"] == 64 and image["height"] == 48
    assert image["url"].endswith(".jpg")
    # 私密附件别人拿不到
    assert client.get(image["url"]).status_code == 404
    own = client.get(image["url"], headers=auth(credential))
    assert own.status_code == 200
    assert own.headers["content-type"] == "image/jpeg"
    assert own.headers["cache-control"] == "no-store"
    assert own.content[:2] == b"\xff\xd8"


def test_non_image_upload_rejected(client, credential):
    response = client.post(
        "/v1/feedback",
        data={"type": "bug", "title": "假图片", "body": "这是一个伪装成图片的文本文件", "visibility": "private"},
        files=[("images", ("fake.png", b"not an image at all", "image/png"))],
        headers=auth(credential),
    )
    assert response.status_code == 415


def test_text_limits_and_validation(client, credential):
    assert submit(client, credential, title="x").status_code == 422
    assert submit(client, credential, body="短").status_code == 422
    long_title = "标" * 300
    created = submit(client, credential, title=long_title).json()
    assert len(created["title"]) == 120


def test_rate_limit_blocks_sixth_submit(client, credential):
    for index in range(5):
        assert submit(client, credential, title=f"问题 {index} 描述").status_code == 200
    blocked = submit(client, credential, title="第六个问题描述")
    assert blocked.status_code == 429


def test_admin_endpoints_require_token(client):
    assert client.get("/v1/admin/stats").status_code == 401
    assert client.get("/v1/admin/stats", headers={"Authorization": "Bearer wrong"}).status_code == 403
    assert client.get("/v1/admin/stats", headers=ADMIN).status_code == 200


def test_reply_and_status_update_create_timeline(client, credential):
    no = submit(client, credential).json()["no"]
    client.post(f"/v1/admin/feedback/{no}/reply", json={"body": "已复现，正在修", "public": True}, headers=ADMIN)
    client.post(f"/v1/admin/feedback/{no}/status", json={"status": "resolved", "resolved_version": "2.1.0"}, headers=ADMIN)
    detail = client.get(f"/v1/feedback/{no}", headers=auth(credential)).json()
    assert detail["status"] == "resolved"
    assert detail["resolved_version"] == "2.1.0"
    authors = [m["author"] for m in detail["messages"]]
    assert "dev" in authors and "system" in authors


def test_delete_purges_images(client, credential):
    created = submit(client, credential, images=[png_bytes()]).json()
    name = created["images"][0]["url"].split("/")[-1]
    path = db.IMAGE_DIR / name
    assert path.exists()
    assert client.delete(f"/v1/feedback/{created['no']}", headers=auth(credential)).status_code == 200
    assert not path.exists()
    assert client.get(f"/v1/feedback/{created['no']}", headers=auth(credential)).status_code == 404


def test_export_redacts_contact_and_secrets(client, credential):
    submit(client, credential, body="崩溃了，联系我 13800138000 或 dev@example.com，key 是 sk-abcdefghijklmnop",
           contact="13800138000")
    exported = client.get("/v1/admin/export?since_days=7", headers=ADMIN).json()
    assert exported["count"] == 1
    blob = exported["feedback"][0]["body"]
    assert "13800138000" not in blob and "dev@example.com" not in blob and "sk-abcdef" not in blob
    assert "contact" not in exported["feedback"][0]


def test_retention_purges_expired_rows(client, credential):
    no = submit(client, credential).json()["no"]
    with db.transaction() as conn:
        conn.execute("UPDATE feedback SET created_at = '2020-01-01T00:00:00Z', status = 'resolved'")
        deleted = main.purge_expired(conn)
    assert deleted == 1
    assert client.get(f"/v1/feedback/{no}", headers=auth(credential)).status_code == 404


def test_report_three_times_hides_public_post(client, credential):
    no = submit(client, credential, visibility="public").json()["no"]
    client.post(f"/v1/admin/feedback/{no}/public", json={"action": "approve"}, headers=ADMIN)
    for _ in range(3):
        assert client.post(f"/v1/feedback/{no}/report", json={"reason": "spam"}).status_code == 200
    assert client.get(f"/v1/feedback/{no}").status_code == 404


def test_diagnostics_whitelist_drops_unknown_fields(client, credential):
    payload = '{"app_version":"2.1.0","sdk_major":36,"abi":"arm64-v8a","device_tier":2,' \
              '"metrics":{"startup_ms":812,"jank_ratio":0.02,"secret_note":"leak"},' \
              '"free_text":"用户隐私"}'
    created = submit(client, credential, diagnostics=payload).json()
    diag = created["diagnostics"]
    assert diag["app_version"] == "2.1.0"
    assert diag["metrics"] == {"startup_ms": 812.0, "jank_ratio": 0.02}
    assert "free_text" not in diag
    assert "secret_note" not in diag["metrics"]


def test_announcements_feed(client):
    created = client.post("/v1/admin/announcements", json={
        "kind": "announcement", "title": "2.1.0 更新公告",
        "body": "本版本进入收尾阶段，重点优化记忆与反馈体验。", "pinned": True,
    }, headers=ADMIN)
    assert created.status_code == 200
    items = client.get("/v1/announcements").json()["items"]
    assert items[0]["title"] == "2.1.0 更新公告"
    assert items[0]["pinned"] is True
