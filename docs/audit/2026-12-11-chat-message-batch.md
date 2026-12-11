# 消息气泡与操作行用例纳入仪器化门禁（2026-12-11）

## 背景

第 14、15 轮已经补上 `schema` / `fts`（Room 迁移、FTS）与 `files` / `sync`（文件存储、备份恢复）
四批此前从未被任何 workflow 执行的仪器化用例。本轮继续对账，目标换成聊天消息气泡本身。

`app/src/androidTest/java/me/rerere/rikkahub/ui/components/message/` 下有 11 个类、41 条 `@Test`，
覆盖头像与昵称换行、删除确认、菜单动作顺序、元信息垂直节奏、思考条与正文不相交、
时间戳单行、时间行布局、选中引用、用量来源。

## 本轮查出的问题

`scripts/ci/evidence_targets.py` 里 RM-013 / RM-014 / RM-015 三个条目的 `automated` 字段写的是：

> `daily-build.yml / release.yml 全量 connectedGithubDebugAndroidTest（改 ui/components/message 时跑）`

这两点都不成立：

1. `release.yml` 里没有任何 `connectedGithubDebugAndroidTest` 调用（只有 `rm020-foldable-config.yml`
   与 `translator-viewport-test.yml` 各跑一次，且都不是消息气泡的类）。
2. `daily-build.yml` 从来没有"全量 connected"作业，只有逐个批次的选择器调用；这 11 个类不在任何批次里。

也就是说：登记表声称这三条已被自动化覆盖，实际一条都没在 CI 跑过。处理方式不是改勾选，
而是把批次真的接上，同时把登记表的措辞改成对应真实批次名。

## 改动

- `scripts/ci/run_instrumented_test_batch.sh`：白名单新增 `chat-message`，走 package 选择器
  `me.rerere.rikkahub.ui.components.message`。
- `.github/workflows/daily-build.yml`：
  - `Instrumented tests` 作业在 `sync` 之后追加 `chat-message` 批次调用，显式列出 11 个类作为期望用例；
  - `instrumented` 触发路径补 `app/src/main/java/me/rerere/rikkahub/ui/components/message/*`，
    使只改消息气泡实现的 PR 不会再跳过整批仪器化测试。
- `scripts/ci/evidence_targets.py`：三处 `automated` 与三处 `workflow` 描述改为指向真实的
  `chat-message` 批次，不再提"release.yml 全量"。

## 判据

- 批次结果由 `scripts/ci/verify_android_test_results.py` 逐类校验：每个类必须有 `status=run` 的完成用例，
  `failure` / `error` / `skipped` 一律记失败，JUnit assumption 单列且不计入执行证据。
- 与 `ChatMessageMenuTest` 的 4 条存在与 `run_message_menu_test.sh` 的重复执行。这是有意的：
  专项脚本按用例名精确校验，本轮批次按类校验，重复跑不产生假证据，只是多花几十秒。

## 覆盖对照

| 类 | 用例 |
|---|---|
| ChatMessageUserAvatarLayoutTest | 2 |
| ChatMessageAssistantAvatarLayoutTest | 1 |
| ChatMessageDeletionTest | 3 |
| ChatMessageMenuTest | 4 |
| ChatMessageMetaSpacingLayoutTest | 6 |
| ChatMessageReasoningOverlapTest | 6 |
| ChatMessageRhythmAndMenuTest | 4 |
| ChatMessageSelectionQuoteTest | 1 |
| ChatMessageTimeRowLayoutTest | 6 |
| ChatMessageTimeStampLayoutTest | 7 |
| ChatMessageUsageProvenanceTest | 1 |
| 合计 | 41 |

## 仍未纳入门禁的类（下一轮候选）

`data/repository/MediaCreationRepositoryTest`(7)、`data/ai/transformers/PlaceholderTransformerTest`(4)、
`ui/pages/mediacreation/MediaComposerInteractionTest`(4)、`ui/a11y/NarrowViewportLayoutTest`(4)、
`ui/pages/chat` 下若干布局类（`ChatComposerInsetsTest`、`ChatComposerOcclusionTest`、
`ConversationItemAlignmentTest`、`DrawerActionIconTest`、`DrawerQuoteHeaderLayoutTest`、
`LongChatSendLifecycleTest`、`LongChatEditDeleteBranchStressTest`、`ComposeCompositionLeakTest`、
`MeshGradientVisibilityTest`）、`ui/components/file/ManagedPdfNavigationTest`(3)、
`ui/pages/backup/BackupBusyDialogLayoutTest`(3)、`ui/pages/setting/ManagedFileExportContractTest`(2)、
`stress/ChatStressDataGeneratorTest`(1)、`utils/UpdateMainThreadInstrumentedTest`(4)、
`ExampleInstrumentedTest`(1)。

`ui/pages/chat` 那批含长会话压测与泄漏检测，单批耗时可能顶到 `timeout-minutes: 45`，
需要按耗时再拆，不能一次塞进同一个模拟器作业。
