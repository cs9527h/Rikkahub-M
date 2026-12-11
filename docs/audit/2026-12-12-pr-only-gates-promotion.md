# PR 专属门禁里的仪器化用例：合入 master 后从未执行

- 日期：2026-12-12
- 触发：第 19 轮巡检时的覆盖复核
- master：`e00f176a2` → 本 PR
- 结论：9 个类 32 条用例此前只有一个「只在 `pull_request` 触发」的入口，master 上零执行；本 PR 把它们接进主线门禁，并把「PR 时跑过一次 ≠ 主线在跑」变成断言。

## 1. 这次是怎么查出来的

前两轮的方法分别是「逐门禁对账」和「从源码反向枚举所有 `@Test` 类」，两者的判定都只看
**「CI 文本里出现过这个类名」**。这个判定有个洞：只要类名写在一个只由 `pull_request`
触发的 workflow 里，它就算「有入口」，但那条 workflow 在 master push 上永远不会运行。

于是换第四个角度：把每个 workflow 的 `on:` 触发器解析出来，只承认 `push` / `schedule`
触发的 workflow（以及它们直接调用的 `scripts/ci/*.sh`）为「master 入口」，
再看哪些测试类只挂在其余 workflow 上。

判定规则（`scripts/test_evidence_targets.py::master_running_text`）：

- `push` 或 `schedule` 触发的 workflow → 算 master 入口；
- 这些 workflow 里 `bash scripts/ci/xxx.sh` 起的脚本 → 传递算 master 入口；
- `pull_request:`、`workflow_dispatch:` → **不算**（前者只在开 PR 时跑，后者要人手动点）；
- `@ChatWindowGate` 这类注解自动收编仍然有效，因为发现脚本本身在 master 入口里。

## 2. 缺口清单（9 类 32 例）

| 类 | 用例 | 原唯一入口 | 说明 |
|---|---|---|---|
| `ui.a11y.LargeFontAccessibilityTest` | 9 | `rm021-accessibility.yml`（PR） | 200% 字号下触控区域 ≥48dp、选项组不挤压 |
| `ui.a11y.LargeFontPageCoverageTest` | 6 | 同上 | 四个页面入口控件在大字号下可用 |
| `ui.a11y.MessageUsagePanelLayoutTest` | 3 | 同上 | 用量面板布局 |
| `data.chat.ChatDraftPersistenceTest` | 7 | `rm018-draft-switch-while-generating.yml`（PR） | 草稿落库/恢复契约 |
| `ui.pages.chat.ChatDraftStopLifecycleTest` | 1 | 同上 | 生成中停止后草稿处理 |
| `ui.pages.chat.ChatDraftSwitchWhileGeneratingTest` | 1 | 同上 | 生成中切换会话草稿不丢 |
| `ui.pages.chat.ChatAdaptiveFoldStateTest` | 2 | `rm020-foldable-config.yml`（PR） | `RouteActivity` 自处理折叠/旋转、双栏切换状态保留 |
| `ui.pages.translator.TranslatorViewportTest` | 1 | `translator-viewport-test.yml`（PR） | 视口变宽变矮时翻译草稿保持 |
| `data.ai.tools.ChatProjectMemoryToolTest` | 2 | `rm-android26-compat.yml`（PR/dispatch） | 项目记忆工具的读取与撤销 |

这些类的 `app/src/main` 侧实现都落在 `daily-build.yml` 的 instrumented scope 里（改了会拉起
仪器化作业），**但用例自身在 master 上从来不会被执行**——门禁看得见实现、看不见验证。

## 3. 处置

- `scripts/ci/run_instrumented_test_batch.sh`：新增四个 `selector=classes` 批次
  `a11y-guards`(18) / `draft-guards`(9) / `adaptive-guards`(3) / `ai-tools`(2)。
- `.github/workflows/daily-build.yml`：新增第四个仪器化作业 `Instrumented tests (pr-only gates)`
  （id `instrumented-pr-only`，artifact `CI-instrumented-pr-only`），与另外三个作业同一套
  scope 门控、`api-level 35 / x86_64`、45 分钟超时、独立模拟器。
  作业内按「最重的排最前」执行：`a11y-guards → draft-guards → adaptive-guards → ai-tools`
  （第 18 轮的结论：失败集中在作业内最后一个批次，属模拟器连续 instrumented 后的退化）。
- `daily-build.yml` 的 instrumented scope 追加 `ui/pages/translator/*`、`ui/hooks/*`、
  `data/chat/*`、`data/ai/tools/*`：改这些实现时 PR 阶段也要拉起仪器化作业。
- 四个 PR 专属 workflow **保持不动**，继续在 PR 上跑同一批用例；不删除、不降级任何用例。

## 4. 守卫测试

新增 `InstrumentedCoverageTest.test_entry_points_actually_run_on_master`：
每个写了 `@Test` 的类（`COVERAGE_EXEMPTIONS` 除外）必须能在 master 入口里被找到。

敏感性探针（本地实测）：把 `a11y-guards` 那一行注释掉后

```
FAIL: test_entry_points_actually_run_on_master
下列仪器化类的唯一入口不在 master 触发路径上（PR/dispatch 专属 workflow 不算）：
me.rerere.rikkahub.ui.a11y.LargeFontAccessibilityTest、
me.rerere.rikkahub.ui.a11y.LargeFontPageCoverageTest、
me.rerere.rikkahub.ui.a11y.MessageUsagePanelLayoutTest
```

恢复后 13 项全过。这说明这条断言真的咬住了「PR 专属入口」。

## 5. 已知债务（本 PR 不动）

- `data.ai.memory.ChatProjectMemoryToolTest` 与 `data.ai.tools.ChatProjectMemoryToolTest`
  是两个**同名不同包**的类，断言高度重叠，`tools` 那份是较弱的旧版本（缺少
  `PROJECT_READ` 显式读取、撤销后不返回 `files` 等断言）。本 PR 只把未执行的 `tools`
  版本接进批次，不删除任何测试；是否合并成一份、保留哪一份需要单独决定。
- `data.ai.memory.ChatProjectMemoryToolTest` 在 API 26 兼容门禁（`rm-android26-compat.yml`，
  PR/dispatch）里跑；它在 `memory` 包批次里也会在 API 35 上跑，两者不冲突。
- 这批用例此前只在 PR 上跑过，默认配置下首次全量执行结果见本 PR 的 CI 记录；如出现
  与设备配置相关的失败，按「先取证再判定」处理，不放宽断言。

## 6. 边界

本 PR 只补「主线执行入口」，不改任何产品代码，也不改变 85 项验收状态：
16 项仍需真机/基准取证，云端 CI 不产出这类数值。
