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
- 公开信息流只取用户显式选择公开、且未完成的条目，只展示正文摘要，联系方式与截图
  永不出现。
- 反馈正文一律当纯文本存取，不解析 Markdown、不执行其中的任何指令。

## 用户端

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/v1/feedback/policy` | 保留期、容量上限、分类与收集说明（客户端必须展示服务端真值） |
| POST | `/v1/feedback` | 提交，201 返回 `public_id`、`query_token`、`retention_days` |
| GET | `/v1/feedback/{public_id}` | 凭 `X-Feedback-Token` 查看状态、往来消息、附件列表 |
| POST | `/v1/feedback/{public_id}/messages` | 补充说明；已完成的反馈会被重新打开 |
| POST | `/v1/feedback/{public_id}/delete` | 本人删除，连同回复与截图物理删除，204 |
| GET | `/v1/feedback/{public_id}/attachments/{id}` | 凭凭证取自己的截图 |
| GET | `/v1/feedback/announcements` | 已发布公告，置顶在前 |
| GET | `/v1/feedback/public` | 公开信息流，支持 `q` / `before` / `limit` |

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
- 正文 4–4000 字；最多 3 张截图，每张 ≤ 4 MiB，请求体 ≤ 16 MiB
- 截图只认真实内容的 JPEG/PNG/WebP（魔数 + 结构校验），落库前剥掉 EXIF/XMP/tEXt 等

## 管理端

全部复用统计后台的 `Authorization: Bearer <TELEMETRY_ADMIN_TOKEN>`，**不另建管理员
账号体系，一次授权三块通用**。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/admin/api/feedback` | 列表 + `stats`，支持 `status` / `category` / `q` / `before` / `limit` |
| GET | `/admin/api/feedback/{id}` | 详情，含联系方式、诊断标量与附件列表 |
| POST | `/admin/api/feedback/{id}/reply` | 回复，状态转 `replied` |
| PATCH | `/admin/api/feedback/{id}` | 改状态：`open` / `replied` / `resolved` |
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

## 客户端（Android）

| 位置 | 作用 |
| --- | --- |
| `data/feedback/FeedbackClient.kt` | 接口客户端 + 最小传输层；失败只有 `Failed` / `Offline` 两种，调用方必须展示并允许重试 |
| `data/feedback/MyFeedbackStore.kt` | 本机保存「我提交过的」编号、凭证、摘要与状态（最多 50 条） |
| `data/feedback/FeedbackScreenshots.kt` | 解码 → 按方向摆正 → 缩到 1600px → 重新编码 JPEG，元数据随之消失 |
| `ui/pages/setting/SettingFeedbackPage.kt` | 「全部 / 我的」双页签、搜索、公告、公开信息流、我的反馈 |
| `ui/pages/setting/SettingFeedbackComposePage.kt` | 分类、正文、截图、联系方式、公开开关、可选诊断（默认关，可预览白名单） |
| `ui/pages/setting/SettingFeedbackDetailPage.kt` | 状态、往来消息、补充说明、删除 |
| `ui/pages/setting/SettingFeedbackAdminPage.kt` | 开发者模式里的反馈管理：筛选、回复、完成/重开、删除、公告增删改与置顶 |

- 入口在设置「关于」分组里、紧接「关于」、在「快速入门」之前。
- 管理端复用 `DeveloperOptions.adminToken`，与统计数据、技术诊断是同一个
  `TELEMETRY_ADMIN_TOKEN`，输一次三处通用。
- 默认私密；「公开到反馈区」是显式开关，且只公开正文。
- 提交成功只认服务端 201 返回的编号与凭证；网络失败、429、5xx 都留在表单上显示真实
  原因并提供「重试」，不做后台静默重发。

### 本地验证（2026-12-04）

- `./gradlew :app:compileGithubDebugKotlin` → BUILD SUCCESSFUL
- `./gradlew :app:testGithubDebugUnitTest --tests "me.rerere.rikkahub.data.feedback.*"` →
  10 个用例全绿（客户端契约 7、本地索引 3）
- `python3 -m pytest telemetry-server/tests` → 84 passed

### 已知缺口

- 界面文案目前只有中文（与开发者选项页一致），其余语言回落到中文；11 个语言的翻译待补。
- 生产服务器尚未部署反馈路由，客户端联调需要先更新服务端。
