# 2026-12-05 2.1.0 线上紧急缺陷定位与修复

来源：用户提供的真机崩溃截图与操作反馈（反馈中心「加载更多」闪退、安全模式上传崩溃日志 400、
安全模式堆栈横向截断）。2.1.0 已冻结，本批改动进入下一修复版本候选，不改版本号、不动更新源。

## P1 反馈中心「加载更多」闪退

**现象**：主线程 `IllegalArgumentException: Key ... was already used`，堆栈落在
`androidx.compose.foundation.lazy` 的 key 索引。

**根因**（两处叠加）：

1. 客户端 `FeedbackCenterPage` 直接把新一页拼到旧列表：`publicItems + it.items`，
   然后用 `items(key = { it.publicId })` 渲染。只要服务端重复返回同一条，重复 key 就必然崩。
2. 服务端 `list_public` / `admin_list` 的排序是 `pinned DESC, id DESC`，游标却只有 `id`。
   置顶条目的 id 通常小于上一页末尾游标，第二页会再次返回它；同时客户端在空页时把游标
   置 0，下一次「加载更多」会重拉第一页，整页重复。

**修复**：

- 新增 `FeedbackFeedPaging`（纯函数）：按 `public_id` 稳定去重、保留先出现的条目；
  游标取本页最后一条非置顶条目；空页/短页/全重复/游标未前进一律判定到底。
- 新增 `FeedRequestGate`：同一时刻只允许一个追加请求；换搜索词/切页签会提升代次，
  旧响应直接丢弃，避免旧词结果拼进新列表。
- 列表渲染再加一层 `distinctBy(publicId)` 兜底，任何状态污染都不会把重复 key 交给 Lazy。
- 加载更多失败不再整屏清空列表，改为底部「加载失败 · 重试」。
- 服务端 `list_public` / `admin_list`：`before` 存在时排除置顶项（置顶只在第一页出现），
  消除重复返回。

## P1 安全模式「上传崩溃日志」HTTP 400

**现象**：点击上传返回 HTTP 400。

**根因**（生产实测，`POST /telemetry/v1/diagnostics`）：

```
带 crash 字段: {"detail":"拒绝：字段 crash 不合法"}  <- 400
空 metrics:    {"detail":"拒绝：字段 metrics 不合法"} <- 400
```

- 服务端 `rm-diag-1` 是白名单 + `extra="forbid"`，没有 `crash` / `crash_code` 字段；
- 安全模式进程刚起，聚合器为空，`metrics` 又要求 `min_length=1`。

客户端把「原始堆栈」塞进匿名诊断体，两条都不满足，必然 400。**不能**用放宽白名单来修：
那等于把自由文本放回匿名统计。

**修复**：

- 删除 `Diagnostics.uploadCrash`，匿名诊断体不再出现 `crash` / `crash_code`；
  发送前用 `hasUploadableMetrics` 拦住空批次，返回「暂无可上传的统计数据」而不是 400。
- 新增 `CrashReportSanitizer`：设备上先脱敏（去掉线程名、绝对路径、URI、邮箱、
  长引号内容，只留异常类型 + 脱敏 message + 应用栈帧 + 少量框架帧 + 指纹）。
- 新增 `CrashReportUploader`：走**用户主动提交的反馈**通道（`POST /v1/feedback`，
  私密、可删除），管理员在现有反馈后台可直接查看；用户拿到 `public_id` 可在「我的反馈」
  跟踪或删除。
- 安全模式上传前弹出确认框，展示将提交的脱敏内容；失败时展示服务端/网络给出的具体原因，
  并提供「重试」。

## P2 安全模式界面

- 堆栈卡片去掉 `horizontalScroll`，改为自动换行 + 可选中复制，纵向滚动；
- 新增「查看全文」弹窗，完整堆栈可滚动、可选择、可一键复制；
- 崩溃标题行展示阶段（启动阶段（首帧前）/ 运行期间），顶部说明按阶段区分，
  不再一律提示「上次启动时崩溃」；
- 间距从 `Md` 收到 `Sm`，按钮拆成两行，避免大字号下相互挤压。

## 自动化与联调证据

- JVM：`FeedbackFeedPagingTest`、`CrashReportSanitizerTest`、
  `DiagnosticsPrivacyGateTest`、`DiagnosticsPayloadGateTest`。
- 服务端：`test_public_feed_pagination_never_repeats_pinned_item`、
  `test_crash_field_stays_rejected_so_crash_reports_use_feedback`，本地 69 passed。
- 生产真实链路（2026-12-05）：
  - 用客户端真实构造的 JSON 提交崩溃报告 → `HTTP 201`，`public_id=FB-D7AVM-A9A94`；
  - 管理员列表/详情可见，`body` 含脱敏堆栈、不含 `/data/` 路径与原始 key；
  - 凭 owner token 删除 → `204`，随后 owner/admin 查询均为 `404`；
  - 旧客户端载荷在生产复现两条 400（见上）。

## 部署注意

- 客户端修复随下一修复版本发版生效。
- 服务端分页修复（`telemetry-server/app/feedback.py`）需要重新部署后才会消除重复返回；
  在部署前，客户端去重已能保证不再闪退。
