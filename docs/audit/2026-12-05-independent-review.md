# 独立代码审查：2.1.0 候选（#637 / #702 / #724 / #725 / #726）

- 审查基线：`origin/master` = `27b1c5e36`。审查期间主线前进两次（`b0bd42791` = #727、`6b4bbaca3` = **#724 已合入**），当前基线为 `6b4bbaca3`；两条变更都不影响下文的数值结论（已在新基线上复核：`plan_truth()` 仍 67/85、`docs/perf/baseline.json` 仍 2.0.0、`scripts/test_rm_status_report` 在新基线上 OK）
- 审查对象：PR #637、#702、#724、#725、#726；其中 **#724 在审查过程中已合入 master（`6b4bbaca3`，代码与 `refs/pull/724/head` 逐字节一致）**，因此 P2-1～P2-4 由「合并前拦截」降级为「已进主线的后续修复项」
- 审查方式：独立 worktree（`/root/workspace/wt-review` 等）只读；PR 代码经 `gh pr diff` 与 `git show refs/pull/<n>/head` 取得
- 复现范围：仓库自带的 Python 断言脚本按 CI 的原样命令实跑（版本见每条的「复现」）；本机 cmake/Android SDK 不可用，**未跑 Gradle / Kotlin 单测**，Kotlin 层结论均来自源码逐行阅读与跨模块交叉引用，凡涉及编译期行为的结论都在文中标为「静态」
- 严重度口径：P0 = 合入即打断发布/门禁；P1 = 功能或隐私契约破损、发布语义错误；P2 = 一致性、口径、测试强度、可维护性

---

## 一、P0

### P0-1 #637 让发布流水线的第一条门禁必红：计划书勾选数改了，断言没改

- 位置：`scripts/test_rm_status_report.py:74`（`self.assertEqual(67, truth["checked"])`）↔ `docs/OPTIMIZATION_PLAN.md`、`docs/acceptance/rm85-manifest.json:5-6`（`checked`/`plan_header_count` 67 → 81）
- 现象：`plan_truth()`（`scripts/ci/rm_status_report.py:40-48`）把计划书里 `[x]` 的行数当唯一事实，`#637` 把 14 项从 `[ ]` 改成 `[x]`，真值变成 81；测试仍钉死 67。
- 复现（在 `/root/workspace/wt-review` 的 `pr637` worktree 上实跑）：

  ```
  $ python3 -m unittest scripts.test_rm_status_report
  FAIL: test_plan_truth_matches_the_shipped_plan
  AssertionError: 67 != 81
  Ran 9 tests — FAILED (failures=1)
  ```

  同一命令在 `origin/master` 上是 `Ran 9 tests … OK`，在 `pr702` 上是 `Ran 330 tests … OK`。
- 影响面：`.github/workflows/release.yml:91`（build job 第一步）就是
  `python3 -m unittest discover -s scripts -p 'test_*.py' -v`。`#637` 合入当天，**发布工作流的第一个 job 会在 1 分钟内失败**，签名构建、模拟器验证、publish 全部拿不到。
- 建议修法：把断言改成 81，并顺手补一条「manifest.checked 必须等于 plan_truth().checked」的交叉用例（现在 `test_rm_status_report.py` 只校验计划书侧，manifest 侧偏小只在 `render()` 里告警，不会失败）。若想让这条断言以后不再随进度漂移，可改成 `assertGreaterEqual(truth["checked"], manifest_checked)` + 单独的「manifest 落后」用例，但**不能**只把它删掉或改成恒真。
- 归属：#637（发布配置），同一 PR 的验收政策同步。

---

## 二、P1

### P1-1 #637 的性能台账门禁会拦住 publish：`docs/perf/baseline.json` 仍是 2.0.0

- 位置：`docs/perf/baseline.json:2`（`"version": "2.0.0"`）↔ `.github/workflows/release.yml:413-419`
- 现象：publish job 里有一段硬门禁，读取 `docs/perf/baseline.json`，`version != $VERSION` 直接 `SystemExit`。`#637` 的改动清单里没有这个文件（`git diff origin/master pr637 --stat` 只动了 9 个文件，不含 `docs/perf/`）。
- 复现（在 `pr637` worktree 上按 workflow 的原样代码跑）：

  ```
  baseline.version = 2.0.0
  FAIL: docs/perf/baseline.json 未记录 2.1.0 → publish job 会 SystemExit
  ```

- 影响面：不是「可能失败」而是**必定失败**：`#637` 之后第一次 `workflow_dispatch + publish_release=true` 会在 publish 的第一步挂掉，且失败点在建完 APK、跑完两台模拟器之后（约 30+ 分钟才报错）。
- 建议修法：在同一个 PR 里更新 `docs/perf/baseline.json`（`version: "2.1.0"`、`measured: "partial"`、`source` 写明真机延期依据，与 `docs/acceptance/device-deferral.md` 的 RM-010 口径一致）；若本版确实不打算发布，则把门禁的失败文案改成「本版未登记性能状态，禁止 publish」并在 PR 描述里明确「本 PR 不用于发布」。
- 归属：#637。

### P1-2 #637 的发布语义三处互相矛盾，且「85 项」与实际 81/85 冲突

- 位置：
  - `app/src/main/assets/updates.json:6-13`：`"version": "2.1.0"`、`"prerelease": false`、`"summary": "85 项优化计划收尾…"`，body 末段（`updates.json:10` 的「其他」）写「本版本为内部测试候选，正式发布与更新推送仍需人工确认」
  - `docs/releases/2.1.0.md:7`：同样写「本版本是内部测试候选：不创建正式 Tag、不公开 APK、不触发正式更新推送」
  - `scripts/user_release_notes.py:69`：无论上面怎么写，生成的第一行固定是「Rikkahub-M {version} 正式版。」
- 复现（在 `pr637` worktree 上实跑发布说明生成 + workflow 的分类门禁）：

  ```
  $ python3 scripts/user_release_notes.py 2.1.0 | head -1
  Rikkahub-M 2.1.0 正式版。
  ```

- 现象与风险：
  1. 应用内更新日志（`updates.json` 是客户端唯一内置文案来源，见 `app/src/main/java/me/rerere/rikkahub/utils/UpdateChecker.kt:484-496`）会把它当**非预览**条目展示，同一段正文里又写「内部测试候选」——用户看到的是自相矛盾的说明；
  2. 只要维护者点了 `publish_release=true`，GitHub Release 正文就由 `user_release_notes.py` 生成，第一行是「正式版」，与 `docs/releases/2.1.0.md` 的承诺相反；
  3. summary 里的「85 项优化计划收尾」与 `docs/acceptance/rm85-manifest.json:5-6` 的 `checked: 81 / total: 85` 不一致（`#637` 自己的 PR 标题也写 81/85）。
- 建议修法：三处口径统一成一个——本版若不发布，就把 `updates.json` 该条改为 `"prerelease": true`、summary 改成「81/85 收尾」、并去掉 `user_release_notes.py` 里写死「正式版」的措辞（改成读 `prerelease`）；若本版要发布，就删掉「内部测试候选」的两处表述。
- 归属：#637。

### P1-3 存量：安全模式「上传崩溃日志」绕过了统计开关与确认门禁

- 位置：`app/src/main/java/me/rerere/rikkahub/ui/activity/SafeModeActivity.kt:324`（按钮直接调用 `Diagnostics.uploadCrash(...)`）→ `app/src/main/java/me/rerere/rikkahub/utils/Diagnostics.kt:251-269`
- 现象：`uploadCrash()` 内部直接 `buildPayload(...)` + `sendPayload(...)`，**既没有** `canUploadManually(explicitlyConfirmed, statisticsAllowed)`（同一个文件里 `uploadNow()` 在 `Diagnostics.kt:223` 用了这个策略）也没有二次确认对话框。结果：用户把「匿名统计」关掉后，安全模式里点一下「上传崩溃日志」仍然会 POST 到 `ENDPOINT`，载荷包含 `crash` 指纹、`crash_code`、版本/SDK/ABI/性能档位。
- 与既有承诺冲突：`telemetry/src/main/kotlin/me/rerere/telemetry/Telemetry.kt:25-26`「关掉即停」；`updates.json` 1.2.21 条「关掉即彻底停止上报」。
- 复现（静态，无网络）：`grep -n "canUploadManually" app/src/main/java/me/rerere/rikkahub/utils/Diagnostics.kt` 只有 223（`uploadNow`）与 382（定义）两处；`uploadCrash` 路径不经过任何一处。
- 建议修法：`uploadCrash` 入口先做 `canUploadManually(explicitlyConfirmed = <弹窗确认结果>, statisticsAllowed = Telemetry.isCollectionAllowed(context))`，并在安全模式按钮前加一个确认对话框（文案说明「会发送崩溃指纹与版本/ABI，不含堆栈原文」）。若产品上允许关闭统计后手动发送，就必须把这条写进功能说明，否则与 `uploadNow` 的策略相反。
- 归属：Diagnostics / SafeMode（#638 家族，非本批 5 个 PR 引入，但属于「关闭开关后仍上传」的实测缺口，建议与 #726 一起处理）。

---

## 三、P2

### P2-1 #724（已合入）的 `ON_RESUME` 刷新对「从提交/详情返回」无效，真正生效的是「App 回前台」

- 位置：`app/src/main/java/me/rerere/rikkahub/ui/pages/feedback/FeedbackCenterPage.kt:107-121`（DisposableEffect + observer）
- 现象：反馈中心挂在 navigation3 `NavDisplay` 上（`app/src/main/java/me/rerere/rikkahub/RouteActivity.kt:415-420`，装饰器只有 `rememberSaveableStateHolderNavEntryDecorator` + `ViewModelStore`，没有保活机制）。push `Screen.FeedbackCompose`/`FeedbackDetail` 时，`FeedbackCenterPage` 这个 entry 会离开组合；返回时是**全新组合**，`firstResume`（`:107`，普通 `remember`）重置为 `true`，observer 收到的那次 `ON_RESUME` 被 `shouldRefreshOnResume` 判为「进页面」而跳过 → PR 注释里承诺的「从提交/详情返回刷新」不会由这段代码发生；那里的刷新其实一直由 `LaunchedEffect(tab, query)`（`:125-133`）在重新组合时完成。
- 副作用（真实行为变化）：这段代码唯一真正生效的场景是「停在反馈中心时 App 从后台回到前台」，即**每次回前台多打一次列表接口**——与 `:57-60` 注释「避免每次进页面都多打一次列表接口」的意图相反。
- 复现（静态，含库侧证据）：`RouteActivity.kt:415` 的 `NavDisplay` 只挂 `rememberSaveableStateHolderNavEntryDecorator` + `ViewModelStore` 两个装饰器，没有 `SceneStrategy`；解包 nav3-ui 1.2.1（`~/.gradle/caches/…/navigation3-ui.aar`）可见其默认场景是 `androidx/navigation3/scene/SinglePaneSceneStrategy`，`NavDisplay` 组合的是当前场景，旧场景只在 `SceneState.getPreviousScenes()` 的过渡期间短暂保留（`NavDisplayKt` 中 `lastOrNull` 只取过渡的前一场景）。也就是说：push `FeedbackCompose` 后反馈中心这一 entry 的普通 `remember` 全部销毁，返回时是新组合，`:110` 那次 `ON_RESUME` 必然命中 `firstResume == true` 并被跳过。
- 建议修法：要么删掉这段（它没修到声称的场景），要么改用 `rememberSaveable` 记录「上次加载时间戳」，在 `ON_RESUME` 里按 `now - lastLoad > N ms` 刷新（这样既覆盖回前台，也不会每次必打一次）；同时补一条真正驱动 lifecycle 的用例（见 P2-4）。
- 归属：#724（已合入 `6b4bbaca3`，需后续修复）。

### P2-2 #724 没处理「返回后状态丢失」：页签与搜索词都是普通 `remember`

- 位置：`FeedbackCenterPage.kt:88-89`（`var tab by remember { mutableIntStateOf(0) }`、`var query by remember { mutableStateOf("") }`）
- 现象：nav entry 离开组合后这些状态全部销毁。用户在「我的」页签点进详情再返回，会跳回「全部」页签、搜索词清空、列表回到第一页——这正是「返回后刷新」需求的另一半，PR 只处理了刷新。
- 建议修法：`tab`/`query` 改 `rememberSaveable`（`NavDisplay` 的 saveableStateHolder 会恢复它们），列表数据仍走重新拉取。
- 归属：#724（已合入 `6b4bbaca3`，需后续修复）。

### P2-3 #724 的前台刷新会被 `loading` 守卫静默吞掉

- 位置：`FeedbackCenterPage.kt:85`（`if (loading) return`）与 `:112-116`（observer 里 `scope.launch { loadPublic(reset = true) }`）
- 现象：回前台那一刻若正有一个请求在飞（例如刚点开页签、或上一次刷新未返回），这次刷新直接 `return`，既没有排队也没有重试，用户看到的是旧列表且没有任何提示。
- 建议修法：刷新请求排队（记一个 `pendingRefresh` 标志，在 `loading` 落回 false 后补跑一次），或改用 `Mutex`/`mapLatest` 取消旧请求。
- 归属：#724（已合入 `6b4bbaca3`，需后续修复）。

### P2-4 #724 的单测是同义反复，接线改动可以整段删掉而不红

- 位置：`app/src/test/java/me/rerere/rikkahub/ui/pages/feedback/FeedbackResumePolicyTest.kt:14-20` ↔ `FeedbackCenterPage.kt:60`（`internal fun shouldRefreshOnResume(firstResume: Boolean): Boolean = !firstResume`）
- 现象：两条用例分别断言 `shouldRefreshOnResume(true) == false`、`shouldRefreshOnResume(false) == true`，而实现就是 `!firstResume`——它测的是「非等于非」。把 `:107-121` 整段 `DisposableEffect` 删掉、或把 `firstResume = false` 写到错误分支，两条用例仍然全绿。
- 建议修法：用 `TestLifecycleOwner` + `createComposeRule` 驱动 `ON_PAUSE/ON_RESUME`，断言「首次进入只请求一次」「回前台请求两次」；或至少把策略函数改成带状态的纯函数（`firstResume` 的推进）并对状态迁移做断言。
- 归属：#724（已合入 `6b4bbaca3`，需后续修复）；#725 的同类问题见下文裁决段第 2 条。

### P2-5 #702 用量面板同屏两个数字口径不同：输出 Token 取最后一次，速度取累计

- 位置：`app/src/main/java/me/rerere/rikkahub/ui/components/message/MessageUsagePanelModel.kt:69`（`val output = lastUsage?.completionTokens`）与 `:70-75`（`speed = total?.completionTokens / durationMillis * 1000`）
- 现象：多步工具调用消息里，「输出 Token」展示的是**最后一次回报**的输出，而「生成速度」用**整条消息累计输出 ÷ 整条消息耗时**。同一屏两个数来自不同口径：用户在 3 步消息上会看到输出 200 tok、速度却是按 900 tok 算出来的平均值，二者无法互相验算。
- 建议修法：`steps > 1` 时输出也取 `total.completionTokens`（与 `totalOutputTokens` 合并成一处），或在速度旁加「含多步平均」的口径标注（`CalculationNotes` 已有位置）。
- 归属：#702。

### P2-6 #702 存在不可见的 48dp 可点空行（老消息，只有 total 没有 lastUsage）

- 位置：`app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessageNerdLine.kt:100-131`（`panelData` 非空分支）与 `:118-121`（`minimumTouchTarget()` + `clickable`）
- 现象：`selectRecordedMessageTokenUsage`（`MessageTokenUsage.kt:15-25`）在 `total != null && lastReported == null && stepCount == null` 时返回 `lastReportedContext = null`。此时 `buildMessageUsagePanelData` 返回非 null（`MessageUsagePanelModel.kt:55` 只在两者皆 null 时返回 null），但 `steps = 1`、`context = null`、`cache = null`、`outputTokens = null`，若 `durationMillis` 也为空则 `speedTps = null` → `FlowRow` 一个子项都不渲染，而外层那个 `minimumTouchTarget() + clickable` 的 `Box` 仍然占位并可点，点开是一个只剩「缓存命中率 未上报」的空面板。
- 建议修法：`FlowRow` 内容为空时整个 `Box` 不渲染（`if (hasAnyChip)`），或退回 PR 里已有的「未上报」文本分支（`:83-97`）。
- 归属：#702。

### P2-7 #702 「服务端回报 cached=0」与「没回报」在面板上不可区分（口径限制，建议写明）

- 位置：`MessageUsagePanelModel.kt:66-68`（`takeIf { it.cachedTokens > 0 || it.cacheWriteTokens > 0 }`）
- 现象：逻辑本身是为了避免「不支持缓存的供应商显示 0.00%」，但代价是：某家供应商**确实回报了** `cached_tokens: 0`（真实 0 命中）时，面板也显示「未上报」。而 `TokenUsage`（`ai/src/main/java/me/rerere/ai/core/Usage.kt:6-17`）里 0 与缺省不可区分，纯 UI 层无法补。
- 建议修法：短期在 `CalculationNotes`（`MessageUsagePanel.kt:443-461`）里加一句「服务端未回报缓存明细时显示未上报」；中期若要区分，需要在 `TokenUsage` 增加「缓存字段已回报」标志位（跨 provider 改，另开任务）。
- 归属：#702。

### P2-8 #637 的状态矩阵把 RM-014 记成「最终验收完成」，但自己新增的延期清单里没有它

- 位置：`docs/acceptance/rm85-status-matrix.md:32`（`RM-014 | 消息菜单 | 最终验收完成 | PR #492, #514；CI 47257326436 | —`）↔ `docs/audit/2026-12-04-rm85-six-state-matrix.md:64`（RM-014 为 **S5 待真机或真实服务验收**，明写「真机长按/误触回归未做」）↔ `docs/acceptance/device-deferral.md`（`#637` 新增的政策文件，14 行延期条目里**没有 RM-014**）
- 现象：`#637` 新增的验收政策是「仅缺真机验证的条目可以结项，但必须在本文件登记哪一段没被真机证实」。RM-014 在同一仓库的前一天记录里正是「只缺真机」，却既没进延期清单、又被标成「最终验收完成 | —」。同时 `#702`（RM-014 的用量面板/消息菜单重做）仍是 open，状态矩阵里没有任何指向它的说明。
- 复现（在 `pr637` worktree 上）：

  ```
  python3 - <<'PY'
  import json; d=json.load(open('docs/acceptance/rm85-manifest.json'))
  print([i['id'] for i in d['items'] if i['id']=='RM-014' and i['checked']])  # ['RM-014']
  PY
  grep -c "RM-014" docs/acceptance/device-deferral.md   # 0
  ```

- 建议修法：在 `device-deferral.md` 补 RM-014 一行（已具备：`MessageMenuActionsTest`/`ChatMessageMenuTest`/`ChatMessageMenuPlanTest`；未证实：真机长按与误触回归），矩阵该行「剩余阻塞」列写「已延期（见 device-deferral）」而不是「—」，并注明与 `#702` 的关系。
- 归属：#637（验收数据），与 #702 状态联动。

### P2-9 #637 状态矩阵 14 行把「剩余阻塞」统一改成「—」，丢失了延期指向

- 位置：`docs/acceptance/rm85-status-matrix.md` 中被 `#637` 改写的 14 行（RM-001/002/004/005/006/007/010/013/018/021/033/046/058/064）
- 现象：这些条目在 `device-deferral.md` 里都明确登记了「仍未证实的真机部分」，矩阵里却把「真机/物理设备、基准数据」整列抹成「—」。按新政策结项是对的，但矩阵是审计入口，`—` 会被后来者读成「真机也验过了」，与政策「不得写成真机已通过」的精神相反。
- 建议修法：该列统一写「已延期（见 device-deferral）」，或加一个 `deferred` 列。
- 归属：#637。

### P2-10 #637 `docs/releases/2.1.0.md` 的数据库事实错误：写 44，实际 45

- 位置：`docs/releases/2.1.0.md:6`（「数据库 `AppDatabase version=44`，`schemas/1..44.json` 连续，迁移矩阵覆盖 1→44 全部跃迁」）↔ `app/src/main/java/me/rerere/rikkahub/data/db/AppDatabase.kt:75`（`version = 45`）
- 复现：在 `wt-review`（master）跑仓库自带门禁：

  ```
  $ python3 scripts/ci/check_db_schemas.py
  数据库 schema 门禁通过：version=45，schema 覆盖 1..45，共 45 个；1→45 共 44 步迁移全部有注册，无破坏性迁移配置。
  ```

- 影响：发布说明是用户与审计都能读到的对外文档，且同一段还宣称「迁移矩阵与 `check_db_schemas.py` 双向校验」——数字与实际门禁输出不符，会让人怀疑校验到底跑没跑。
- 建议修法：改成 `version=45`、`schemas/1..45.json`、`1→45`。
- 归属：#637。

### P2-11 #637 `updates.json` 新条目 `"source": "github"` 与历史条目不一致（观察项）

- 位置：`app/src/main/assets/updates.json:6-14`（新条目 `"source": "github"`）vs 其余全部条目 `"source": "bundled"`
- 现象：`ReleaseNote.source` 在客户端只被携带、不参与更新可用性判定（`UpdateChecker.kt:311-320` 的 `latestStable` 来自 `fetchReleases()` 网络结果；`updates.json` 只喂更新日志展示 `UpdateChecker.kt:469-496`），所以**不会**造成「误提示升级到不存在的 2.1.0」。但它把「内置说明」标成了「来自 github」，与历史条目语义不一致，将来若有人按 `source` 过滤内置条目就会漏掉这一版。
- 建议修法：改成 `"bundled"`。
- 归属：#637。

---

## 四、#725 vs #726 去重裁决

**结论：保留 #726，关闭 #725（按重复/被超集覆盖关掉，不是按「有问题」关掉）。**

### 4.1 逐行比对（都以 `origin/master 27b1c5e36` 的 `app/src/main/java/me/rerere/rikkahub/utils/Diagnostics.kt` 为基准）

| 维度 | #725（`fix/diag-crash-gate`） | #726（`d/rm638-crash-optout`） |
| --- | --- | --- |
| 开关早退位置 | `recordPendingCrash()` 第一行、读 `prefs` 之前：`if (!shouldRecordCrash(isEnabled(context), Telemetry.isCollectionAllowed(context))) return` | 同位置、同表达式（`Diagnostics.kt:73`），只是注释更完整 |
| `shouldRecordCrash` 策略函数 | 新增（`diagnosticsEnabled && statisticsEnabled`），与 `shouldAutoUpload` 同口径 | 完全相同 |
| 关闭路径清理 `pending_crash_*` | **无**。`setEnabled(false)` / `setStatisticsEnabled(false)` → `refreshCollection()` 的 `!enabled` 分支只 `remove(KEY_SAMPLES)` | **有**：`refreshCollection()` 的 `!enabled` 分支追加 `clearPendingCrashes(prefs(context))`（`Diagnostics.kt:141`） |
| drain 与清理同键 | **无**。`KEY_PENDING_CRASH_PREFIX + code.wire` 在 record（:70）、drain 读（:80）、drain 清（:90-94）三处各拼一次，任何一处改错都会「报了没删」或「删了没报」 | **有**：抽 `pendingCrashKey(code)`（`:112`），record/drain/clear 三处共用 |
| JVM 纯策略单测 | 新增 `DiagnosticsPolicyTest` 4 例（与 #726 完全相同的那 4 例） | 同一份 4 例 |
| 接线级测试 | **无** | 新增 `DiagnosticsCrashOptOutTest` 3 例：守卫必须在 `store.edit` 之前、关闭分支必须调用 `clearPendingCrashes(`、drain 必须同时用 `pendingCrashKey(` 与 `clearPendingCrashes(store)`（用大括号配平截函数体，避免整文件同名片段假阳性） |

### 4.2 为什么是 #726

1. **#726 是 #725 的严格超集**：两者对 `recordPendingCrash` 的那行守卫逐字相同（含 `shouldRecordCrash` 的语义与注释口径），#725 的 4 条 Policy 用例 #726 原样包含。关掉 #725 不丢失任何独立修复。
2. **#725 留下的正是这个 bug 的另一半**：`#725` 的标题是「彻底停采」，但它只挡住「关闭期间新增计数」。关闭前已累积、尚未上报的 `pending_crash_*` 会一直躺在 prefs 里，用户重新打开开关后第一次上传会把它们当成刚发生的崩溃补报——这正是 `#638` 想避免的「关了还在采」。#726 的 `clearPendingCrashes` 才让「关闭即清」这条承诺在代码里成立。
3. **#726 把键的构造收成单点**，消除了 drain/clear 漂移这类只在真机上才暴露的错（报了一批、删了另一批）。
4. **测试硬度：#726 更硬，但方式有代价**。#725 的 4 例测的是 `shouldRecordCrash = a && b` 本身，等于把实现抄一遍——把 `recordPendingCrash` 里的守卫整行删掉，4 例仍然全绿。`#726` 的源码级断言确实能挡住「守卫被删」「关闭路径漏清」「drain 换键」三种真实回归（这是 Kotlin 层没有 Robolectric/无法在 JVM 里跑 `SharedPreferences` 与崩溃路径时的合理替代），代价是它匹配的是格式化后的源码文本，一次 ktlint 换行就会误红。
   - 建议的后继调整（不阻塞合并）：把 `DiagnosticsCrashOptOutTest` 里 `:46` 那条整行字面匹配
     `if (!shouldRecordCrash(isEnabled(context), Telemetry.isCollectionAllowed(context))) return`
     换成只断言 `shouldRecordCrash(` 出现 + 它与 `store.edit` 的先后位置（该用例下半段已经在做位置断言了），保留语义、去掉排版耦合。

### 4.3 #726 的回归风险（针对 Lead 的问题：关闭分支清键会不会影响重新开启后的首报）

按调用链逐条核对，结论是**不会破坏重新开启后的首报**，但有两个必须写进变更说明的行为：

1. **关闭会永久丢弃「关闭前已记录、尚未上报」的计数。** `refreshCollection()` 在 `setEnabled(false)`（`Diagnostics.kt:118-121`）、`setStatisticsEnabled(false)`、冷启动 `uploadIfDue()`（`Diagnostics.kt:195`）、`recordFirstFrame()` 路径上都会被调用，只要 `isEnabled && Telemetry.isCollectionAllowed` 为假就清键。丢的是枚举码 + 次数，不是用户数据，属于「隐私优先于统计完整」的取舍，但要在 `#638` 的隐私说明里写明「关闭会清掉尚未补报的崩溃计数」。
2. **重新开启后计数从 0 重新累计，不会出现负数或重复补报。** 开启后 `refreshCollection()` 走 enabled 分支不清键，`drainPendingCrashes()`（`buildPayload` 内联调用）只报当前存量，报完 `clearPendingCrashes(store)`；表现与全新安装一致。首报「缺一段历史」是预期结果，不是 bug。
3. **清键用 `store.edit {}`（apply，异步落盘），崩溃写入用 `commit = true`。** 若用户在关闭后立刻强杀进程，理论上一两个键可能尚未落盘；但下次冷启动 `uploadIfDue → refreshCollection(false)` 会再清一次，而该路径已经早退、不会上传，所以最坏情况只是「多留一个启动周期」，不构成泄漏。
4. **真实缺口（建议并入 #726）**：设置里的「删除已上报的统计数据」路径 `SettingDeveloperPage.kt:219 → Telemetry.deleteAll()`（`telemetry/.../Telemetry.kt:60-66`）不清 `pending_crash_*`。用户执行隐私删除后，崩溃计数仍在 `diagnostics` prefs 里，下次上传会被补报。修法：把 `clearPendingCrashes` 从 `private` 提为 `internal`（或加一个 `Diagnostics.clearPendingCrashCounters(context)`），在 `deleteAll` 成功分支调用同一个函数——这样「关闭即清」与「删除即清」用同一段实现。

### 4.4 关闭动作建议

```
#725 fix/diag-crash-gate        → 关闭（Comment: superseded by #726，其守卫与 4 条 Policy 用例已在 #726 中，且 #726 补齐关闭清理与同键构造）
#726 d/rm638-crash-optout       → 保留，合并前补 4.3-4 的 deleteAll 清理，并考虑 4.2 末尾的断言写法调整
```

---

## 五、该角度未发现问题的部分（说明查了什么）

- **DB 迁移与数据破坏（角度 3）**：5 个 PR 都没有改 `app/src/main/java/me/rerere/rikkahub/data/db/`（`git diff origin/master <each-pr> --stat` 逐个确认）。`AppDatabase.kt:75` = 45，`app/schemas/…AppDatabase/` 有 1..45；`python3 scripts/ci/check_db_schemas.py` 输出「version=45，schema 覆盖 1..45，44 步迁移全部有注册，无破坏性迁移配置」；`scripts/test_check_db_schemas.py`、`scripts/test_upgrade_data_contract.py` 在 master / pr702 / pr637 三处全绿。**未发现版本冲突或破坏用户数据的路径。**（唯一相关问题是发布说明把 45 写成 44，见 P2-10。）
- **#702 的生产调用链（角度 1）**：新 API 全部有生产调用点，无「只在测试里用」——`planMessageMenu` → `ChatMessageActions.kt:233`；`MessageUsageSheet` → `ChatMessageNerdLine.kt:176`；`buildMessageUsagePanelData` → `ChatMessageNerdLine.kt:100`；`CacheUsage` 另在 `ui/pages/stats/StatsPage.kt:527,549` 复用（统计页与面板共用同一口径，不会各算一套）。新增引用的 token/typography 符号（`RmTheme.list.*`、`RmTheme.sizes.iconSmall/iconLarge`、`RmSpace.Hairline/Snug`、`titleMediumEmphasized/titleLargeEmphasized`、`RmTheme.motion.spatialDefault`）在 `ui/theme/RmTokens.kt` 全部存在；新增字符串在 `values/strings.xml` 与全部 9 个 `values-*` 都定义齐全（脚本核对 `R.string.*` 引用 → 0 缺失）；`RmTokens.kt` 的改动是纯新增（`RmListTokens` + `RmTheme.list`），未改任何既有 token 值，不会影响其它页面。
- **缓存命中率分子分母与服务端字段（角度 1，重点）**：三家 provider 归一化后 `promptTokens` 都**包含**缓存读取与缓存写入——Claude `ClaudeProvider.kt:989`（`promptTokens = inputTokens + cachedInputTokens + cachedCreationTokens`）、OpenAI 兼容 `ChatCompletionsAPI.kt:857`（`prompt_tokens` 原生含 cached，`:862-866` 只取明细）、Gemini `GoogleProvider.kt:905`（`promptTokenCount` 原生含 `cachedContentTokenCount`）。因此 `CacheUsage.of`（`data/ai/UsageMath.kt:49-58`）的 `uncached = prompt - cached - cacheWrite` 夹取是自洽的，`命中率 = cached / (cached + uncached)` 与「Anthropic 的 cache_read 不算未命中」这条注释一致；统计页把 `cached / prompt` 改成同一个函数（`StatsPage.kt:523-535`）也修掉了原来把 cache write 塞进分母的偏差。**未发现分子分母错配**；唯一的口径边界是 P2-7（0 与缺省不可区分）。
- **Web 服务路径穿越（角度 4 / RM-067 范围）**：`app/src/main/java/me/rerere/rikkahub/web/WebFilePolicy.kt:38-46` 四层校验（空路径 → 穿越形态 → `isWebReadableFile` 顶层白名单 + canonical 前缀 + 首段复查 → 必须是普通文件），`WebRequestPathGuard.kt:36-86` 最多三轮百分号解码后判 `..` 段 / 反斜杠 / NUL / 控制字符，越权与不存在统一 404（`WebFilePolicy.kt:52-58`），另在 `Plugins` 阶段对原始请求目标直接 400（`WebRequestPathGuard.kt:105-116`）。三个上游 PR 与本批 5 个 PR 都没动这些文件，静态未找到可绕过的形态。**该角度本轮未发现新问题**；RM-067 记录里「未做对外渗透验证」的缺口仍然存在，属于已知未验收项。
- **并发与线程（角度 5）**：`app/src/main` 全量 `grep -rn "GlobalScope"` = 0 命中；`Diagnostics` 用的是进程级 `CoroutineScope(SupervisorJob() + Dispatchers.IO)`（`Diagnostics.kt:59`），`automaticCall` 的建立/取消都在 `synchronized(this)` 内（`Diagnostics.kt:283-291`），`settingsRevision` 为 `@Volatile`；`DiagnosticsMetrics` 全部入口 `@Synchronized` 且关闭时 `clear()`（`DiagnosticsMetrics.kt:113-118`）。#702 是纯 Compose/纯函数，无新协程；#724 的 `rememberCoroutineScope` 与 `DisposableEffect` 生命周期一致（见 P2-1/P2-3 的行为问题，但不是泄漏）。**未发现 GlobalScope 或状态竞争类缺陷。**
- **反馈与附件隐私（角度 4）**：截图重编码丢 EXIF 并压到 1.5 MiB（`data/feedback/FeedbackImagePreparer.kt:16-24,97-101`）；查询凭证走 `SecureTokenStore`（`FeedbackRepository.kt:69,170`），`#695` 的服务端只存 sha256；诊断快照只在 `draft.attachDiagnostics` 时才随反馈提交（`FeedbackRepository.kt:52-56`）。**未发现越权或明文落盘问题。**
- **门户脚本断言是否被弱化（角度 7）**：#637 **没有改任何 `scripts/**`**（文件名清单确认），因此不存在「改弱断言来放行」；实际问题是它的文档改动让一条硬编码断言失效（P0-1）。#702 对 `scripts/test_rm021_accessibility_gate.py:24-29` 的改动是**加强**（把 `MessageUsagePanelLayoutTest` 加进 `TEST_SOURCES`，从而强制 workflow 的 `A11Y_TEST_CLASSES` 与证据步骤同步列出该类）。在 `pr702` worktree 上 `python3 -m unittest discover -s scripts -p 'test_*.py'` = **Ran 330 tests / OK**；`origin/master` 同样 330 / OK。另外静态核对 `RmTokenSourceGuardTest` 的裸 `dp/sp` 正则对三个新纳入守卫的文件（`ChatMessageActions.kt`、`ChatMessageNerdLine.kt`、`MessageUsagePanel.kt`）命中数为 0，`guardedFiles` 只增不减。

---

## 六、发布前必须修的三件事（按顺序）

1. **P0-1**：`scripts/test_rm_status_report.py:74` 的 67 → 81，否则 `#637` 一合入，release 工作流第一步即红。
2. **P1-1**：更新 `docs/perf/baseline.json` 到 2.1.0（或明确本 PR 不用于发布），否则 publish job 必挂。
3. **P1-2**：统一 `updates.json` / `docs/releases/2.1.0.md` / `user_release_notes.py` 的「正式版 vs 内部测试候选」口径，并把 summary 的「85 项」改成实际 81/85 —— 这三处现在是同一个版本三种说法，误发布一次就会直接进用户手机的更新日志。

其次：#726 合并前补 `Telemetry.deleteAll` 的待补报清理（4.3-4），#725 关闭；#724 已合入主线，其 P2-1/P2-2（声称的场景由 `LaunchedEffect` 兜住、新增分支只在回前台时多打一次接口；返回后页签与搜索词丢失）建议开一个后续修复 PR，别让它停在「看起来修过了」的状态。

---

## 附：本次复核用到的命令（可原样重跑）

```bash
# 工作区
cd /root/workspace/Rikkahub-M && git fetch origin
git worktree add /root/workspace/wt-review origin/master
git worktree add /root/workspace/wt-637  pr637
git worktree add /root/workspace/wt-702  pr702

# 角度 7 / P0-1 / P1-1：仓库自带断言（master 与各 PR 对比）
cd /root/workspace/wt-review && python3 -m unittest discover -s scripts -p 'test_*.py'   # Ran 330 OK
cd /root/workspace/wt-702   && python3 -m unittest discover -s scripts -p 'test_*.py'   # Ran 330 OK
cd /root/workspace/wt-637   && python3 -m unittest discover -s scripts -p 'test_*.py'   # FAILED (failures=1)
cd /root/workspace/wt-637   && python3 -m unittest scripts.test_rm_status_report         # AssertionError: 67 != 81
cd /root/workspace/wt-637   && python3 - <<'PY'
import json,pathlib; d=json.loads(pathlib.Path('docs/perf/baseline.json').read_text()); print(d['version'])
PY
cd /root/workspace/wt-637   && python3 scripts/user_release_notes.py 2.1.0 | head -1      # "Rikkahub-M 2.1.0 正式版。"

# 角度 3：数据库
cd /root/workspace/wt-review && python3 scripts/ci/check_db_schemas.py                   # version=45, 通过
```
