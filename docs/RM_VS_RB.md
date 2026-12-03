# Rikkahub-M（RM）与 RikkaHub（RB）差异说明

核对时间：**2026-12-04 00:20 UTC**。本文比较两个固定的源码树，不代替已发布 APK、真机或服务端验证。

| 仓库 | 目标提交 | 提交时间（UTC+08:00） | Android 版本（源码） |
|---|---|---|---|
| RM | [`23d2604e5a8e60cdd162a36f3a672ad6d257eccc`](https://github.com/cs9527h/Rikkahub-M/commit/23d2604e5a8e60cdd162a36f3a672ad6d257eccc) | 2026-12-04 01:24:00 | 1.2.22 / 89 |
| RB | [`496c6311d395fefb21458535071ced6bbb694d2e`](https://github.com/rikkahub/rikkahub/commit/496c6311d395fefb21458535071ced6bbb694d2e) | 2026-12-03 11:52:00 | 3.3.4 / 201 |

上游提交级取舍见[RM-053~055 全量差异矩阵](audit/2026-12-04-rm053-055-upstream-full-matrix.md)：
分叉基点 `eb417de21..496c6311` 共 27 条，需要移植 5／已等价 12／不适用 7／冲突 3。
下表只列**有意保留**的产品差异，不重复矩阵里的逐提交结论。

## 有意保留的产品差异

| 范围 | 固定快照中的差异 | 对上游同步的要求 |
|---|---|---|
| 应用身份与构建 | [RM Gradle](../app/build.gradle.kts) 使用 `com.rikkahub.mate`，未配置 ABI split；[RB Gradle](https://github.com/rikkahub/rikkahub/blob/496c6311d395fefb21458535071ced6bbb694d2e/app/build.gradle.kts) 使用 `me.rerere.rikkahub`，非 bundle 构建启用 ABI split 并同时提供 universal。双方均配置 arm64-v8a、x86_64。 | 不同步包名、签名和版本策略；不能用 RB APK 覆盖安装 RM。下载资产以各自 release 为准。 |
| 供应商与品牌 | RB 有 `RecommendedProviders.kt`；RM 此路径不存在，保留用户自行配置的供应商。RM 直连模型 API，不恢复旧 Mate/AstrBot 强制配对。 | 保留 [RM 无赞助策略](NO_ADS_POLICY.md)、独立品牌和上游 AGPL-3.0 版权归属。 |
| 备份 | 两边都有本机、WebDAV、S3 入口。RM 使用统一的[备份页](../app/src/main/java/me/rerere/rikkahub/ui/pages/backup/BackupPage.kt)和[暂存恢复](../app/src/main/java/me/rerere/rikkahub/data/sync/PendingRestore.kt)，生成未加密 ZIP。RM 手动备份可排除配置凭据，默认包含；此快照的自动备份仍包含凭据。 | 不直接替换数据格式和迁移逻辑；HTTPS 不等于归档加密，也不保证 RM 备份可还原至 RB。 |
| 更新与发布 | 两边均有 `UpdateChecker.kt`；RM 另外维护独立的[发布工作流](../.github/workflows/release.yml)、更新源及 APK 校验。 | 保留 RM 下载源和签名门禁；涉及安装器或原位升级时需单独复验。 |
| 聊天滚动 | RM 发送后把用户消息钉在顶部、回复在下方展开（`ui/pages/chat/ChatScrollAnchor.kt`），设置项只有 `enableAutoScroll: Boolean`；RB `17739023e` 改成 `chatScrollMode` 两选一（`PIN_MESSAGE`/`FOLLOW_REPLY`），`dfcf07dcb` 把默认值改为 `FOLLOW_REPLY`。 | 钉住用户消息是 RM 的产品行为，不同步「默认跟随回复」与模式开关；该模式下长消息的 Peek 优化（`27f123daf`）仍需移植，见矩阵 3.5。 |
| 未配置模型时的入口 | RB `c08d72003` 移除聊天页的快速入门卡片；RM 保留快速导入入口（`ui/pages/chat/ChatList.kt` 的 `QuickStartCard`）。 | 保留 RM 的快速导入产品行为，不跟随删除。 |
| 语言资源 | RB 有 11 套 `values-*`（`en ar de ja ko ko-rKR ru th zh zh-rTW`）；RM 在本轮补入 `values-th` 后同样是 11 套，但 key 集不同（RM 1881 条，其中泰语覆盖 1777 条，其余回退英文）。 | 只按 RM 的 key 集补译，不整文件覆盖；`localeFilters` 与 `tools/i18n/config.yml` 同步维护。 |

## 代码模块与审查示例

- [RM Gradle 模块表](../settings.gradle.kts)与 [RB Gradle 模块表](https://github.com/rikkahub/rikkahub/blob/496c6311d395fefb21458535071ced6bbb694d2e/settings.gradle.kts)有 14 个共同声明，包括 `ai`、`ui`、`web`、`workspace`、`terminal`、`mediagen`、`oauth` 与 `app:baselineprofile`。RM 另外声明 `:telemetry`，并有独立的 `telemetry-server/` 目录；目录存在不代表服务已部署或数据正在上报。
- RM 的[历史记忆提取](../app/src/main/java/me/rerere/rikkahub/data/ai/memory/HistoryMemoryExtraction.kt)和[用量计价](../app/src/main/java/me/rerere/rikkahub/data/ai/UsageCost.kt)在 RB 快照无同名路径。它们是需要比较实现和迁移的业务差异，不能仅凭路径断言 RB 没有类似能力。
- 示例：RB `496c6311` 修复 Google 列表缺少 `supportedGenerationMethods` 导致整批失败。两边的 `GoogleProvider.kt` 在所比 SHA 均跳过无法判定类型的条目：[RB](https://github.com/rikkahub/rikkahub/blob/496c6311d395fefb21458535071ced6bbb694d2e/ai/src/main/java/me/rerere/ai/provider/providers/google/GoogleProvider.kt#L157-L175)把 `supportedGenerationMethods` 缺失的条目整条跳过，[RM](../ai/src/main/java/me/rerere/ai/provider/providers/google/GoogleProvider.kt#L162-L186)按「字段缺失＝类型未知」退回空列表继续过滤，`models` 缺失时返回空列表。这一缺字段行为已有等效实现，不据此宣称两份供应商实现完全等同，也无需仅为此覆盖 RM 文件。

## 复现双向差异

从 RM Git 仓库执行以下命令，取得两个固定提交。顺序是 **RB → RM**；`A` 表示 RM 独有、`D` 表示 RB 独有，`M` 表示同路径不同。关闭重命名推断，统计才可复跑。

```sh
rm_sha=23d2604e5a8e60cdd162a36f3a672ad6d257eccc
rb_sha=496c6311d395fefb21458535071ced6bbb694d2e
git fetch https://github.com/cs9527h/Rikkahub-M.git "$rm_sha"
git fetch https://github.com/rikkahub/rikkahub.git "$rb_sha"
git diff --no-renames --name-status "$rb_sha" "$rm_sha"
git diff --no-renames --name-status "$rb_sha" "$rm_sha" | cut -f1 | sort | uniq -c
git diff --no-renames "$rb_sha" "$rm_sha" -- app/build.gradle.kts settings.gradle.kts
```

该次比较：RM 2366 个树条目，RB 1530 个；RM 独有 871、RB 独有 35、同路径有差异 413，合计 **1319 个路径**，另有 1082 个相同（1530 − 35 − 413）。范围包含源码、资源、配置、自动化、测试和文档；数字不是功能数量，也不同于未合入的提交数。要追踪上游提交，先取完整历史、确定共同祖先，再逐提交标记已等效、待移植或明确不接收。仅看树差异不能据此判断提交是否已移植。

[2026-11-22 文件级历史快照](RM_VS_RB_FILE_DIFF.md)保留当时的路径和 blob 哈希，不与本次数字混用。见[上游审查台账](audit/upstream-review.md)及[项目优化计划](OPTIMIZATION_PLAN.md)，按已验证的源码、CI、真机三类证据记录后续变化。
