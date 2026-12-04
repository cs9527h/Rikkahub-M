# RM-039 / RM-041 项目级记忆隔离证据（2026-12-04）

## 结论

在已合入的 PR [#540](https://github.com/cs9527h/Rikkahub-M/pull/540)（`759fc2ea6`）基础上补齐了项目级记忆的生产链路缺口。项目身份沿用产品已确定的「工作区 = 项目」： `WorkspaceEntity.id` 是唯一项目 id，会话通过持久化的 `workspace_id` 固定所属项目，助手只是服务者，不再用 `assistant.id` 冒充项目身份。

最终 HTTP 请求路径（`ChatService` → `ChatRequestFactory` → `StepRequest.messages`）已加入真实请求断言：同一个助手分别服务项目 A/B 时，A 的请求只含 A 项目哨兵，不含 B 与助手私有库；项目删除后同一请求不再召回任何记忆，也不回退私有库。

## 作用域模型

| 作用域 | 标识 | 写入 | 读取 |
|---|---|---|---|
| 全局 | `__global__` | 开启 `useGlobalMemory` 后所有助手共用 | 替换私有/项目库，不合并 |
| 项目 | `project:<workspaceId>` | `writeToProjectMemory=true` 且会话固定了项目 | 同项目所有会话/助手共享 |
| 会话 | `session:<conversationId>` | 会话临时记忆 | 只读补充，不跨会话 |
| 共享授权 | `shared:<grantId>` | 不复制，直接指向真实库 | 显式授权的只读库 |
| 项目缺失 | `project:__unavailable__` | 拒绝写入 | 空库，绝不回退私有库 |

读取顺序由 `MemoryScopes.visibleScopes` 统一给出：全局库替换所有库；项目模式先项目库，再按授权补充；普通模式私有库加显式共享；会话库始终最后且只读。关闭 `enableMemory` 时返回空作用域，召回一次都不会发生。

## 修复的生产链路缺口

1. **项目库后台整理筛不到项目会话**：`HistoryMemoryManager.prepareIncremental` 原来把 `project:<uuid>` 当 `assistant_id` 过滤，项目会话永远为空。现在按 `workspace_id`/会话视角解析真实作用域。
2. **会话项目绑定只存在 config JSON**：新增 `conversationentity.workspace_id` 持久化列、索引和 44→45 迁移，支持按项目列会话、迁移、整理和删除；坏 JSON 不阻断升级。
3. **项目删除后串回私有库**：`Assistant.memoryId` 在项目模式且项目缺失时返回 `project:__unavailable__`；`ChatRequestFactory` 直接给 `TurnRecall(..., null)`；记忆工具不注册。
4. **同一助手多项目整理串库**：`MemoryConsolidator.pendingOf` 改用 `settings.getAssistantOf(conversation)` 的会话视角，而不是存储助手自身绑定。
5. **整理候选只按存储助手找项目**：DAO 增加按 `workspace_id` 与会话 id 的候选查询，成员判定按会话视角。
6. **删除与写入竞态**：项目工具统一经过 `WorkspaceRepository.memoryAccess.whileLive`，删除项目与后台整理写入同一闸门串行；删除后旧记忆文件保留（#559 设计），但不再注入/写入。
7. **分叉/删除会话不处理会话库**：`MemoryRepository.copyScope` 在 fork 时复制一次，`purgeScope` 在删除会话时清理；分叉后两个会话库独立演进。
8. **记忆中心显示已删项目库**：`MemoryCenterVM.scope` 在项目缺失时落到空哨兵库。
9. **“从历史重新整理”无法选同项目其他会话**：`MemoryReextractPicker` 接收 `targetScope`，`HistoryMemoryManager.sourcesForScope` 按项目/助手/全局作用域列会话。
10. **测试与并行 PR 重复**：吸收 #537 的注入层 E2E 与 #559 的删除撤销实现（cherry-pick 保留原作者），不另造第二套系统。

## 端到端隔离矩阵

| # | 要求 | 用例 | 层级 |
|---|---|---|---|
| 1 | 全局/项目/会话三级作用域 | `MemoryScopeIsolationTest`、`MemoryProjectScopeE2ETest` | JVM 注入链路 |
| 2 | 独立项目身份与持久化 | `ConversationProjectMigrationTest`（v44 带项目/无 config/坏 JSON → v45） | Instrumented Room |
| 3 | 同项目不同会话共享 | `ProjectMemoryIsolationMatrixTest#two sessions...` | JVM 注入链路 |
| 4 | 不同项目严格隔离 | `ProjectMemoryIsolationMatrixTest#different projects...` | JVM 注入链路 |
| 5 | 同一助手服务多项目不串库 | `ProjectMemoryIsolationMatrixTest#same assistant...` + `PromptPrefixRequestTest` 最终请求 | JVM + Instrumented HTTP 请求 |
| 6 | 提取/召回/整理/编辑/删除/管理界面 | `MemoryProjectWriteTest`、`HistoryMemoryManager` 作用域筛选、`MemoryCenter`/`ProjectMemoryAccess`、`MemoryReextractPicker` | JVM + UI 源码路径 |
| 7 | 项目切换/会话迁移/分支/备份/迁移 | `PromptPrefixRequestTest` 切换用例、`ChatService` fork/delete、`MemoryBackupCodecTest`、`ConversationProjectMigrationTest` | JVM + Instrumented |
| 8 | 关闭记忆不注入 | `ProjectMemoryIsolationMatrixTest#disabled memory...`、`MemoryRecallInjectionTest#turning memory off...` | JVM 注入链路 |
| 9 | 并发写入/删除/进程恢复/异常 | `ProjectMemoryConcurrencyTest`（20 并发建文件、12 并发同路径按 `NEW_FILE_VERSION` 只成功一次其余 Conflict、删除与写入串行、删除后拒绝写入、关闭并重开数据库模拟进程重启后项目库仍按作用域可见） | Instrumented Room |
| 10 | 最终 HTTP 请求不含其他项目记忆 | `PromptPrefixRequestTest#same assistant serving two projects...`（真实 `ChatRequestFactory` 抓 `StepRequest.messages`） | Instrumented 最终请求 |

## 验证命令与结果

JVM（本机，JDK 17 / Android SDK / Room 45 schema）：

```bash
./gradlew :app:testGithubDebugUnitTest \
  --tests 'me.rerere.rikkahub.data.ai.memory.*' \
  --tests 'me.rerere.rikkahub.data.sync.MemoryBackupCodecTest' \
  -x :web:buildWebUi --continue
```

最新变基后本机完整过滤套件 **189 例，0 失败 / 0 错误，1 跳过**（35 个测试类；跳过的是需要真实 API 的 `MemoryPromptCacheRealApiBenchmarkTest`），其中 `ProjectMemoryIsolationMatrixTest` 7 例、`MemoryProjectScopeE2ETest` 5 例、`ProjectMemoryWriteTest` 8 例、`MemoryBackupCodecTest` 15 例、`MemoryRecallInjectionTest` 17 例；`:app:compileGithubDebugKotlin`、`:app:compileGithubDebugAndroidTestKotlin`、`:app:compileGithubDebugUnitTestKotlin` 与 `spotlessCheck` 同步通过。完整套件结果见 CI 的 `testGithubDebugUnitTest` 报告与本文件附带的测试 XML。

本机无法启动 Android 模拟器，`ConversationProjectMigrationTest`、`ProjectMemoryConcurrencyTest`、`PromptPrefixRequestTest` 由 `daily-build.yml` 的 Instrumented 批次执行。GitHub Actions run [47296336807](https://github.com/cs9527h/Rikkahub-M/actions/runs/47296336807) 在代码/测试提交 `1bc7bd676` 上 **Build, test and lint 与 Instrumented tests 均 success**；memory 批次 `cases=36 failed=0 errors=0`，另两批 `cases=11`、`cases=1` 也全部通过。其后 `cd79bd07b` 只改本证据文档，不改代码。

## 与并行 PR 的协调

- #540：已合入的写入链路，本分支只在其上补齐，不重写。
- #501：项目库、`ProjectMemoryAccess`、Room 编辑/删除/恢复已合入，本分支复用。
- #594：记忆中心已有编辑入口保留项目身份，已合入；本分支的项目缺失空库与 `targetScope` 在其上补齐，不另造入口。
- #595：后台历史按会话固定的项目隔离、整理进度与来源复核已合入；本分支只补持久化 `workspace_id`、删除/写入闸门与会话库生命周期，不重复其整理逻辑。
- #536：只读工具方案已关闭，不并入。
- #537：测试分支，三个提交已 cherry-pick 到本分支并保留作者。
- #559：项目删除撤销工具实现已 cherry-pick，避免重复实现。

## 未做

- 未发布 2.1.0，未改版本号，未触发 Release。
- 未改变「工作区 = 项目」的产品设计，未新增 Project 实体或第二套存储。
- Instrumented 用例已由 GitHub Actions run `47296336807` 在模拟器上通过；本机因无模拟器只完成 JVM、编译与 spotless 验证。
