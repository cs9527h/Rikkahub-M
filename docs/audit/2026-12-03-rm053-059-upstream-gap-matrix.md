# RM-053~059 上游差异 · 缺口 · 是否移植矩阵

复核时间：2026-12-03（UTC+8）。两侧都钉实际对象，不以提交标题或关键词替代代码对比。

| 项 | 值 |
|---|---|
| 上游仓库（计划书 `docs/upstream-sync.md` 指定） | `rikkahub/rikkahub`（`https://github.com/rikkahub/rikkahub.git`） |
| 上游 HEAD | `496c6311d395fefb21458535071ced6bbb694d2e`（`fix(google)`，2026-12-03） |
| 本次复核起点 | `17739023ec1b0785cce58256d09ac0ede3301da8` |
| RM `master` 基线 | `c3de832160517a6fce8f6bd41b0a45a208247f42` |
| 对比方法 | `git diff --stat origin/master upstream/master -- <域路径>` 逐文件；`git show upstream/master:<file>` 逐行核对；开放 PR #349 / #360 完整 diff 已读 |
| 开放 PR | #349 `feat/rm053-059-upstream-gaps`（UNSTABLE，未合并）；#360 `fix/rm056-mcp-tool-catalog-pagination`（UNSTABLE，未合并） |

> 分类口径：**已等价实现** = RM 已有同等或更稳的实现；**需要移植** = 上游有、RM 缺且应补；**不适用于 RM** = 产品/品牌/版本定位不同，不落地；**与 RM 冲突** = 上游行为与 RM 既有产品决策或加固方向相反，拒绝回退。

## 1. 上游提交区间 `17739023..496c6311`（7 条）逐条结论

| 上游提交 | 内容（上游依据） | RM 现状（file:line） | 分类 |
|---|---|---|---|
| `496c6311` | Google 模型列表缺 `supportedGenerationMethods` 时 `!!` 取值崩 NPE | `app/src/main/java/me/rerere/rikkahub/.../google/GoogleProvider.kt:162` `jsonArrayOrNull`，`:169-173` 空数组跳过；解析失败不进列表 | 已等价实现（RM 更稳），不移植 |
| `7f0a0504` | OpenAI Realtime 听写停止时提交音频并等最终转写 | `speech/.../asr/providers/OpenAIRealtimeASRController.kt:45` `FINAL_TRANSCRIPT_TIMEOUT_MS`、`:181` `withTimeoutOrNull` 等最终转写 | 已等价实现，不移植 |
| `dfcf07dcb` | 发送后滚动默认改为「跟随回复」 | `ui/pages/chat/ChatScrollAnchor.kt:39` 钉住用户消息、`:121` 完成后置顶；RM 无滚动方式开关 | 与 RM 冲突（产品决策保留钉住行为），拒绝 |
| `4a05c408` | 上游版本号 bump 到 3.3.4 | RM 独立版本号（`docs/VERSIONING.md`），`app/build.gradle.kts` 不由上游驱动 | 不适用于 RM |
| `3bb5cf8d` | README 赞助商排序 | `docs/NO_ADS_POLICY.md`：无赞助位 | 与 RM 冲突（无广告策略），拒绝 |
| `417545ca0` | README 赞助商排序 | 同上 | 与 RM 冲突，拒绝 |
| `6d2b2ba6e` | README 新增赞助商并移除真测 | 同上 | 与 RM 冲突，拒绝 |

计数：需要移植 0 ／ 已等价实现 2 ／ 不适用于 RM 1 ／ 与 RM 冲突 4（组）。

## 2. 五个功能域逐文件矩阵（RM-056 ~ RM-059）

### 2.1 MCP（RM-056：连接鉴权 / 工具调用错误处理）

上游目录 `app/src/main/java/me/rerere/rikkahub/data/ai/mcp/`，文件级 diff 共 5 个文件（`McpClientCleanup.kt`、`McpStatusStore.kt` 为 RM 独有拆分）。

| 上游依据（文件 / 提交） | RM 现状（file:line） | 分类 | 说明 |
|---|---|---|---|
| `McpSessionRegistry.kt` 连接/重连/鉴权状态机；`callTool` 鉴权失败回填 `NeedsAuthorization` | 同结构；RM 拆出 `McpStatusStore.kt:73-87`（状态流 get/update/remove）、`McpClientCleanup.kt`（20 行安全关闭）；`McpSessionRegistry.kt:219-268` 鉴权 `needsAuthorization` 判断、`:284-302` 同步失败回填状态 | 已等价实现（RM 结构更清晰） | 用例：`McpClientCleanupTest.kt` 3 例（取消父级仍收尾关闭、无响应关闭有界、致命错误不被降级）；`McpConnectionKeyTest.kt`、`McpToolSchemaTest.kt` |
| `McpOAuthCoordinator.kt` token 刷新 / 授权探测 | RM 同名文件；`ensureFreshToken` 刷新失败回退旧配置，`needsAuthorization` 探测 401/WWW-Authenticate | 已等价实现 | — |
| `McpOAuthDiscoveryClient.kt` 元数据发现；上游用裸 OkHttp callback 接线取消 | RM 复用公共 `common/http/Request.kt:11-28` `Call.await()`，已 `invokeOnCancellation { cancel() }` 并在取消时关闭响应；`McpOAuthDiscoveryCancellationTest.kt` 5 例覆盖取消不续跑、响应关闭、普通失败仍回退 | 已等价实现（RM 复用公共可取消封装） | 上游一处仅诊断增强：4xx 错误 message 带响应体片段（`HTTP ${code} for ${url}: ${body.take(300)}`），不影响功能，不移植 |
| `McpSessionRegistry.syncTools` 一次性 `sdkClient.listTools().tools`（上游 `:312`，单页） | master 现状同样单页；开放 PR #360 改为跟随不透明 `nextCursor` 完整翻页，含游标循环 / 无限游标 / 分页失败与取消传播 5 例 | **需要移植 → 已由 #360 覆盖，不重复实现** | 见第 3 节；#360 未合并前 master 仍有此目录完整性缺口 |
| 工具失败对外文案 | #329（`331113815`，已合入 master）落地 `ai/util/ToolFailure.kt` 分类文案，异常 message/堆栈不进上下文；`AgentLoop.runTool` 只回分类短文案 | 已等价实现 | 边界：分类文案不含响应体、URL、路径 |
| 上游 `ui/components/ai/McpPicker.kt` 独立 `McpPickerButton`（连接中徽章） | RM 把 MCP 选择收进输入框「+」面板 `McpPickerListItem`（`ui/.../McpPicker.kt:51`） | 与 RM 冲突（聊天页产品分叉），不回退单按钮形态 | — |

### 2.2 Skills（RM-056：技能发现 / 加载 / 权限边界）

上游 `app/src/main/java/me/rerere/rikkahub/data/skills/`，文件级 diff 仅 `SkillManager.kt` / `BuiltinSkillExtraction.kt`（后者 RM 独有）。

| 上游依据 | RM 现状（file:line） | 分类 | 说明 |
|---|---|---|---|
| 技能目录扫描、内置技能解压、同名用户覆盖内置 | `SkillManager.kt:54-67` `listSkills()` 合并用户/内置；`BuiltinSkills.kt:25-48` 临时目录原子替换；`BuiltinSkillExtraction.kt` 单次进程隔离 + 取消不吞 | 已等价实现 | — |
| 技能名 / frontmatter 合法性 | `SkillValidator.kt:13-25`（非空、无首尾空白、长度 ≤64、不以 `.` 开头、无分隔符/控制符、描述非空）；`SkillFrontmatterParser.kt` | 已等价实现 | 用例：`SkillValidatorTest.kt`、`BuiltinSkillsTest.kt`、`BuiltinSkillExtractionTest.kt` |
| 技能文件路径边界（防目录穿越 / 越权读） | `SkillPaths.kt:6-19` 目录名拒绝 `..`、分隔符；`:21-28` 附属文件 canonical 后必须落在技能目录内 | 已等价实现（数据层有守卫） | 用例：`SkillPathsTest.kt`（`../upload`、`foo/bar`、`foo\bar`、兄弟前缀 `../foobar/secret.md` 拒绝） |
| 工具暴露边界：仅已启用技能可达；名称/描述转义限长防标签注入 | `data/ai/tools/SkillsTools.kt:21` 按 `enabledSkills` 过滤；`:39-40` XML 转义 + 1024 截断；`:69` 兼容转义名；`:76-79` 附属文件经 `SkillPaths` 解析 | 已等价实现（工具层） | 用例：`SkillsToolsTest.kt` 2 例（目录名/显示名不一致可读、元数据转义截断）；工具级路径越权用例见本次代码 PR 补强 |

### 2.3 Workspace（RM-057：文件 / 终端权限隔离）

`workspace/` 模块 + `data/ai/tools/WorkspaceTools.kt`。差异方向全部为 RM 领先：上游用 `deleteRecursively()`（跟随软链），RM 用 `deleteTreeNoFollow`。

| 上游依据 | RM 现状（file:line） | 分类 | 说明 |
|---|---|---|---|
| 工作区内删除目录（上游 `WorkspaceFileSystem.kt:83` `file.deleteRecursively()`） | RM `FileTreeDelete.kt:20` `deleteTreeNoFollow`（`walkFileTree` 不 `FOLLOW_LINKS`）；`WorkspaceFileSystem.kt:86` 目录删除走无跟随删除；`WorkspaceManager.kt:80` 工作区删除、`:313-317` 临时目录清理同口径 | 已等价实现且 RM 更安全（拒绝软链逃逸带出根外目标） | 用例：`FileTreeDeleteTest.kt`、`WorkspaceFileSystemBoundaryTest.kt` |
| 路径穿越 / 根删除 / 根移动守卫（上游 `resolvePath` 无根 canonical 二次校验） | `WorkspaceFileSystem.kt:193-210` `resolvePath`：去反斜杠/前导斜杠/空字节，`canonicalFile` 后必须落在根 canonical 路径内；`:81` 根删除禁止、`:96-98` 根移动/替换禁止、`:99` 同源禁止 | 已等价实现且 RM 更严 | 用例：`WorkspaceFileSystemBoundaryTest.kt`（根别名删除/移动、嵌套目录软链不跟随删除、grep 跳过软链） |
| grep 打开前二次 `toRealPath` 复核、`NOFOLLOW_LINKS` 打开 | `WorkspaceFileSystem.kt:153-167` 双重软链校验 + `LinkOption.NOFOLLOW_LINKS` | 已等价实现 | — |
| `glob()` 结果过滤（上游未挡根外软链） | master `WorkspaceFileSystem.kt:116-130` 尚未加 `insideRoot` 过滤；开放 PR #349 提交 `bb9d41dff` 补同口径过滤（根外文件/目录/悬空软链排除，工作区内软链仍可见） | **需要移植 → 已由 #349 覆盖（workspace 单文件 + 用例），不重复实现** | 见第 3 节；#349 另含一个新增 workflow（`rm057-workspace-file-tests.yml`）与台账改动，按边界不随本次代码移植 |
| 工具层写/编辑审批边界 | `WorkspaceTools.kt:149`/`:193` `pathOutsideWritableRoots`；`WorkspaceBackend.kt:93-117` `isWritable` 最长匹配 + `normalizeAbsolutePath` 消解 `.`/`..`，越根返回 null | 已等价实现 | 用例：`WorkspaceLayoutTest.kt`（`/workspace/../etc/passwd`、`/x/../Documents/a.txt`、`/../workspace/a.txt` 均不可写） |
| 上游 `WorkspaceManager.kt` 新增 `moveFile/glob/grep` 委托 | RM 工具面与上游一致：`read/write/edit/shell/output/kill`，无独立 grep/glob/move 工具；这些委托在上游也未被工具层调用 | 不适用于 RM（未被消费的接口，不补空委托） | — |

### 2.4 Phone Use（RM-058：授权 / 中断 / 敏感操作确认）

| 上游依据 | RM 现状 | 分类 | 说明 |
|---|---|---|---|
| `data/ai/tools/local/PhoneUseTool.kt` 全文件 | `git diff --numstat` 为空：与上游逐字节一致（含 `PHONE_USE_BLOCKED_APPS` 支付/银行拦截 `:55`、`:208/:215/:359`；`ensureOperable` 每次动作前检查可见窗口 `:348`；被禁应用内不回传界面内容 `:354-359`） | 已等价实现（逐字节一致） | 用例：`PhoneUseToolTest.kt` 覆盖服务关闭/被系统停掉/连接中/悬浮窗关闭/自身前台/被禁应用不可列不可开/网格点击/滚动/过期下标/回车提交 |
| `phoneuse/PhoneController.kt`、`phoneuse/PhoneUseAccessibilityService.kt`、`GestureIndicator.kt` | 与上游差异仅为 `check { }` 替代 `if (!SDK_INT...) throw` 的写法等价重构；行为一致 | 已等价实现 | — |

> 备注：Phone Use 的真机授权链路、悬浮窗与无障碍服务在设备上的运行时回归不在本机可验证范围（无 Android SDK / 无真机），见第 6 节。

### 2.5 图像 / 视频生成（RM-059：进度 / 取消 / 保存失败处理）

`mediagen/` 模块 + `service/MediaCreationService.kt`。

| 上游依据 | RM 现状（file:line） | 分类 | 说明 |
|---|---|---|---|
| Provider 提交 / 轮询的 `runCatching`（上游普通 `runCatching`，取消会被吞成失败 Result） | RM 6 家 provider 统一 `runCatchingCancellable`（aliyun/apimart/minimax/openai/openrouter/volcengine `*MediaGenerationProvider.kt`）；`MediaCancellationContractTest.kt` 验证取消不被吞 | 已等价实现且 RM 更稳 | 用例：`ApiMartHttpFixtureTest.kt` + 7 份 apimart JSON 夹具（提交/处理中/完成/失败/限流/视频） |
| 轮询退避重试 / 4xx 立即失败 / 超时放弃，失败保留任务 ID 可重试 | `MediaCreationService.kt:366-391` `awaitTask`：失败计数、`isRetryable()`（408/429 除外的 4xx 不重试）、`MAX_QUERY_FAILURES=20`、`MAX_WAIT=24h`；`:314-320` 服务端终态失败清任务 ID 并给分类文案 | 已等价实现 | — |
| 提交中途失败回滚（不留下半条记录 / 孤儿素材） | `MediaInputCleanup.kt` 暂存目录清理；`MediaCreationService.kt:109-143` 登记任务→写记录，异常摘表并取消；`:393-410` 素材复制每段 `ensureActive` | 已等价实现 | 用例：`MediaInputCleanupTest.kt` 3 例（IO 交接取消删孤儿输入、已提交记录输入存活、清理失败不覆盖取消/致命错误） |
| 取消与启动恢复互斥，不产生脏数据 | `MediaCreationTransitions.kt` 按记录串行化 `serialize/resumeActive`；`MediaCreationService.kt:188-197` `cancel` 持过渡锁 `cancelAndJoin` 后再写 CANCELLED；`:222-251` `resumePending` 接管有任务 ID 的记录、提交前中断的标记失败 | 已等价实现 | 用例：`MediaCreationTransitionsTest.kt` 3 例（延迟取消阻止替代启动、恢复用当前记录而非旧快照、取消等待者不阻塞他记录/后续过渡） |
| 结果下载：残留在先清理、分片写入、取消断流关连接、原子改名 | `MediaCreationService.kt:412-473` `downloadOutputs`；`:475-497` 重试 3 次；`:499-534` `downloadOnce` 临时后缀文件 + 取消时 `call.cancel()` + `renameTo` 原子发布，finally 删残留 | 已等价实现 | — |
| 失败 / 取消的对外呈现 | `:585-601` `failureMessage`（服务端失败原因 / 远程取消 / 过期 / 通用失败）；`toDisplayMessage` 分类 HTTP 码 / code / message；`:536-560` 后台完成通知按图片/视频 × 成功/失败分文案 | 已等价实现 | — |

## 3. 开放 PR 依赖（不自行合并，交 Organizer 决策）

### 3.1 #360 `fix/rm056-mcp-tool-catalog-pagination`（MCP 分页目录）

- **覆盖范围**：`data/ai/mcp/McpSessionRegistry.kt:289` 调用点；新增 `McpToolCatalog.kt`（跟随 `nextCursor`、重复游标 / 256 页上限 / 失败与取消原样传播）；`McpToolCatalogTest.kt` 5 例。
- **与 master 冲突点**：基于 `53186d6a0`，相对当前 master 仅 `McpSessionRegistry.kt` 一处调用点改动；`mergeTools`/设置持久化沿用既有逻辑，冲突面小。
- **处置**：本矩阵对应缺口标记「已由 #360 覆盖」，本次不再实现分页逻辑；#360 是否合入由 Organizer 决定。

### 3.2 #349 `feat/rm053-059-upstream-gaps`（Workspace glob 软链过滤 + 台账）

- **可直接采用的范围**：提交 `bb9d41dff`，`workspace/src/main/java/me/rerere/workspace/WorkspaceFileSystem.kt` `glob()` 增加 `insideRoot`（`toRealPath()` 必须落在根 canonical 内，悬空软链一并排除）；用例 `WorkspaceFileSystemBoundaryTest.globOnlyReturnsPathsThatResolveInsideTheWorkspaceRoot`。
- **与 master 冲突点 / 不随带的部分**：
  - #349 另新增 `.github/workflows/rm057-workspace-file-tests.yml`（workspace 模块此前无 CI 门禁）——按本次边界不改 `.github/workflows/*`，该 workflow 是否补建需单独决策。
  - #349 改动 `docs/upstream-sync-state.json`、`docs/upstream-sync.md` 台账——属台账动作，不随代码移植。
- **处置**：glob 软链缺口在矩阵中标记「已由 #349 覆盖（待决策合入）」；本次不重复实现该过滤，也不替 #349 合并。

## 4. 需要移植清单（本轮确认）

| 编号 | 缺口 | 上游依据 | 现状 | 本次处置 |
|---|---|---|---|---|
| RM-056 | MCP 工具目录分页完整同步 | 上游 `McpSessionRegistry.kt:312` 单页 `listTools()`；RM master 同 | 开放 PR #360 已实现并带 5 例回归 | 复用 #360，不重复实现；待 Organizer 决策合入 |
| RM-057 | Workspace `glob()` 根外软链 / 悬空软链过滤 | 上游 `WorkspaceFileSystem.kt` glob 未挡软链；RM master 同 | 开放 PR #349 提交 `bb9d41dff` 已实现并带 1 例回归 | 复用 #349 范围；workflow 与台账改动另行决策 |

其余五域未发现「上游有、RM 缺且应补」的功能项。

## 5. 不适用于 RM / 与 RM 冲突清单

| 项 | 上游依据 | RM 立场 |
|---|---|---|
| 上游版本号 3.3.4 | 提交 `4a05c408` | RM 独立版本体系（`docs/VERSIONING.md`），不跟上游版本 |
| README 赞助商三处 | 提交 `3bb5cf8d` / `417545ca0` / `6d2b2ba6e` | `docs/NO_ADS_POLICY.md` 无赞助位，拒绝 |
| 发送后滚动默认跟随回复 | 提交 `dfcf07dcb`；上游 `ChatScrollAnchor` 行为 | RM `ChatScrollAnchor` 钉住用户消息，产品行为冲突，拒绝回退 |
| MCP 独立选择按钮 `McpPickerButton` | 上游 `ui/components/ai/McpPicker.kt` | RM 收进「+」面板列表项，聊天页布局为 RM 定制，不回退单按钮 |
| 上游软链跟随删除 `deleteRecursively()` | 上游 `WorkspaceFileSystem.kt` / `RootfsInstaller.kt` / `WorkspaceManager.kt` | RM 保留 `deleteTreeNoFollow` 无跟随删除，拒绝上游弱化 |
| 上游普通 `runCatching` 吞取消 | 上游 6 家 mediagen provider | RM 保留 `runCatchingCancellable`，拒绝取消被误判为失败 |
| 上游 `McpPickerButton` 等 UI 分叉 | 见 2.1 | 以 RM 现有输入面板为准 |

## 6. 验证边界与未覆盖

- 本机无 Android SDK（仅 JDK 11），未本地编译；所有编译 / 单测结论以 GitHub Actions run 为准，不在本机声称「编译通过」。
- Phone Use 无障碍服务、悬浮窗、授权弹窗的真机运行时回归，以及 Workspace 在真实 proot / SSH 环境下的软链与终端隔离，未做设备验收。
- 本矩阵只覆盖 RM-053~059 五域；其余 `app/src/main` 差异仍以 `docs/RM_VS_RB.md` 与历史台账为准。
- 上游后续提交需要下一次评审；本文件不推进 `docs/upstream-sync-state.json` 的人工基线。
