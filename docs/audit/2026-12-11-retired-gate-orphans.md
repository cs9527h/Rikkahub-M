# 2026-12-11 退役门禁孤儿用例重新入线（startup-guards / image-guards / chat-pages / file-guards）

## 发现的问题

`docs/audit/2026-12-05-retired-pr-gates.md` 退役了 16 条按 PR/分支写死的一次性 workflow，约定是
「触发器删掉、用例本身仍然有自动入口」。本轮逐条核对了 `scripts/ci/evidence_targets.py` 里每个
`RetiredGate.classes`，把类名/包名拿到 `.github/workflows/*.yml` 与 `scripts/ci/*` 里检索
（排除登记表自身的文本），结果是 **7 条退役门禁的 8 个类已经没有任何自动入口在执行**：

| 退役门禁 | 失去执行的类 | 用例 |
|---|---|---|
| `rm001-startup.yml` | `StartupNotificationChannelsTest` | 1 |
| `rm001-startup.yml` | `startup.AfterFirstContentDrawTest` | 2 |
| `rm005-image-decode.yml` | `ui.components.ui.ImagePreviewDecodeTest` | 3 |
| `rm005-preview-cache.yml` | `ui.components.ui.ImagePreviewCacheStressTest` | 1 |
| `rm021-chat-selection.yml` | `ui.pages.chat.ChatSelectionAccessibilityTest` | 2 |
| `rm036-memory-source.yml` | `ui.pages.memory.MemoryFileSourceDetailTest` | 3 |
| `rm049-managed-file-preview.yml` | `ui.components.file.ManagedFilePreviewDialogTest` | 3 |

另外 `ui/pages/chat` 下还有 4 个类从来没进过任何批次或专项门禁：`ChatComposerInsetsTest`(1)、
`DrawerActionIconTest`(3)、`DrawerQuoteHeaderLayoutTest`(8)、`MeshGradientVisibilityTest`(2)。

这 8 个类不是"待真机验收"，是改坏了 CI 也不会红——与第 16 轮修掉的 `chat-message` 空档同一性质。

## 处置

### 1. 四个新批次（逐类执行）

`scripts/ci/run_instrumented_test_batch.sh` 新增 `selector=classes` 模式，把逗号列表**拆成逐类各跑一次**
`connectedAndroidTest`，每类单独归档到 `instrumented-evidence/<batch>/androidTest-results/<类名>/`，
最后一次性交给 `verify_android_test_results.py` 校验每个类都真实跑过。

不能直接把逗号列表塞给 runner 的 `class` 参数：`run_chat_window_regression.sh` 已经踩过这个坑并写在
注释里——多类逗号过滤时 runner 只执行第一个类，XML 恒为第一个类的用例数，其余类从未进过门禁。

| 批次 | 类 | 用例 |
|---|---|---|
| `startup-guards` | `StartupNotificationChannelsTest`、`AfterFirstContentDrawTest` | 3 |
| `image-guards` | `ImagePreviewDecodeTest`、`ImagePreviewCacheStressTest` | 4 |
| `chat-pages` | `ChatSelectionAccessibilityTest`、`ChatComposerInsetsTest`、`DrawerActionIconTest`、`DrawerQuoteHeaderLayoutTest`、`MeshGradientVisibilityTest` | 16 |
| `file-guards` | `ManagedFilePreviewDialogTest`、`MemoryFileSourceDetailTest` | 6 |

合计 29 条用例。这四个批次**不在 `Instrumented tests` 作业里**，而是单独一个 `Instrumented tests (guards)`
作业（同一 workflow、同样的 scope 门控与 45 分钟超时，独立一台模拟器），原因见下一节。

### 2. 为什么单独一台模拟器

接进主作业后连跑三次，`file-guards` 的 `MemoryFileSourceDetailTest` 三次都挂，且每次挂的用例不同：

| 运行 | 结果 |
|---|---|
| PR 首跑 `48793109411` | `missingExactSourceDoesNotSubstituteDifferentTimestampScopeOrPendingExcerpt` Compose 20s 等待超时；其余 17 个类 28 例全过 |
| 同 run 重跑 #1 | `chosenTimestampOpensExactRetainedExcerptAndCorrectConversation` 同样超时 |
| 同 run 重跑 #2 | `chosenTimestamp…` 与 `multipleDistinctSavedExcerptsAppearUnavailableWithoutGuessing` 两条同时超时 |
| 单独复跑该门禁（`evidence-rerun.yml` run `48799517576`，只跑这一类） | **3/3 通过** |

同一个类单独跑稳定通过、压在 15 个批次之后跑就超时，说明是模拟器负载（日志里还有多次
`Failed to find ColorBuffer` / `Failed to bind to texture`），不是用例断言错了，也不是产品行为回归。
处理方式是把负载分开，而不是把这个类的等待窗口从 20s 再放宽——放宽只会把真实回归也一起吞掉。

### 4. 触发路径

`instrumented` 的 PR 触发路径补 `ui/pages/memory/*`、`ui/components/ui/*`、`startup/*`
（`ui/pages/chat/*` 原本就在），改这些实现时 PR 阶段就会开模拟器跑对应批次。

### 5. 守卫测试（防再次静默丢失）

`scripts/test_evidence_targets.py` 新增
`RetiredGateCoverageTest.test_retired_gate_classes_still_run_somewhere`：对每个退役门禁类断言它
要么出现在某个 `run_instrumented_test_batch.sh` 调用的类名/包名里，要么带了自动发现注解
（如 `@ChatWindowGate`，由脚本 grep 收编）。这条测试在接批次之前是**红的**，报出的就是
`MemoryFileSourceDetailTest`——即它被真实缺口触发，不是写来凑数的。

## 本地验证

- `python3 -m unittest scripts.test_evidence_targets` → 10 用例 OK；
  `scripts.test_ci_scripts` 22 例、`scripts.test_workflow_contracts` 29 例均 OK。
- 逐类循环逻辑在 `/tmp/sim` 用假 `gradlew` 实跑过三种情况：
  1. 两类都产出 XML → 两类都 `INSTRUMENTED_TEST_PASSED`，归档分目录；
  2. 第二类被 runner 忽略（不产出 XML）→ `required case or class not executed: me.t.B`，退出码 1；
  3. 两类都失败 → 每类都打 `::error title=门禁用例失败`，仍归档 XML 供事后看，退出码非 0。
- 本地 Gradle 一律不跑（必 OOM），真实编译与仪器化证据只由 GitHub Actions 产出。

## 边界（不要误读）

这些批次是回归守卫，不构成真机验收证据：`ImagePreviewCacheStressTest` 的缓存命中率只在模拟器上有意义，
不能替代 RM-005 的图库实测；`StartupNotificationChannelsTest` / `AfterFirstContentDrawTest` 不替代
RM-001 的冷启动耗时分布；`ChatSelectionAccessibilityTest` 不替代 RM-021 的真机大字号/RTL 实测。
85 项勾选状态本轮**未改动**，16 条仍按 `POLICY_2.1.0.md` 记为发布后跟踪。

## 下一轮候选

仍未进任何门禁的类（约 31 例，一次接完需再开 1–2 个 `classes` 批次，注意单作业 45 分钟上限）：

- `data/repository/MediaCreationRepositoryTest`(7)、`data/ai/transformers/PlaceholderTransformerTest`(4)
- `ui/pages/mediacreation/MediaComposerInteractionTest`(4)、`ui/a11y/NarrowViewportLayoutTest`(4)
- `ui/components/file/ManagedPdfNavigationTest`(3)、`ui/pages/setting/ManagedFileExportContractTest`(2)
- `ui/pages/backup/BackupBusyDialogLayoutTest`(3)、`utils/UpdateMainThreadInstrumentedTest`(4)
