# 统计服务端部署说明

匿名使用统计的服务端：FastAPI + SQLite，单容器单文件库。规范见
[`docs/TELEMETRY.md`](../docs/TELEMETRY.md)，协议与威胁模型见
[`docs/TELEMETRY_PROTOCOL.md`](../docs/TELEMETRY_PROTOCOL.md)。

**代码已就绪，但没有部署到任何服务器，也没有开启真实收集。** 上线前必须完成
[`docs/TELEMETRY.md`](../docs/TELEMETRY.md) 里的告知、退出入口与隐私说明，否则客户端
内置配置保持 `enabled: false`，不会发出任何请求。

## 能记什么

| 记 | 不记 |
| --- | --- |
| 随机安装标识（UUIDv4，假名化） | IP、UA、请求时间戳 |
| 应用版本、Android 主版本 | 聊天、记忆、文件、模型、API Key |
| UTC 活跃日期（一实例一天一行） | 硬件标识、位置、通讯录 |

访问日志在容器启动参数里关掉（`--no-access-log`），代码里也不读 `X-Forwarded-For`。
删除凭证只存 sha256，原始凭证只在客户端手里。

## 当前部署现状（2026-11-29）

没有域名，用已有的 IP 证书上 HTTPS，链路上都是标准 TLS：

| 项 | 实际值 |
| --- | --- |
| 公网入口 | `https://8.133.167.195/telemetry`（复用主机上 `mate-ip` 的 Let's Encrypt IP 证书） |
| 后端 | 容器仅监听 `127.0.0.1:18080`，不直接对公网 |
| 管理后台 | `/telemetry/admin` 仅放行 127.0.0.1，公网访问返回 403 |
| 访问日志 | `/telemetry/` 与 `/updates/telemetry/` 均 `access_log off` |
| 签名私钥 | `/opt/rm-telemetry/keys/signing-key.pem`（0600，root，未进仓库） |
| 签名公钥 | 仓库 `config/telemetry-signing-public.pem`；客户端尚未内置（需新版本） |
| 远程配置 | `https://8.133.167.195/updates/telemetry/config.json` + `.sig`，当前 `enabled=false` |
| 数据库 | 已清空（端到端测试的合成实例已 purge），`installs_total=0` |

配置由 `publish_config.py` 用 openssl 现签，有效期 12 小时；`--enabled false` 时客户端拉到也会停发。
要真正开始收集，还差三件事，缺一件都不该打开 `--enabled true`：隐私说明公示、客户端内置公钥的新版本、每日续签的定时任务。

续签定时任务（启用后必需，未启用前不用跑）：

```cron
17 */6 * * * cd /opt/rm-telemetry && python3 publish_config.py --enabled true \
  --primary https://8.133.167.195/telemetry --out /var/www/updates/telemetry >/dev/null 2>&1
```

## 部署

```bash
cd telemetry-server
cp .env.example .env
python3 -c "import secrets;print('TELEMETRY_ADMIN_TOKEN='+secrets.token_hex(32))" >> .env
# 确认 .env 不在版本控制里
docker compose up -d --build
curl -s http://127.0.0.1:18080/v1/health
```

`.env` 只放在服务器上；仓库里只有 `.env.example`。管理员令牌泄露后立即改环境变量并
`docker compose up -d` 重启，旧令牌即刻失效。

### TLS

客户端拒绝非 HTTPS 目标（协议要求），所以必须前置 TLS。有域名用 Let's Encrypt；
只有 IP 时用受信任 CA 签发的 IP 证书（`subjectAltName=IP:…`），在 nginx 里终止：

```nginx
server {
    listen 443 ssl;
    server_name _;                      # 或统计子域名
    ssl_certificate     /etc/ssl/telemetry/fullchain.pem;
    ssl_certificate_key /etc/ssl/telemetry/privkey.pem;
    client_max_body_size 4k;

    location / {
        proxy_pass http://127.0.0.1:18080;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto https;
        # 显式不转发客户端地址给应用：应用也不读
        proxy_set_header X-Forwarded-For "";
        access_log off;
    }
}
```

nginx 自身的 `access_log off` 同样重要：默认格式会写 IP。

### 与现有服务隔离

- 独立端口（默认 18080，只绑回环）、独立容器、独立数据卷；
- 不复用更新服务的数据库、账号或反向代理 location；
- 服务器上只放统计库，不放 APK 签名私钥、不放 GitHub 令牌。

## 运维

```bash
# 备份（加密后异地存，保留不超过 30 天）
docker compose exec telemetry python -c "import sqlite3;s=sqlite3.connect('/data/telemetry.db');d=sqlite3.connect('/data/backup.db');s.backup(d);d.close()"
docker compose cp telemetry:/data/backup.db ./telemetry-$(date +%F).db
gpg -c ./telemetry-$(date +%F).db && rm ./telemetry-$(date +%F).db

# 保留期：原始活跃记录满 90 天清理
docker compose exec telemetry python -m app.retention --days 90 --dry-run
docker compose exec telemetry python -m app.retention --days 90

# 停用（客户端拿不到配置也会停，但服务端同时拒写，双保险）
curl -X POST -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
     -d '{"paused":true}' https://<host>/admin/api/pause

# 清空
curl -X POST -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
     -d '{"confirm":"DELETE"}' https://<host>/admin/api/purge

# 导出聚合（不含任何安装标识）
curl -H "Authorization: Bearer $TOKEN" https://<host>/admin/api/export -o telemetry-aggregate.json
```

停用后仍可删除：`POST /v1/delete` 不受暂停开关影响——用户放弃统计时，服务端不能因为
运维操作拒绝删除请求。

### 换服务器

1. 新机部署、导入备份（`sqlite3` 文件或 `backup.db`）；
2. 用新地址签发新配置（见 [`scripts/sign_telemetry_config.py`](../scripts/sign_telemetry_config.py)），
   `version` 必须比旧配置大，`primary`/`backup` 至少给一个可用地址；
3. 验证新服务 `curl /v1/health` 与一次上报；
4. 客户端拉到新配置后旧地址自然停用，再下线旧机；
5. 旧机数据按保留期清理或整体销毁。

主备双活时两边都要能按 `(install_id, day)` 幂等，重复计数不会发生；若只做主备切换
（非双活），切换窗口内的重复上报同样被主键吞掉。

### 卸载

`docker compose down -v` 后删除卷即销毁全部数据；客户端拉不到配置就会停止上报，
功能不受影响（彻底移除客户端代码需要后续版本）。

## 管理后台

`https://<host>/admin`，令牌走 `Authorization: Bearer`，页面不落地令牌（存在
`sessionStorage`）。展示累计实例、近 30 天新增、DAU/WAU/MAU、30 天趋势、版本与
Android 主版本分布，可停用/恢复、导出聚合。单设备记录不对外展示。

## 验证

```bash
cd telemetry-server
python3 -m pytest tests -q                      # 23 条：幂等、授权、停用、限流、无 IP 列
curl -s https://<host>/v1/health
curl -s -X POST https://<host>/v1/ping -H 'Content-Type: application/json' -d '{
  "install_id":"0f8fad5b-d9cb-469f-a165-70867728950e","app_version":"1.2.0",
  "sdk_major":34,"active_date":"'"$(date -u +%F)"'","delete_token":"'"$(openssl rand -hex 16)"'"}'
# 期望 204
```

同一天重复发同一条应仍返回 204 且 DAU 不变（幂等）。
