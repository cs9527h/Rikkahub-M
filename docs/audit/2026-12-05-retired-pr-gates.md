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

## 4. 能力去哪了：每个用例的复跑命令

删掉的是触发器，用例和断言脚本都还在仓库里。要复跑证据，直接跑对应类：

```bash
# 通用形式（api 35 模拟器，x86_64，与原来各 workflow 的 runner 一致）
bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=<Class>#<method> --stacktrace --no-daemon
```

| 原 workflow | 复跑目标（`Class#method`） |
| --- | --- |
| chat-avatar-layout-test | `ChatMessageUserAvatarLayoutTest#narrowHeaderKeepsAvatarVisibleWithAnOversizedNickname`<br>`ChatMessageAssistantAvatarLayoutTest#narrowLargeFontHeaderEllipsizesLongAssistantNameAndKeepsAvatar`<br>`ChatMessageUserAvatarLayoutTest#largeFontDocumentChipWrapsWithoutLosingTheFilenameOrClickAction` |
| rm001-startup-notification-channels | `StartupNotificationChannelsTest`、`startup.AfterFirstContentDrawTest`（整类） |
| rm002-integrated-anchor-evidence | `LongChatSendAnchorTest`（整类） |
| rm002-paged-anchor-handshake | `LongChatSendAnchorTest`（整类） |
| rm005-image-decode | `ImagePreviewDecodeTest`（整类） |
| rm005-preview-cache-stress | `ImagePreviewCacheStressTest#previewCacheStaysBoundedAndReusesRecentFilesAcrossRepeatedPasses` |
| rm016-selection-evidence | `ChatMessageSelectionQuoteTest#quoteUsesTheExactPartialRangeAcrossTwoDisplayedParts` |
| rm021-chat-selection | `ChatSelectionAccessibilityTest`（整类） |
| rm025-usage-provenance | `ChatMessageUsageProvenanceTest#finishedAssistantShowsEstimatedOutputOnlyWhenProviderUsageIsAbsent` |
| rm036-memory-source | `MemoryFileSourceDetailTest`（整类） |
| rm036-source-evidence | `HistoryMemoryCandidateScopeTest#restoringOneJobKeepsTheOtherJobsSavedCandidate` |
| rm049-managed-file-preview | `ManagedFilePreviewDialogTest`（整类） |
| rm051-managed-restore-evidence | `BackupManagerTest#fullArchiveNeverRebindsAnOmittedAvatarToAnUnrelatedLiveFile` 等 4 例 + `IndependentInstallBackupRestoreTest#productionExportRestoresIntoIndependentSeededStorageAfterSourceIsGone` |

日常门禁不受影响：`daily-build.yml` 的 instrumented 批次（`memory` / `dao` / `page-leak` / `file-catalog`）照旧按路径触发；
上面这些用例本来就是"一次性验收证据"，不属于每次 PR 都跑的范围。

## 5. 不让它长回来的守卫

`scripts/ci/check_evidence_gates.py`（`daily-build.yml` 里 "Evidence gate hygiene" 一步）：

- **E001**：job 的 `if:` 出现 `github.event.pull_request.number == <数字>` → 失败；
- **E002**：出现 `head_ref == '<字面量>'` / `pull_request.head.ref == '<字面量>'` → 失败；
- **E003**：声明了 `workflow_dispatch`，但所有带 `if:` 的 job 都要求 `event_name == 'pull_request'` → 手动触发是空壳 → 失败。

对删前的 38 个 workflow 实跑：**45 处命中、14 个文件**（E001×10、E002×32、E003×3）；
对当前 master 实跑：**0 处命中**。`scripts/test_check_evidence_gates.py` 9 条用例锁住这三条规则各自会红、
并断言这 13 个文件不许再加回来。
