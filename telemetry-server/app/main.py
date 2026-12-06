"""FastAPI 应用：上报、删除、管理后台。

隐私硬约束（照 docs/TELEMETRY.md 执行）：

- 不落盘 IP、UA、请求时间戳；访问日志在部署层关掉，代码里也不读这些字段。
- 唯一标识是客户端随机生成的 install_id（UUIDv4，假名化，不宣称匿名）。
- 删除要凭证：只凭 install_id 删不掉任何数据。
- 停用开关双保险：客户端拿不到配置不上报，服务端同时拒写。
"""

from __future__ import annotations

import hashlib
import json
import os
import re
import secrets
import threading
import time
from contextlib import asynccontextmanager
from datetime import date, datetime, timedelta, timezone
from typing import Annotated

from fastapi import Depends, FastAPI, Header, HTTPException, Query, Request, Response, status
from fastapi.responses import HTMLResponse, JSONResponse
from pydantic import BaseModel, Field, field_validator

from . import db, diagnostics as diag, diagnostics_legacy as legacy, feedback

INSTALL_ID = re.compile(r"^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
APP_VERSION = re.compile(r"^\d{1,3}\.\d{1,3}\.\d{1,3}(-[0-9A-Za-z.]{1,32})?$")
DAY = re.compile(r"^\d{4}-\d{2}-\d{2}$")
# 正式版本登记只接受不带预发布后缀的三段版本号：候选/预发行版永不进统计登记表。
_VERSION_RE = re.compile(r"^\d{1,3}\.\d{1,3}\.\d{1,3}$")

# 客户端时钟不可信：允许昨天、今天，禁止向未来或更早回填
ACCEPTED_DAY_SKEW_DAYS = 1


class PingIn(BaseModel):
    install_id: str = Field(min_length=36, max_length=36)
    app_version: str = Field(max_length=32)
    sdk_major: int = Field(ge=21, le=99)
    active_date: str = Field(min_length=10, max_length=10)
    # 客户端自己生成并保管；随每次上报带来，服务端只留 sha256，删数据时凭它授权
    delete_token: str = Field(min_length=16, max_length=128)

    @field_validator("install_id")
    @classmethod
    def _uuid4(cls, value: str) -> str:
        if not INSTALL_ID.match(value):
            raise ValueError("install_id 必须是随机 UUIDv4")
        return value

    @field_validator("app_version")
    @classmethod
    def _version(cls, value: str) -> str:
        if not APP_VERSION.match(value):
            raise ValueError("app_version 非法")
        return value

    @field_validator("active_date")
    @classmethod
    def _date(cls, value: str) -> str:
        if not DAY.match(value):
            raise ValueError("active_date 必须是 UTC 日期")
        return value


class DeleteIn(BaseModel):
    install_id: str = Field(min_length=36, max_length=36)
    delete_token: str = Field(min_length=16, max_length=128)


class PauseIn(BaseModel):
    paused: bool


class SourceKeyer:
    """把来源地址转成短期键：sha256(盐 + 地址) 前 16 位。

    盐每 10 分钟轮换一次，只存在内存里；内存表里只有这个不可逆短键，
    进程重启即清空。日志与数据库都不写地址本身。
    """

    def __init__(self, rotate_seconds: float = 600.0) -> None:
        self.rotate_seconds = rotate_seconds
        self._salt = secrets.token_hex(16)
        self._rotated = time.monotonic()
        self._lock = threading.Lock()

    def key(self, source: str) -> str:
        with self._lock:
            now = time.monotonic()
            if now - self._rotated >= self.rotate_seconds:
                self._salt = secrets.token_hex(16)
                self._rotated = now
            salt = self._salt
        return hashlib.sha256((salt + source).encode("utf-8")).hexdigest()[:16]


class RateLimiter:
    """按 IP 的滑动窗口。只在内存里数，不写盘、不进日志。"""

    def __init__(self, limit: int, window_seconds: float = 60.0) -> None:
        self.limit = limit
        self.window = window_seconds
        self._hits: dict[str, list[float]] = {}
        self._lock = threading.Lock()
        self._last_sweep = 0.0

    def allow(self, key: str) -> tuple[bool, float]:
        now = time.monotonic()
        with self._lock:
            if now - self._last_sweep > self.window:
                self._hits = {
                    k: [t for t in v if now - t < self.window] for k, v in self._hits.items()
                }
                self._hits = {k: v for k, v in self._hits.items() if v}
                self._last_sweep = now
            hits = [t for t in self._hits.get(key, []) if now - t < self.window]
            if len(hits) >= self.limit:
                return False, max(1.0, self.window - (now - hits[0]))
            hits.append(now)
            self._hits[key] = hits
            return True, 0.0


def _token_hash(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def _today() -> date:
    return datetime.now(timezone.utc).date()


def _accepted_day(raw: str) -> str:
    """只接受昨天/今天，其余一律按服务端今天记，防止伪造历史把 DAU 刷歪。"""
    try:
        parsed = datetime.strptime(raw, "%Y-%m-%d").date()
    except ValueError:
        return _today().isoformat()
    today = _today()
    if today - timedelta(days=ACCEPTED_DAY_SKEW_DAYS) <= parsed <= today:
        return parsed.isoformat()
    return today.isoformat()


def _admin_token() -> str:
    return os.environ.get("TELEMETRY_ADMIN_TOKEN", "")


def require_admin(authorization: Annotated[str | None, Header()] = None) -> None:
    expected = _admin_token()
    if not expected:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "管理接口未启用")
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "需要管理员令牌")
    if not _same(authorization[7:], expected):
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "需要管理员令牌")


def _same(left: str, right: str) -> bool:
    return hashlib.sha256(left.encode()).digest() == hashlib.sha256(right.encode()).digest()


def _is_legacy(body: bytes) -> bool:
    """没有 schema 字段就是旧诊断体。解析失败时按新路径处理，由新校验给出 400。"""
    try:
        raw = json.loads(body)
    except (json.JSONDecodeError, UnicodeDecodeError):
        return False
    return isinstance(raw, dict) and "schema" not in raw


def create_app() -> FastAPI:
    @asynccontextmanager
    async def lifespan(_: FastAPI):
        db.init_db()
        yield

    app = FastAPI(
        title="RM anonymous telemetry",
        docs_url=None,
        redoc_url=None,
        openapi_url=None,
        lifespan=lifespan,
    )
    limit = int(os.environ.get("TELEMETRY_RATE_LIMIT", "60"))
    diag_limit = int(os.environ.get("TELEMETRY_DIAG_RATE_LIMIT", "20"))
    limiter = RateLimiter(limit)
    diag_limiter = RateLimiter(diag_limit)
    keyer = SourceKeyer()

    # 反馈单独限流：提交与「凭凭证查询」分开计数，避免正常查看被提交上限拖住。
    feedback.register(
        app,
        admin_dependency=require_admin,
        submit_limiter=RateLimiter(
            int(os.environ.get("FEEDBACK_RATE_LIMIT", "6")), window_seconds=3600.0
        ),
        owner_limiter=RateLimiter(
            int(os.environ.get("FEEDBACK_QUERY_RATE_LIMIT", "60")), window_seconds=3600.0
        ),
        keyer=keyer,
    )

    @app.middleware("http")
    async def _limit(request: Request, call_next):
        if request.url.path.startswith("/v1/"):
            source = request.client.host if request.client else "unknown"
            # 只把短期哈希键放进内存计数表：不落 IP、不进日志、不可反推到设备
            key = keyer.key(source)
            hits = diag_limiter if request.url.path.startswith("/v1/diagnostics") else limiter
            allowed, retry_after = hits.allow(key)
            if not allowed:
                return JSONResponse(
                    {"error": "rate_limited"},
                    status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                    headers={"Retry-After": str(int(retry_after) + 1)},
                )
        return await call_next(request)

    @app.get("/v1/health")
    def health() -> dict[str, object]:
        with db.connect() as connection:
            return {"status": "ok", "paused": db.is_paused(connection)}

    @app.post("/v1/ping", status_code=status.HTTP_204_NO_CONTENT)
    def ping(payload: PingIn) -> Response:
        with db.connect() as connection:
            if db.is_paused(connection):
                # 停用期间拒写，返回 503 让客户端按退避策略稍后再试而不是狂刷
                raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "统计已暂停")
            # 只统计登记过的正式版本：#817 的核心闸门。开发构建、内部候选、CI 里跑起来的
            # 包都会自报一个"看起来正常"的版本号，只有服务端登记表能区分。
            # 未登记的版本静默丢弃（204），不给客户端任何重试信号。
            if not db.is_released_version(connection, payload.app_version):
                db.bump_unreleased_ping(connection, payload.app_version, _accepted_day(payload.active_date))
                return Response(status_code=status.HTTP_204_NO_CONTENT)
            db.record_ping(
                connection,
                install_id=payload.install_id,
                token_hash=_token_hash(payload.delete_token),
                day=_accepted_day(payload.active_date),
                app_version=payload.app_version,
                sdk_major=payload.sdk_major,
            )
        return Response(status_code=status.HTTP_204_NO_CONTENT)

    @app.post("/v1/delete", status_code=status.HTTP_204_NO_CONTENT)
    def delete(payload: DeleteIn) -> Response:
        # 删除不受停用开关影响：用户放弃统计时服务端不能因为"暂停"而拒绝
        with db.connect() as connection:
            if not db.delete_install(connection, payload.install_id, _token_hash(payload.delete_token)):
                raise HTTPException(status.HTTP_403_FORBIDDEN, "凭证不符")
        return Response(status_code=status.HTTP_204_NO_CONTENT)

    @app.post("/v1/diagnostics", status_code=status.HTTP_204_NO_CONTENT)
    async def diagnostics(request: Request) -> Response:
        """接收一批技术诊断。整批校验通过才入库，任何字段不合规都整批拒绝。

        隐私边界：请求体里不允许出现 install_id/device_id/ip/ua 这类字段；
        服务端也不读客户端地址以外的请求头，库表没有任何实例标识列。
        """
        body = await request.body()
        if len(body) > diag.MAX_BODY_BYTES:
            with db.connect() as connection:
                diag.bump_rejection(connection, "too_large")
            raise HTTPException(
                status.HTTP_413_REQUEST_ENTITY_TOO_LARGE, "请求体超过 32KB"
            )
        # 旧客户端（2.0.0）仍在发不带 schema 的诊断体：走兼容分支单独入库，绝不 500。
        if _is_legacy(body):
            try:
                parsed = legacy.parse_legacy(json.loads(body))
            except (json.JSONDecodeError, UnicodeDecodeError) as exc:
                with db.connect() as connection:
                    diag.bump_rejection(connection, "legacy_bad_json")
                raise HTTPException(status.HTTP_400_BAD_REQUEST, "请求体不是合法 JSON") from exc
            except legacy.LegacyBodyRejected as exc:
                with db.connect() as connection:
                    diag.bump_rejection(connection, exc.reason)
                raise HTTPException(status.HTTP_400_BAD_REQUEST, f"拒绝：{exc.detail}") from exc
            with db.connect() as connection:
                if db.is_paused(connection):
                    raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "统计已暂停")
                # 诊断同样只收登记过的正式版本：CI 里跑起来的包也会发诊断，
                # 只挡 ping 等于把污染从安装数搬到崩溃数。
                if parsed.get("app_version") and not db.is_released_version(
                    connection, parsed["app_version"]
                ):
                    db.bump_unreleased(connection, parsed["app_version"], _today().isoformat(), "diagnostics")
                    return Response(status_code=status.HTTP_204_NO_CONTENT)
                legacy.record_legacy(connection, parsed)
            return Response(status_code=status.HTTP_204_NO_CONTENT)

        try:
            payload = diag.parse_payload(body)
        except diag.Rejected as exc:
            with db.connect() as connection:
                diag.bump_rejection(connection, exc.reason)
            raise HTTPException(
                status.HTTP_400_BAD_REQUEST, f"拒绝：{exc.detail}"
            ) from exc

        with db.connect() as connection:
            if db.is_paused(connection):
                raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "统计已暂停")
            if not db.is_released_version(connection, payload.app_version):
                db.bump_unreleased(connection, payload.app_version, _today().isoformat(), "diagnostics")
                return Response(status_code=status.HTTP_204_NO_CONTENT)
            stored = diag.record_batch(
                connection,
                payload,
                daily_cap=int(os.environ.get("TELEMETRY_DIAG_DAILY_CAP", str(diag.MAX_ROWS_PER_VERSION_DAY))),
            )
            if not stored:
                # 到了单版本单日上限就丢弃并计数，但不对客户端报错：重试也没有意义
                diag.bump_rejection(connection, "daily_cap")
        return Response(status_code=status.HTTP_204_NO_CONTENT)

    @app.get("/v1/diagnostics/report", dependencies=[Depends(require_admin)])
    def diagnostics_report(
        date_from: str | None = Query(default=None, alias="from"),
        date_to: str | None = Query(default=None, alias="to"),
        version: str | None = Query(default=None),
        baseline: str | None = Query(default=None),
        fmt: str = Query(default="json", alias="format"),
    ) -> Response:
        """聚合报告：只给分组统计，绝不返回逐行/逐设备记录。

        `format=csv` 给的是同一份聚合数字的表格视图（指标一段、错误码一段），
        同样不含任何逐行记录，方便直接贴进表格或喂给别的工具。
        """
        today = _today()
        start = date_from or (today - timedelta(days=6)).isoformat()
        end = date_to or today.isoformat()
        for raw in (start, end):
            if not DAY.match(raw):
                raise HTTPException(status.HTTP_400_BAD_REQUEST, "日期必须是 YYYY-MM-DD")
        if start > end:
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "from 不能晚于 to")
        with db.connect() as connection:
            report = diag.build_report(
                connection, start=start, end=end, version=version, baseline=baseline
            )

        if fmt == "json":
            return JSONResponse(report)
        if fmt != "csv":
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "format 只支持 json 或 csv")

        lines = ["section,version,key,value"]
        for entry in report["versions"]:
            for dimension in ("device_tier", "sdk", "abi"):
                for bucket, count in entry[dimension].items():
                    lines.append(
                        f"version_distribution,{entry['version']},{dimension}:{bucket},{count}"
                    )
            lines.append(f"version_samples,{entry['version']},batches,{entry['samples']}")
        for metric_id, block in report["metrics"].items():
            for field in ("count", "p50", "p95", "max", "batches"):
                lines.append(f"metric,{metric_id},{field},{block[field]}")
        for err in report["errors"]:
            lines.append(f"error,{err['code']},count,{err['count']}")
            lines.append(f"error,{err['code']},versions,{err['versions']}")
        if report["comparison"] and not report["comparison"].get("suppressed"):
            for metric_id, block in report["comparison"]["metrics"].items():
                lines.append(f"comparison_p50_pct,{metric_id},p50_change,{block['p50_change_pct']}")
                lines.append(f"comparison_p95_pct,{metric_id},p95_change,{block['p95_change_pct']}")
        return Response(
            content="\n".join(lines) + "\n",
            media_type="text/csv; charset=utf-8",
            headers={"Content-Disposition": 'attachment; filename="diagnostics-report.csv"'},
        )

    @app.get("/admin", response_class=HTMLResponse)
    def admin_page() -> str:
        return ADMIN_HTML

    @app.get("/admin/api/stats", dependencies=[Depends(require_admin)])
    def stats(response: Response, days: int = 30) -> dict[str, object]:
        days = max(1, min(days, 365))
        # 看板必须实时：禁止浏览器/中间代理缓存聚合结果。
        response.headers["Cache-Control"] = "no-store, max-age=0"
        with db.connect() as connection:
            today = _today()
            # 最新发布的版本即使还没有安装，也要出现在版本分布里（0 台），
            # 否则刚发版时看板看不到新版本，会被误判成统计没刷新。
            latest = [item["version"] for item in db.released_versions(connection)[-5:]]
            return {
                "installs_total": db.count_installs(connection),
                "new_installs_30d": db.new_installs_since(connection, (today - timedelta(days=29)).isoformat()),
                "dau": db.active_on(connection, today.isoformat()),
                "wau": db.active_between(connection, (today - timedelta(days=6)).isoformat(), today.isoformat()),
                "mau": db.active_between(connection, (today - timedelta(days=29)).isoformat(), today.isoformat()),
                "series": db.daily_series(connection, today, days),
                "versions": db.version_distribution(
                    connection, (today - timedelta(days=29)).isoformat(), latest
                ),
                "sdk": db.sdk_distribution(connection, (today - timedelta(days=29)).isoformat()),
                "data_quality": db.data_quality(connection),
                "paused": db.is_paused(connection),
            }

    @app.get("/admin/api/crashes", dependencies=[Depends(require_admin)])
    def crashes(days: int = 7, limit: int = 50) -> dict[str, object]:
        """崩溃指纹排行：只有指纹、分类与批次计数，没有任何实例级信息。"""
        days = max(1, min(days, 90))
        with db.connect() as connection:
            today = _today()
            start = (today - timedelta(days=days - 1)).isoformat()
            return {
                "from": start,
                "to": today.isoformat(),
                "items": diag.crash_ranking(connection, start, today.isoformat(), limit),
            }

    @app.get("/admin/api/releases", dependencies=[Depends(require_admin)])
    def releases() -> dict[str, object]:
        with db.connect() as connection:
            return {"items": db.released_versions(connection)}

    @app.post("/admin/api/releases", dependencies=[Depends(require_admin)])
    def register_release(payload: dict[str, str]) -> dict[str, object]:
        """登记正式版本。发布流水线在 GitHub Release 建好后调用一次。"""
        version = (payload.get("version") or "").strip()
        released_at = (payload.get("released_at") or "").strip()
        if not _VERSION_RE.fullmatch(version):
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "版本格式不合法")
        if not re.fullmatch(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z", released_at):
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "released_at 需为 UTC ISO 时间")
        with db.connect() as connection:
            created = db.register_release(connection, version, released_at)
            return {"registered": created, "version": version, "released_at": released_at}

    @app.get("/admin/api/data-quality", dependencies=[Depends(require_admin)])
    def data_quality() -> dict[str, object]:
        with db.connect() as connection:
            return db.data_quality(connection)

    @app.post("/admin/api/quarantine", dependencies=[Depends(require_admin)])
    def quarantine(payload: dict[str, object]) -> dict[str, object]:
        """隔离有证据的测试数据。只标记 excluded_reason，不删除任何行。"""
        action = str(payload.get("action") or "pre_release")
        with db.connect() as connection:
            if action == "pre_release":
                marked = db.quarantine_pre_release(connection)
            elif action == "release_day_emulator":
                version = str(payload.get("version") or "").strip()
                if not _VERSION_RE.fullmatch(version):
                    raise HTTPException(status.HTTP_400_BAD_REQUEST, "版本格式不合法")
                marked = db.quarantine_release_day_emulator(connection, version)
            elif action == "synthetic_batch":
                try:
                    min_batch = int(payload.get("min_batch") or 3)
                except (TypeError, ValueError):
                    raise HTTPException(status.HTTP_400_BAD_REQUEST, "min_batch 需为整数")
                marked = db.quarantine_synthetic_batches(connection, min_batch)
            elif action == "clear":
                reason = str(payload.get("reason") or "").strip()
                if not reason:
                    raise HTTPException(status.HTTP_400_BAD_REQUEST, "clear 需要 reason")
                marked = db.clear_quarantine(connection, reason)
            else:
                raise HTTPException(status.HTTP_400_BAD_REQUEST, "未知 action")
            return {"action": action, "affected": marked, "quality": db.data_quality(connection)}

    @app.post("/admin/api/pause", dependencies=[Depends(require_admin)])
    def pause(payload: PauseIn) -> dict[str, object]:
        with db.connect() as connection:
            db.set_meta(connection, "paused", "1" if payload.paused else "0")
            return {"paused": payload.paused}

    @app.post("/admin/api/purge", dependencies=[Depends(require_admin)])
    def purge(payload: dict[str, str]) -> dict[str, object]:
        if payload.get("confirm") != "DELETE":
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "确认串不符")
        with db.connect() as connection:
            db.purge(connection)
        return {"purged": True}

    @app.get("/admin/api/export", dependencies=[Depends(require_admin)])
    def export() -> Response:
        """导出聚合数据，不含 install_id 与删除凭证——导出物也不该能定位个人。"""
        with db.connect() as connection:
            today = _today()
            payload = {
                "generated_at": datetime.now(timezone.utc).isoformat(),
                "installs_total": db.count_installs(connection),
                "daily": db.daily_series(connection, today, 90),
                "versions": db.version_distribution(connection, (today - timedelta(days=89)).isoformat()),
                "sdk": db.sdk_distribution(connection, (today - timedelta(days=89)).isoformat()),
            }
        body = json.dumps(payload, ensure_ascii=False, indent=2)
        return Response(
            content=body,
            media_type="application/json",
            headers={"Content-Disposition": 'attachment; filename="telemetry-aggregate.json"'},
        )

    return app


app = create_app()


ADMIN_HTML = """<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>RM 统计后台</title>
<style>
 body{font-family:system-ui,-apple-system,"Noto Sans SC",sans-serif;margin:0;padding:24px;background:#0f0f10;color:#eaeaea}
 h1{font-size:18px;font-weight:600;margin:0 0 16px}
 .row{display:flex;gap:12px;flex-wrap:wrap;margin-bottom:16px}
 .card{background:#191a1c;border:1px solid #2a2b2e;border-radius:12px;padding:12px 16px;min-width:120px}
 .card b{display:block;font-size:22px;margin-top:4px}
 input,button{background:#222326;border:1px solid #33353a;color:#eaeaea;border-radius:8px;padding:8px 12px;font-size:14px}
 button{cursor:pointer} button:hover{border-color:#555}
 table{border-collapse:collapse;width:100%;font-size:13px} td,th{padding:6px 8px;border-bottom:1px solid #26272a;text-align:left}
 #log{margin-top:12px;font-size:12px;color:#8a8d93;white-space:pre-wrap}
</style></head><body>
<h1>RM 匿名使用统计</h1>
<div class="row">
  <input id="token" type="password" placeholder="管理员令牌" style="flex:1;min-width:220px">
  <button onclick="load()">加载</button>
  <button onclick="togglePause()">停用/恢复</button>
  <button onclick="exportData()">导出聚合</button>
</div>
<div class="row" id="cards"></div>
<div class="row"><canvas id="chart" height="120" style="width:100%;max-width:760px"></canvas></div>
<div class="row" id="dist"></div>
<div id="log"></div>
<script>
const $=(id)=>document.getElementById(id);
const url=(p)=>p;
function tok(){return $('token').value.trim()}
async function api(path, options){
  const response=await fetch(path,{...options,headers:{'Authorization':'Bearer '+tok(),'Content-Type':'application/json'}});
  if(!response.ok) throw new Error(await response.text());
  const type=response.headers.get('content-type')||'';
  return type.includes('json')?await response.json():await response.text();
}
function card(label,value){return `<div class="card">${label}<b>${value}</b></div>`}
async function load(){
  try{
    const s=await api('/admin/api/stats?days=30');
    $('cards').innerHTML=[card('累计实例',s.installs_total),card('近30天新增',s.new_installs_30d),
      card('DAU',s.dau),card('WAU',s.wau),card('MAU',s.mau),card('状态',s.paused?'已停用':'运行中')].join('');
    draw(s.series);
    const rows=Object.entries(s.versions).map(([k,v])=>`<tr><td>${k}</td><td>${v}</td></tr>`).join('');
    $('dist').innerHTML=`<table><tr><th>版本</th><th>实例</th></tr>${rows||'<tr><td colspan=2>暂无</td></tr>'}</table>`;
    $('log').textContent='';
  }catch(e){$('log').textContent='加载失败：'+e.message}
}
function draw(series){
  const c=$('chart'),dpr=devicePixelRatio||1;
  c.width=c.clientWidth*dpr;c.height=120*dpr;
  const ctx=c.getContext('2d');ctx.scale(dpr,dpr);
  const w=c.clientWidth,h=120,pad=4;
  ctx.clearRect(0,0,w,h);
  const max=Math.max(1,...series.map(p=>p.active));
  ctx.beginPath();
  series.forEach((p,i)=>{const x=pad+i*(w-2*pad)/Math.max(1,series.length-1),y=h-pad-(p.active/max)*(h-2*pad);
    i?ctx.lineTo(x,y):ctx.moveTo(x,y)});
  ctx.strokeStyle='#7aa2ff';ctx.lineWidth=2;ctx.stroke();
  ctx.fillStyle='#6b6f76';ctx.font='11px system-ui';ctx.fillText('峰值 '+max,pad,14);
}
async function togglePause(){
  try{const s=await api('/admin/api/stats?days=1');
    await api('/admin/api/pause',{method:'POST',body:JSON.stringify({paused:!s.paused})});
    await load();
  }catch(e){$('log').textContent='操作失败：'+e.message}
}
async function exportData(){
  try{
    const response=await fetch('/admin/api/export',{headers:{'Authorization':'Bearer '+tok()}});
    if(!response.ok) throw new Error(await response.text());
    const blob=await response.blob();const a=document.createElement('a');
    a.href=URL.createObjectURL(blob);a.download='telemetry-aggregate.json';a.click();
  }catch(e){$('log').textContent='导出失败：'+e.message}
}
</script></body></html>"""
