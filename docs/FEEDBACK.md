# 帮助与反馈（#695）双端契约

本文是「帮助与反馈」的唯一线上契约：客户端（Kotlin）、服务端（FastAPI）、管理后台三方照着它对齐。
字段名改动必须三处同时改，`telemetry-server/tests/test_feedback.py` 与
`app/src/main/java/me/rerere/rikkahub/data/feedback/FeedbackContract.kt` 是机器可执行的版本。

## 站点与认证

- 复用 #638 已部署的同一台服务端与 HTTPS；反馈只占独立路由前缀 `/feedback`。
- 用户端：**无需登录**。提交成功后服务端返回 `code`（人类可读编号）与 `credential`（随机凭证）。
  查询、补充、删除都只认 `credential`，公开 ID 一律不可枚举。
- 管理端：`Authorization: Bearer $TELEMETRY_ADMIN_TOKEN`，与统计看板、技术诊断共用同一枚令牌。
  服务端不存明文令牌，比较走常量时间哈希。未配置令牌时管理路由一律 403。

## 用户端路由

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/feedback/v1/announcements?q=` | 公告列表。`pinned` 排前面，其后按 `updated_at` 倒序 |
| POST | `/feedback/v1/tickets` | 提交反馈，返回 `{code, credential}` |
| GET | `/feedback/v1/tickets/{credential}` | 查自己的工单：正文、状态、开发者回复、附件元数据 |
| POST | `/feedback/v1/tickets/{credential}/notes` | 补充说明 `{body}`，追加为 `author=user` 的回复 |
| DELETE | `/feedback/v1/tickets/{credential}` | 真删：正文、回复、附件全部删除，不留 tombstone |
| GET | `/feedback/v1/tickets/{credential}/attachments/{id}` | 取附件字节，**必须带对凭证**，不做公开直链 |

提交体：

```json
{
  "category": "bug|feature|ui|performance|other",
  "title": "≤120 字",
  "body": "≤4000 字",
  "contact": "可选 ≤120 字",
  "screenshots": ["<base64 PNG/JPEG，不带 data: 前缀>"],
  "diagnostics": "可选，已通过白名单预览的技术诊断文本",
  "diagnosticsConsent": true
}
```

约束：

- 截图最多 3 张，单张 ≤2 MiB；服务端解码后校验**实际内容**（PNG/JPEG 魔数与可解析性），
  并剥掉 EXIF/APPn 等元数据后才落盘。
- 正文与标题做长度校验；空标题/空正文 422。
- 限流：同一来源 10 分钟 5 条、1 天 30 条（内存滑动窗口，不落 IP）。
- 提交成功后 `credential` 只在客户端本地保存，服务端只留 `sha256(credential)`。

## 管理端路由

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/feedback/admin/api/tickets?status=&category=&q=&limit=` | 列表 + 各状态计数 |
| GET | `/feedback/admin/api/tickets/{id}` | 详情 |
| POST | `/feedback/admin/api/tickets/{id}/replies` | 回复 `{body}`，作者固定 `developer` |
| PATCH | `/feedback/admin/api/tickets/{id}` | `{"status": "open|in_progress|needs_info|done", "pinned": bool}` |
| DELETE | `/feedback/admin/api/tickets/{id}` | 删除工单与附件 |
| GET | `/feedback/admin/api/announcements` | 公告列表（含未置顶） |
| POST | `/feedback/admin/api/announcements` | 新建 `{title, body, pinned}` |
| PATCH | `/feedback/admin/api/announcements/{id}` | 修改 |
| DELETE | `/feedback/admin/api/announcements/{id}` | 删除 |

## 存储与保留

- 表：`feedback_tickets`、`feedback_replies`、`feedback_attachments`、`feedback_announcements`，
  全部在同一个 SQLite 文件里，与技术诊断表**物理隔离**，不进聚合报表。
- 保留期 `FEEDBACK_RETENTION_DAYS`（默认 180）：到期由 `cleanup.expired()` 真删，
  与遥测的 `retention.py` 同一套语义。
- 附件以 BLOB 存在库内，路由侧只做带凭证的读取，不产生公开 URL。

## 隐私

- 不采集 IP、UA、请求头；限流键是内存里的短期哈希。
- 技术诊断是**独立授权**的：不跟随匿名遥测开关，默认不勾选；客户端提交前展示将要发送的白名单内容。
- 反馈原文不会被自动发到 GitHub，也不会进入任何公开报表。
