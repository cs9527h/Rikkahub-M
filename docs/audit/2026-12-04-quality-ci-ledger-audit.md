# 2026-12-04 · 质量与 CI 分支核对与台账漂移

本轮对象：交给「质量与 CI」方向的 6 个分支（RM-061~064、RM-070~073）以及 QUALITY_LEDGER 与实际的一致性。
结论先行：**6 个分支里有 6 个的内容已经在 master 上**（4 个走 PR 合并、1 个的提交就是已合 PR 的 head、
1 个是已合 PR 的重复内容），剩下 1 个（`pr334`）不建议合入。台账与计划书存在真实数字漂移，已改为机器可查。

## 一、逐分支核对（以 `origin/master` = `d6115b9bb` 为准）

| 分支 | head | 状态 | 证据 |
| --- | --- | --- | --- |
| `fix/rm062-063-crash-races`（wt-quality，2 文件 +97） | `de706f47b` | 已合入 | [PR #365](https://github.com/cs9527h/Rikkahub-M/pull/365) 合并提交 `8d56cbc31`；`git diff de706f47b origin/master -- ConversationSession.kt ConversationSessionTest.kt` 为空（内容一致），`git cherry origin/master fix/rm062-063-crash-races` 该提交带 `-` 前缀 |
| `docs/rm062-063-check`（wt-checks，1 文件） | `0723875d1` | 已合入 | [PR #397](https://github.com/cs9527h/Rikkahub-M/pull/397) 合并提交 `1d7948b32`；`docs/OPTIMIZATION_PLAN.md` 的 RM-062/063/067 三行与 master 逐字相同（`diff` 无输出）。它声称的 `#365`/`#347`/`#251`/`#333`/`#366`/`#367` 均为 `merged=true`，合并提交 `8d56cbc31`/`fc700d71c`/`956ec62cc`/`0266a40c1`/`7c8792b3c`/`a97d98f58` 全部是 `origin/master` 的祖先 —— 台账勾选背后的 SHA 确实在主线 |
| `chore/rm072-dead-gates`（wt-rm046，7 文件 +1342） | `eea882dda` | 已合入 | [PR #342](https://github.com/cs9527h/Rikkahub-M/pull/342) 合并提交 `2eb071f61`；`scripts/ci/source_inventory.py`、`scripts/test_source_inventory.py`、`.github/workflows/source-inventory.yml`、两份 `docs/audit/2026-12-03-source-*` 与 master 逐字相同，`check_workflow_permissions.py` 里 `source-inventory.yml` 那条也已登记 |
| `perf/rm073-apk-shrink`（wt-rm073，2 文件 +26） | `9ae9563b8` | 已合入 | [PR #346](https://github.com/cs9527h/Rikkahub-M/pull/346) 合并提交 `c3de83216`；`git cherry` 带 `-` 前缀 |
| `docs/rm073-apk-size-baseline`（wt-lead，1 文件 +70） | `ddb784a8a` | 已合入并已被更新 | [PR #243](https://github.com/cs9527h/Rikkahub-M/pull/243) 合并提交 `8533b989b`；master 上的 `docs/perf/APK_SIZE_BASELINE.md` 在此之后补了 #346 的前后实测，已比分支版本新，不要再推 |
| `ci/master-run-not-cancelled`（wt-ci-master，2 文件 +14/-2） | `e0dbc09c3` | 已合入并被更强方案取代 | [PR #337](https://github.com/cs9527h/Rikkahub-M/pull/337) 合并提交 `4b3b0f98c`；master 的 `daily-build.yml` 现在是「PR 仍取消旧运行 + push 按 `github.sha` 分组 + preflight 30 秒内跳过过期提交 + 每日 cron 基线」，比分支的「push 按 ref 分组」更彻底 |
| `pr334`（wt-pr334，3 文件 +46/-16） | `be5a66203` | **不建议合入** | 见下节 |

## 二、`pr334` 为什么不合

它属于 **RM-020**（translator 宽屏/横屏适配）的证据链，不是 RM-061~073。

1. **它改写的是旧的测试基线，断言比 master 现在更松。** master 的 `TranslatorViewportTest` 经
   [#411](https://github.com/cs9527h/Rikkahub-M/pull/411) 加了「先收起 IME、等高度恢复成正数」，
   经 [#419](https://github.com/cs9527h/Rikkahub-M/pull/419) 修好 `Dp.roundToPx` 作用域，现在断言的是
   **宽屏高度 == 260dp** 且**比紧凑态更矮**（严格值）。`pr334` 把它换成
   `viewport.height in 1..minOf(host.height, originalHeight)` —— 高度落在 1px 到任意值之间都算通过，
   等于把「宽屏收窄到 260dp」这条契约削弱成「不溢出」。
2. **它会删掉 #411 的 IME 处理**，也就是删掉唯一能解释 “宽屏高度实际 0px” 那段失败根因的注释与等待逻辑。
3. 它想解的编译/可测问题已经不存在：`#419` 的 translator 证据工作流
   [run 47142954796](https://github.com/cs9527h/Rikkahub-M/actions/runs/47142954796) 成功，
   master 的严格版用例是可跑的。
4. 原本的 [PR #334](https://github.com/cs9527h/Rikkahub-M/pull/334) 已经 close（未合），
   再次以更松的断言重开，等于用「换绿色 CI」代替「修问题」。

其中唯一仍有独立价值的是 `translator-viewport-test.yml` 加 `workflow_dispatch`（证据工作流目前只能被
PR 路径命中触发，维护者无法手动重跑）。这部分属于 RM-020 的 CI 入口，未在本轮擅自改，交回该方向决定。

## 三、台账 / 计划书漂移（本轮已修的部分）

| 位置 | 写的是什么 | 实际是什么 | 处理 |
| --- | --- | --- | --- |
| `docs/QUALITY_LEDGER.md` 2026-12-03 节 | 「计划书勾选数仍为 33/85，本台账不代勾选」 | 计划书头部与实际勾选均为 **55 / 85** | 数字本身不再手写维护；新增 `scripts/ci/check_ledger_progress.py` 在 `acceptance-ledger.yml` 里核对台账最新一节与计划书，并在摘要里列出漂移。历史节保留当时的原话，不回改 |
| `docs/OPTIMIZATION_PLAN.md` RM-073 | 「githubDebug APK 63,002,286 字节……仅建基线未瘦身」 | 体积口径已改为 Release；`#346` 同口径实测 18,901,560 B → 18,878,218 B（−0.12%） | 已按实测改写备注，**保持不勾选**（0.12% 不构成瘦身，剩余收益需产品决策） |
| `docs/OPTIMIZATION_PLAN.md` 头部 vs RM-070 | 头部「Lint 0 error / 68 warning / 3 hint」/ RM-070 备注「102（W99/H3/E0）」 | 两个数不同批次，本轮无本地 Android SDK，未重跑 Lint 复核 | 只记录，不改数字；要定哪个是当前值必须真跑一次 `./gradlew lint` |

## 四、未验证项

- 本轮所有 CI 结论均来自已合入 PR 的历史运行，没有重跑；本机无 Android SDK / Gradle 发行包，无法本地编译。
- RM-070 的 Lint 计数未复测（同上）。
- RM-073 的前后体积数字来自历史 CI 产物与 `docs/perf/APK_SIZE_BASELINE.md`；本轮未重新下载 APK 二进制复核
  （Actions 产物的 blob 域在本机不可达）。
- `pr334` 的「删掉 #411 IME 处理后会怎样」没有实跑，是按 diff 与历史失败日志推断。
