# 逐文件审计结论（RM-061，2026-12-03）

对应产物：[源码清单与静态证据](2026-12-03-source-inventory.md)，由
`python3 scripts/ci/source_inventory.py --format markdown` 生成，CI 里用
`.github/workflows/source-inventory.yml` 校验「产物与源码树一致、同一输入同一输出」。

## 方法与边界

- 覆盖 `src/main` 下 15 个模块、891 个 `.kt/.java` 文件（175,273 行）。
- 每个文件记录：行数、列 0 顶层声明、按命名匹配的测试、反向引用数（含 `AndroidManifest.xml`、
  `*.gradle(.kts)`、`gradle/*.toml` 里的注册）、TODO/FIXME 数。
- **这不是行为正确性的结论**：命名匹配会漏掉「用别的文件名写的测试」，反向引用也不等于运行时会被调用。
  它解决的是「有没有证据、有没有人看」的问题，不替代人工代码审查。

## 本轮结论

1. **无引用且无测试：0 个。** 初版扫描报出的 4 个候选
   （`WorkspaceDocumentsProvider`、`ShortcutHandlerActivity`、两个 build-logic convention plugin）
   都只在清单/构建脚本里被引用，补上这两类引用来源后不再是候选。仓库没有可确认的死文件。
2. **有顶层声明但缺同名测试：665 个**，其中 662 个仍被其他代码引用。绝大多数是 Compose 页面
   （按行数排序的前十有 8 个是 UI 页面），这类页面靠模拟器用例与截图回归，不靠 JVM 单测。
3. 前十高风险文件的人工结论：

| 文件 | 行数 | 结论 |
| --- | ---: | --- |
| `service/ChatService.kt` | 1845 | 逻辑已拆到 `ConversationSession`、`ChatRequestFactory` 等有测试的部分；本文件自身只有 `LongChatSendAnchorTest` 间接覆盖。**仍有风险**，后续改动应优先抽纯逻辑出来测，而不是继续在类里堆分支。 |
| `ui/pages/setting/SettingProviderDetailPage.kt` | 1668 | Compose 页面，无 JVM 用例；模型表单校验逻辑应下沉到可测函数（当前基本在 composable 内）。 |
| `ui/pages/setting/components/TTSProviderConfigure.kt` | 1379 | 同上；TTS 供应商配置的字段校验没有独立用例。 |
| `ui/pages/memory/MemoryCenterPage.kt` | 1288 | 页面层；记忆召回/预算逻辑在 `MemoryRecallEngine` 等已有用例覆盖，页面只做展示。 |
| `ui/pages/extensions/workspace/WorkspaceDetailPage.kt` | 1224 | 引用数 651 是因为它调用的类型多，不代表被别处调用；无 JVM 用例，工作区 SSH/终端路径靠模拟器用例。 |
| `ui/pages/extensions/PromptPage.kt` | 1223 | 注入编辑页；`PromptPage` 名字在 1 个测试里出现，但没有覆盖保存/取消分支。 |
| `data/ai/memory/HistoryMemoryManager.kt` | 1176 | 记忆库管理，多个 memory 测试引用（召回、注入、迁移），核心路径已覆盖；文件大但多为编排代码。 |
| `ui/pages/backup/BackupPage.kt` | 1150 | 备份页；备份格式与恢复判定在 `BackupManager`/`PendingRestore` 有单测，页面层无。 |
| `ui/pages/setting/SettingSearchDetailPage.kt` | 1073 | 搜索供应商配置页，字段校验无独立用例。 |
| `ui/pages/chat/ChatDrawer.kt` | 1035 | 会话抽屉；窗口/滚动逻辑在 `ChatMessageWindow` 等有单测与模拟器回归，抽屉本身无。 |

## 仍未覆盖

- 没有做调用图分析（只看标识符出现），所以「被引用」不等于「可达」。
- 没有逐文件人工通读 UI 页面，页面级正确性仍依赖模拟器截图与真机验收。
- 复杂度/圈复杂度未统计；本次只量化「行数、测试、引用」三项可复算指标。
