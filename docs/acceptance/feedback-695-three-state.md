# #695 帮助与反馈：三态记录（2026-12-04）

新增专项，**不动原 85 项分母与验收标准**。状态按「生产代码 / AI 可执行自动化 / 外部环境最终验收」三态分开记，不合并。

## 1. 生产代码

| 层 | 位置 | 状态 |
| --- | --- | --- |
| 服务端 | `telemetry-server/app/feedback.py`（+ `db.py` 表、`main.py` 挂载与启动期清理、`cleanup.py` 保留期） | 已合入 master（`2f0cf5d13`） |
| 服务端契约 | `docs/FEEDBACK.md` | 已合入 master |
| 客户端数据层 | `app/.../data/feedback/`：`FeedbackApi.kt`、`FeedbackModels.kt`、`FeedbackRepository.kt`、`FeedbackImagePreparer.kt`、`utils/SecureTokenStore.kt`（字段与 `telemetry-server/app/feedback.py` 逐项对齐） | 已合入 master（`a8bbf737`，PR #713） |
| 用户端 UI | `app/.../ui/pages/feedback/`：`FeedbackCenterPage.kt`（全部/我的、公告、公开信息流、搜索）、`FeedbackComposePage.kt`（分类/正文/联系方式/可见性/≤3 张截图/可选诊断二次确认/`/policy` 真值）、`FeedbackDetailPage.kt`（状态、往来消息、补充说明、凭证打码与复制、删除二次确认） | 已合入 master（`a8bbf737`） |
| 入口 | `SettingPage.kt`「关于」与「快速入门」之间新增「帮助与反馈」，`RouteActivity.kt` 注册 `Screen.Feedback` | 已合入 master（`a8bbf737`） |
| 管理后台 | `ui/pages/feedback/FeedbackAdminPage.kt`（令牌复用 `DeveloperOptions.adminToken`，一次授权统计/诊断/反馈通用）、`SettingDeveloperPage.kt` 入口 | 已合入 master（`a8bbf737`） |

关键约束落实情况：

- **复用基础设施**：同一台服务端与 HTTPS（`https://8.133.167.195/telemetry`）、同一枚 `TELEMETRY_ADMIN_TOKEN`，一次授权统计/诊断/反馈三块通用；未新建管理员账号体系。
- **公开与私密隔离**：`visibility` 默认 `private`，只有用户显式选择才 `public`；公开信息流只回摘要（不含联系方式与截图）。
- **凭证不可枚举**：`public_id` 可给人读，但查询/补充/删除/取图都必须带 `X-Feedback-Token`，服务端只存 `sha256(query_token)`；凭证不写日志、不随设置备份外流（独立 DataStore 文件）。
- **不伪造**：`/policy` 拿不到就禁用提交并可重试；提交失败显示服务端真实错误，不做假成功；截图在客户端重编码为 PNG（剥 EXIF）并按 3 MiB/张自检，服务端再按真实字节做结构校验与元数据剥离。
- **无额外后台开销**：无轮询、无 WorkManager 周期任务，全部用户动作触发。

## 2. AI 可执行自动化

| 门禁 | 覆盖 | 结果 |
| --- | --- | --- |
| `telemetry-server/tests/test_feedback.py` | 提交 / 越权 / 限流 / 容量 / 类型 / 去元数据 / 回复 / 完成与重开 / 删除 / 公告 / 保留期（含启动期清理） | 84→88 passed |
| JVM 单测 `FeedbackContractTest` 等 | 契约解析（未知字段、缺省值、坏负载）、错误分类（429/403/404/5xx/IO）、凭证往返与去重、白名单字段、日志行不含凭证 | 随 `a8bbf737` CI |
| 9 语言资源 | `values-*/strings.xml` 全部补齐 `feedback_*` 文案（`MissingTranslation` 门禁绿） | 随 `a8bbf737` CI |
| androidTest | 页面标题/双页签/表单可达、200% 字号下命中区域断言 | 随 `a8bbf737` CI |
| 设计/工程门禁（本次踩到的真实门禁，已全部修好） | `test_rm011_inventory.py`（Expressive 棘轮）、`dead_code_scan --check-baseline`、lint（`MissingTranslation`、`LocalContextGetResourceValueCall`） | 随 CI |

## 3. 外部环境最终验收

### 已完成（2026-12-04 深夜，生产环境实测）

1. **生产部署**：`8.133.167.195` 的 `rm-telemetry-telemetry-1` 已用 master 代码重新构建（镜像 `rm-telemetry-telemetry:latest`，旧镜像留 `:prev` 标签，代码目录留 `/opt/rm-telemetry/app_prev`，配置留 `/root/mate-https.conf.bak.feedback-telemetry.*`）。nginx 新增三条通道后 `nginx -t` 通过并 reload：
   - `/telemetry/v1/feedback`（`client_max_body_size 24m`，`proxy_read_timeout 60s`，`access_log off`）
   - `/telemetry/admin/api/feedback`、`/telemetry/admin/api/announcements`（`limit_req zone=rmtelconsole burst=10`，令牌由容器逐请求校验）
   原来 `location /telemetry/` 的 `client_max_body_size 64k` 会把带图反馈直接 413 掉，这是「合了代码也用不了」的真正原因。
2. **真实链路联调（无 mock）**：对 `https://8.133.167.195/telemetry` 发 12 条真实请求，全过：
   `/v1/feedback/policy` 200 且返回真实配置（保留 180 天 / ≤3 张 / 单张 4 MiB）→ 带图私密提交 201 拿到 `public_id` + `query_token` → 凭证读详情 200、匿名读 403 → 私密不进公开流 → 管理列表可见、`stats` 计数正确 → 错误令牌 401 → 管理员回复 200 → 标记 `resolved` 200 → 管理端取图 200（重编码后 139 B JPEG）→ 作者删除 204 → 删除后详情 404。
   另用一张 786 KB JPEG（JSON 体 1.05 MB）单独验证体积通道：201 提交成功，随即删除，证明不再被 64k 拦截。

3. **公开流与公告二次验证（同一轮补齐）**：公开提交 201 → 公开流立即可见且只含 `public_id/category/status/created_at/excerpt/replies`，联系方式、诊断、凭证均不出现 → 超过 3 张附件按契约返回 400（`ImageRejected: too_many_attachments`，与 `test_feedback.py` 一致）→ 非图片 400 → 管理端发公告 201 → 客户端 `/v1/feedback/announcements` 可读 → 未带令牌读管理接口 401 → 删除公告 204。
   `MAX_REQUEST_BYTES` 在代码里已是 24 MiB（注释写明「3 张 4 MiB 截图 base64 后约 16.8 MiB」），nginx 的 24m 与之对齐。

### 仍未完成（登记缺口）

4. **UI 观感未人工验收**：窄屏、200% 字号、深色主题、各语言只有静态保证与一条冒烟用例，缺人工过目与录屏（执行环境无 `/dev/kvm`，模拟器起不来）。
5. **管理端缺项**（服务端契约限制）：工单没有 `title`/`pinned` 字段，列表用 `public_id` + 正文摘要；分页游标已支持但界面只拉首页；分类筛选接口支持但未做 UI chip。

### 已核对、可以删掉的旧缺口

- **i18n 其实已完成**：`values/` 里 98 条 `feedback_*` 文案在 `ar/de/ja/ko-rKR/ru/th/zh/zh-rTW` 八个语种下各 98 条齐全，无 `translatable="false"` 残留；抽检 `de/ja/ar/ru/th/ko` 的状态、隐私说明、公告文案确为真实翻译而非英文占位。原记录「i18n 未完成」是合并前的旧结论，本行更正。

## 4. 已知风险

- 限流是进程内存态：多 worker 或重启即重置，NAT 后的用户会互相挤占额度。
- 管理端令牌即全量读图权限：令牌泄露等于反馈正文 + 截图泄露（既有设计，非本次引入）。
- JPEG 只剥 APP1–APP15/COM（保留 APP0/JFIF），PNG 保留 `pHYs`/`gAMA`：这些不含个人标识，但要「零元数据」还需再权衡解码兼容性。

## 5. 2026-12-05 P1 增补：公开流分页闪退

2.1.0 正式版现场「帮助与反馈 → 全部 → 加载更多」必闪退，定级 P1，先于普通 UI 优化处理。

- **根因**：服务端 `pinned DESC, id DESC` 与 `id < before` 游标不一致，置顶条目跨页重复；
  客户端无 `has_more`，空页把游标重置为 0 后按钮仍在，再点重复拉回第一页。
  两者都让同一 `public_id` 进入 `LazyColumn` 两次，重复 key 抛 `IllegalArgumentException`。
- **生产只读复现（2026-12-05）**：`GET /telemetry/v1/feedback/public?limit=2` 返回 1 条（`FB-1N0H5-VRN5G`，`cursor=10`），
  无 `has_more` 字段；`before=10` 返回空页。按旧客户端逻辑，空页后游标归零、按钮不消失，再点即重复。
- **修复**：服务端返回 `has_more`/`next_cursor` 并支持 `(pinned, id)` 复合游标；客户端新增
  `PublicFeedState` 去重、单飞、游标前进校验、失败保留与按 `public_id` 唯一 key 渲染。
  旧服务端未部署新字段时，客户端按「满页才有下一页」保守推断，本现场（1 条）直接隐藏按钮。
- **验证**：JVM 30 例（分页 12 例）0 失败；服务端 pytest 96 passed；仪器化 4 例随 CI 模拟器批次。
- **未做**：未提交/删除任何生产反馈，未改版本号、Tag、更新源；服务端镜像需另行批准后重建。
