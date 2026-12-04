"""帮助与反馈服务端（#695）。

与 telemetry-server 同机部署、同一套 nginx/HTTPS，但进程、容器、数据库、图片目录、
保留策略全部独立；不含任何匿名诊断数据，也不做跨库关联。

隐私与安全要点（对应 #695 第十一条）：

- 身份是客户端本地保存的随机凭证，服务端只存 sha256；凭证丢了就是新身份，
  可用「恢复凭证」找回（客户端提供复制/粘贴）。
- 公开编号（F10255）可与凭证无关地枚举，但私密内容一律要求凭证，读不到别人。
- 联系方式、技术诊断、私密图片永远不进公开信息流。
- 图片重编码后落盘，随机文件名，读接口鉴权；删除反馈时文件一起删。
- 不写 IP、UA、访问日志（uvicorn --no-access-log），限流键只存在内存里。
"""

from __future__ import annotations

import asyncio
import hashlib
import hmac
import json
import os
import re
import secrets
import sqlite3
from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone
from typing import Annotated, Any

from fastapi import (
    Depends,
    FastAPI,
    File,
    Form,
    Header,
    HTTPException,
    Query,
    Request,
    Response,
    UploadFile,
)
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse
from pydantic import BaseModel, Field

from . import db, images as img
from .sanitize import RateLimiter, clean_text, redact

APP_VERSION = re.compile(r"^\d{1,3}\.\d{1,3}\.\d{1,3}(-[0-9A-Za-z.]{1,32})?$")
ABIS = {"arm64-v8a", "x86_64", "armeabi-v7a"}
TYPES = {"bug", "feature", "ui", "perf", "other"}
STATUSES = {"pending", "accepted", "in_progress", "resolved", "wontfix"}
PUBLIC_STATES = {"none", "pending", "approved", "rejected"}
VISIBILITIES = {"private", "public"}
DIAG_METRIC_KEYS = {
    "startup_ms",
    "first_frame_ms",
    "jank_ratio",
    "mem_mb",
    "db_size_mb",
    "chat_count_bucket",
    "crash_count",
    "anr_count",
    "apk_mb",
}
ADMIN_TOKEN = os.environ.get("FEEDBACK_ADMIN_TOKEN", "") or os.environ.get("TELEMETRY_ADMIN_TOKEN", "")
MAX_BODY = 5000
MAX_TITLE = 120
MAX_CONTACT = 120
MAX_MESSAGE = 2000

limiter = RateLimiter()
_ADMIN_HTML = os.path.join(os.path.dirname(__file__), "admin.html")


def now_iso() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def hash_credential(credential: str) -> str:
    return hashlib.sha256(credential.encode("utf-8")).hexdigest()


def client_key(request: Request) -> str:
    """限流用的短期键：IP 的哈希只在内存里活一小时，不落盘、不进日志。"""
    host = request.client.host if request.client else "unknown"
    return hashlib.sha256(host.encode("utf-8")).hexdigest()[:16]


def parse_diagnostics(raw: str | None) -> dict[str, Any] | None:
    """只收白名单粗粒度指标，未知字段整条丢弃——客户端和第三方都可能乱填。"""
    if not raw:
        return None
    try:
        payload = json.loads(raw)
    except ValueError:
        return None
    if not isinstance(payload, dict):
        return None
    out: dict[str, Any] = {}
    version = payload.get("app_version")
    if isinstance(version, str) and APP_VERSION.match(version.strip()):
        out["app_version"] = version.strip()
    sdk = payload.get("sdk_major")
    if isinstance(sdk, int) and 26 <= sdk <= 99:
        out["sdk_major"] = sdk
    abi = payload.get("abi")
    if isinstance(abi, str) and abi in ABIS:
        out["abi"] = abi
    tier = payload.get("device_tier")
    if isinstance(tier, int) and 1 <= tier <= 4:
        out["device_tier"] = tier
    metrics = payload.get("metrics")
    if isinstance(metrics, dict):
        clean: dict[str, float] = {}
        for key, value in metrics.items():
            if key in DIAG_METRIC_KEYS and isinstance(value, (int, float)) and not isinstance(value, bool):
                if 0 <= float(value) <= 10_000_000:
                    clean[key] = round(float(value), 2)
        if clean:
            out["metrics"] = clean
    return out or None


def retention_policy(conn: sqlite3.Connection) -> dict[str, int]:
    def value(key: str) -> int:
        try:
            return int(db.get_meta(conn, key) or 0)
        except (TypeError, ValueError):
            return 0

    return {
        "resolved_days": value("retention_days") or 180,
        "unresolved_days": value("retention_days_unresolved") or 365,
    }


def purge_expired(conn: sqlite3.Connection) -> int:
    """按保留策略真删：行 + 时间线 + 附件文件。返回删除条数。"""
    policy = retention_policy(conn)
    now = datetime.now(timezone.utc)
    resolved_cutoff = (now - timedelta(days=policy["resolved_days"])).isoformat()
    unresolved_cutoff = (now - timedelta(days=policy["unresolved_days"])).isoformat()
    rows = conn.execute(
        "SELECT id FROM feedback WHERE "
        "(status IN ('resolved','wontfix') AND created_at < ?) OR (created_at < ?)",
        (resolved_cutoff, unresolved_cutoff),
    ).fetchall()
    for row in rows:
        delete_feedback(conn, int(row["id"]))
    return len(rows)


def delete_feedback(conn: sqlite3.Connection, feedback_id: int) -> None:
    names = [r["name"] for r in conn.execute(
        "SELECT name FROM feedback_image WHERE feedback_id = ?", (feedback_id,)
    ).fetchall()]
    conn.execute("DELETE FROM feedback_image WHERE feedback_id = ?", (feedback_id,))
    conn.execute("DELETE FROM feedback_message WHERE feedback_id = ?", (feedback_id,))
    conn.execute("DELETE FROM feedback WHERE id = ?", (feedback_id,))
    for name in names:
        path = db.IMAGE_DIR / name
        try:
            path.unlink()
        except FileNotFoundError:
            pass


def images_of(conn: sqlite3.Connection, feedback_id: int) -> list[dict[str, Any]]:
    rows = conn.execute(
        "SELECT name, mime, bytes, width, height FROM feedback_image "
        "WHERE feedback_id = ? ORDER BY sort_order, id",
        (feedback_id,),
    ).fetchall()
    return [
        {
            "url": f"/v1/images/{r['name']}",
            "width": r["width"],
            "height": r["height"],
            "bytes": r["bytes"],
        }
        for r in rows
    ]


def messages_of(conn: sqlite3.Connection, feedback_id: int, *, public_only: bool) -> list[dict[str, Any]]:
    sql = "SELECT id, author, body, public, created_at FROM feedback_message WHERE feedback_id = ?"
    if public_only:
        sql += " AND public = 1"
    sql += " ORDER BY id"
    rows = conn.execute(sql, (feedback_id,)).fetchall()
    return [
        {
            "id": r["id"],
            "author": r["author"],
            "body": r["body"],
            "created_at": r["created_at"],
        }
        for r in rows
    ]


def feedback_json(
    conn: sqlite3.Connection,
    row: sqlite3.Row,
    *,
    owner: bool,
    nickname: str | None = None,
) -> dict[str, Any]:
    public = row["public_state"] == "approved"
    payload: dict[str, Any] = {
        "no": row["public_no"],
        "type": row["type"],
        "title": row["title"] if (owner or public) else redact(row["title"]),
        "body": row["body"] if owner else redact(row["body"]),
        "status": row["status"],
        "visibility": row["visibility"],
        "public_state": row["public_state"],
        "pinned": bool(row["pinned"]),
        "helpful": row["helpful"],
        "created_at": row["created_at"],
        "updated_at": row["updated_at"],
        "resolved_version": row["resolved_version"],
        "nickname": nickname or "匿名用户",
        "images": images_of(conn, row["id"]) if (owner or public) else [],
        "messages": messages_of(conn, row["id"], public_only=not owner),
        "is_owner": owner,
    }
    if owner:
        payload["contact"] = row["contact"]
        payload["diagnostics"] = json.loads(row["diagnostics"]) if row["diagnostics"] else None
    return payload


def device_row(conn: sqlite3.Connection, token: str) -> sqlite3.Row | None:
    if not token:
        return None
    return conn.execute(
        "SELECT * FROM devices WHERE cred_hash = ?", (hash_credential(token),)
    ).fetchone()


def require_device(conn: sqlite3.Connection, token: str) -> sqlite3.Row:
    row = device_row(conn, token)
    if row is None:
        raise HTTPException(status_code=401, detail="凭证无效，请在「我的」里重新复制反馈凭证")
    conn.execute("UPDATE devices SET last_seen = ? WHERE id = ?", (now_iso(), row["id"]))
    return row


def require_admin(authorization: Annotated[str | None, Header()] = None) -> None:
    if not ADMIN_TOKEN:
        raise HTTPException(status_code=503, detail="管理后台未启用")
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="需要管理员令牌")
    if not hmac.compare_digest(authorization[7:].strip(), ADMIN_TOKEN):
        raise HTTPException(status_code=403, detail="管理员令牌不正确")


def notify_system(conn: sqlite3.Connection, feedback_id: int, body: str, *, public: bool = True) -> None:
    conn.execute(
        "INSERT INTO feedback_message(feedback_id, author, body, public, created_at) "
        "VALUES(?, 'system', ?, ?, ?)",
        (feedback_id, body, 1 if public else 0, now_iso()),
    )


def announce_row_json(row: sqlite3.Row) -> dict[str, Any]:
    return {
        "no": row["public_no"],
        "kind": row["kind"],
        "title": row["title"],
        "body": row["body"],
        "version": row["version"],
        "url": row["url"],
        "pinned": bool(row["pinned"]),
        "created_at": row["created_at"],
    }


async def _retention_loop() -> None:
    while True:
        try:
            with db.transaction() as conn:
                deleted = purge_expired(conn)
            if deleted:
                print(f"[retention] purged {deleted} feedback rows")
        except Exception as exc:  # 清理失败不能拖垮服务
            print(f"[retention] failed: {type(exc).__name__}")
        await asyncio.sleep(6 * 60 * 60)


@asynccontextmanager
async def lifespan(_: FastAPI):
    db.init()
    task = asyncio.create_task(_retention_loop())
    try:
        yield
    finally:
        task.cancel()


app = FastAPI(title="RM Feedback", docs_url=None, redoc_url=None, openapi_url=None, lifespan=lifespan)


@app.middleware("http")
async def security_headers(request: Request, call_next):
    response = await call_next(request)
    response.headers["X-Content-Type-Options"] = "nosniff"
    response.headers["Referrer-Policy"] = "no-referrer"
    if request.url.path.startswith("/admin"):
        response.headers["Content-Security-Policy"] = (
            "default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; "
            "script-src 'self' 'unsafe-inline'; frame-ancestors 'none'"
        )
    return response


@app.get("/v1/health")
def health() -> dict[str, Any]:
    with db.connect() as conn:
        total = conn.execute("SELECT COUNT(*) AS c FROM feedback").fetchone()["c"]
    return {"ok": True, "feedback_total": total}


@app.get("/v1/policy")
def policy() -> dict[str, Any]:
    with db.connect() as conn:
        p = retention_policy(conn)
    return {
        "resolved_days": p["resolved_days"],
        "unresolved_days": p["unresolved_days"],
        "collect": ["反馈类型", "标题", "描述", "用户主动选择的截图", "选填联系方式"],
        "optional": ["技术诊断（默认关闭，可预览）"],
        "receiver": "RikkaHub-M 开发团队自建服务器",
        "purpose": "定位问题、答复反馈、改进产品",
        "delete": "反馈详情内可随时删除，附件同删；到期自动清理",
        "public_rule": "公开反馈需用户主动授权并通过审核，联系方式与诊断信息永不公开",
    }


# ---------------------------------------------------------------- 身份与凭证


class RestoreIn(BaseModel):
    credential: str = Field(min_length=20, max_length=200)


@app.post("/v1/session")
def create_session(request: Request) -> dict[str, Any]:
    if not limiter.allow(f"sess:{client_key(request)}", 10, 3600):
        raise HTTPException(status_code=429, detail="请求过于频繁，请稍后再试")
    credential = "fbk_" + secrets.token_urlsafe(32)
    stamp = now_iso()
    with db.transaction() as conn:
        conn.execute(
            "INSERT INTO devices(cred_hash, created_at, last_seen) VALUES(?, ?, ?)",
            (hash_credential(credential), stamp, stamp),
        )
    return {"credential": credential, "created_at": stamp}


@app.post("/v1/session/restore")
def restore_session(payload: RestoreIn, request: Request) -> dict[str, Any]:
    if not limiter.allow(f"restore:{client_key(request)}", 20, 3600):
        raise HTTPException(status_code=429, detail="请求过于频繁，请稍后再试")
    with db.transaction() as conn:
        row = device_row(conn, payload.credential.strip())
        if row is None:
            raise HTTPException(status_code=404, detail="凭证不存在或已失效")
        count = conn.execute(
            "SELECT COUNT(*) AS c FROM feedback WHERE device_id = ?", (row["id"],)
        ).fetchone()["c"]
    return {"ok": True, "feedback_count": count, "created_at": row["created_at"]}


# ---------------------------------------------------------------- 公告与帮助


@app.get("/v1/announcements")
def list_announcements(
    kind: str | None = None,
    page: int = Query(1, ge=1),
    size: int = Query(20, ge=1, le=50),
) -> dict[str, Any]:
    with db.connect() as conn:
        where = "published = 1"
        params: list[Any] = []
        if kind in {"announcement", "help", "faq"}:
            where += " AND kind = ?"
            params.append(kind)
        total = conn.execute(f"SELECT COUNT(*) AS c FROM announcement WHERE {where}", params).fetchone()["c"]
        rows = conn.execute(
            f"SELECT * FROM announcement WHERE {where} ORDER BY pinned DESC, created_at DESC "
            "LIMIT ? OFFSET ?",
            [*params, size, (page - 1) * size],
        ).fetchall()
    return {"total": total, "page": page, "size": size, "items": [announce_row_json(r) for r in rows]}


# ---------------------------------------------------------------- 反馈列表


@app.get("/v1/feedback")
def list_feedback(
    request: Request,
    scope: str = Query("public", pattern="^(public|mine)$"),
    page: int = Query(1, ge=1),
    size: int = Query(10, ge=1, le=30),
    q: str | None = None,
    type: str | None = None,
    status: str | None = None,
    sort: str = Query("latest", pattern="^(latest|hot|resolved)$"),
    x_feedback_token: Annotated[str | None, Header()] = None,
) -> dict[str, Any]:
    with db.connect() as conn:
        params: list[Any] = []
        if scope == "mine":
            device = require_device(conn, x_feedback_token or "")
            where = "device_id = ?"
            params.append(device["id"])
        else:
            where = "public_state = 'approved'"
        if type in TYPES:
            where += " AND type = ?"
            params.append(type)
        if status in STATUSES:
            where += " AND status = ?"
            params.append(status)
        if q:
            needle = clean_text(q, 60, multiline=False)
            if needle:
                where += " AND (title LIKE ? ESCAPE '\\' OR body LIKE ? ESCAPE '\\')"
                pattern = f"%{needle.replace(chr(92), chr(92) * 2).replace('%', chr(92) + '%').replace('_', chr(92) + '_')}%"
                params.extend([pattern, pattern])
        order = {
            "latest": "created_at DESC, id DESC",
            "hot": "helpful DESC, created_at DESC",
            "resolved": "CASE WHEN status = 'resolved' THEN 0 ELSE 1 END, created_at DESC",
        }[sort]
        total = conn.execute(f"SELECT COUNT(*) AS c FROM feedback WHERE {where}", params).fetchone()["c"]
        rows = conn.execute(
            f"SELECT * FROM feedback WHERE {where} ORDER BY {order} LIMIT ? OFFSET ?",
            [*params, size, (page - 1) * size],
        ).fetchall()
        items = [
            feedback_json(conn, row, owner=(scope == "mine"),
                          nickname="RM 官方" if row["pinned"] and scope == "public" else None)
            for row in rows
        ]
    return {"total": total, "page": page, "size": size, "items": items}


@app.get("/v1/feedback/{no}")
def get_feedback(
    no: str,
    x_feedback_token: Annotated[str | None, Header()] = None,
) -> dict[str, Any]:
    with db.connect() as conn:
        row = conn.execute("SELECT * FROM feedback WHERE public_no = ?", (no,)).fetchone()
        if row is None:
            raise HTTPException(status_code=404, detail="反馈不存在或已删除")
        device = device_row(conn, x_feedback_token or "")
        owner = device is not None and device["id"] == row["device_id"]
        if not owner and row["public_state"] != "approved":
            raise HTTPException(status_code=404, detail="反馈不存在或未公开")
        return feedback_json(conn, row, owner=owner)


# ---------------------------------------------------------------- 提交反馈


@app.post("/v1/feedback")
async def create_feedback(
    request: Request,
    type: Annotated[str, Form()],
    title: Annotated[str, Form()],
    body: Annotated[str, Form()],
    visibility: Annotated[str, Form()] = "private",
    contact: Annotated[str | None, Form()] = None,
    diagnostics: Annotated[str | None, Form()] = None,
    images: Annotated[list[UploadFile] | None, File()] = None,
    x_feedback_token: Annotated[str | None, Header()] = None,
) -> dict[str, Any]:
    if type not in TYPES:
        raise HTTPException(status_code=422, detail="反馈类型不合法")
    if visibility not in VISIBILITIES:
        raise HTTPException(status_code=422, detail="公开范围不合法")
    clean_title = clean_text(title, MAX_TITLE, multiline=False)
    clean_body = clean_text(body, MAX_BODY)
    if len(clean_title) < 2:
        raise HTTPException(status_code=422, detail="标题太短（至少 2 个字）")
    if len(clean_body) < 5:
        raise HTTPException(status_code=422, detail="描述太短（至少 5 个字）")

    files = images or []
    if len(files) > img.MAX_IMAGES:
        raise HTTPException(status_code=422, detail=f"最多 {img.MAX_IMAGES} 张图片")

    prepared: list[tuple[bytes, str, int, int]] = []
    total = 0
    for upload in files:
        raw = await upload.read(img.MAX_IMAGE_BYTES + 1)
        total += len(raw)
        if total > img.MAX_TOTAL_BYTES:
            raise HTTPException(status_code=413, detail="图片总大小超过 8 MB")
        try:
            prepared.append(img.normalize(raw))
        except img.ImageRejected as exc:
            raise HTTPException(status_code=415, detail=str(exc)) from exc

    with db.transaction() as conn:
        device = require_device(conn, x_feedback_token or "")
        if not limiter.allow(f"fb:{device['id']}", 5, 3600):
            raise HTTPException(status_code=429, detail="提交太频繁，请一小时后再试")
        if not limiter.allow(f"fbip:{client_key(request)}", 20, 3600):
            raise HTTPException(status_code=429, detail="提交太频繁，请稍后再试")

        diag = parse_diagnostics(diagnostics)
        stamp = now_iso()
        public_no = db.next_public_no(conn)
        state = "pending" if visibility == "public" else "none"
        cursor = conn.execute(
            "INSERT INTO feedback(public_no, device_id, type, title, body, contact, visibility, "
            "public_state, status, app_version, sdk_major, abi, device_tier, diagnostics, "
            "created_at, updated_at) VALUES(?,?,?,?,?,?,?,?,'pending',?,?,?,?,?,?,?)",
            (
                public_no,
                device["id"],
                type,
                clean_title,
                clean_body,
                clean_text(contact, MAX_CONTACT, multiline=False) or None,
                visibility,
                state,
                (diag or {}).get("app_version"),
                (diag or {}).get("sdk_major"),
                (diag or {}).get("abi"),
                (diag or {}).get("device_tier"),
                json.dumps(diag, ensure_ascii=False) if diag else None,
                stamp,
                stamp,
            ),
        )
        feedback_id = int(cursor.lastrowid)
        for index, (data, mime, width, height) in enumerate(prepared):
            name = img.new_name()
            (db.IMAGE_DIR / name).write_bytes(data)
            conn.execute(
                "INSERT INTO feedback_image(feedback_id, name, mime, bytes, width, height, "
                "sort_order, created_at) VALUES(?,?,?,?,?,?,?,?)",
                (feedback_id, name, mime, len(data), width, height, index, stamp),
            )
        notify_system(conn, feedback_id, "反馈已提交，等待开发者受理。")
        row = conn.execute("SELECT * FROM feedback WHERE id = ?", (feedback_id,)).fetchone()
        payload = feedback_json(conn, row, owner=True)

    return payload


# ---------------------------------------------------------------- 详情内的动作


class MessageIn(BaseModel):
    body: str = Field(min_length=1, max_length=MAX_MESSAGE)


class PublicActionIn(BaseModel):
    action: str = Field(pattern="^(request|withdraw)$")


class ReportIn(BaseModel):
    reason: str = Field(default="", max_length=200)


def _owned(conn: sqlite3.Connection, no: str, token: str | None) -> tuple[sqlite3.Row, sqlite3.Row]:
    device = require_device(conn, token or "")
    row = conn.execute("SELECT * FROM feedback WHERE public_no = ?", (no,)).fetchone()
    if row is None or row["device_id"] != device["id"]:
        # 不区分「不存在」与「不是你的」，避免枚举探测
        raise HTTPException(status_code=404, detail="反馈不存在或已删除")
    return row, device


@app.post("/v1/feedback/{no}/messages")
def add_message(
    no: str,
    payload: MessageIn,
    x_feedback_token: Annotated[str | None, Header()] = None,
) -> dict[str, Any]:
    text = clean_text(payload.body, MAX_MESSAGE)
    if len(text) < 2:
        raise HTTPException(status_code=422, detail="补充内容太短")
    with db.transaction() as conn:
        row, _ = _owned(conn, no, x_feedback_token)
        if not limiter.allow(f"msg:{row['id']}", 20, 3600):
            raise HTTPException(status_code=429, detail="补充太频繁，请稍后再试")
        conn.execute(
            "INSERT INTO feedback_message(feedback_id, author, body, public, created_at) "
            "VALUES(?, 'user', ?, 1, ?)",
            (row["id"], text, now_iso()),
        )
        conn.execute("UPDATE feedback SET updated_at = ? WHERE id = ?", (now_iso(), row["id"]))
    return {"ok": True}


@app.post("/v1/feedback/{no}/public")
def set_public(
    no: str,
    payload: PublicActionIn,
    x_feedback_token: Annotated[str | None, Header()] = None,
) -> dict[str, Any]:
    with db.transaction() as conn:
        row, _ = _owned(conn, no, x_feedback_token)
        if payload.action == "request":
            if row["public_state"] == "approved":
                return {"ok": True, "public_state": "approved"}
            conn.execute(
                "UPDATE feedback SET visibility = 'public', public_state = 'pending', "
                "updated_at = ? WHERE id = ?",
                (now_iso(), row["id"]),
            )
            notify_system(conn, row["id"], "已申请公开，等待审核；联系方式和技术诊断不会公开。")
            state = "pending"
        else:
            conn.execute(
                "UPDATE feedback SET visibility = 'private', public_state = 'none', "
                "updated_at = ? WHERE id = ?",
                (now_iso(), row["id"]),
            )
            notify_system(conn, row["id"], "已撤回公开展示。")
            state = "none"
    return {"ok": True, "public_state": state}


@app.post("/v1/feedback/{no}/report")
def report_feedback(no: str, payload: ReportIn, request: Request) -> dict[str, Any]:
    if not limiter.allow(f"report:{client_key(request)}", 20, 86400):
        raise HTTPException(status_code=429, detail="举报太频繁")
    with db.transaction() as conn:
        row = conn.execute("SELECT * FROM feedback WHERE public_no = ?", (no,)).fetchone()
        if row is None or row["public_state"] != "approved":
            raise HTTPException(status_code=404, detail="反馈不存在")
        reports = row["reports"] + 1
        conn.execute("UPDATE feedback SET reports = ? WHERE id = ?", (reports, row["id"]))
        if reports >= 3:  # 三条举报先下架，等人工复核
            conn.execute("UPDATE feedback SET public_state = 'pending' WHERE id = ?", (row["id"],))
    return {"ok": True}


@app.post("/v1/feedback/{no}/helpful")
def mark_helpful(no: str, request: Request) -> dict[str, Any]:
    if not limiter.allow(f"help:{client_key(request)}", 60, 3600):
        raise HTTPException(status_code=429, detail="操作太频繁")
    with db.transaction() as conn:
        row = conn.execute("SELECT * FROM feedback WHERE public_no = ?", (no,)).fetchone()
        if row is None or row["public_state"] != "approved":
            raise HTTPException(status_code=404, detail="反馈不存在")
        conn.execute("UPDATE feedback SET helpful = helpful + 1 WHERE id = ?", (row["id"],))
        return {"ok": True, "helpful": row["helpful"] + 1}


@app.delete("/v1/feedback/{no}")
def delete_own(no: str, x_feedback_token: Annotated[str | None, Header()] = None) -> dict[str, Any]:
    with db.transaction() as conn:
        row, _ = _owned(conn, no, x_feedback_token)
        delete_feedback(conn, int(row["id"]))
    return {"ok": True}


# ---------------------------------------------------------------- 图片


@app.get("/v1/images/{name}")
def read_image(
    name: str,
    x_feedback_token: Annotated[str | None, Header()] = None,
) -> Response:
    if not re.fullmatch(r"[0-9a-f]{32}\.jpg", name):
        raise HTTPException(status_code=404, detail="图片不存在")
    with db.connect() as conn:
        row = conn.execute(
            "SELECT i.feedback_id, f.device_id, f.public_state FROM feedback_image i "
            "JOIN feedback f ON f.id = i.feedback_id WHERE i.name = ?",
            (name,),
        ).fetchone()
        if row is None:
            raise HTTPException(status_code=404, detail="图片不存在")
        device = device_row(conn, x_feedback_token or "")
        owner = device is not None and device["id"] == row["device_id"]
        if not owner and row["public_state"] != "approved":
            raise HTTPException(status_code=404, detail="图片不存在")
    path = db.IMAGE_DIR / name
    if not path.exists():
        raise HTTPException(status_code=404, detail="图片不存在")
    # 公开图可被缓存；私密图一律 no-store，避免中间层留存
    cache = "public, max-age=86400" if row["public_state"] == "approved" else "no-store"
    return FileResponse(path, media_type="image/jpeg", headers={"Cache-Control": cache})


# ---------------------------------------------------------------- 管理后台


class AdminReplyIn(BaseModel):
    body: str = Field(min_length=1, max_length=MAX_MESSAGE)
    public: bool = True


class AdminStatusIn(BaseModel):
    status: str = Field(pattern="^(pending|accepted|in_progress|resolved|wontfix)$")
    resolved_version: str | None = Field(default=None, max_length=32)


class AdminPublicIn(BaseModel):
    action: str = Field(pattern="^(approve|reject|hide)$")


class AdminPinIn(BaseModel):
    pinned: bool


class AnnouncementIn(BaseModel):
    kind: str = Field(default="announcement", pattern="^(announcement|help|faq)$")
    title: str = Field(min_length=1, max_length=MAX_TITLE)
    body: str = Field(min_length=1, max_length=MAX_BODY)
    version: str | None = Field(default=None, max_length=32)
    url: str | None = Field(default=None, max_length=300)
    pinned: bool = False


@app.get("/v1/admin/stats", dependencies=[Depends(require_admin)])
def admin_stats() -> dict[str, Any]:
    with db.connect() as conn:
        by_status = {r["status"]: r["c"] for r in conn.execute(
            "SELECT status, COUNT(*) AS c FROM feedback GROUP BY status"
        ).fetchall()}
        by_type = {r["type"]: r["c"] for r in conn.execute(
            "SELECT type, COUNT(*) AS c FROM feedback GROUP BY type"
        ).fetchall()}
        pending_public = conn.execute(
            "SELECT COUNT(*) AS c FROM feedback WHERE public_state = 'pending'"
        ).fetchone()["c"]
        today = datetime.now(timezone.utc).date().isoformat()
        today_count = conn.execute(
            "SELECT COUNT(*) AS c FROM feedback WHERE created_at LIKE ?", (f"{today}%",)
        ).fetchone()["c"]
        policy_row = retention_policy(conn)
    return {
        "by_status": by_status,
        "by_type": by_type,
        "pending_public": pending_public,
        "today": today_count,
        "retention": policy_row,
    }


@app.get("/v1/admin/feedback", dependencies=[Depends(require_admin)])
def admin_list(
    status: str | None = None,
    type: str | None = None,
    public_state: str | None = None,
    q: str | None = None,
    page: int = Query(1, ge=1),
    size: int = Query(20, ge=1, le=100),
) -> dict[str, Any]:
    with db.connect() as conn:
        where = "1 = 1"
        params: list[Any] = []
        if status in STATUSES:
            where += " AND status = ?"
            params.append(status)
        if type in TYPES:
            where += " AND type = ?"
            params.append(type)
        if public_state in PUBLIC_STATES:
            where += " AND public_state = ?"
            params.append(public_state)
        if q:
            needle = clean_text(q, 60, multiline=False)
            where += " AND (title LIKE ? OR body LIKE ? OR public_no = ?)"
            params.extend([f"%{needle}%", f"%{needle}%", needle])
        total = conn.execute(f"SELECT COUNT(*) AS c FROM feedback WHERE {where}", params).fetchone()["c"]
        rows = conn.execute(
            f"SELECT * FROM feedback WHERE {where} ORDER BY created_at DESC LIMIT ? OFFSET ?",
            [*params, size, (page - 1) * size],
        ).fetchall()
        items = []
        for row in rows:
            data = feedback_json(conn, row, owner=True)
            data["reports"] = row["reports"]
            items.append(data)
    return {"total": total, "page": page, "size": size, "items": items}


@app.get("/v1/admin/feedback/{no}", dependencies=[Depends(require_admin)])
def admin_detail(no: str) -> dict[str, Any]:
    with db.connect() as conn:
        row = conn.execute("SELECT * FROM feedback WHERE public_no = ?", (no,)).fetchone()
        if row is None:
            raise HTTPException(status_code=404, detail="反馈不存在")
        data = feedback_json(conn, row, owner=True)
        data["reports"] = row["reports"]
        return data


@app.post("/v1/admin/feedback/{no}/reply", dependencies=[Depends(require_admin)])
def admin_reply(no: str, payload: AdminReplyIn) -> dict[str, Any]:
    text = clean_text(payload.body, MAX_MESSAGE)
    if len(text) < 2:
        raise HTTPException(status_code=422, detail="回复内容太短")
    with db.transaction() as conn:
        row = conn.execute("SELECT * FROM feedback WHERE public_no = ?", (no,)).fetchone()
        if row is None:
            raise HTTPException(status_code=404, detail="反馈不存在")
        conn.execute(
            "INSERT INTO feedback_message(feedback_id, author, body, public, created_at) "
            "VALUES(?, 'dev', ?, ?, ?)",
            (row["id"], text, 1 if payload.public else 0, now_iso()),
        )
        if row["status"] == "pending":
            conn.execute("UPDATE feedback SET status = 'accepted', updated_at = ? WHERE id = ?",
                         (now_iso(), row["id"]))
        else:
            conn.execute("UPDATE feedback SET updated_at = ? WHERE id = ?", (now_iso(), row["id"]))
    return {"ok": True}


@app.post("/v1/admin/feedback/{no}/status", dependencies=[Depends(require_admin)])
def admin_status(no: str, payload: AdminStatusIn) -> dict[str, Any]:
    with db.transaction() as conn:
        row = conn.execute("SELECT * FROM feedback WHERE public_no = ?", (no,)).fetchone()
        if row is None:
            raise HTTPException(status_code=404, detail="反馈不存在")
        version = clean_text(payload.resolved_version, 32, multiline=False) or None
        conn.execute(
            "UPDATE feedback SET status = ?, resolved_version = COALESCE(?, resolved_version), "
            "updated_at = ? WHERE id = ?",
            (payload.status, version, now_iso(), row["id"]),
        )
        label = {
            "pending": "待处理",
            "accepted": "已受理",
            "in_progress": "处理中",
            "resolved": "已解决",
            "wontfix": "暂不处理",
        }[payload.status]
        suffix = f"（{version}）" if version and payload.status == "resolved" else ""
        notify_system(conn, row["id"], f"处理状态更新为「{label}」{suffix}")
    return {"ok": True}


@app.post("/v1/admin/feedback/{no}/public", dependencies=[Depends(require_admin)])
def admin_public(no: str, payload: AdminPublicIn) -> dict[str, Any]:
    with db.transaction() as conn:
        row = conn.execute("SELECT * FROM feedback WHERE public_no = ?", (no,)).fetchone()
        if row is None:
            raise HTTPException(status_code=404, detail="反馈不存在")
        state = {"approve": "approved", "reject": "rejected", "hide": "pending"}[payload.action]
        conn.execute(
            "UPDATE feedback SET public_state = ?, updated_at = ? WHERE id = ?",
            (state, now_iso(), row["id"]),
        )
    return {"ok": True, "public_state": state}


@app.post("/v1/admin/feedback/{no}/pin", dependencies=[Depends(require_admin)])
def admin_pin(no: str, payload: AdminPinIn) -> dict[str, Any]:
    with db.transaction() as conn:
        row = conn.execute("SELECT * FROM feedback WHERE public_no = ?", (no,)).fetchone()
        if row is None:
            raise HTTPException(status_code=404, detail="反馈不存在")
        conn.execute("UPDATE feedback SET pinned = ? WHERE id = ?",
                     (1 if payload.pinned else 0, row["id"]))
    return {"ok": True}


@app.delete("/v1/admin/feedback/{no}", dependencies=[Depends(require_admin)])
def admin_delete(no: str) -> dict[str, Any]:
    with db.transaction() as conn:
        row = conn.execute("SELECT * FROM feedback WHERE public_no = ?", (no,)).fetchone()
        if row is None:
            raise HTTPException(status_code=404, detail="反馈不存在")
        delete_feedback(conn, int(row["id"]))
    return {"ok": True}


@app.get("/v1/admin/export", dependencies=[Depends(require_admin)])
def admin_export(
    since_days: int = Query(30, ge=1, le=365),
    include_resolved: bool = True,
) -> JSONResponse:
    """脱敏结构化导出：给 AI 归并 Bug、排优先级用。无联系方式、无图片、无凭证。"""
    cutoff = (datetime.now(timezone.utc) - timedelta(days=since_days)).isoformat()
    clauses = ["created_at >= ?"]
    params: list[Any] = [cutoff]
    if not include_resolved:
        clauses.append("status != 'resolved'")
    with db.connect() as conn:
        rows = conn.execute(
            f"SELECT * FROM feedback WHERE {' AND '.join(clauses)} ORDER BY created_at",
            params,
        ).fetchall()
        export = []
        for row in rows:
            diag = json.loads(row["diagnostics"]) if row["diagnostics"] else None
            export.append({
                "no": row["public_no"],
                "type": row["type"],
                "status": row["status"],
                "title": redact(row["title"]),
                "body": redact(row["body"]),
                "resolved_version": row["resolved_version"],
                "app_version": (diag or {}).get("app_version"),
                "sdk_major": (diag or {}).get("sdk_major"),
                "metrics": (diag or {}).get("metrics"),
                "created_at": row["created_at"],
                "messages": [
                    {"author": m["author"], "body": redact(m["body"]), "created_at": m["created_at"]}
                    for m in messages_of(conn, row["id"], public_only=False)
                ],
            })
    body = json.dumps(
        {"generated_at": now_iso(), "since_days": since_days, "count": len(export), "feedback": export},
        ensure_ascii=False,
        indent=2,
    )
    return JSONResponse(content=json.loads(body), headers={
        "Content-Disposition": 'attachment; filename="rm-feedback-export.json"'
    })


@app.get("/v1/admin/announcements", dependencies=[Depends(require_admin)])
def admin_announcements() -> dict[str, Any]:
    with db.connect() as conn:
        rows = conn.execute("SELECT * FROM announcement ORDER BY pinned DESC, created_at DESC").fetchall()
    return {"items": [announce_row_json(r) for r in rows]}


@app.post("/v1/admin/announcements", dependencies=[Depends(require_admin)])
def admin_create_announcement(payload: AnnouncementIn) -> dict[str, Any]:
    with db.transaction() as conn:
        stamp = now_iso()
        count = conn.execute("SELECT COUNT(*) AS c FROM announcement").fetchone()["c"] + 1
        public_no = f"A{10000 + count}"
        conn.execute(
            "INSERT INTO announcement(public_no, kind, title, body, version, url, pinned, "
            "published, created_at, updated_at) VALUES(?,?,?,?,?,?,?,1,?,?)",
            (
                public_no,
                payload.kind,
                clean_text(payload.title, MAX_TITLE, multiline=False),
                clean_text(payload.body, MAX_BODY),
                clean_text(payload.version, 32, multiline=False) or None,
                clean_text(payload.url, 300, multiline=False) or None,
                1 if payload.pinned else 0,
                stamp,
                stamp,
            ),
        )
    return {"ok": True, "no": public_no}


@app.post("/v1/admin/announcements/{no}", dependencies=[Depends(require_admin)])
def admin_update_announcement(no: str, payload: AnnouncementIn) -> dict[str, Any]:
    with db.transaction() as conn:
        row = conn.execute("SELECT * FROM announcement WHERE public_no = ?", (no,)).fetchone()
        if row is None:
            raise HTTPException(status_code=404, detail="公告不存在")
        conn.execute(
            "UPDATE announcement SET kind = ?, title = ?, body = ?, version = ?, url = ?, "
            "pinned = ?, updated_at = ? WHERE id = ?",
            (
                payload.kind,
                clean_text(payload.title, MAX_TITLE, multiline=False),
                clean_text(payload.body, MAX_BODY),
                clean_text(payload.version, 32, multiline=False) or None,
                clean_text(payload.url, 300, multiline=False) or None,
                1 if payload.pinned else 0,
                now_iso(),
                row["id"],
            ),
        )
    return {"ok": True}


@app.delete("/v1/admin/announcements/{no}", dependencies=[Depends(require_admin)])
def admin_delete_announcement(no: str) -> dict[str, Any]:
    with db.transaction() as conn:
        conn.execute("DELETE FROM announcement WHERE public_no = ?", (no,))
    return {"ok": True}


@app.get("/v1/admin/images/{name}")
def admin_image(name: str, token: str = "") -> Response:
    """管理后台看私密附件用：<img> 带不了 Authorization 头，所以走 query 令牌。"""
    if not ADMIN_TOKEN or not hmac.compare_digest(token, ADMIN_TOKEN):
        raise HTTPException(status_code=403, detail="管理员令牌不正确")
    if not re.fullmatch(r"[0-9a-f]{32}\.jpg", name):
        raise HTTPException(status_code=404, detail="图片不存在")
    path = db.IMAGE_DIR / name
    if not path.exists():
        raise HTTPException(status_code=404, detail="图片不存在")
    return FileResponse(path, media_type="image/jpeg", headers={"Cache-Control": "no-store"})


@app.post("/v1/admin/retention", dependencies=[Depends(require_admin)])
def admin_retention(resolved_days: int = Query(ge=7, le=3650),
                    unresolved_days: int = Query(ge=30, le=3650)) -> dict[str, Any]:
    with db.transaction() as conn:
        db.set_meta(conn, "retention_days", str(resolved_days))
        db.set_meta(conn, "retention_days_unresolved", str(unresolved_days))
    return {"ok": True, "resolved_days": resolved_days, "unresolved_days": unresolved_days}


@app.post("/v1/admin/purge", dependencies=[Depends(require_admin)])
def admin_purge() -> dict[str, Any]:
    with db.transaction() as conn:
        return {"ok": True, "deleted": purge_expired(conn)}


@app.get("/admin", response_class=HTMLResponse)
def admin_page() -> HTMLResponse:
    try:
        with open(_ADMIN_HTML, encoding="utf-8") as handle:
            return HTMLResponse(handle.read())
    except FileNotFoundError:
        return HTMLResponse("<h1>admin.html 缺失</h1>", status_code=500)
