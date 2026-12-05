# RM-002 长会话锚点：红门禁、修复落点与 8 例回归（2026-12-03）

本轮不改窗口化本身，只把 P0 的真实状态、修复落点和门禁闭环固定下来。所有数字都能在 GitHub 上复核。

## 时间线（UTC）

| 时间 | 事件 | 证据 |
|---|---|---|
| 08:51 | #165「窗口起点未换算坐标系」合入 | `c3179b87d` |
| 10:05 | #201 的专项证据 job **失败** | run [47081006574](https://github.com/cs9527h/Rikkahub-M/actions/runs/47081006574)：`manualDragWhileStreaming...` 断言 *the real pagination control must place the viewport on the older page* |
| 10:10 | #201 合入（同一个 PR 的 Build/Lint 与 Instrumented 都是绿的） | `29cfa74` |
| 12:18 | 新门禁第一次真实运行，发现用例自身漏算 `historyStart` | run [47103162708](https://github.com/cs9527h/Rikkahub-M/actions/runs/47103162708) |
| 12:26 | #254「旧页确认握手」合入；专项 job 3/3 | `f802bd41c`；run [47085421835](https://github.com/cs9527h/Rikkahub-M/actions/runs/47085421835) |
| 12:26 | #259「窗口/分页/锚点回归进入常规门禁」合入 | `ebeef03b1` |
| 13:26 | #289 新增裁剪用例、#310 修 `historyStart`，两者都在窗口门禁**红**的情况下合入 | run [47108487308](https://github.com/cs9527h/Rikkahub-M/actions/runs/47108487308)、[47111132612](https://github.com/cs9527h/Rikkahub-M/actions/runs/47111132612) |
| 13:49 | #284 让门禁在 master 上真正变绿：两批执行 + 裁剪用例断言回到组件契约 | `b5411bbef`；8/8 证据 run [47117869259](https://github.com/cs9527h/Rikkahub-M/actions/runs/47117869259)，核心 CI run [47117869122](https://github.com/cs9527h/Rikkahub-M/actions/runs/47117869122) |

## 三个结构性缺口

1. **临时验收 job 按分支名限制**：`rm002-integrated-anchor-evidence.yml` 写死 `github.head_ref == 'fix/rm002-incomplete-anchor-bounds'`，合入即失效；#254 新增的 `rm002-paged-anchor-handshake.yml` 同样按分支名限制。合入后它们都不再跑。
   （2026-12-05 更新：这两条 YAML 已退役，见 `docs/audit/2026-12-05-retired-pr-gates.md` 与 `scripts/ci/evidence_targets.py` 的 `rm002-send-anchor`；`LongChatSendAnchorTest` 现在带 `@ChatWindowGate`，由 `chat-window-regression.yml` 自动跑。）
2. **日常 Instrumented job 不含窗口用例**：`daily-build.yml` 只跑 `memory` / `dao` 两批，`ChatWindowScrollRegressionTest` 在 #259 之前没有任何 workflow 引用，等于从未执行。
3. **master 无分支保护**（`/branches/master/protection` 返回 `Branch not protected`），没有任何必选检查。于是 #201、#289、#310 都是“红 job 照常合并”。是否强制 `Build, test and lint` + `chat-window-regression` 属于流程决策，未擅自修改，记在 #294。

## 门禁现在的形态

`.github/workflows/chat-window-regression.yml`：

- 触发：PR 改动 `ChatList.kt`、`ChatMessageWindow.kt`、`ChatScrollAnchor.kt`、两个用例文件或门禁自身；其余 PR 不启动模拟器。
- 执行：`scripts/ci/run_chat_window_regression.sh` 分两批调用 `run_instrumented_test_batch.sh`，分别跑 5 例窗口状态用例与 3 例万/两万条锚点用例。
- 判定：`verify_android_test_results.py` 要求在 JUnit XML 里真实出现且无 failure/error/skipped；跳过不算绿。
- 两个类必须分批：`class=A,B` 只稳定命中第一个类，第二个类不进 XML，会被判“未执行”。

## 用例修正（#284）

- `trimmingAfterGenerationEndStaysOnTheLatestPage`：原断言要求“首条可见项 ≥ 9_999”。但 `trimHistoryToRecent` 只在 `refCount == 0`（页面已离开）时裁剪，回到会话时首屏本来定位到底部；120 条高于一屏时首可见项由 key 决定，停在该页页首与页底是同一页内容。改为断言「窗口正好覆盖最新一条 + 视口落在最新一页」，并把 `historyStart` 计入全局换算；修复前 `start` 留在全量的 0，断言仍会拦下。
- `streamingAppendsStayOnTheLastPage` 的 `historyStart` 换算已由 #310 独立修好。

## 仍未完成（不能因为门禁绿就算验收）

- **真机**：100 / 1 000 / 10 000 / 20 000 条的发送、编辑、删除、重生成、分支、搜索、导出、裁剪后滚动位置未在物理设备验收；本环境无物理设备、无本地 Android SDK，编译与测试全部由 GitHub Actions 执行。
- **发布**：1.2.22 发布于 2026-12-02，早于 2026-12-03 的修复。若录屏来自已安装的 1.2.22，现象与旧代码一致，不能据此判断 master 仍有该 bug；1.3.0 未发布，版本号未在本轮变更。
- **录屏**：本次未获取用户录屏，结论只基于代码与 CI 证据。
