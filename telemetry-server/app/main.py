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
import threading
import time
from contextlib import asynccontextmanager
from datetime import date, datetime, timedelta, timezone
from typing import Annotated

from fastapi import Depends, FastAPI, Header, HTTPException, Request, Response, status
from fastapi.responses import HTMLResponse, JSONResponse
from pydantic import BaseModel, Field, field_validator

from . import db

INSTALL_ID = re.compile(r"^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
APP_VERSION = re.compile(r"^\d{1,3}\.\d{1,3}\.\d{1,3}(-[0-9A-Za-z.]{1,32})?$")
DAY = re.compile(r"^\d{4}-\d{2}-\d{2}$")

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
    limiter = RateLimiter(limit)

    @app.middleware("http")
    async def _limit(request: Request, call_next):
        if request.url.path.startswith("/v1/"):
            allowed, retry_after = limiter.allow(request.client.host if request.client else "unknown")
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

    @app.get("/admin", response_class=HTMLResponse)
    def admin_page() -> str:
        return ADMIN_HTML

    @app.get("/admin/api/stats", dependencies=[Depends(require_admin)])
    def stats(days: int = 30) -> dict[str, object]:
        days = max(1, min(days, 365))
        with db.connect() as connection:
            today = _today()
            return {
                "installs_total": db.count_installs(connection),
                "new_installs_30d": db.new_installs_since(connection, (today - timedelta(days=29)).isoformat()),
                "dau": db.active_on(connection, today.isoformat()),
                "wau": db.active_between(connection, (today - timedelta(days=6)).isoformat(), today.isoformat()),
                "mau": db.active_between(connection, (today - timedelta(days=29)).isoformat(), today.isoformat()),
                "series": db.daily_series(connection, today, days),
                "versions": db.version_distribution(connection, (today - timedelta(days=29)).isoformat()),
                "sdk": db.sdk_distribution(connection, (today - timedelta(days=29)).isoformat()),
                "paused": db.is_paused(connection),
            }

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
