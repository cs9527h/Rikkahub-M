# RM-018 生成期间草稿：把长期 skipped 的门禁接上真实执行

日期：2026-12-04
范围：`.github/workflows/rm018-draft-switch-while-generating.yml`、`scripts/test_rm018_draft_gate.py`

## 问题：门禁存在，但永远不执行

`rm018-draft-switch-while-generating.yml` 的 job 条件写死了两个同仓库分支名：

```yaml
if: >-
  github.event_name == 'pull_request' &&
  github.repository == 'cs9527h/Rikkahub-M' &&
  github.event.pull_request.head.repo.full_name == github.repository &&
  (github.head_ref == 'test/rm018-draft-switch-while-generating' ||
   github.head_ref == 'fix/rm018-flush-draft-on-stop')
```

结果（GitHub Actions API 实测）：该 workflow 累计 389 次运行里，只有 2 次 `success`，
其余全部 `skipped`——那两次正是它当初写完时的两个分支。之后所有改草稿的 PR（包括
`ChatPage`、`ChatInput`、`ChatDraftStore` 相关改动）在这个门禁上都是 `skipped`，
看板上「草稿在生成中可编辑、切换会话不丢、进程重建后恢复、编辑已发消息不被覆盖」
四条长期没有自动化判定。

同一文件的 `DRAFT_TEST_CLASS` / `DRAFT_TEST_CASE` 也按分支名二选一：即使条件放开，
一次也只会跑一个用例。

## 改动

1. **触发条件按路径**：`pull_request.paths` 覆盖草稿持久化（`data/chat/**`）、
   输入框状态（`ui/hooks/ChatComposerDraft.kt`、`ChatInputState.kt`）、
   `ui/components/ai/ChatInput.kt`、`ui/pages/chat/ChatPage.kt`、`ChatVM.kt`、
   两个草稿 androidTest 目录、门禁自身与它依赖的两个 `scripts/ci/*`。
2. **job 条件只留同仓库判断**：去掉 `head_ref` 白名单；同仓库 PR 一律真跑，
   fork PR 因无写权限跳过（这一条保留，是有意的）。
3. **一次跑全三组，不再按分支名二选一**：

   | 类 | 覆盖的 RM-018 承诺 |
   | --- | --- |
   | `ChatDraftSwitchWhileGeneratingTest` | 生成中可编辑、切换会话两边的草稿各自独立、编辑已发消息不覆盖草稿 |
   | `ChatDraftStopLifecycleTest` | `ON_STOP` 同步落盘最新草稿、不复活已发送文本、取消编辑回到草稿 |
   | `ChatDraftPersistenceTest`（7 例） | 换 store 实例（≈进程被杀）恢复、会话隔离、发送清空、删除会话丢弃、取消编辑、编辑不写入原文、异常退出保住最后输入 |

   通过 `-Pandroid.testInstrumentationRunnerArguments.class=` 传逗号分隔的三个类，
   再用 `scripts/ci/verify_android_test_results.py` 逐条要求 9 个 `类#方法` 全部
   `passed`（`failure`/`error`/`skipped` 一律判红）。
4. **本地可判定的守卫**：新增 `scripts/test_rm018_draft_gate.py`（5 例，纯 Python，
   无需 JDK / SDK），锁住：
   - `if:` 里不再出现 `head_ref`，且仍是 `pull_request` + 同仓库；
   - 上述路径仍然触发门禁；
   - 三个类的环境变量与三个测试文件一一对应、逗号分隔不带空格；
   - 要求清单与测试源码里的 `@Test` 方法集合**完全相等**（改名/新增用例没同步就红）；
   - 证据步骤没有 `|| true` 之类的放行写法。

## 证据

- `python3 -m pytest scripts -q`：`308 passed`；`5 failed` 来自
  `scripts/test_chat_window_shared_classpath.py`，在未改动的 `origin/master` 检出上
  同样 5 failed（已实测），不是本次改动引入。
- `python3 -m pytest scripts/test_rm018_draft_gate.py -q`：`5 passed`。
- 仪器化三组用例的实际结果以本 PR 的 `RM-018 draft switching during generation evidence`
  workflow 运行为准；本地环境没有 JDK / Android SDK，无法在手机上跑 instrumented 测试。

## 证据边界（如实标注）

- 这次修的是「门禁会不会真跑、跑了判不判得严」，判定内容是模拟器上的 Compose /
  SharedPreferences 行为，**不是真机进程被杀（`am kill` / 低内存回收）的人工验收**：
  用例用「新建 store 实例」等价模拟进程重建，真机被系统杀进程后重新冷启动的路径仍需手动确认。
- 门禁依赖路径过滤：完全不碰草稿相关文件的 PR 不会跑这条门禁（这是有意的成本取舍，
  「任何 PR 都跑」会把模拟器队列占满）。
- 真机折叠屏相关状态保留属于 RM-020，不在本条证据内。

## 补记：三合一跑法实测只执行了 1 条用例

`6086e2fc` 首次真跑（run 47277832268 / job 144855835693）把三个类塞进一次
`-Pandroid.testInstrumentationRunnerArguments.class=A,B,C`，结果
`CONNECTED_TEST_EVIDENCE cases=1 failed=0 reports=1`，证据步骤报：

```
Instrumented test evidence failed: required case or class not executed:
me.rerere.rikkahub.ui.pages.chat.ChatDraftStopLifecycleTest#stopFlushesTheLatestNormalDraftWithoutRevivingSentText
```

即 AGP 只把逗号列表里的第一个类名交给 AndroidJUnitRunner，后面的类被静默丢掉——
门禁没有变松（判定仍是 9 条逐条 passed），但静默漏跑比变松更危险，所以改成逐类执行：

- 新增 `scripts/ci/run-rm018-draft-gate.sh`：按 `DRAFT_TEST_CLASSES` 逐类跑
  `:app:connectedGithubDebugAndroidTest`，每类结束后把 `androidTest-results` 合并进
  `rm018-evidence/results`；
- workflow 的 emulator `script:` 变成单行调用该脚本（emulator-runner 逐行 `sh -c`，
  多行 `for` 会语法错误，见 `scripts/test_workflow_contracts.py`）；
- 证据步骤改为对合并目录 `rm018-evidence/results` 校验同一份 9 条清单；
- `scripts/test_rm018_draft_gate.py` 增加两条：禁止把整串类名塞进 `-P`、逐类脚本必须
  被单行调用且按 `$class` 逐次传入；并锁住「改逐类脚本本身也要触发门禁」。

代价是同一台模拟器上多跑两次 Gradle（每次约 3~4 分钟），`timeout-minutes: 60` 之内。
