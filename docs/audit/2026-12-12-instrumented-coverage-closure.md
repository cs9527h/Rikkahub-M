# 仪器化用例零执行收口（2026-12-12）

## 起因：逐门禁对账会漏，必须从源码反向枚举

前几轮补批次的思路都是「找一个门禁 / 一个包，看它有没有入口」，逐条对账。这种办法补出了
`schema`、`fts`、`files`、`sync`、`chat-message` 以及退役门禁遗留的 12 个类，但它有一个结构性缺陷：
**没有被任何门禁、任何文档提到过的类，永远不会出现在对账清单里。**

这一轮改为从源码反向枚举：扫 `app/src/androidTest` 下所有含 `@Test` 的顶层类（94 个），
再拿 `.github/workflows/*.yml` 与 `scripts/ci/*` 里的选择器去覆盖它们。结果仍有 8 个类 31 条用例
在 master `9e5a50d0b` 上没有任何执行入口：

| 类 | 用例 | 说明 |
|---|---|---|
| `data.repository.MediaCreationRepositoryTest` | 7 | 媒体创作会话/版本/分页 DAO 契约 |
| `ui.pages.mediacreation.MediaComposerInteractionTest` | 4 | 创作页输入/停止/清空的 Compose 交互 |
| `data.ai.transformers.PlaceholderTransformerTest` | 4 | 占位符转换 |
| `ui.a11y.NarrowViewportLayoutTest` | 4 | 窄视口 + 2× 字号布局 |
| `ui.components.file.ManagedPdfNavigationTest` | 3 | 受管 PDF 预览翻页 |
| `ui.pages.backup.BackupBusyDialogLayoutTest` | 3 | 备份忙碌弹层在 2× 字号下的布局 |
| `ui.pages.setting.ManagedFileExportContractTest` | 2 | 导出 Intent 契约（文件名/类型） |
| `utils.UpdateMainThreadInstrumentedTest` | 4 | 主线程网络纪律（StrictMode + 下载回调线程） |

这 8 个类的共同点：`app/src/main` 侧的对应实现都在门禁覆盖范围内，改动会触发仪器化作业，
但**用例本身从来没被拉起过**——最坏的情况是某次改动让它失效，CI 依然全绿。

## 处置

1. `scripts/ci/run_instrumented_test_batch.sh` 的 `classes` 分支新增两个批次：
   - `media-guards`：`MediaCreationRepositoryTest`(7) + `MediaComposerInteractionTest`(4) + `PlaceholderTransformerTest`(4) = 15 例
   - `layout-guards`：`NarrowViewportLayoutTest`(4) + `ManagedPdfNavigationTest`(3) + `BackupBusyDialogLayoutTest`(3) + `ManagedFileExportContractTest`(2) + `UpdateMainThreadInstrumentedTest`(4) = 16 例
2. `daily-build.yml` 新增作业 `Instrumented tests (misc)`（artifact `CI-instrumented-misc`），
   自带一台 `api-level 35 / x86_64` 模拟器、45 分钟超时、与另两个仪器化作业完全相同的 scope 门控。
   不塞进主作业的原因见 `instrumented-guards` 的注释：UI 弹层用例压在十几个批次之后会撞 Compose 的
   20 秒等待窗口（同一类单独跑 3/3 通过），分开负载而不是放宽等待。
3. `scripts/test_evidence_targets.py` 新增 `InstrumentedCoverageTest`：
   - `test_every_instrumented_class_has_an_entry_point`：枚举所有含 `@Test` 的类，每个类必须满足其一——
     被 `run_instrumented_test_batch.sh` 的批次按类名或按包覆盖、带自动发现注解（如 `@ChatWindowGate`）、
     被专属 workflow / 专项脚本点名、或进 `COVERAGE_EXEMPTIONS` 并写清理由。
   - `test_exemptions_are_real_and_justified`：白名单里的类必须真实存在且理由不少于 10 字，防止白名单腐烂。
   - 匹配前先剥掉 YAML / shell 的行内注释：注释掉的 `# bash scripts/ci/run_instrumented_test_batch.sh media-guards`
     仍是文本，不剥注释就会把「停用」当成「已覆盖」。

### 守卫确实咬得住（本地实测）

```
# 正常：12 个用例全过
python3 -m unittest scripts.test_evidence_targets        → OK (12)

# 探针：把 media-guards 那行注释掉，模拟"批次被停用"
python3 -m unittest scripts.test_evidence_targets.InstrumentedCoverageTest → FAILED (1)
  me.rerere.rikkahub.data.repository.MediaCreationRepositoryTest 等无入口
```

第一次写这条断言时它**没红**——因为匹配的是原始文本，注释行也命中。剥注释后才真正咬住缺口。

## 仍然存在的边界（下一轮候选）

以下 4 组类的唯一入口是**只挂 `pull_request` 的专属 workflow**，master 上从不执行：

| workflow | 覆盖类 | 最近一次运行 |
|---|---|---|
| `rm018-draft-switch-while-generating.yml` | `ChatDraftPersistenceTest`、`ChatDraftStopLifecycleTest`、`ChatDraftSwitchWhileGeneratingTest` | 2026-12-05（`feat/2.2.0`） |
| `rm021-accessibility.yml` | `LargeFontAccessibilityTest`、`LargeFontPageCoverageTest`、`MessageUsagePanelLayoutTest` | 2026-12-08（`feat/2.4.0-ui`） |
| `rm020-foldable-config.yml` | `ChatAdaptiveFoldStateTest` | 2026-12-10（`feat/rm-3.1-full`） |
| `translator-viewport-test.yml` | `TranslatorViewportTest` | 2026-12-05（`refactor/rm011-round9`） |

含义：这些用例只在「PR 恰好改到它路径」时才跑，改动别处把它们弄坏不会有人知道。
但它们各自带矩阵参数（字号 / RTL / 折叠屏配置 / 视口），直接塞进默认配置批次只能算冒烟，
不能替代原矩阵。是否要在 master 上补一轮默认配置冒烟，属于要定口径的事，本轮未动，登记在此。

`CodeBlockInteractionTest` 由 `run_code_block_interaction_test.sh` 拉起，属正常入口，不在缺口内。

## 豁免清单（不进硬门禁，理由在测试里）

| 类 | 理由 |
|---|---|
| `ExampleInstrumentedTest` | 模板示例，只有一条包名断言，不构成产品契约 |
| `stress.ChatStressDataGeneratorTest` | 长会话压测数据生成器，本身无断言，由 rm002 基准脚本按需人工触发 |

## 本轮实测到的 flake（如实记录，未改任何等待或断言）

`file-guards` 批次里的 `ManagedFilePreviewDialogTest` 在本 PR 的 4 次运行里表现不一致，
而**产品代码与 master `9e5a50d0b` 完全相同**（本 PR 只动 CI 脚本、Python 守卫与文档）：

| 运行 | 结果 |
|---|---|
| PR 首跑（run `48824977830` job `150123725063`） | `generatedDocx…` 30s 超时，其余 28 例过 |
| 同 run 重跑 #1 | 同一用例再次 30s 超时 |
| `evidence-rerun.yml` 单类复跑（run `48830693998`） | `generatedPng…` + `generatedDocx…` 两条都 30s 超时 |
| 同 run 重跑 #2（job `150163513701`） | 3/3 通过，全作业绿 |
| 对照：master `9e5a50d0b` 上同一单类复跑（run `48833462316`） | 3/3 通过 |

失败集每次不同（只挂 docx → 只挂 docx → png+docx 都挂 → 全过），且同代码在 master 侧稳定通过，
判定为模拟器实例侧的抖动（预览要等 Coil 解码 / 文档解压渲染，首次就绪时间在快慢机之间差一个量级），
**不是产品回归**。处置是重跑到干净机位，没有放宽 30s 等待、没有改断言、没有加 retry 逻辑。

这条 flake 值得下一步单独处理：它在 4 次运行里挂 3 次，作为门禁会持续误报。可选项是把
`file-guards` 拆到更小的作业（减少单机连续 instrumented 次数）或把图像/文档预览的就绪等待
改成"先断言 loading 态出现过、再等内容"——两者都要先在多次运行里量出实际耗时分布，不能凭感觉调。
