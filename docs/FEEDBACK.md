# 应用内反馈（#695）服务端契约

设置「关于」→「帮助与反馈」的用户端提交、查询、补充、删除，以及开发者模式里的
反馈管理后台，都走这一套接口。**与匿名统计共进程、共 SQLite 文件、共管理员令牌，
但路由、表、保留策略完全独立**：反馈正文、联系方式、截图永远不会进入技术诊断聚合
或公开报表。

代码：`telemetry-server/app/feedback.py`，表结构在 `app/db.py` 的 `SCHEMA`。
测试：`telemetry-server/tests/test_feedback.py`（真实 FastAPI + 真实 SQLite，无 mock 上传）。

## 隐私边界

| 存 | 不存 |
| --- | --- |
| 用户主动写的正文、可选联系方式 | IP、UA、请求时间戳 |
| 用户主动勾选附带的扁平诊断标量（白名单，≤40 项） | 聊天、记忆、提示词、文件、剪贴板、日志原文 |
| 截图（去 EXIF/XMP/文本块后入库） | 截图的原始元数据、原始文件名 |
| 编号 `public_id` + 查询凭证的 sha256 | 查询凭证明文 |

- 编号可以给人看、可以贴进聊天，但**只凭编号换不到内容**。查询、补充、删除都必须
  带创建时返回的一次性 `query_token`；服务端只存 sha256，丢了无法找回。
- 越权与不存在统一返回 403/404，避免用编号枚举出「谁提过反馈」。
- 公开信息流只取用户显式选择公开、且未完成的条目，只展示标题与正文摘要，联系方式与
  截图永不出现。标题是用户自填的短句（可空），正文仍然是唯一必填项。
- 反馈正文一律当纯文本存取，不解析 Markdown、不执行其中的任何指令。

## 用户端

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/v1/feedback/policy` | 保留期、容量上限、分类与收集说明（客户端必须展示服务端真值） |
| POST | `/v1/feedback` | 提交，201 返回 `public_id`、`query_token`、`retention_days`；`title` 选填（≤80 字符，空白按未填处理） |
| GET | `/v1/feedback/{public_id}` | 凭 `X-Feedback-Token` 查看状态、往来消息、附件列表 |
| POST | `/v1/feedback/{public_id}/messages` | 补充说明；已完成的反馈会被重新打开 |
| POST | `/v1/feedback/{public_id}/delete` | 本人删除，连同回复与截图物理删除，204 |
| GET | `/v1/feedback/{public_id}/attachments/{id}` | 凭凭证取自己的截图 |
| GET | `/v1/feedback/announcements` | 已发布公告，置顶在前 |
| GET | `/v1/feedback/public` | 公开信息流，支持 `q` / `before` / `before_pinned` / `limit`；返回 `items`、`has_more`、`next_cursor`，条目含 `title` 与 `pinned`，置顶在前 |

提交体（字段名即契约）：

```json
{
  "category": "bug",
  "body": "导出备份时进度条卡在 99%……",
  "contact": "可选",
  "app_version": "2.1.0",
  "sdk_major": 34,
  "locale": "zh-CN",
  "visibility": "private",
  "diagnostics": {"startup_ms": 812, "device_tier": 2},
  "attachments": [{"mime": "image/png", "data_base64": "..."}]
}
```

- `category`：`bug` / `feature` / `ui` / `performance` / `other`
- `visibility`：默认 `private`，只有用户显式选择才 `public`
- 正文 4–4000 字；最多 3 张截图，每张 ≤ 4 MiB，请求体 ≤ 24 MiB
- 截图只认真实内容的 JPEG/PNG/WebP（魔数 + 结构校验），落库前剥掉 EXIF/XMP/tEXt 等

## 管理端

全部复用统计后台的 `Authorization: Bearer <TELEMETRY_ADMIN_TOKEN>`，**不另建管理员
账号体系，一次授权三块通用**。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/admin/api/feedback` | 列表 + `stats` + `has_more` / `next_cursor`，支持 `status` / `category` / `q` / `before` / `before_pinned` / `limit` |
| GET | `/admin/api/feedback/{id}` | 详情，含联系方式、诊断标量与附件列表 |
| POST | `/admin/api/feedback/{id}/reply` | 回复，状态转 `replied` |
| PATCH | `/admin/api/feedback/{id}` | 改状态 `open` / `replied` / `resolved`，或改置顶 `pinned`；两者都缺省返回 422 |
| DELETE | `/admin/api/feedback/{id}` | 删除，连带回复与截图 |
| GET | `/admin/api/feedback/{id}/attachments/{aid}` | 取截图（`no-store`） |
| GET/POST | `/admin/api/announcements` | 公告列表 / 新建 |
| PATCH/DELETE | `/admin/api/announcements/{id}` | 编辑（含置顶、上下线）/ 删除 |

## 保留与清理

`FEEDBACK_RETENTION_DAYS` 默认 180 天，`python3 -m app.cleanup` 会按保留期物理删除
到期反馈及其回复、截图。`/v1/feedback/policy` 返回的就是这个真实值，客户端不得写死。

## 限流

- 提交：`FEEDBACK_RATE_LIMIT`，默认每小时 6 条/IP 级别（内存计数，不落盘）。
- 凭凭证查询/补充/删除/取图：`FEEDBACK_QUERY_RATE_LIMIT`，默认每小时 60 次。
- 超限返回 429 + `Retry-After`；客户端必须显示「稍后再试」，不得静默丢弃。

## 部署与三态

1. **生产代码**：本目录实现已完成，接口与存储均可运行。
2. **自动化**：`python3 -m pytest tests/`（84 passed）覆盖提交、越权、限流、
   容量、类型、去元数据、回复、完成/重开、删除、公告、保留期。
3. **外部验收**：生产服务器尚未部署反馈路由（`/telemetry` 现有部署只挂了统计）。
   客户端联调必须等服务器更新；在那之前应用内提交失败要显示真实错误并允许手动重试，
   不允许用模拟响应冒充成功。

## 客户端（2.1.0 实现）

代码：`app/src/main/java/me/rerere/rikkahub/data/feedback/` 与 `ui/pages/feedback/`。

- 入口：设置 → 关于 → 「帮助与反馈」（在「快速上手」之上）；管理员入口在开发者选项。
- 「全部」= `/v1/feedback/announcements` + `/v1/feedback/public`，只渲染摘要，不请求正文；
  「我的」= 本机保存的 `public_id + query_token` 逐条查 `/v1/feedback/{public_id}`。
- 查询凭证与管理员令牌存 `SecureTokenStore`（Android Keystore AES/GCM），
  不写日志、不进备份、不进模型上下文；旧版明文管理员令牌首次读取时迁移并删除。
- 提交前拉取 `/v1/feedback/policy`，保留期、字数、附件上限全部按服务端真值展示；
  默认 `private`，公开与诊断均需主动勾选，诊断可逐项预览。
- 截图走系统照片选择器，客户端先重新编码去掉 EXIF/XMP，再按 1.5 MiB 以内压缩；
  服务端仍会二次校验魔数并再剥一次元数据。
- 管理员：列表带 `stats`，状态仅 `open / replied / resolved`，复用同一个
  `TELEMETRY_ADMIN_TOKEN`；普通开发者开关不构成权限。

### 公开信息流分页契约（2.1.1 修复）

2.1.0 的「全部 → 加载更多」闪退是两层缺陷叠加：

1. 服务端按 `ORDER BY pinned DESC, id DESC` 排序，却只用 `id < before` 做游标，
   置顶条目在每一页都会重新出现，客户端把同一个 `public_id` 追加两次。
2. 客户端没有 `has_more`：空页返回后把游标重置为 0，按钮仍然可见，
   再点一次又拉回第一页，同一 `public_id` 第三次进入列表。
   `LazyColumn(items, key = { it.publicId })` 遇到重复 key 直接抛
   `IllegalArgumentException`，表现为点「加载更多」必闪退。

修复后的契约：

- 服务端多取一条计算 `has_more`，并返回 `next_cursor`；
  `before` 与 `before_pinned` 组成 `(pinned, id)` 复合游标。
- 旧客户端只传 `before` 时，服务端退化为「跳过置顶、只翻非置顶行」，同样不再重复。
- 客户端 `PublicFeedState` 负责去重、单飞（同一时刻只允许一个分页请求）、
  游标必须严格前进、失败保留已有条目；`has_more=false` 时「加载更多」整行不渲染。
- 搜索词变化会清空列表与游标并让旧响应失效；「我的」使用独立状态，互不污染。


### 联调状态

服务端代码与 pytest 已合入；**生产服务器（`/telemetry`）尚未部署反馈路由**。
在此之前，应用内提交会显示真实网络/服务端错误并允许重试，不会伪造成功。
客户端 JVM 契约测试：`app/src/test/java/me/rerere/rikkahub/data/feedback/FeedbackContractTest.kt`。
