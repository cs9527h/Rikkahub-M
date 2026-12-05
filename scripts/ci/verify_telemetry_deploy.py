#!/usr/bin/env python3
"""部署后真实请求自检（telemetry 生产）。

只打真实 HTTP，不 mock：health、普通/崩溃/重负载诊断、隐私与越界拒绝、反馈路由、
管理端未授权、公开流分页无重复、私密反馈不进公开流。

约定：
- 合成数据一律带 `app_version=9.9.9`，部署后由 workflow 的 cleanup 模式按版本删除；
- 测试反馈正文带 `deploy-selftest-<sha7>` 标记，脚本自己凭 owner 凭证删除；
- 不写入任何真实用户内容、密钥或私密信息。

退出码 0 = 全部通过；1 = 有断言失败（workflow 直接失败，不静默）。
"""

from __future__ import annotations

import json
import os
import sys
import time
import urllib.error
import urllib.request

BASE = os.environ.get("BASE_URL", "https://8.133.167.195/telemetry").rstrip("/")
SHA = os.environ.get("SHA", "unknown")
SYNTHETIC_VERSION = "9.9.9"
DAY = time.strftime("%Y-%m-%d", time.gmtime())

failures: list[str] = []


def request(method: str, path: str, body: dict | None = None, headers: dict | None = None):
    data = json.dumps(body).encode() if body is not None else None
    head = {"Content-Type": "application/json", "Accept": "application/json"}
    head.update(headers or {})
    req = urllib.request.Request(BASE + path, data=data, headers=head, method=method)
    try:
        with urllib.request.urlopen(req, timeout=20) as response:
            return response.status, response.read()
    except urllib.error.HTTPError as exc:
        return exc.code, exc.read()


def check(name: str, got, want) -> None:
    ok = got == want
    print(f"{'PASS' if ok else 'FAIL'} {name}: {got} (want {want})")
    if not ok:
        failures.append(f"{name}: {got} != {want}")


def diagnostics_case(name: str, body: dict) -> None:
    status, payload = request("POST", "/v1/diagnostics", body)
    print(f"  body[{name}] {status} {payload[:120]!r}")
    check(f"diagnostics {name}", status, 204)


def main() -> int:
    base = {
        "schema": "rm-diag-1",
        "app_version": SYNTHETIC_VERSION,
        "sdk_major": 34,
        "abi": "arm64-v8a",
        "device_tier": 2,
        "window_start": DAY,
        "window_end": DAY,
    }
    plain = dict(
        base,
        metrics=[{"id": "startup_cold_ms", "count": 2, "sum": 3000, "p50": 1600, "p95": 1600, "max": 1600}],
        errors=[],
    )
    crash = dict(plain, crash="0123456789abcdef", crash_code="crash_java")
    heavy = dict(
        base,
        metrics=[
            {"id": "tokens_input", "count": 1234567, "sum": 1234567, "p50": 0, "p95": 0, "max": 0},
            {"id": "tokens_output", "count": 456789, "sum": 456789, "p50": 0, "p95": 0, "max": 0},
            {"id": "pss_kb", "count": 288, "sum": 120960000, "p50": 0, "p95": 0, "max": 420000},
            {"id": "frame_time_ms", "count": 38000, "sum": 620000, "p50": 16, "p95": 33, "max": 900},
        ],
        errors=[{"code": "api_timeout", "count": 3}],
    )

    diagnostics_case("plain", plain)
    diagnostics_case("crash", crash)
    diagnostics_case("heavy", heavy)

    check("privacy field rejected", request("POST", "/v1/diagnostics", dict(plain, install_id="x"))[0], 400)
    over = dict(base, metrics=[{"id": "tokens_input", "count": 10_000_001, "sum": 1, "p50": 0, "p95": 0, "max": 0}])
    check("over-cap rejected", request("POST", "/v1/diagnostics", over)[0], 400)

    check("feedback policy", request("GET", "/v1/feedback/policy")[0], 200)
    check("feedback public", request("GET", "/v1/feedback/public?limit=3")[0], 200)
    check("feedback announcements", request("GET", "/v1/feedback/announcements")[0], 200)
    check("admin unauthorized", request("GET", "/admin/api/feedback?limit=1")[0], 401)
    check("admin diagnostics unauthorized", request("GET", "/v1/diagnostics/report")[0], 401)

    seen: list[str] = []
    before: int | None = None
    before_pinned: bool | None = None
    pages = 0
    while True:
        query = "/v1/feedback/public?limit=3"
        if before is not None:
            query += f"&before={before}&before_pinned={'true' if before_pinned else 'false'}"
        status, raw = request("GET", query)
        if status != 200:
            check("public pagination", status, 200)
            break
        page = json.loads(raw)
        ids = [item["public_id"] for item in page["items"]]
        duplicated = set(ids) & set(seen)
        if duplicated:
            print(f"FAIL pagination duplicate ids: {sorted(duplicated)}")
            failures.append(f"pagination duplicate {sorted(duplicated)}")
        seen.extend(ids)
        pages += 1
        if not page["items"] or not page["has_more"] or pages > 30:
            break
        before = page["items"][-1]["cursor"]
        before_pinned = page["items"][-1]["pinned"]
    print(f"pagination pages={pages} items={len(seen)} unique={len(set(seen))}")
    if len(seen) != len(set(seen)):
        failures.append("pagination not unique")

    marker = f"deploy-selftest-{SHA[:7]}"
    status, raw = request(
        "POST",
        "/v1/feedback",
        {
            "category": "other",
            "title": "deploy selftest",
            "body": f"{marker} 合成测试，脚本结束前自动删除",
            "app_version": SYNTHETIC_VERSION,
            "sdk_major": 34,
            "visibility": "private",
        },
    )
    if status == 201:
        created = json.loads(raw)
        public_id, token = created["public_id"], created["query_token"]
        public = json.loads(request("GET", f"/v1/feedback/public?limit=50&q={marker}")[1])
        check("private hidden from public feed", len(public["items"]), 0)
        check("owner read with token", request("GET", f"/v1/feedback/{public_id}", headers={"X-Feedback-Token": token})[0], 200)
        check("owner read wrong token", request("GET", f"/v1/feedback/{public_id}", headers={"X-Feedback-Token": "bad"})[0], 403)
        check("owner delete", request("POST", f"/v1/feedback/{public_id}/delete", headers={"X-Feedback-Token": token})[0], 204)
        check("deleted feedback gone", request("GET", f"/v1/feedback/{public_id}", headers={"X-Feedback-Token": token})[0], 404)
    else:
        check("feedback submit", status, 201)

    if failures:
        print("VERIFY_FAILED:", "; ".join(failures))
        return 1
    print("VERIFY_OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
