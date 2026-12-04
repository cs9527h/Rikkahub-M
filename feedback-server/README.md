# 帮助与反馈服务端（#695）

应用内反馈社区的服务端：FastAPI + SQLite + 本地图片目录，单容器单文件库。
与 `telemetry-server` 同机、同一套 nginx/HTTPS、**同一枚管理员令牌**，但进程、数据卷、
数据表与保留策略完全独立，不做任何跨库关联。

## 接口一览

| 方法 | 路径 | 鉴权 | 说明 |
| --- | --- | --- | --- |
| GET | `/v1/health` | - | 存活与反馈总数 |
| GET | `/v1/policy` | - | 收集范围、用途、接收方、删除与保留期限 |
| POST | `/v1/session` | - | 领取随机凭证（`fbk_...`，服务端只存 sha256） |
| POST | `/v1/session/restore` | - | 用凭证找回身份，返回自己的反馈数 |
| GET | `/v1/announcements` | - | 官方公告 / 帮助 / 常见问题 |
| GET | `/v1/feedback?scope=public` | - | 公开信息流（仅 `approved`），支持 `q/type/status/sort` |
| GET | `/v1/feedback?scope=mine` | 凭证 | 我的反馈（公开 + 私密） |
| GET | `/v1/feedback/{no}` | 视情况 | 公开可匿名；私密/待审仅作者 |
| POST | `/v1/feedback` | 凭证 | multipart 提交：`type,title,body,visibility,contact?,diagnostics?,images[]` |
| POST | `/v1/feedback/{no}/messages` | 作者 | 补充说明 |
| POST | `/v1/feedback/{no}/public` | 作者 | `{"action":"request"\|"withdraw"}` |
| POST | `/v1/feedback/{no}/helpful` | - | 有帮助标记 |
| POST | `/v1/feedback/{no}/report` | - | 举报，累计 3 次自动下架待审 |
| DELETE | `/v1/feedback/{no}` | 作者 | 真删：行 + 时间线 + 图片文件 |
| GET | `/v1/images/{name}` | 视情况 | 附件；私密反馈的图只有作者凭证能取，`no-store` |
| GET | `/v1/admin/*` | Bearer | 列表、详情、回复、状态、审核、置顶、删除、脱敏导出、公告、保留策略、清理 |
| GET | `/admin` | 浏览器 + 令牌 | 网页管理后台（同一枚令牌，手机/电脑浏览器可用） |

## 部署

```bash
# 1) 代码
rsync -a --exclude .venv app Dockerfile docker-compose.yml requirements.txt \
      root@8.133.167.195:/opt/rm-feedback/

# 2) 复用 #638 的管理员令牌，不新建账号
grep '^TELEMETRY_ADMIN_TOKEN=' /opt/rm-telemetry/.env > /opt/rm-feedback/.env
chmod 600 /opt/rm-feedback/.env

# 3) 起容器（国内机器加镜像源，否则 pip 会读超时）
cd /opt/rm-feedback && \
  PIP_INDEX_URL=https://pypi.tuna.tsinghua.edu.cn/simple docker compose up -d --build

# 4) nginx 反代（只监听回环，TLS 由宿主终止）
#    location /feedback/admin -> 127.0.0.1:18081/admin
#    location /feedback/       -> 127.0.0.1:18081/   (client_max_body_size 12m)
nginx -t && systemctl reload nginx

curl -s https://8.133.167.195/feedback/v1/health
```

容器以 `read_only` + `no-new-privileges` + 非 root（uid 10002）运行，数据落在
`rm-feedback_feedback-data` 卷的 `/data`。

## 管理后台

- 浏览器打开 `https://8.133.167.195/feedback/admin`，输入 **#638 的 `TELEMETRY_ADMIN_TOKEN`**。
- 手机端也可以直接在 App 里用：设置 → 开发者选项 → 管理员后台，令牌一次输入，三个模块共用。
- 后台可搜索/筛选、查看截图与诊断、回复、改状态、标记修复版本、审核公开、置顶、删除公告与反馈、导出脱敏 JSON。

## 隐私与安全实现

- 不落盘 IP、UA、请求头；`uvicorn --no-access-log`，nginx 对应 location `access_log off`。
- 身份：客户端本地随机凭证，服务端只存 `sha256`；私密内容一律要求凭证，枚举编号读不到别人的数据。
- 联系方式、技术诊断、私密图片不进公开信息流；公开需用户主动申请 + 管理员审核。
- 图片：Pillow 校验真实图片后重编码为 JPEG，EXIF/GPS/ICC 全部丢弃，长边 2048、质量 82；
  单张 ≤2 MB、总数 ≤9 张、合计 ≤8 MB；随机 32 hex 文件名。
- 文本：控制字符与零宽字符清洗，长度上限（标题 120 / 正文 5000 / 回复 2000），客户端与管理端均按纯文本渲染。
- 诊断：只接收白名单字段（版本、SDK、ABI、设备档位、9 个数值指标），未知字段整条丢弃。
- 限流：内存滑动窗口，凭证 5 次/小时提交、IP 20 次/小时；举报 20 次/天；管理接口 20 次/分（nginx）。
- 保留：已解决/不解决 180 天、未解决 365 天后由后台任务真删（行 + 附件），策略可通过管理接口调整。

## 已知风险

`TELEMETRY_ADMIN_TOKEN` 目前只有 7 位字符，属于弱口令，公网管理接口可被暴力尝试。
建议尽快轮换为 32 字节随机串（`python3 -c "import secrets;print(secrets.token_hex(32))"`），
同步更新 `/opt/rm-telemetry/.env`、`/opt/rm-feedback/.env` 并重启两个容器，然后在 App 里重新输入令牌。
