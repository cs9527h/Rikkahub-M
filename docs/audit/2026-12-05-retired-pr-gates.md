# 退役记录：13 条按 PR 号 / 分支名写死的一次性证据 workflow

日期：2026-12-05
基线：`53532a08e`（PR #742 合并后的 master）
PR：见本条记录的合并提交（分支 `chore/retire-dead-pr-gates`）
守卫脚本：`scripts/ci/check_evidence_gates.py` + `scripts/test_check_evidence_gates.py`（接进 `daily-build.yml`）

## 1. 为什么删

这批 workflow 是「为某一个 PR 取证」写的：job 的 `if:` 里写死了
`github.event.pull_request.number == <PR>` 或
`github.head_ref == '<分支名>'`。PR 合并、分支删除之后，条件恒为假：

- 每条 PR 都会把它们拉进 check 列表，多出十几条**恒为 skipped** 的灰色条目，真正的红/绿信号被稀释；
- 点 `workflow_dispatch` 期望复跑证据时，job 因为 `event_name` 不是 `pull_request` 直接跳过——看起来"跑了"，其实什么都没跑（`rm016` / `rm036-source` / `rm051` 三条正是这种空壳）；
- 其中 `rm042-streaming.yml` 还挂着 `pull_request: branches: [master]` 的**无路径过滤**触发器，等于每条 PR 都白白拉一条 skipped。

不是"文件没用"，是"触发器已经不可能再为真"。用例本身仍然有价值，所以下面第 4 节把每个用例的复跑命令写清楚，删的是失效的 YAML，不是能力。

## 2. 退役前的证据链核对

| 检查项 | 结论 | 依据 |
| --- | --- | --- |
| master 是否有分支保护 / 必选检查引用这些检查名 | **无** | `gh api repos/cs9527h/Rikkahub-M/branches/master/protection` → `404 Branch not protected`（与 issue #294 记录一致），因此不存在"必选检查被删"的问题 |
| 台账 / 计划书 / manifest 是否引用这些文件名 | **否** | `docs/OPTIMIZATION_PLAN.md`、`docs/QUALITY_LEDGER.md`、`docs/acceptance/rm85-manifest.json`、`docs/acceptance/rm85-status-matrix.md` 里对 13 个文件名的命中数均为 0 |
| 脚本是否依赖这些文件 | **仅 1 处** | `scripts/ci/check_workflow_permissions.py` 的 `WORKFLOW_MANIFEST` 登记（本 PR 同步删除 13 条；顺带修掉 `rm018` / `rm025` 两条重复 key） |
| 历史 CI 证据链接是否失效 | **不失效** | GitHub 保留已删除 workflow 的历史 run，下表的 last-success 链接删文件后仍可打开 |
| 是否还有 workflow 名字被 `workflow_run:` 引用 | **否** | `sync-readme.yml` 只引用 `Rikkahub-M release` |

## 3. 退役清单（13 条，附最后一次成功运行）

| workflow | 干掉了什么 | 累计 run | 最后一次成功 |
| --- | --- | ---: | --- |
| `chat-avatar-layout-test.yml` | RM-013 头像/窄栏布局（PR #142 + 3 个分支名） | 17 | [47155535769](https://github.com/cs9527h/Rikkahub-M/actions/runs/47155535769) 2026-12-03 |
| `rm001-startup-notification-channels.yml` | RM-001 启动通知渠道（PR #222 + 4 个分支名） | 347 | [47200755827](https://github.com/cs9527h/Rikkahub-M/actions/runs/47200755827) 2026-12-03 |
| `rm002-integrated-anchor-evidence.yml` | RM-002 长会话锚点（`fix/rm002-incomplete-anchor-bounds`） | 323 | [47076696988](https://github.com/cs9527h/Rikkahub-M/actions/runs/47076696988) 2026-12-03 |
| `rm002-paged-anchor-handshake.yml` | RM-002 分页锚点握手（`fix/rm002-paged-anchor-layout-handshake`） | 286 | [47089039247](https://github.com/cs9527h/Rikkahub-M/actions/runs/47089039247) 2026-12-03 |
| `rm005-image-decode.yml` | RM-005 图片解码（PR #141 + 分支名） | 388 | [47055427287](https://github.com/cs9527h/Rikkahub-M/actions/runs/47055427287) 2026-12-03 |
| `rm005-preview-cache-stress.yml` | RM-005 预览缓存压测（`test/rm005-preview-cache-stress`） | 272 | [47089039321](https://github.com/cs9527h/Rikkahub-M/actions/runs/47089039321) 2026-12-03 |
| `rm016-selection-evidence.yml` | RM-016 跨 part 选区引用（PR #152 + 分支名） | 388 | [47058356568](https://github.com/cs9527h/Rikkahub-M/actions/runs/47058356568) 2026-12-03 |
| `rm021-chat-selection.yml` | RM-021 聊天选区无障碍（PR #143 + 分支名） | 385 | [47055935967](https://github.com/cs9527h/Rikkahub-M/actions/runs/47055935967) 2026-12-03 |
| `rm025-usage-provenance.yml` | RM-025 用量来源标注（`feat/rm025-usage-provenance`） | 242 | [47105638965](https://github.com/cs9527h/Rikkahub-M/actions/runs/47105638965) 2026-12-03 |
| `rm036-memory-source.yml` | RM-036 记忆来源详情（PR #156 + 分支名） | 388 | [47058921347](https://github.com/cs9527h/Rikkahub-M/actions/runs/47058921347) 2026-12-03 |
| `rm036-source-evidence.yml` | RM-036 历史记忆来源（PR #132 + 分支名） | 418 | [47052379369](https://github.com/cs9527h/Rikkahub-M/actions/runs/47052379369) 2026-12-03 |
| `rm049-managed-file-preview.yml` | RM-049 托管文件预览（PR #161 + 分支名） | 358 | [47067585436](https://github.com/cs9527h/Rikkahub-M/actions/runs/47067585436) 2026-12-03 |
| `rm051-managed-restore-evidence.yml` | RM-051/RM-046 恢复引用完整性（PR #221 + 2 个分支名，5 个 matrix 用例） | 305 | [47186050157](https://github.com/cs9527h/Rikkahub-M/actions/runs/47186050157) 2026-12-03 |

同批改造（**不删**，只去掉已死的 PR 分支）：`rm042-streaming.yml` 原本是
`(PR #113 && head_ref == 'test/rm042-large-backup-streaming') || (dispatch && inputs.rm042_large_backup)`，
现在只保留后者——它一直是文档里写的"正式复跑入口"
（`docs/audit/2026-12-03-rm042-streaming-refresh.md`），PR 分支早就不可达。

## 4. 能力去哪了：每个用例的复跑入口

删掉的是触发器，用例和断言脚本都还在仓库里。**复跑入口是 `.github/workflows/evidence-rerun.yml`**
（手动 dispatch）：选一条退役门禁，它在 api 35 / x86_64 模拟器上逐类跑当年的测试类，
再像当年一样按 JUnit XML 校验「真的执行过、没有失败」，证据打成 artifact。

“只在文档里留一段手敲命令”不算留入口：没人记得类名，也没人知道跑完怎么判通过。
门禁清单因此落在代码里——`scripts/ci/evidence_targets.py`（`--list` / `--resolve <id>`），
`scripts/test_evidence_targets.py` 守住三条：列出的类必须真的在仓库里、退役的 YAML 不许加回来、
dispatch 入口不许挂 `pull_request` 触发器。

```bash
# 看清单 / 解析目标
python3 scripts/ci/evidence_targets.py --list
python3 scripts/ci/evidence_targets.py --resolve rm002-send-anchor

# 本地或模拟器上手动复跑（与 dispatch 同一条路径）
bash scripts/ci/rerun_evidence_test.sh rm002-send-anchor
```

| 原 workflow | 复跑目标（`gate key` → 测试类） |
| --- | --- |
| chat-avatar-layout-test | `rm013-avatar-layout` → `ChatMessageUserAvatarLayoutTest`、`ChatMessageAssistantAvatarLayoutTest`（整类） |
| rm001-startup-notification-channels | `rm001-startup` → `StartupNotificationChannelsTest`、`startup.AfterFirstContentDrawTest`（整类） |
| rm002-integrated-anchor-evidence | `rm002-send-anchor` → `LongChatSendAnchorTest`（整类） |
| rm002-paged-anchor-handshake | `rm002-send-anchor` → `LongChatSendAnchorTest`（整类） |
| rm005-image-decode | `rm005-image-decode` → `ImagePreviewDecodeTest`（整类） |
| rm005-preview-cache-stress | `rm005-preview-cache` → `ImagePreviewCacheStressTest`（整类） |
| rm016-selection-evidence | `rm016-selection-quote` → `ChatMessageSelectionQuoteTest`（整类） |
| rm021-chat-selection | `rm021-chat-selection` → `ChatSelectionAccessibilityTest`（整类） |
| rm025-usage-provenance | `rm025-usage-provenance` → `ChatMessageUsageProvenanceTest`（整类） |
| rm036-memory-source | `rm036-memory-source` → `MemoryFileSourceDetailTest`（整类） |
| rm036-source-evidence | `rm036-history-source` → `HistoryMemoryCandidateScopeTest`（整类） |
| rm049-managed-file-preview | `rm049-managed-file-preview` → `ManagedFilePreviewDialogTest`（整类） |
| rm051-managed-restore-evidence | `rm051-managed-restore` → `BackupManagerTest`、`IndependentInstallBackupRestoreTest`（整类） |

整类而不是单个方法：方法改名会让入口静默失效，整类还顺带覆盖同文件里后来补的用例；
`verify_android_test_results.py` 对 skipped 也判失败，所以「类在但一条没跑」同样会红。

日常门禁不受影响：`daily-build.yml` 的 instrumented 批次（`memory` / `dao` / `page-leak` / `file-catalog`）照旧按路径触发；
上面这些用例本来就是"一次性验收证据"，不属于每次 PR 都跑的范围——但**必须留一个能跑起来的入口**，
就是第 4 节那条 dispatch。其中两条本来就有等价自动入口，不需要等 dispatch：

| gate | 保留 workflow 里的等价自动入口 |
| --- | --- |
| `rm002-send-anchor` | `chat-window-regression.yml`（`@ChatWindowGate` 自动发现，改动 `ui/pages/chat` / `ChatService` 时跑整类） |
| `rm036-history-source` | `daily-build.yml` instrumented「memory」批次（包过滤 `me.rerere.rikkahub.data.ai.memory`） |

其余 10 条只有 dispatch：`rm021-accessibility.yml` 只覆盖 `ui/a11y/**`，`rm-android26-compat.yml` 只跑迁移与项目记忆类，
都不包含它们。

## 5. 不让它长回来的守卫

`scripts/ci/check_evidence_gates.py`（`daily-build.yml` 里 "Evidence gate hygiene" 一步）：

- **E001**：job 的 `if:` 出现 `github.event.pull_request.number == <数字>` → 失败；
- **E002**：出现 `head_ref == '<字面量>'` / `pull_request.head.ref == '<字面量>'` → 失败；
- **E003**：声明了 `workflow_dispatch`，但所有带 `if:` 的 job 都要求 `event_name == 'pull_request'` → 手动触发是空壳 → 失败。

对删前的 38 个 workflow 实跑：**45 处命中、14 个文件**（E001×10、E002×32、E003×3）；
对当前 master 实跑：**0 处命中**。`scripts/test_check_evidence_gates.py` 9 条用例锁住这三条规则各自会红、
并断言这 13 个文件不许再加回来。

## 2026-12-07 追加：rm013-message-meta-rhythm

不是退役门禁，而是 2.3.2 新增的一条按需复跑入口——它的用例只在全量 connected 运行里跑，
PR 的 tiered instrumented 不会选中 `ui/components/message` 的排版用例，所以这里登记一条
`evidence-rerun.yml` 可直接派发的目标：

- `（2.3.2 新增：元信息垂直节奏，等价的自动入口是 daily-build 的 chat-message 批次）`
  → `me.rerere.rikkahub.ui.components.message.ChatMessageMetaSpacingLayoutTest`
- 触发：`gh workflow run evidence-rerun.yml -f target=rm013-message-meta-rhythm`
- 2.3.2 首次实测：6 例全过（用户/助手 × 100%/200% × LTR/RTL），CONNECTED_TEST_EVIDENCE cases=6 failed=0。

## 2026-12-07 追加：rm002-peek-anchor

同样是按需入口：`LongMessagePeekAnchorTest` 平时只在 full connected 运行里出现，
但 2.3.2 调整了消息元信息块的高度，需要单独复跑它验证「流式增长期间锚点重算 ≤48px」。

- `chat-window-regression.yml（仅改动 ui/pages/chat 窗口文件时才自动跑，此处提供按需复跑）`
  → `me.rerere.rikkahub.ui.pages.chat.LongMessagePeekAnchorTest`
- 触发：`gh workflow run evidence-rerun.yml -f target=rm002-peek-anchor`

## rm014-message-reasoning-overlap（2.3.3）

思考条不得压住正文的排版回归。2.3.2 为给正文块挂测试标记把它裹进单槽 `Box`，
`MessagePartsBlock` 的兄弟节点（思考条 / 正文 / 工具卡片）因此全叠在左上角，实机出现叠字。
2.3.3 恢复为带 `contentBlockGap` 的竖排 `Column`，并由 `ChatMessageVisualSpec.contentBlocksFlowVertically`
把「正文块必须竖排」登记成规格不变量。

- 测试类：`me.rerere.rikkahub.ui.components.message.ChatMessageReasoningOverlapTest`
  与 JVM 侧 `ChatMessageContentFlowContractTest`
- 自动入口：`daily-build.yml` 的 `chat-message` 批次（package `me.rerere.rikkahub.ui.components.message`）
- 按需复跑：`gh workflow run evidence-rerun.yml --ref <branch> -f target=rm014-message-reasoning-overlap`

其 workflow 标记串：`（2.3.3 新增：思考条不得压住正文，等价的自动入口是 daily-build 的 chat-message 批次）`。

## rm015-message-time-single-line（2.3.4）

消息时间必须单行的排版回归。2.3.2 为了让 200% 字号下的长日期有地方放，把 `maxLines` 给到 2，
跨天的完整年月日在实机上折成「2026年12月7日 / 14:56:07」两行，操作行被撑高、三个 48dp 图标上下不齐。
2.3.4 改成「有序候选表 + 按可用宽度降级」（跨年 → 同年月日 → `HH:mm`），并登记
`ChatMessageVisualSpec.timeStampMaxLines = 1` / `timeStampTruncationOrder`。

- 测试类：`me.rerere.rikkahub.ui.components.message.ChatMessageTimeStampLayoutTest`
  与 JVM 侧 `ChatTimeStampContractTest`、`ChatTimeLabelsTest`
- workflow 标记串：`（2.3.4 新增：消息时间必须单行，等价的自动入口是 daily-build 的 chat-message 批次）`
- 按需复跑：`gh workflow run evidence-rerun.yml --ref <branch> -f target=rm015-message-time-single-line`

## 2026-12-11 更正：上面三处「全量 connected」入口并不存在

`rm013-message-meta-rhythm` / `rm014-message-reasoning-overlap` / `rm015-message-time-single-line`
三条原来把自动入口写成「`daily-build.yml` / `release.yml` 的全量 `connectedGithubDebugAndroidTest`」。
核对结果：`release.yml` 里没有任何 connected 调用，`daily-build.yml` 也从没有全量作业，只有逐批次选择器。
三个测试类因此从未进过 CI。本轮新增 `chat-message` 批次（package `me.rerere.rikkahub.ui.components.message`，
push/dispatch 必跑，PR 改 `ui/components/message` 时跑），标记串同步改为真实批次名；
详见 `docs/audit/2026-12-11-chat-message-batch.md`。

## 2026-12-11 补记：退役时丢了 8 个类的执行入口

按上面的登记表逐条核对 `.github/workflows/*.yml` 与 `scripts/ci/*`（排除登记表自身）后确认：
`rm001-startup`（`StartupNotificationChannelsTest`、`startup.AfterFirstContentDrawTest`）、
`rm005-image-decode`（`ImagePreviewDecodeTest`）、`rm005-preview-cache`（`ImagePreviewCacheStressTest`）、
`rm021-chat-selection`（`ChatSelectionAccessibilityTest`）、
`rm036-memory-source`（`MemoryFileSourceDetailTest`）、
`rm049-managed-file-preview`（`ManagedFilePreviewDialogTest`）这 7 条门禁的 8 个类，退役后没有任何
workflow 在跑——"用例还在仓库里"不等于"有人执行它"。

本轮已把它们接进 `daily-build.yml` 的 `startup-guards` / `image-guards` / `chat-pages` / `file-guards`
四个批次，并在 `scripts/test_evidence_targets.py` 加了
`test_retired_gate_classes_still_run_somewhere`，以后再出现"只在登记表里挂着"的类会直接红。
详见 `docs/audit/2026-12-11-retired-gate-orphans.md`。
