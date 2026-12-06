"""应用内「帮助与反馈」的服务端（#695）。

与匿名统计共用同一个进程、同一个 SQLite 文件、同一个管理员令牌，但路由、表、
保留策略完全独立：反馈正文、联系方式、截图都不会进入技术诊断聚合或公开报表。

隐私与安全硬约束：

- 编号（public_id）可以给人看、可以贴进聊天，但它不能单独换到任何内容；
  查自己的反馈必须再带一次性的私密凭证（服务端只存 sha256）。
- 公开信息流只取用户显式选择公开的条目，且永远不含联系方式与截图。
- 截图只接受 JPEG/PNG/WebP，落库前按字节结构校验，并剥掉 EXIF/XMP/文本块。
- 反馈正文一律当纯文本存、纯文本出，不解析 Markdown、不执行其中的任何指令。
"""

from __future__ import annotations

import base64
import binascii
import hashlib
import hmac
import json
import re
import secrets
import struct
from datetime import datetime, timedelta, timezone
from typing import Annotated, Any, Callable

from fastapi import Depends, FastAPI, Header, HTTPException, Query, Request, Response, status
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field, field_validator, model_validator

from . import db

CATEGORIES = ("bug", "feature", "ui", "performance", "other")
VISIBILITIES = ("private", "public")
STATUSES = ("open", "replied", "resolved")

MAX_BODY_CHARS = 4000
MIN_BODY_CHARS = 4
MAX_CONTACT_CHARS = 120
MAX_TITLE_CHARS = 80
MAX_ATTACHMENTS = 3
MAX_ATTACHMENT_BYTES = 4 * 1024 * 1024
# 3 张 4 MiB 截图 base64 后约 16.8 MiB，再叠加 JSON 外壳，16 MiB 会把满额附件误拒。
MAX_REQUEST_BYTES = 24 * 1024 * 1024
MAX_DIAGNOSTICS_BYTES = 2 * 1024 * 1024
MAX_PAGE = 50

PUBLIC_ID_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"  # Crockford base32，去掉 I/L/O/U

_CONTROL = re.compile(r"[\x00-\x08\x0b\x0c\x0e-\x1f\x7f]")


def _now() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


def _token_hash(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def new_public_id() -> str:
    """随机编号：10 个 base32 字符 ≈ 50 bit，不可枚举，也不含安装标识。"""
    raw = "".join(secrets.choice(PUBLIC_ID_ALPHABET) for _ in range(10))
    return f"FB-{raw[:5]}-{raw[5:]}"


def clean_text(value: str) -> str:
    """去掉控制字符、统一换行，保留用户原文（不做 Markdown 解析）。"""
    text = value.replace("\r\n", "\n").replace("\r", "\n")
    text = _CONTROL.sub("", text)
    return "\n".join(line.rstrip() for line in text.split("\n")).strip()


# --------------------------------------------------------------------------- #
# 图片：按字节结构校验 + 去元数据，不引入 Pillow
# --------------------------------------------------------------------------- #

class ImageRejected(ValueError):
    def __init__(self, reason: str) -> None:
        super().__init__(reason)
        self.reason = reason


def _jpeg_strip(data: bytes) -> bytes:
    """保留 SOI/帧数据，丢掉 APP1（EXIF/XMP）、APP13、COM 等非必要段。"""
    if not data.startswith(b"\xff\xd8"):
        raise ImageRejected("jpeg_header")
    out = bytearray(b"\xff\xd8")
    index = 2
    while index < len(data):
        if data[index] != 0xFF:
            raise ImageRejected("jpeg_segment")
        while index < len(data) and data[index] == 0xFF:
            index += 1
        if index >= len(data):
            raise ImageRejected("jpeg_truncated")
        marker = data[index]
        index += 1
        if marker == 0xD9:  # EOI
            out += b"\xff\xd9"
            return bytes(out)
        if marker == 0xDA:  # SOS：之后是熵编码数据，整段照抄到 EOI
            out += b"\xff\xda" + data[index:]
            if not out.endswith(b"\xff\xd9"):
                raise ImageRejected("jpeg_no_eoi")
            return bytes(out)
        if marker in (0x01,) or 0xD0 <= marker <= 0xD8:
            out += b"\xff" + bytes([marker])
            continue
        if index + 2 > len(data):
            raise ImageRejected("jpeg_truncated")
        length = struct.unpack(">H", data[index : index + 2])[0]
        if length < 2 or index + length > len(data):
            raise ImageRejected("jpeg_truncated")
        segment = data[index : index + length]
        # 只保留 APP0(JFIF)；APP1(EXIF/XMP) 到 APP15、以及 COM 注释段全部丢掉
        if (0xE1 <= marker <= 0xEF) or marker == 0xFE:
            index += length
            continue
        out += b"\xff" + bytes([marker]) + segment
        index += length
    raise ImageRejected("jpeg_truncated")


_PNG_STRIP = {b"tEXt", b"zTXt", b"iTXt", b"eXIf", b"tIME", b"iCCP"}


def _png_strip(data: bytes) -> bytes:
    if not data.startswith(b"\x89PNG\r\n\x1a\n"):
        raise ImageRejected("png_header")
    out = bytearray(data[:8])
    index = 8
    seen_ihdr = False
    while index + 8 <= len(data):
        length = struct.unpack(">I", data[index : index + 4])[0]
        kind = data[index + 4 : index + 8]
        end = index + 12 + length
        if end > len(data):
            raise ImageRejected("png_truncated")
        chunk = data[index:end]
        index = end
        if kind == b"IHDR":
            seen_ihdr = True
        if kind in _PNG_STRIP:
            continue
        out += chunk
        if kind == b"IEND":
            return bytes(out)
    raise ImageRejected("png_no_iend" if seen_ihdr else "png_no_ihdr")


def _webp_strip(data: bytes) -> bytes:
    if len(data) < 12 or data[:4] != b"RIFF" or data[8:12] != b"WEBP":
        raise ImageRejected("webp_header")
    out = bytearray(b"RIFF\x00\x00\x00\x00WEBP")
    index = 12
    has_image = False
    while index + 8 <= len(data):
        fourcc = data[index : index + 4]
        size = struct.unpack("<I", data[index + 4 : index + 8])[0]
        end = index + 8 + size + (size & 1)
        if end > len(data):
            raise ImageRejected("webp_truncated")
        chunk = data[index:end]
        index = end
        if fourcc in (b"EXIF", b"XMP ", b"ICCP"):
            continue
        if fourcc in (b"VP8 ", b"VP8L", b"VP8X"):
            has_image = True
        out += chunk
    if not has_image:
        raise ImageRejected("webp_no_image")
    struct.pack_into("<I", out, 4, len(out) - 8)
    return bytes(out)


def sanitize_image(raw: bytes) -> tuple[str, bytes]:
    """返回 (mime, 去元数据后的字节)。类型只看真实内容，不信客户端声明。"""
    if len(raw) > MAX_ATTACHMENT_BYTES:
        raise ImageRejected("too_large")
    if len(raw) < 64:
        raise ImageRejected("too_small")
    if raw.startswith(b"\xff\xd8"):
        return "image/jpeg", _jpeg_strip(raw)
    if raw.startswith(b"\x89PNG\r\n\x1a\n"):
        return "image/png", _png_strip(raw)
    if raw[:4] == b"RIFF" and raw[8:12] == b"WEBP":
        return "image/webp", _webp_strip(raw)
    raise ImageRejected("unsupported_type")


# --------------------------------------------------------------------------- #
# 入参
# --------------------------------------------------------------------------- #

class AttachmentIn(BaseModel):
    mime: str = Field(default="", max_length=64)
    data_base64: str = Field(min_length=1, max_length=6_000_000)


class FeedbackIn(BaseModel):
    category: str = Field(max_length=16)
    title: str | None = Field(default=None, max_length=MAX_TITLE_CHARS)
    body: str = Field(min_length=MIN_BODY_CHARS, max_length=MAX_BODY_CHARS)
    contact: str | None = Field(default=None, max_length=MAX_CONTACT_CHARS)
    app_version: str = Field(min_length=1, max_length=32)
    sdk_major: int = Field(ge=21, le=99)
    locale: str | None = Field(default=None, max_length=16)
    visibility: str = Field(default="private", max_length=8)
    diagnostics: dict[str, Any] | None = None
    attachments: list[AttachmentIn] = Field(default_factory=list)

    @field_validator("category")
    @classmethod
    def _category(cls, value: str) -> str:
        if value not in CATEGORIES:
            raise ValueError("category 不在允许范围")
        return value

    @field_validator("visibility")
    @classmethod
    def _visibility(cls, value: str) -> str:
        if value not in VISIBILITIES:
            raise ValueError("visibility 只支持 private / public")
        return value

    @field_validator("title")
    @classmethod
    def _title(cls, value: str | None) -> str | None:
        if value is None:
            return None
        text = clean_text(value)[:MAX_TITLE_CHARS]
        return text or None

    @field_validator("body")
    @classmethod
    def _body(cls, value: str) -> str:
        text = clean_text(value)
        if len(text) < MIN_BODY_CHARS:
            raise ValueError("反馈内容过短")
        if len(text) > MAX_BODY_CHARS:
            raise ValueError("反馈内容过长")
        return text

    @field_validator("contact")
    @classmethod
    def _contact(cls, value: str | None) -> str | None:
        if value is None:
            return None
        text = clean_text(value)[:MAX_CONTACT_CHARS]
        return text or None

    @field_validator("app_version")
    @classmethod
    def _version(cls, value: str) -> str:
        if not re.match(r"^\d{1,3}\.\d{1,3}\.\d{1,3}(-[0-9A-Za-z.]{1,32})?$", value):
            raise ValueError("app_version 非法")
        return value

    @field_validator("locale")
    @classmethod
    def _locale(cls, value: str | None) -> str | None:
        if value is None:
            return None
        if not re.match(r"^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*$", value):
            raise ValueError("locale 非法")
        return value


class MessageIn(BaseModel):
    body: str = Field(min_length=1, max_length=MAX_BODY_CHARS)


class ReplyIn(MessageIn):
    pass


class StatusIn(BaseModel):
    status: str | None = Field(default=None, max_length=16)
    pinned: bool | None = None

    @field_validator("status")
    @classmethod
    def _status(cls, value: str | None) -> str | None:
        if value is None:
            return None
        if value not in STATUSES:
            raise ValueError("status 只支持 open / replied / resolved")
        return value

    @model_validator(mode="after")
    def _not_empty(self):
        if self.status is None and self.pinned is None:
            raise ValueError("至少要改 status 或 pinned")
        return self


class AnnouncementIn(BaseModel):
    title: str = Field(min_length=1, max_length=120)
    body: str = Field(min_length=1, max_length=4000)
    pinned: bool = False
    published: bool = True

    @field_validator("title", "body")
    @classmethod
    def _text(cls, value: str) -> str:
        return clean_text(value)


# --------------------------------------------------------------------------- #
# 存储
# --------------------------------------------------------------------------- #

# 反馈附带的诊断快照同样是服务端最后一道防线：标识、凭据、联系方式与任何
# 可能夹带聊天/记忆/人格/附件内容的键名一律拒收，与 /v1/diagnostics 的口径对齐。
_DIAGNOSTICS_FORBIDDEN_EXACT = {
    "install_id", "device_id", "deviceid", "ip", "ip_address", "ua", "user_agent",
    "idfa", "oaid", "android_id", "imei", "serial", "mac", "udid",
    "api_key", "apikey", "token", "secret", "password", "passwd", "credential",
    "private_key", "access_key", "auth", "contact", "email", "phone",
    "device_model", "model", "manufacturer", "brand",
}
_DIAGNOSTICS_FORBIDDEN_SUBSTRINGS = (
    "key", "token", "secret", "password", "credential", "memory", "persona",
    "chat", "message", "attachment", "contact", "email", "phone", "install",
    "history", "prompt",
)


def _diagnostics_key_allowed(key: str) -> bool:
    normalized = key.lower().strip()
    if normalized in _DIAGNOSTICS_FORBIDDEN_EXACT:
        return False
    return not any(part in normalized for part in _DIAGNOSTICS_FORBIDDEN_SUBSTRINGS)


def _diagnostics_json(payload: dict[str, Any] | None) -> str | None:
    """只接受扁平的白名单标量，防止客户端把聊天内容塞进来。"""
    if not payload:
        return None
    allowed: dict[str, Any] = {}
    for key, value in payload.items():
        if not isinstance(key, str) or len(key) > 40:
            continue
        if not _diagnostics_key_allowed(key):
            continue
        if isinstance(value, bool) or isinstance(value, (int, float, str)):
            if isinstance(value, str) and len(value) > 120:
                continue
            if len(allowed) >= 40:
                break
            allowed[key] = value
    if not allowed:
        return None
    text = json.dumps(allowed, ensure_ascii=False, sort_keys=True)
    if len(text.encode("utf-8")) > MAX_DIAGNOSTICS_BYTES:
        return None
    return text


def create_feedback(connection, payload: FeedbackIn) -> tuple[str, str]:
    """写入一条反馈，返回 (public_id, 一次性查询凭证)。"""
    if len(payload.attachments) > MAX_ATTACHMENTS:
        raise ImageRejected("too_many_attachments")
    images: list[tuple[str, bytes]] = []
    for attachment in payload.attachments:
        try:
            raw = base64.b64decode(attachment.data_base64, validate=True)
        except (binascii.Error, ValueError) as exc:
            raise ImageRejected("bad_base64") from exc
        images.append(sanitize_image(raw))

    public_id = new_public_id()
    while connection.execute(
        "SELECT 1 FROM feedback WHERE public_id = ?", (public_id,)
    ).fetchone():
        public_id = new_public_id()
    token = secrets.token_urlsafe(24)
    now = _now()
    cursor = connection.execute(
        """INSERT INTO feedback
           (public_id, token_hash, category, title, body, contact, app_version, sdk_major,
            locale, diagnostics, visibility, status, pinned, created_at, updated_at)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'open', 0, ?, ?)""",
        (
            public_id,
            _token_hash(token),
            payload.category,
            payload.title,
            payload.body,
            payload.contact,
            payload.app_version,
            payload.sdk_major,
            payload.locale,
            _diagnostics_json(payload.diagnostics),
            payload.visibility,
            now,
            now,
        ),
    )
    feedback_id = int(cursor.lastrowid)
    for mime, data in images:
        connection.execute(
            """INSERT INTO feedback_attachments
               (feedback_id, mime, size, sha256, bytes, created_at)
               VALUES (?, ?, ?, ?, ?, ?)""",
            (
                feedback_id,
                mime,
                len(data),
                hashlib.sha256(data).hexdigest(),
                data,
                now,
            ),
        )
    return public_id, token


def _row_to_item(row, *, include_body: bool = True) -> dict[str, Any]:
    item = {
        "public_id": row["public_id"],
        "category": row["category"],
        "status": row["status"],
        "visibility": row["visibility"],
        "title": row["title"],
        "pinned": bool(row["pinned"]),
        "created_at": row["created_at"],
        "updated_at": row["updated_at"],
    }
    if include_body:
        item["body"] = row["body"]
    return item


def get_by_public_id(connection, public_id: str):
    return connection.execute(
        "SELECT * FROM feedback WHERE public_id = ?", (public_id,)
    ).fetchone()


def authorize(connection, public_id: str, token: str | None):
    row = get_by_public_id(connection, public_id)
    if row is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "反馈不存在")
    if not token or not hmac.compare_digest(row["token_hash"], _token_hash(token)):
        # 编号可枚举，凭证不对时不能区分「存在但不是你的」与「不存在」
        raise HTTPException(status.HTTP_403_FORBIDDEN, "查询凭证不符")
    return row


def feedback_detail(connection, row) -> dict[str, Any]:
    messages = [
        {
            "role": message["role"],
            "body": message["body"],
            "created_at": message["created_at"],
        }
        for message in connection.execute(
            "SELECT role, body, created_at FROM feedback_messages WHERE feedback_id = ? ORDER BY id",
            (row["id"],),
        ).fetchall()
    ]
    attachments = [
        {
            "id": attachment["id"],
            "mime": attachment["mime"],
            "size": attachment["size"],
        }
        for attachment in connection.execute(
            "SELECT id, mime, size FROM feedback_attachments WHERE feedback_id = ? ORDER BY id",
            (row["id"],),
        ).fetchall()
    ]
    return {
        **_row_to_item(row),
        "app_version": row["app_version"],
        "sdk_major": row["sdk_major"],
        "contact": row["contact"],
        "messages": messages,
        "attachments": attachments,
        "notice": "反馈正文按纯文本保存，不会被执行；公开信息流只展示你选择公开的条目。",
    }


def public_feedback_detail(connection, row) -> dict[str, Any]:
    """任何人可看的公开详情：正文 + 公开回复，永远不带联系方式与截图。"""
    detail = feedback_detail(connection, row)
    detail["contact"] = None
    detail["attachments"] = []
    detail["read_only"] = True
    return detail


def add_message(connection, row, *, role: str, body: str) -> None:
    now = _now()
    connection.execute(
        "INSERT INTO feedback_messages (feedback_id, role, body, created_at) VALUES (?, ?, ?, ?)",
        (row["id"], role, clean_text(body), now),
    )
    next_status = row["status"]
    if role == "user" and row["status"] == "resolved":
        # 用户补充说明视为问题重新打开，管理员不用再手动改
        next_status = "open"
    if role == "admin":
        next_status = "replied" if row["status"] == "open" else row["status"]
    connection.execute(
        "UPDATE feedback SET status = ?, updated_at = ?, "
        "resolved_at = CASE WHEN ? = 'resolved' THEN COALESCE(resolved_at, ?) ELSE NULL END "
        "WHERE id = ?",
        (next_status, now, next_status, now, row["id"]),
    )


def delete_feedback(connection, feedback_id: int) -> None:
    connection.execute(
        "DELETE FROM feedback_attachments WHERE feedback_id = ?", (feedback_id,)
    )
    connection.execute("DELETE FROM feedback_messages WHERE feedback_id = ?", (feedback_id,))
    connection.execute("DELETE FROM feedback WHERE id = ?", (feedback_id,))


def _pinned_page_clause(
    before_id: int | None,
    before_pinned: bool | None,
    params: list[Any],
) -> str:
    """置顶 + 主键的复合游标。

    旧客户端只传 `before=<id>`：退化为「跳过置顶、只看 id 更小的行」，避免置顶条目在
    每一页重复。新客户端同时传 `before_pinned`，置顶行按 (pinned, id) 正确翻页，
    即使置顶数量超过一页也不会丢条目。
    """
    if before_id is None:
        return ""
    if before_pinned is None:
        params.append(before_id)
        return "AND pinned = 0 AND id < ? "
    pinned_value = 1 if before_pinned else 0
    params.extend([pinned_value, pinned_value, before_id])
    return "AND (pinned < ? OR (pinned = ? AND id < ?)) "


def list_public(
    connection,
    *,
    limit: int,
    before_id: int | None,
    before_pinned: bool | None = None,
    query: str | None,
) -> tuple[list[dict[str, Any]], bool]:
    limit = max(1, min(limit, MAX_PAGE))
    sql = (
        # 已解决的条目继续留在公开流里 180 天（之后归档再清），
        # 这样别人点开能看到开发者最后怎么回的，而不是问题一解决就消失。
        "SELECT * FROM feedback WHERE visibility = 'public' "
    )
    params: list[Any] = []
    sql += _pinned_page_clause(before_id, before_pinned, params)
    if query:
        sql += "AND body LIKE ? "
        params.append(f"%{query}%")
    # 置顶只在公开流里生效：管理员用它把公告性反馈顶到最前，不影响「我的」。
    # 多取一条判断是否还有下一页，客户端不必靠「空页」猜结尾。
    sql += "ORDER BY pinned DESC, id DESC LIMIT ?"
    params.append(limit + 1)
    rows = connection.execute(sql, params).fetchall()
    has_more = len(rows) > limit
    rows = rows[:limit]
    items = []
    for row in rows:
        replies = connection.execute(
            "SELECT COUNT(*) AS n FROM feedback_messages WHERE feedback_id = ? AND role = 'admin'",
            (row["id"],),
        ).fetchone()["n"]
        body = row["body"]
        items.append(
            {
                "public_id": row["public_id"],
                "category": row["category"],
                "status": row["status"],
                "title": row["title"],
                "pinned": bool(row["pinned"]),
                "created_at": row["created_at"],
                "excerpt": body[:280],
                "replies": replies,
                "cursor": row["id"],
            }
        )
    return items, has_more


def list_admin(
    connection,
    *,
    status_filter: str | None,
    category: str | None,
    query: str | None,
    limit: int,
    before_id: int | None,
    before_pinned: bool | None = None,
) -> tuple[list[dict[str, Any]], bool]:
    limit = max(1, min(limit, MAX_PAGE))
    sql = "SELECT * FROM feedback WHERE 1 = 1 "
    params: list[Any] = []
    if status_filter:
        sql += "AND status = ? "
        params.append(status_filter)
    if category:
        sql += "AND category = ? "
        params.append(category)
    if query:
        sql += "AND (body LIKE ? OR title LIKE ? OR public_id LIKE ?) "
        params.extend([f"%{query}%", f"%{query}%", f"%{query.upper()}%"])
    sql += _pinned_page_clause(before_id, before_pinned, params)
    sql += "ORDER BY pinned DESC, id DESC LIMIT ?"
    params.append(limit + 1)
    rows = connection.execute(sql, params).fetchall()
    has_more = len(rows) > limit
    rows = rows[:limit]
    items = []
    for row in rows:
        items.append(
            {
                "id": row["id"],
                **_row_to_item(row),
                "app_version": row["app_version"],
                "sdk_major": row["sdk_major"],
                "has_contact": bool(row["contact"]),
                "attachments": connection.execute(
                    "SELECT COUNT(*) AS n FROM feedback_attachments WHERE feedback_id = ?",
                    (row["id"],),
                ).fetchone()["n"],
                "cursor": row["id"],
            }
        )
    return items, has_more


def feedback_stats(connection) -> dict[str, Any]:
    by_status = {
        row["status"]: row["n"]
        for row in connection.execute(
            "SELECT status, COUNT(*) AS n FROM feedback GROUP BY status"
        ).fetchall()
    }
    by_category = {
        row["category"]: row["n"]
        for row in connection.execute(
            "SELECT category, COUNT(*) AS n FROM feedback GROUP BY category"
        ).fetchall()
    }
    return {
        "total": connection.execute("SELECT COUNT(*) AS n FROM feedback").fetchone()["n"],
        "by_status": by_status,
        "by_category": by_category,
        "attachments": connection.execute(
            "SELECT COUNT(*) AS n FROM feedback_attachments"
        ).fetchone()["n"],
        "oldest_open": (
            connection.execute(
                "SELECT MIN(created_at) AS t FROM feedback WHERE status != 'resolved'"
            ).fetchone()["t"]
        ),
    }


# --------------------------------------------------------------------------- #
# 公告
# --------------------------------------------------------------------------- #

def announcement_dict(row) -> dict[str, Any]:
    return {
        "id": row["id"],
        "title": row["title"],
        "body": row["body"],
        "pinned": bool(row["pinned"]),
        "published": bool(row["published"]),
        "created_at": row["created_at"],
        "updated_at": row["updated_at"],
    }


def list_announcements(connection, *, only_published: bool) -> list[dict[str, Any]]:
    sql = "SELECT * FROM feedback_announcements"
    if only_published:
        sql += " WHERE published = 1"
    sql += " ORDER BY pinned DESC, id DESC"
    return [announcement_dict(row) for row in connection.execute(sql).fetchall()]


def _archive_payload(connection, row) -> dict[str, Any]:
    """把一条反馈连同回复、截图字节整体序列化，供后台恢复。"""
    messages = [
        {
            "role": message["role"],
            "body": message["body"],
            "created_at": message["created_at"],
        }
        for message in connection.execute(
            "SELECT role, body, created_at FROM feedback_messages WHERE feedback_id = ? ORDER BY id",
            (row["id"],),
        ).fetchall()
    ]
    attachments = [
        {
            "mime": attachment["mime"],
            "size": attachment["size"],
            "sha256": attachment["sha256"],
            "created_at": attachment["created_at"],
            "bytes": base64.b64encode(attachment["bytes"]).decode("ascii"),
        }
        for attachment in connection.execute(
            "SELECT mime, size, sha256, created_at, bytes FROM feedback_attachments WHERE feedback_id = ? ORDER BY id",
            (row["id"],),
        ).fetchall()
    ]
    return {
        "feedback": {key: row[key] for key in row.keys() if key != "id"},
        "messages": messages,
        "attachments": attachments,
    }


def archive_feedback(connection, row, *, reason: str = "retention") -> None:
    """删除前先留一份完整快照；同一 public_id 只留最早那份，重复清理不会覆盖。"""
    payload = json.dumps(_archive_payload(connection, row), ensure_ascii=False)
    connection.execute(
        "INSERT OR IGNORE INTO feedback_archive (public_id, payload, reason, created_at, archived_at) "
        "VALUES (?, ?, ?, ?, ?)",
        (row["public_id"], payload, reason, row["created_at"], _now()),
    )


def list_archive(connection, *, limit: int = 50, query: str | None = None) -> list[dict[str, Any]]:
    limit = max(1, min(limit, MAX_PAGE))
    sql = (
        "SELECT id, public_id, reason, created_at, archived_at, payload "
        "FROM feedback_archive"
    )
    params: list[Any] = []
    keyword = (query or "").strip()
    if keyword:
        # 编号或标题/正文片段；payload 是 JSON，LIKE 足够做后台检索
        sql += " WHERE public_id LIKE ? OR payload LIKE ?"
        like = f"%{keyword}%"
        params.extend([like, like])
    sql += " ORDER BY id DESC LIMIT ?"
    params.append(limit)
    rows = connection.execute(sql, params).fetchall()
    items = []
    for row in rows:
        try:
            snapshot = json.loads(row["payload"])
            feedback = snapshot.get("feedback", {})
        except (json.JSONDecodeError, TypeError):
            feedback = {}
        items.append(
            {
                "archive_id": row["id"],
                "public_id": row["public_id"],
                "reason": row["reason"],
                "category": feedback.get("category"),
                "title": feedback.get("title"),
                "excerpt": (feedback.get("body") or "")[:160],
                "status": feedback.get("status"),
                "visibility": feedback.get("visibility"),
                "created_at": row["created_at"],
                "archived_at": row["archived_at"],
            }
        )
    return items


def restore_archive(connection, archive_id: int):
    """把归档快照写回反馈表（含凭证哈希、回复与截图），返回新的 feedback 行。"""
    archived = connection.execute(
        "SELECT payload FROM feedback_archive WHERE id = ?", (archive_id,)
    ).fetchone()
    if archived is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "归档不存在")
    snapshot = json.loads(archived["payload"])
    feedback = snapshot.get("feedback") or {}
    public_id = feedback.get("public_id")
    if not public_id:
        raise HTTPException(status.HTTP_409_CONFLICT, "归档数据不完整")
    if get_by_public_id(connection, public_id) is not None:
        raise HTTPException(status.HTTP_409_CONFLICT, "同编号反馈已存在，无需恢复")
    columns = [
        "public_id", "token_hash", "category", "title", "body", "contact",
        "app_version", "sdk_major", "locale", "diagnostics", "visibility",
        "status", "pinned", "created_at", "updated_at", "resolved_at",
        "retention_started_at",
    ]
    now = _now()
    values = [feedback.get(column) for column in columns]
    # 恢复后重新给 180 天，否则旧的 resolved_at 会让下一次清理立刻再次归档
    values[columns.index("retention_started_at")] = now
    if values[columns.index("resolved_at")] is None and feedback.get("status") == "resolved":
        values[columns.index("resolved_at")] = now
    # NOT NULL 列给回退值，避免旧快照字段缺失时 500
    for index, column in enumerate(columns):
        if values[index] is None and column in {"token_hash", "category", "body", "app_version", "sdk_major"}:
            values[index] = "" if column != "sdk_major" else 0
    cursor = connection.execute(
        f"INSERT INTO feedback ({', '.join(columns)}) VALUES ({', '.join('?' for _ in columns)})",
        values,
    )
    new_id = cursor.lastrowid
    for message in snapshot.get("messages") or []:
        connection.execute(
            "INSERT INTO feedback_messages (feedback_id, role, body, created_at) VALUES (?, ?, ?, ?)",
            (new_id, message.get("role", "user"), message.get("body", ""), message.get("created_at") or _now()),
        )
    for attachment in snapshot.get("attachments") or []:
        try:
            raw = base64.b64decode(attachment.get("bytes") or "", validate=True)
        except (binascii.Error, ValueError):
            continue
        connection.execute(
            "INSERT INTO feedback_attachments (feedback_id, mime, size, sha256, bytes, created_at) "
            "VALUES (?, ?, ?, ?, ?, ?)",
            (
                new_id,
                attachment.get("mime") or "application/octet-stream",
                len(raw),
                attachment.get("sha256") or hashlib.sha256(raw).hexdigest(),
                raw,
                attachment.get("created_at") or _now(),
            ),
        )
    connection.execute("DELETE FROM feedback_archive WHERE id = ?", (archive_id,))
    return connection.execute("SELECT * FROM feedback WHERE id = ?", (new_id,)).fetchone()


def purge_older_than(connection, days: int, *, dry_run: bool = False) -> int:
    """把已解决且超过保留期的反馈归档（不是删除），公开流不再展示，后台可恢复。

    保留期只从「解决时间」或「上次恢复时间」起算：开发者回复、普通访问只改 updated_at，
    不会延长期限；未解决的反馈不归档。
    """
    cutoff = (datetime.now(timezone.utc) - timedelta(days=days)).isoformat(timespec="seconds")
    rows = connection.execute(
        "SELECT * FROM feedback WHERE status = 'resolved' "
        "AND COALESCE(retention_started_at, resolved_at, created_at) < ?",
        (cutoff,),
    ).fetchall()
    if dry_run:
        return len(rows)
    for row in rows:
        # 先归档再删：180 天后公开流里看不到，但后台还能整条恢复
        archive_feedback(connection, row)
        delete_feedback(connection, row["id"])
    return len(rows)


# --------------------------------------------------------------------------- #
# 路由
# --------------------------------------------------------------------------- #

async def _read_json(request: Request, limit: int) -> dict[str, Any]:
    declared = request.headers.get("content-length")
    if declared and declared.isdigit() and int(declared) > limit:
        raise HTTPException(status.HTTP_413_REQUEST_ENTITY_TOO_LARGE, "请求体过大")
    body = await request.body()
    if len(body) > limit:
        raise HTTPException(status.HTTP_413_REQUEST_ENTITY_TOO_LARGE, "请求体过大")
    try:
        parsed = json.loads(body)
    except (json.JSONDecodeError, UnicodeDecodeError) as exc:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "请求体不是合法 JSON") from exc
    if not isinstance(parsed, dict):
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "请求体必须是 JSON 对象")
    return parsed


def register(
    app: FastAPI,
    *,
    admin_dependency: Callable[..., Any],
    submit_limiter,
    owner_limiter,
    keyer,
) -> None:
    """把反馈路由挂到已有应用上。

    `admin_dependency` 就是统计后台用的同一个 `require_admin`——一次授权，
    统计、诊断、反馈三块通用，不另建管理员账号体系。
    """

    def admin_gate():
        return Depends(admin_dependency)

    def _source_key(request: Request) -> str:
        source = request.client.host if request.client else "unknown"
        return keyer.key(source)

    def _limit(request: Request, limiter) -> None:
        allowed, retry_after = limiter.allow(_source_key(request))
        if not allowed:
            raise HTTPException(
                status.HTTP_429_TOO_MANY_REQUESTS,
                "提交过于频繁",
                headers={"Retry-After": str(int(retry_after) + 1)},
            )

    @app.post("/v1/feedback", status_code=status.HTTP_201_CREATED)
    async def submit_feedback(request: Request) -> JSONResponse:
        _limit(request, submit_limiter)
        raw = await _read_json(request, MAX_REQUEST_BYTES)
        try:
            payload = FeedbackIn.model_validate(raw)
        except ImageRejected as exc:  # pragma: no cover - 构造顺序保险
            raise HTTPException(status.HTTP_400_BAD_REQUEST, f"附件被拒绝：{exc.reason}") from exc
        except ValueError as exc:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, str(exc)) from exc
        with db.connect() as connection:
            try:
                public_id, token = create_feedback(connection, payload)
            except ImageRejected as exc:
                raise HTTPException(
                    status.HTTP_400_BAD_REQUEST, f"附件被拒绝：{exc.reason}"
                ) from exc
        return JSONResponse(
            {
                "public_id": public_id,
                "query_token": token,
                "status": "open",
                "created_at": _now(),
                "retention_days": retention_days(),
                "notice": "请保存查询凭证；只有它能查看或删除这条反馈。",
            },
            status_code=status.HTTP_201_CREATED,
        )

    @app.get("/v1/feedback/policy")
    def policy() -> dict[str, Any]:
        """客户端提交前展示的收集说明必须来自服务端真实配置，不能写死在代码里。"""
        return {
            "retention_days": retention_days(),
            "max_body_chars": MAX_BODY_CHARS,
            "min_body_chars": MIN_BODY_CHARS,
            "max_attachments": MAX_ATTACHMENTS,
            "max_attachment_bytes": MAX_ATTACHMENT_BYTES,
            "categories": list(CATEGORIES),
            "notice": (
                "反馈正文、可选联系方式与截图仅用于定位和处理你提交的问题；"
                "默认仅你本人凭查询凭证与管理员可见，选择公开后只展示正文，"
                "联系方式与截图永不公开。"
            ),
        }

    @app.get("/v1/feedback/public")
    def public_feed(
        limit: int = Query(default=20),
        before: int | None = Query(default=None),
        before_pinned: bool | None = Query(default=None),
        q: str | None = Query(default=None, max_length=60),
    ) -> dict[str, Any]:
        with db.connect() as connection:
            items, has_more = list_public(
                connection,
                limit=limit,
                before_id=before,
                before_pinned=before_pinned,
                query=clean_text(q) if q else None,
            )
        return {
            "items": items,
            "has_more": has_more,
            "next_cursor": items[-1]["cursor"] if items else None,
        }

    @app.get("/v1/feedback/announcements")
    def public_announcements() -> dict[str, Any]:
        with db.connect() as connection:
            return {"items": list_announcements(connection, only_published=True)}

    @app.get("/v1/feedback/{public_id}")
    def read_feedback(
        public_id: str,
        request: Request,
        token: Annotated[str | None, Header(alias="X-Feedback-Token")] = None,
    ) -> dict[str, Any]:
        _limit(request, owner_limiter)
        with db.connect() as connection:
            if token:
                return feedback_detail(connection, authorize(connection, public_id, token))
            # 公开条目允许匿名只读：不带凭证只能看 public，且响应里没有联系方式和截图
            row = get_by_public_id(connection, public_id)
            if row is None or row["visibility"] != "public":
                # 与「凭证不符」同一个出口，避免编号被拿来探测私有条目是否存在
                raise HTTPException(status.HTTP_403_FORBIDDEN, "该反馈不公开")
            return public_feedback_detail(connection, row)

    @app.post("/v1/feedback/{public_id}/messages", status_code=status.HTTP_201_CREATED)
    async def append_message(
        public_id: str,
        request: Request,
        token: Annotated[str | None, Header(alias="X-Feedback-Token")] = None,
    ) -> dict[str, Any]:
        _limit(request, owner_limiter)
        raw = await _read_json(request, 64 * 1024)
        try:
            payload = MessageIn.model_validate(raw)
        except ValueError as exc:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, str(exc)) from exc
        with db.connect() as connection:
            row = authorize(connection, public_id, token)
            add_message(connection, row, role="user", body=payload.body)
            return feedback_detail(connection, get_by_public_id(connection, public_id))

    @app.post("/v1/feedback/{public_id}/delete", status_code=status.HTTP_204_NO_CONTENT)
    def delete_own(
        public_id: str,
        request: Request,
        token: Annotated[str | None, Header(alias="X-Feedback-Token")] = None,
    ) -> Response:
        _limit(request, owner_limiter)
        with db.connect() as connection:
            row = authorize(connection, public_id, token)
            delete_feedback(connection, row["id"])
        return Response(status_code=status.HTTP_204_NO_CONTENT)

    # ---- 管理端 ---------------------------------------------------------- #

    @app.get("/admin/api/feedback", dependencies=[admin_gate()])
    def admin_list(
        status_filter: str | None = Query(default=None, alias="status"),
        category: str | None = Query(default=None),
        q: str | None = Query(default=None, max_length=60),
        limit: int = Query(default=20),
        before: int | None = Query(default=None),
        before_pinned: bool | None = Query(default=None),
    ) -> dict[str, Any]:
        if status_filter and status_filter not in STATUSES:
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "status 非法")
        if category and category not in CATEGORIES:
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "category 非法")
        with db.connect() as connection:
            items, has_more = list_admin(
                connection,
                status_filter=status_filter,
                category=category,
                query=clean_text(q) if q else None,
                limit=limit,
                before_id=before,
                before_pinned=before_pinned,
            )
            return {
                "items": items,
                "stats": feedback_stats(connection),
                "has_more": has_more,
                "next_cursor": items[-1]["cursor"] if items else None,
            }

    @app.get("/admin/api/feedback/archive", dependencies=[admin_gate()])
    def admin_archive_list(
        limit: int = Query(default=50),
        q: str | None = Query(default=None, max_length=80),
    ) -> dict[str, Any]:
        with db.connect() as connection:
            return {"items": list_archive(connection, limit=limit, query=q)}

    @app.post("/admin/api/feedback/archive/{archive_id}/restore", dependencies=[admin_gate()])
    def admin_archive_restore(archive_id: int) -> dict[str, Any]:
        with db.connect() as connection:
            row = restore_archive(connection, archive_id)
            detail = feedback_detail(connection, row)
            detail["id"] = row["id"]
            return detail

    @app.get("/admin/api/feedback/{feedback_id}", dependencies=[admin_gate()])
    def admin_detail(feedback_id: int) -> dict[str, Any]:
        with db.connect() as connection:
            row = connection.execute(
                "SELECT * FROM feedback WHERE id = ?", (feedback_id,)
            ).fetchone()
            if row is None:
                raise HTTPException(status.HTTP_404_NOT_FOUND, "反馈不存在")
            detail = feedback_detail(connection, row)
            detail["id"] = row["id"]
            detail["diagnostics"] = row["diagnostics"]
            return detail

    @app.post("/admin/api/feedback/{feedback_id}/reply", dependencies=[admin_gate()])
    def admin_reply(feedback_id: int, payload: ReplyIn) -> dict[str, Any]:
        with db.connect() as connection:
            row = connection.execute(
                "SELECT * FROM feedback WHERE id = ?", (feedback_id,)
            ).fetchone()
            if row is None:
                raise HTTPException(status.HTTP_404_NOT_FOUND, "反馈不存在")
            add_message(connection, row, role="admin", body=payload.body)
            return feedback_detail(connection, get_by_public_id(connection, row["public_id"]))

    @app.patch("/admin/api/feedback/{feedback_id}", dependencies=[admin_gate()])
    def admin_update(feedback_id: int, payload: StatusIn) -> dict[str, Any]:
        with db.connect() as connection:
            row = connection.execute(
                "SELECT * FROM feedback WHERE id = ?", (feedback_id,)
            ).fetchone()
            if row is None:
                raise HTTPException(status.HTTP_404_NOT_FOUND, "反馈不存在")
            current = connection.execute(
                "SELECT status, pinned FROM feedback WHERE id = ?", (feedback_id,)
            ).fetchone()
            next_status = payload.status or current["status"]
            next_pinned = current["pinned"] if payload.pinned is None else int(payload.pinned)
            now = _now()
            connection.execute(
                "UPDATE feedback SET status = ?, pinned = ?, updated_at = ?, "
                "resolved_at = CASE WHEN ? = 'resolved' THEN COALESCE(resolved_at, ?) ELSE NULL END "
                "WHERE id = ?",
                (next_status, next_pinned, now, next_status, now, feedback_id),
            )
            return {"id": feedback_id, "status": next_status, "pinned": bool(next_pinned)}

    @app.delete("/admin/api/feedback/{feedback_id}", status_code=status.HTTP_204_NO_CONTENT,
                dependencies=[admin_gate()])
    def admin_delete(feedback_id: int) -> Response:
        with db.connect() as connection:
            row = connection.execute(
                "SELECT id FROM feedback WHERE id = ?", (feedback_id,)
            ).fetchone()
            if row is None:
                raise HTTPException(status.HTTP_404_NOT_FOUND, "反馈不存在")
            delete_feedback(connection, feedback_id)
        return Response(status_code=status.HTTP_204_NO_CONTENT)

    @app.get("/admin/api/feedback/{feedback_id}/attachments/{attachment_id}",
             dependencies=[admin_gate()])
    def admin_attachment(feedback_id: int, attachment_id: int) -> Response:
        with db.connect() as connection:
            row = connection.execute(
                "SELECT mime, bytes FROM feedback_attachments WHERE id = ? AND feedback_id = ?",
                (attachment_id, feedback_id),
            ).fetchone()
        if row is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "附件不存在")
        return Response(
            content=row["bytes"],
            media_type=row["mime"],
            headers={
                "Cache-Control": "no-store",
                "Content-Disposition": f'inline; filename="feedback-{attachment_id}"',
            },
        )

    @app.get("/v1/feedback/{public_id}/attachments/{attachment_id}")
    def owner_attachment(
        public_id: str,
        attachment_id: int,
        request: Request,
        token: Annotated[str | None, Header(alias="X-Feedback-Token")] = None,
    ) -> Response:
        _limit(request, owner_limiter)
        with db.connect() as connection:
            row = authorize(connection, public_id, token)
            attachment = connection.execute(
                "SELECT mime, bytes FROM feedback_attachments WHERE id = ? AND feedback_id = ?",
                (attachment_id, row["id"]),
            ).fetchone()
        if attachment is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "附件不存在")
        return Response(
            content=attachment["bytes"],
            media_type=attachment["mime"],
            headers={"Cache-Control": "no-store"},
        )

    @app.get("/admin/api/announcements", dependencies=[admin_gate()])
    def admin_announcements() -> dict[str, Any]:
        with db.connect() as connection:
            return {"items": list_announcements(connection, only_published=False)}

    @app.post("/admin/api/announcements", status_code=status.HTTP_201_CREATED,
              dependencies=[admin_gate()])
    def create_announcement(payload: AnnouncementIn) -> dict[str, Any]:
        now = _now()
        with db.connect() as connection:
            cursor = connection.execute(
                """INSERT INTO feedback_announcements
                   (title, body, pinned, published, created_at, updated_at)
                   VALUES (?, ?, ?, ?, ?, ?)""",
                (payload.title, payload.body, int(payload.pinned), int(payload.published), now, now),
            )
            row = connection.execute(
                "SELECT * FROM feedback_announcements WHERE id = ?", (cursor.lastrowid,)
            ).fetchone()
            return announcement_dict(row)

    @app.patch("/admin/api/announcements/{announcement_id}", dependencies=[admin_gate()])
    def update_announcement(announcement_id: int, payload: AnnouncementIn) -> dict[str, Any]:
        with db.connect() as connection:
            row = connection.execute(
                "SELECT * FROM feedback_announcements WHERE id = ?", (announcement_id,)
            ).fetchone()
            if row is None:
                raise HTTPException(status.HTTP_404_NOT_FOUND, "公告不存在")
            connection.execute(
                """UPDATE feedback_announcements
                   SET title = ?, body = ?, pinned = ?, published = ?, updated_at = ?
                   WHERE id = ?""",
                (
                    payload.title,
                    payload.body,
                    int(payload.pinned),
                    int(payload.published),
                    _now(),
                    announcement_id,
                ),
            )
            updated = connection.execute(
                "SELECT * FROM feedback_announcements WHERE id = ?", (announcement_id,)
            ).fetchone()
            return announcement_dict(updated)

    @app.delete("/admin/api/announcements/{announcement_id}", status_code=status.HTTP_204_NO_CONTENT,
                dependencies=[admin_gate()])
    def delete_announcement(announcement_id: int) -> Response:
        with db.connect() as connection:
            connection.execute(
                "DELETE FROM feedback_announcements WHERE id = ?", (announcement_id,)
            )
        return Response(status_code=status.HTTP_204_NO_CONTENT)


def retention_days() -> int:
    import os

    try:
        return max(7, int(os.environ.get("FEEDBACK_RETENTION_DAYS", "180")))
    except ValueError:
        return 180
