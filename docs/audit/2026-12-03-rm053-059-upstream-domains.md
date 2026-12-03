# RM-053~059 上游复核：`17739023` → `496c6311` 与四个功能域的全量对比

复核时间：2026-12-03（UTC+8 夜间）。两侧都取实际对象：上游脚本 `compare` 与浅克隆都钉在提交 SHA 上。

| 项 | 值 |
|---|---|
| 上游 `rikkahub/rikkahub` HEAD | `496c6311d395fefb21458535071ced6bbb694d2e`（`fix(google)`，提交时间 2026-12-03T03:52:00Z） |
| 本轮起点（上次评审到） | `17739023ec1b0785cce58256d09ac0ede3301da8` |
| RM `master` | `48e729f3957468e6ab8612a363da601b77fd88d2`（#325） |
| 新增上游提交 | 7 条（`compare/17739023...master` 实测 `total_commits=7`，`ahead_by=7`、`behind_by=0`） |
| 上游浅克隆 | `git clone --depth 1` → `496c6311`，用于逐文件对比 `workspace/`、`mediagen/`、`phoneuse/`、`data/ai/mcp` |

**本轮上游没有越过 `496c6311` 的新提交。** 上一次复核（`docs/audit/2026-12-04-upstream-496c6311.md`）已经评估过这 7 条；本轮的工作是
把它们与 RM-053~059 的四个域对齐，**逐文件**确认「上游有、RM 没有」的代码，而不是重复提交标题级判断。

## 1. 逐提交结论（7/7，无待移植项）

| 上游提交 | 内容 | RM 现状（当前 master `48e729f`） | 结论 |
|---|---|---|---|
| `496c6311` | Google 模型列表缺 `supportedGenerationMethods` 时 `!!` 崩 NPE | `ai/.../google/GoogleProvider.kt:162` `jsonArrayOrNull` + `:169-173` 空数组时跳过；上游同处 `:161-165` 仍是 `as? JsonArray` 后直接 `in` 判断 | 已有等价（RM 更稳：解析失败不进列表），不移植 |
| `7f0a0504` | OpenAI Realtime 听写停止时提交音频并等最后一轮转写 | `speech/.../asr/providers/OpenAIRealtimeASRController.kt:45` `FINAL_TRANSCRIPT_TIMEOUT_MS`、`:181` `withTimeoutOrNull` 等最终转写 | 已有等价，不移植 |
| `dfcf07dc` | 发送后滚动方式默认改为「跟随回复」 | `ui/pages/chat/ChatScrollAnchor.kt:39` `pinned`、`:121` 完成后置顶、IME delta 在 pin 内不跟随 | 与 RM 产品行为冲突（钉住用户消息），拒绝 |
| `4a05c408` | 上游版本 3.3.4 | RM 独立版本号（`docs/VERSIONING.md`），`app/build.gradle.kts` 不由上游驱动 | 不适用 |
| `3bb5cf8d` `417545ca` `6d2b2ba6` | README 赞助商排序 / 新增赞助商 | `docs/NO_ADS_POLICY.md`：无赞助位 | 拒绝 |

计数：移植 0 ／ 已有等价 2 ／ 不适用 1 ／ 拒绝 4。7 条中没有需要 cherry-pick 的提交，`reviewed_upstream` 按策略不前移。

## 2. 四个功能域逐文件实测（RM-053 全面差异）

对四个域做 `diff -rq RM 496c6311`（浅克隆），差异文件数如下。差异方向全部是 **RM 领先或等价**，没有「上游有、RM 缺」的实现：

| 域 | 差异文件 | RM 独有文件 | 上游独有文件 | 结论 |
|---|---|---|---|---|
| `workspace/`（RM-057） | 5（`WorkspaceFileSystem`、`WorkspaceManager`、`RootfsInstaller`、`ssh/SshConnectionPool` 等） | `FileTreeDelete.kt` | 无 | RM 有软链不跟随删除与根路径守卫；上游仍是 `deleteRecursively()` |
| `mediagen/`（RM-059） | 6（六家 provider 的 `runCatching` → `runCatchingCancellable`） | 无（测试独有 `MediaCancellationContractTest.kt`） | 无 | RM 全区 6 个文件改用可取消的 `runCatching`，取消不会被吞成失败 Result |
| `app/.../phoneuse/`（RM-058） | 0 | 无 | 无 | 与上游逐字节一致（含 `PHONE_USE_BLOCKED_APPS` 支付/银行拦截、悬浮窗前置条件、服务被系统停掉的区分提示） |
| `app/.../data/ai/mcp/`（RM-056） | 5 | `McpStatusStore.kt`(46 行)、`McpClientCleanup.kt`(20 行) | 无 | RM 拆出状态仓库与连接清理；上游把这些内联在 `McpSessionRegistry` |

另有 1 处 UI 差异属于**产品分叉**，不移植：上游 `ui/components/ai/McpPicker.kt` 提供独立的 `McpPickerButton`（带连接中徽章），RM 把 MCP 选择改成输入框「+」面板里的 `McpPickerListItem`（`McpPicker.kt:51`），聊天页布局是 RM 定制，不回到上游的单按钮形态。

## 3. RM 在四个域里已经比上游强的实现（可指代码）

- **Workspace**：`workspace/src/main/java/me/rerere/workspace/FileTreeDelete.kt:20` `deleteTreeNoFollow`（`Files.walkFileTree` 无 `FOLLOW_LINKS`），`workspace/` 内 10 处调用；`WorkspaceFileSystem.kt:81`/`:96` 的根删除/根移动守卫；`:166` grep 打开前二次 `toRealPath` 复核。
- **媒体生成**：`mediagen/` 6 个 provider 文件用 `me.rerere.common.util.runCatchingCancellable`；`app/.../service/MediaCreationService.kt:366-390` `awaitTask` 对可重试错误退避重试（`MAX_QUERY_FAILURES = 20`，`isRetryable()`），4xx 立即失败并保留任务 ID 供重试。
- **MCP**：`app/.../data/ai/mcp/McpStatusStore.kt` 统一状态流（`get/update/remove`）＋ `McpClientCleanup.kt` 连接清理；用例 `app/src/test/.../mcp/McpStatusStoreTest.kt`、`McpClientCleanupTest.kt`。
- **Phone Use**：与上游一致，`data/ai/tools/local/PhoneUseTool.kt:55` 的支付/银行应用名单、`:348` `ensureOperable` 每次动作前检查所有可见窗口、`:354-359` 被禁应用内不回传界面内容。

## 4. 本轮唯一代码改动：`glob` 不再返回越界软链

四域对比时在 `workspace/` 发现一个真实缺陷（上游同样存在，属于 RM 自己的边界修复，不是移植）：

- 症状：`WorkspaceFileSystem.grep()` 在 `:158-159` 已经用 `toRealPath().startsWith(rootPath)` 把指向工作区外的软链挡掉，`glob()` 没有。
  工作区里执行过 `ln -s /data/data/<pkg>/files link` 之后，`glob("*.txt")` 会把 `leak.txt`、`outside-dir` 这类条目当成正常结果返回；
  `WorkspaceFileEntry.isDirectory` 还会跟随软链把根外目录报成 `isDirectory = true`。模型据此去 `read`/`list`，拿到的是
  「Path escapes workspace root」而不是「没有这个文件」，浪费回合，也让工具结果与 `list`/`read` 的判定自相矛盾。
- 修复：`WorkspaceFileSystem.glob()` 增加与 `grep` 同口径的 `insideRoot` 过滤（`toRealPath()` 解析后必须仍落在根的 canonical 路径内），
  悬空软链同样不返回；相对路径统一按根的 canonical 路径 `relativize`，避免根被符号链接指向时 `relativize` 抛异常。
- 为什么本地没有等效实现：`list()` 返回软链条目是安全的（读的时候 `resolvePath` 会 canonical 化并拒绝越界），所以历史修复只覆盖了
  `grep` 与删除/移动；`glob` 的输出直接喂给模型当路径列表用，缺少同一道过滤就变成「给了一条用不了的路径」。
- 用例：`workspace/src/test/java/me/rerere/workspace/WorkspaceFileSystemBoundaryTest.kt`
  `globOnlyReturnsPathsThatResolveInsideTheWorkspaceRoot`：根外文件软链、根外目录软链、悬空软链都被排除，工作区内软链仍可见，
  同一目标直接 `list` 仍抛 `IllegalArgumentException`，外部文件内容不被改动。

## 5. 验证状态

- 本机是 Android 手机上的 Ubuntu proot，没有 JDK/Android SDK，**本地不编译、不跑 Gradle**；用例与编译结论以 PR 的 GitHub Actions 运行为准，
  运行 URL 记在本 PR 描述与 `last_review` 之外（台账只记录可指向 SHA 的事实）。
- 新增 `workspace/` 的 JVM 回归门禁 `.github/workflows/rm057-workspace-file-tests.yml`：此前**没有任何 CI 任务跑过
  `:workspace:testDebugUnitTest`**（`daily-build.yml` 只列 `:ai`/`:speech`/`:telemetry`/`:app`），workspace 的边界用例只在本地跑过。
  新工作流在 PR 触发，跑 `WorkspaceFileSystemBoundaryTest` 与 `FileTreeDeleteTest`，并从 test-results XML 里核对
  `globOnlyReturnsPathsThatResolveInsideTheWorkspaceRoot` 等三个用例确实执行且未失败，避免「任务跳过/用例改名」被当成绿。
- 已做的本地核对：`git diff --check`、文件内 API 只用了同文件已有的 `java.nio.file.*`（`Files`、`Path`、`LinkOption`），无新增依赖；
  行宽按 `build.gradle.kts` 的 ktlint 配置（120）控制。
- 未做：真机验收（Workspace 工具在手机上跑软链场景）、`media`/`mcp` 四域的运行时回归——本轮没有改动它们，不声称已验证。

## 6. 未覆盖项

- 四个域之外的 `app/src/main`（632 个差异文件）本轮不重评，仍以 `docs/RM_VS_RB.md` 与历史台账为准。
- 上游只有 7 条新提交且都被判定为已有/拒绝，故本轮 **0 次 cherry-pick**；RM-053 的「意外缺失」结论只覆盖 `17739023..496c6311` 这个区间。
- 开放 PR #329 改 `data/ai/tools` 的工具错误文案，与本 PR（`workspace/` 模块）无重叠；改动前已核对
  `git log origin/master --oneline -- workspace/...`，最近一次是 #110。
