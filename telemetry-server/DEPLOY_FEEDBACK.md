# 反馈路由上线清单（#695 生产部署）

客户端与服务端代码都已合入 master，但生产 `https://8.133.167.195/telemetry` 仍返回
`404`：反馈路由没有跑在那台机器上。本清单是把它从 404 变成 200 的唯一路径，
按顺序执行即可，不需要改客户端。

## 0. 前置检查

```bash
curl -s -o /dev/null -w '%{http_code}\n' https://8.133.167.195/telemetry/v1/health
# 期望 200；404/502 说明容器没起或 nginx 前缀没转到应用
```

## 1. 需要的环境变量（容器 env_file）

| 变量 | 必填 | 说明 |
| --- | --- | --- |
| `TELEMETRY_ADMIN_TOKEN` | 是 | 管理员令牌，与统计/诊断后台同一个；`openssl rand -hex 32` 生成 |
| `TELEMETRY_DB` | 是 | SQLite 路径，必须在卷里，例如 `/data/telemetry.db` |
| `FEEDBACK_RATE_LIMIT` | 否 | 单来源每小时提交上限，默认 `6` |
| `FEEDBACK_QUERY_RATE_LIMIT` | 否 | 单来源每小时查询/补充/删除上限，默认 `60` |
| `TELEMETRY_RATE_LIMIT` | 否 | 旧 ping 通道每分钟上限，默认 `60`（反馈路径已从该中间件排除，不占这里的额度） |

`.env.example` 已包含这些键；`.env` 只放服务器，禁止入库。

## 2. 建表 / 迁移

反馈用到 4 张表：`feedback`、`feedback_messages`、`feedback_attachments`、
`feedback_announcements`。全部是 `CREATE TABLE IF NOT EXISTS`，
**不需要手工写迁移 SQL，也不会动已有表**。

- 正常路径：`docker compose up -d --build` 后应用启动时 `init_db()` 自动补齐。
- 只想补表不重启：

```bash
docker compose exec telemetry python -c "from app import db; db.init_db(); print('schema ok')"
```

- 校验（容器内）：

```bash
docker compose exec telemetry python - <<'PY'
import sqlite3, os
c = sqlite3.connect(os.environ.get('TELEMETRY_DB', '/data/telemetry.db'))
names = {r[0] for r in c.execute("SELECT name FROM sqlite_master WHERE type='table'")}
need = {'feedback','feedback_messages','feedback_attachments','feedback_announcements'}
print('missing:', sorted(need - names) or 'none')
PY
```

## 3. 路由挂载点

`app/main.py` 的 `create_app()` 里已经调用 `feedback.register(app, ...)`，
挂在应用根下，路径是：

| 方法 | 路径 | 鉴权 |
| --- | --- | --- |
| POST | `/v1/feedback` | 无（限流 6/时/来源） |
| GET | `/v1/feedback/policy` | 无 |
| GET | `/v1/feedback/public` | 无 |
| GET | `/v1/feedback/announcements` | 无 |
| GET | `/v1/feedback/{public_id}` | `X-Feedback-Token` |
| POST | `/v1/feedback/{public_id}/messages` | `X-Feedback-Token` |
| POST | `/v1/feedback/{public_id}/delete` | `X-Feedback-Token` |
| GET | `/v1/feedback/{public_id}/attachments/{id}` | `X-Feedback-Token` |
| GET/PATCH/DELETE | `/admin/api/feedback…` | `Authorization: Bearer <TELEMETRY_ADMIN_TOKEN>` |
| GET/POST/PATCH/DELETE | `/admin/api/announcements…` | 同上 |

**不需要**在 nginx 里单独加 location：客户端基址是 `/telemetry`，nginx 把
`/telemetry/` 整体反代到 `127.0.0.1:18080/`，`/v1/feedback` 自然落在同一前缀下。
若现有配置只放行了 `/v1/ping` 之类单条路径，需要放宽到整个 `/telemetry/`。

## 4. nginx 必须改的一处：请求体上限

反馈允许 3 张截图、单张 ≤4 MiB、请求体 ≤16 MiB。现有统计站点是
`client_max_body_size 4k`，不改会直接 413：

```nginx
location /telemetry/ {
    client_max_body_size 16m;
    proxy_pass http://127.0.0.1:18080/;
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-Proto https;
    proxy_set_header X-Forwarded-For "";
    proxy_read_timeout 60s;
    access_log off;
}
```

改完 `nginx -t && nginx -s reload`。

## 5. 健康检查 URL

```bash
curl -s https://8.133.167.195/telemetry/v1/health        # {"status":"ok","paused":false}
curl -s https://8.133.167.195/telemetry/v1/feedback/policy | head -c 200
```

`/v1/health` 只证明统计通道活着；`/v1/feedback/policy` 200 才证明反馈路由已挂上。

## 6. 部署后自检

```bash
./scripts/check_feedback_deploy.sh https://8.133.167.195/telemetry
# 只读检查：health / policy / public / announcements / 管理端未授权 401 / 非法提交 422

./scripts/check_feedback_deploy.sh https://8.133.167.195/telemetry \
  --write --admin-token "$TELEMETRY_ADMIN_TOKEN"
# 端到端：提交一条私密反馈 → 公开流里查不到它 → 管理员列表能看到 → 凭凭证删除 → 再查 404
```

`--write` 会真的写一条测试反馈，脚本结束前自己删掉；只在部署验证时用。

## 7. 回滚

- 只回滚路由：把 `FEEDBACK_RATE_LIMIT=0` 不起作用（0 表示全拒），要停写请
  在 nginx 上对该前缀返回 503，或直接回退镜像到上一个 tag。
- 数据回滚：反馈表独立于统计表，`DELETE FROM feedback*` 不影响 installs/pings。
- 保留期清理：`app/cleanup.py` 已包含反馈正文/附件 180 天、审计 365 天；
  容器里按现有 cron 或 `docker compose exec telemetry python -m app.cleanup` 执行。
