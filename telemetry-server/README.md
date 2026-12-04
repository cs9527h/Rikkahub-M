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

## 技术诊断 `/v1/diagnostics`（RM-638）

与 `/v1/ping` 是两条独立通道：ping 有假名 install_id，诊断**完全没有实例标识**——
库里没有 install_id/device_id/IP/UA 列，请求头除管理员鉴权外一律不读。

### 协议

```bash
curl -s -o /dev/null -w '%{http_code}\n' -X POST https://<host>/v1/diagnostics \
  -H 'Content-Type: application/json' -d '{
  "schema":"rm-diag-1","app_version":"2.1.0","sdk_major":33,"abi":"arm64-v8a","device_tier":2,
  "window_start":"2026-12-04","window_end":"2026-12-04",
  "metrics":[{"id":"startup_cold_ms","count":3,"sum":1234,"p50":420,"p95":610,"max":650}],
  "errors":[{"code":"api_timeout","count":2}]}'
# 期望 204
```

校验规则（任一不满足都整批 400，不入库、计入拒收计数）：

- `schema` 必须是 `rm-diag-1`；`app_version` 匹配 `^[0-9]+(\\.[0-9]+){1,3}(-(alpha|beta|rc)[0-9]+)?$`，≤20 字符；
- `abi` ∈ `arm64-v8a|armeabi-v7a|x86|x86_64|unknown`；`device_tier` 0..3；`sdk_major` 21..99；
- `window_start<=window_end`、跨度 ≤1 天、不接受未来窗口；日期必须真实存在；
- `metrics` ≤40 条、`id` 必须来自白名单枚举（见 `app/diagnostics.py` 的 `METRIC_IDS`），
  `count` 1..100000、`sum/p50/p95/max` 0..86400000、`p50<=p95<=max` 且 `p95<=sum`；
- `errors` ≤20 条、`code` 必须来自 `ERROR_CODES` 白名单，`count` 1..100000；
- 任意层级未知字段、`null`、嵌套对象/数组套数组一律拒绝；`install_id`/`device_id`/`ip`/`ua`
  这类字段名单独计数（`privacy_field`），明确 400；
- 请求体 >32KB 返回 413；同一来源每分钟默认 20 次（`TELEMETRY_DIAG_RATE_LIMIT`），
  超出 429 + `Retry-After`。限流键是 `sha256(盐 + 来源地址)` 前 16 位，盐每 10 分钟轮换、
  只存内存，不落盘；
- 单版本单日入库上限 `TELEMETRY_DIAG_DAILY_CAP`（默认 50000 行），超出静默丢弃并计数。

### 聚合报告

```bash
curl -s -H "Authorization: Bearer $TELEMETRY_ADMIN_TOKEN" \
  'https://<host>/v1/diagnostics/report?from=2026-11-28&to=2026-12-04&version=2.2.0&baseline=2.1.0'
```

加 `&format=csv` 得到同一份聚合数字的 CSV（指标一段、错误码一段），同样不含逐行记录。

返回按版本的批数/设备档位/SDK/ABI 分布、每指标的 count 总和与**分桶加权** P50/P95/max、
错误码排行（次数 + 涉及版本数）、关键指标版本对比百分比。批数 <5 的分组一律抑制
（`suppressed_groups` 计数）。**只返回聚合值，不含任何逐行/逐设备记录。**

给开发或其它 AI 读的报告：

```bash
TELEMETRY_DB=/data/telemetry.db python3 scripts/diagnostics_report.py \
  --from 2026-11-28 --to 2026-12-04 --version 2.2.0 --baseline 2.1.0 \
  --out-dir docs/diagnostics
# 输出 diagnostics-report.md / diagnostics-report.json；样本 <5 批时正文直接写「样本不足，待真实数据」
```

### 旧客户端兼容（2.0.0）

2.0.0 发的是另一份诊断体（`install_id` + 厂商/机型 + 屏幕参数，安全模式手动上传时多一个
15k 字符的 `crash` 栈），路径相同、没有 `schema` 字段。服务端按“无 `schema` 即旧体”分流：

- 旧体**继续接受**（204），字段缺失或类型偏差按置空处理，不让旧客户端 5xx；只有 JSON 坏掉
  或 >32KB 才 400/413；
- 旧体只进 `diagnostics_legacy_batches`（带 `install_id`/机型），**不进新表、不进聚合报表**，
  所以报表的版本/指标/错误排行不会混入旧口径；
- `crash` 原文不落库，只存 `crash_sha256` 与字符数（与新协议“绝不接受异常原文”一致）。

### 保留期

诊断批次（新旧两张表都算）保留 30 天，活跃记录沿用 90 天。部署时挂 cron 每天跑：

```bash
TELEMETRY_DB=/data/telemetry.db python3 -m app.cleanup --dry-run   # 先看要删多少
TELEMETRY_DB=/data/telemetry.db python3 -m app.cleanup
```

### 部署状态（未验证，属外部阻塞）

仓库里只有**可本地运行并已通过 pytest 的服务端**，没有任何已上线实例。真实部署仍缺：

1. 域名与 HTTPS 证书（诊断上报要求 TLS，客户端不会明文发送）；
2. `TELEMETRY_ADMIN_TOKEN` 的随机长串与分发（只放服务器环境变量，不进仓库）；
3. 持久卷上的 SQLite（`TELEMETRY_DB`），或换 Postgres 的迁移（当前只有 SQLite 路径）；
4. cron/定时器执行 `python -m app.cleanup`，否则 30 天保留期不会自动生效；
5. 客户端开关与上报节奏（在客户端分支实现，本仓库不改 Kotlin）；
6. 真实样本验证：目前只有测试数据，分位口径与抑制阈值都需要真实流量复核。

## 帮助与反馈 `/v1/feedback`（#695）

契约见 [`docs/FEEDBACK.md`](../docs/FEEDBACK.md)：服务端实现是
[`app/feedback.py`](app/feedback.py)，表结构在 [`app/db.py`](app/db.py) 的 `SCHEMA`，
测试是 [`tests/test_feedback.py`](tests/test_feedback.py)。**与统计/诊断同一进程、同一个
SQLite 文件、同一枚 `TELEMETRY_ADMIN_TOKEN`**，但路由、表、限流与保留期完全独立：
反馈正文、联系方式、截图不会进入技术诊断聚合，也不会出现在任何公开报表里。

### 用户端（无需登录）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/v1/feedback/policy` | 保留期、容量上限、分类（客户端展示的就是服务端真值） |
| POST | `/v1/feedback` | 提交，201 返回 `public_id` + 一次性 `query_token` |
| GET | `/v1/feedback/{public_id}` | 凭 `X-Feedback-Token` 查自己的反馈 |
| POST | `/v1/feedback/{public_id}/messages` | 补充说明，已处理的会被重新打开 |
| POST | `/v1/feedback/{public_id}/delete` | 本人删除，连同回复与截图真删 |
| GET | `/v1/feedback/{public_id}/attachments/{id}` | 凭凭证取自己的截图，`no-store` |
| GET | `/v1/feedback/announcements` | 公告，置顶在前 |
| GET | `/v1/feedback/public` | 公开信息流（只含用户显式公开且未处理的条目） |

编号 `public_id` 可以给人看，但**单独拿它换不到任何内容**：查询、补充、删除都要带
创建时返回的一次性 `query_token`，库里只存它的 sha256，丢了找不回。错凭证与不存在的
编号统一 403/404，不能用来枚举「谁提过反馈」。

### 管理端

`Authorization: Bearer $TELEMETRY_ADMIN_TOKEN`，与统计看板、诊断报告共用同一枚令牌：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/admin/api/feedback?status=&category=&q=&limit=&before=` | 列表 + 各状态计数 |
| GET/PATCH/DELETE | `/admin/api/feedback/{id}` | 详情 / 改状态（`open`/`replied`/`resolved`）/ 删除 |
| POST | `/admin/api/feedback/{id}/reply` | 回复，作者固定开发者 |
| GET | `/admin/api/feedback/{id}/attachments/{aid}` | 取截图，`no-store` |
| GET/POST | `/admin/api/announcements` | 公告列表 / 新建 |
| PATCH/DELETE | `/admin/api/announcements/{id}` | 编辑（含置顶、上下线）/ 删除 |

### 截图校验

客户端只发 base64（自己声明的 mime 不作数），最多 3 张、每张 ≤4 MiB、请求体 ≤16 MiB。
服务端按真实字节判定类型：PNG 逐块校验长度与 CRC、必须有 IHDR（含尺寸上限）与 IDAT；
JPEG 逐段校验长度、必须有 SOF 帧头与 SOS/EOI；WebP 校验 RIFF 块结构。
落库前剥掉 JPEG 的 APP1–APP15（EXIF/XMP）与 COM、PNG 的 `tEXt`/`zTXt`/`iTXt`/`eXIf`/`tIME`/`iCCP`、
WebP 的 `EXIF`/`XMP `/`ICCP`。纯 Python（`zlib` + `struct`）实现，不需要 Pillow。
附件以 BLOB 存库，不落文件系统、不产生公开 URL。

### 限流与保留期

```bash
FEEDBACK_RATE_LIMIT=6         # 每小时的提交上限
FEEDBACK_QUERY_RATE_LIMIT=60  # 每小时凭凭证查询/补充/删除/取图的上限
FEEDBACK_RETENTION_DAYS=180   # 工单保留期（最小 7 天），到期真删
```

超限返回 429 + `Retry-After`。保留期清理有两个触发点，语义一致、重复执行无害：
服务启动时的 lifespan（`feedback.purge_older_than`）与 cron 里的 `app.cleanup`：

```bash
TELEMETRY_DB=/data/telemetry.db python3 -m app.cleanup --dry-run
TELEMETRY_DB=/data/telemetry.db python3 -m app.cleanup   # 会顺带删到期反馈
```

### 反代注意

客户端的 `FeedbackApi.BASE` 是 `https://<host>/telemetry`，所以反馈复用现有的
`/telemetry/` 转发即可（同一进程才有同一枚令牌与同一个库）。但**必须放开请求体上限**：
3 张 4 MiB 截图 base64 之后约 16.8 MiB，而服务端在 16 MiB 处直接 413，nginx 默认的
`client_max_body_size 1m` 更是直接挡掉：

```nginx
location /telemetry/ {
    client_max_body_size 24m;
    proxy_pass http://127.0.0.1:18080;
    access_log off;
}
```

> 已知边界：`MAX_REQUEST_BYTES` 是 16 MiB，而 3×4 MiB 截图编码后约 16.8 MiB，
> 「三张都贴满」的极端提交会 413。契约没规定哪条优先，客户端目前会先压图；
> 若真需要收满三张大图，把 `MAX_REQUEST_BYTES` 与 nginx 一起提到 24 MiB。

### 本地验证

```bash
cd telemetry-server && python3 -m pytest tests -q
```

### 反馈服务端的三态（2026-12-04）

1. **生产代码**：`app/feedback.py` 已实现契约里的全部路由、校验、去元数据、存储、限流与保留期，可本机运行；
2. **自动化**：`tests/test_feedback.py` 覆盖提交、凭证越权、公开信息流、类型校验与去元数据、
   限流、请求体上限、补充/删除、管理端闭环、公告、保留期、policy 真值，全量 `pytest` 通过；
3. **外部验收缺口**：生产服务器尚未部署这条路由的转发（`/telemetry` 目前只挂统计与诊断），
   nginx 的 `/telemetry/` 还没有 24m 的请求体上限，客户端真机联调未做。
   在部署前，应用内提交会失败；客户端必须显示真实错误并允许手动重试，不得用模拟响应冒充成功。
