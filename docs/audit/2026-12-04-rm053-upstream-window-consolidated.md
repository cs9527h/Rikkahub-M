# RM-053 / RM-054 / RM-055 上游窗口合并矩阵（41 条，全量）

日期：2026-12-04
上游：`rikkahub/rikkahub`，HEAD `496c6311d395fefb21458535071ced6bbb694d2e`（2026-12-03）
分叉基点：`ce0e3607a8dc8a450abe5309e12d30f727a6c54a`（2026-11-18）
RM 基线：`origin/master` 2026-12-04

## 0. 为什么是 41 条

之前两份文档各覆盖一部分：

- [upstream-sync.md](../upstream-sync.md) 的 22 项表：`ce0e3607..c08d7200`（2026-11-18 → 11-27）；
- [2026-12-04-rm053-055-upstream-full-matrix.md](2026-12-04-rm053-055-upstream-full-matrix.md)：`eb417de21..496c6311`（27 条，与上面重叠 14 条）。

两份相加减去重叠是 35 条，仍有 6 条只出现在第二份文档的分区里但没有并入同一张表。本文把**整个窗口**合并成一张表，
条数与 git 一致，可复跑：

```bash
git fetch upstream master
MB=$(git merge-base upstream/master origin/master)
git rev-list --count upstream/master ^"$MB"   # 41
```

| 分类 | 条数 |
|---|---:|
| 已等价实现（含逐字节相同/本地改写等价） | 27 |
| 不适用于 RM（版本号、赞助商、上游自有仓库文件） | 9 |
| 与 RM 冲突（产品红线） | 3 |
| 需要移植且未落地 | 2 |
| **合计** | **41** |

结论先行：**意外缺失的功能为 0**；剩余 2 条都是修复类，其中 1 条是纯注释整理，
1 条是长消息置顶的 Peek 偏移（RM-054 仍未完成，见第 3 节）。

## 1. 逐条矩阵

「证据」列在两侧文档里都能查到 `file:line`；本表只记录分类与一句话依据，避免三份文档各写一套行号后漂移。

| # | 上游提交 | 标题 | 分类 | 依据 |
|---|---|---|---|---|
| 1 | `a9e9e53a9` | ci: 移除自动关闭未使用模板 Issue 的工作流 | 不适用 | RM `.github/workflows` 无该工作流，删除对象不存在 |
| 2 | `1ed0a77cc` | feat(icon): 商汤日日新图标 + NVIDIA 匹配规则 | 已等价实现 | `utils/AIIconMatcher.kt:128` `PATTERN_SENSENOVA`、`:127` `PATTERN_NVIDIA`，图标资源在 `assets/icons` |
| 3 | `358e2931b` | build(deps): bettertext v0.1.6 | 已等价实现 | `gradle/libs.versions.toml:4` `bettertext = "v0.1.6"` |
| 4 | `a2479770a` | ci: 打 tag 自动构建发布工作流 | 与 RM 冲突 | RM 用自有发布门禁（`.github/workflows/release.yml`：dispatch + `publish_release=true` + 三重门禁），不引入 tag 即发布 |
| 5 | `e4646a772` | feat(export): Markdown 导出写消息时间 | 已等价实现 | `ui/pages/chat/ConversationExport.kt:405` `append("$role · *${...toLocalString()}*:\n\n")` |
| 6 | `b7cf74ddc` | fix(phone-use): 识别被系统停掉的无障碍服务 | 已等价实现 | `phoneuse/PhoneController.kt:88-105`：区分「系统里勾选」与「服务实际连接」，未连接时给出重开指引 |
| 7 | `48a68f873` | fix(model-list): 模型名最多两行 | 已等价实现 | `SettingProviderDetailPage.kt:1413`、`SettingFilesPage.kt:426` 等 `maxLines = 2` |
| 8 | `fbfb9926f` | fix(ai): Google 缺 displayName 回退 modelId | 已等价实现 | `ai/.../google/GoogleProvider.kt:183-185` |
| 9 | `2d93676e4` | feat(safe-mode): 安全模式页导出/导入备份 | 不适用 | RM 的备份/恢复是独立完整实现（`docs/STANDALONE_BACKUP_ONLY.md`），安全模式在 RM 里是启动恢复路径，不复用上游该页 |
| 10 | `2435dbdf4` | chore: bump 3.3.1 | 不适用 | RM 独立版本线（`docs/VERSIONING.md`） |
| 11 | `f37f66b31` | fix(chat): 降图片像素上限 + OOM 提示 | 已等价实现 | `ai/.../FileEncoder.kt:128-129` `MAX_IMAGE_PIXELS = 4_000_000` / `MAX_IMAGE_DIMENSION = 8_000`；`utils/ImageDecodeSizing` + `FileUtils.decodeInlineImage` 的失败契约 |
| 12 | `cc8735431` | feat(asr): 录音保持亮屏 | 已等价实现 | `ui/components/ai/ChatInput.kt:378` `KeepScreenOn()`（语音输入期间） |
| 13 | `7f11a5f15` | feat(chat): 手动压缩上下文改到对话中后台执行 | 已等价实现 | `service/ChatService.kt:1259` `compressConversation`、`:1371` `compressMidTurn`：压缩在回合内走检查点，不阻塞输入 |
| 14 | `eb417de21` | feat(notification): 忽略电池优化入口 | 已等价实现 | `SettingPreferencesNotificationPage.kt:284`、`:290`（Play 版只打开系统列表） |
| 15 | `22b3473db` | feat(mediagen): APIMart 提供商 | 已等价实现 | `mediagen/.../apimart/*` 三文件逐字节相同（仅 `runCatching`→`runCatchingCancellable`） |
| 16 | `e258d9de2` | perf(mediagen): 轮询 15s→5s | 已等价实现 | `mediagen/.../MediaGenerationManager.kt:56,73` `5.seconds` |
| 17 | `1fb091529` | fix(provider): 连接测试用模型重写配置 | 已等价实现 | `ProviderConnectionTester.kt:127,146,182,236` |
| 18 | `b2b4eca6a` | fix(floating): 悬浮球阴影缓存 OOM | 已等价实现 | `ui/floating/ChatFloatingContent.kt:165,183,192-193` |
| 19 | `3aade2e59` | fix(chat): 工具调用中途定期落库 | 已等价实现 | `service/ChatService.kt:106` `TurnCheckpointInterval = 30.seconds`、`:975-977`、`:1125-1129` |
| 20 | `2afc907d2` | feat(chat): 发送后用户消息置顶 | 已等价实现 | RM 有自己的 `ChatScrollAnchor.kt`（含消息窗口换算），`ChatScrollAnchorTest` 9 例 + 仪器用例 |
| 21 | `55a0631fe` | feat(workspace): Shell 可选 description | 已等价实现 | `WorkspaceTools.kt:261-263`、`WorkspaceToolUIs.kt:296,311` |
| 22 | `c08d72003` | refactor(chat): 移除未配置模型快速入门卡 | 与 RM 冲突 | 产品决策保留快速导入入口（`ChatList.kt:633-634`） |
| 23 | `c79cc7ef2` | docs(readme): 移除随想AI 赞助商 | 不适用 | `NO_ADS_POLICY.md`；RM README 无赞助商区块 |
| 24 | `a45e43674` | fix(chat): 发送图片长边上限 8000px | 已等价实现 | `FileEncoder.kt:128-129` + `FileEncoderExifTransformTest` 断言 |
| 25 | `562b9427d` | fix(memory): conversation_search 只搜当前助手 | 已等价实现 | `data/ai/tools/ConversationTools.kt` 与上游逐字节相同 |
| 26 | `463ac23c7` | feat(chat): 按会话持久化草稿 | 已等价实现 | `data/chat/ChatDraftStore.kt`、`ChatDraftSession.kt`、仪器用例；只持久化文本是 RM-018 既有决定 |
| 27 | `87ab713d9` | refactor(chat): 清理 ChatService 复述注释 | **需要移植（未落地）** | `ChatService.kt:217,659,677` 仍有「// 错误状态」等复述注释；纯注释，无功能影响 |
| 28 | `b4d72df22` | chore(agents): 移除 claude-api / gemini-api-dev 技能 | 不适用（不随上游删除） | 这两份是 RM 仓库自己跟踪的 `.agents/skills`，删除不改变代码与行为 |
| 29 | `702ee1c14` | feat(i18n): 泰语翻译 | 已等价实现 | `app/src/main/res/values-th` 存在，`localeFilters` 含 `th`（#450 合入） |
| 30 | `6e709e04a` | feat: Gemini xhigh 推理 | 已等价实现 | `GoogleProvider.kt:934`、`InteractionsAPI.kt:265-275`（本轮修完，含 `InteractionsApiTest`） |
| 31 | `892854d38` | chore: bump 3.3.2 | 不适用 | 同 #10 |
| 32 | `27f123daf` | fix(chat): 长消息置顶只露底部（Peek 偏移） | **需要移植（未落地）** | RM `ChatScrollAnchor.kt:181-192` 仍是 `animateScrollToItem(index)` 偏移 0，缺 `AnchorPeekHeight`/量高/二次校正 |
| 33 | `c3702e28f` | chore: bump 3.3.3 | 不适用 | 同 #10 |
| 34 | `17739023e` | feat(chat): 自动滚动开关改为「发送后滚动方式」 | 与 RM 冲突 | RM 钉住用户消息是唯一行为（`Settings.kt:179` `enableAutoScroll`），不引入可关闭置顶的模式 |
| 35 | `6d2b2ba6e` | docs(readme): 新增赞助商 | 不适用 | 同 #23 |
| 36 | `417545ca0` | docs(readme): 赞助商排序 | 不适用 | 同 #23 |
| 37 | `3bb5cf8de` | docs(readme): 赞助商排序 | 不适用 | 同 #23 |
| 38 | `dfcf07dcb` | feat(chat): 发送后默认跟随回复 | 与 RM 冲突 | 直接与置顶红线相反 |
| 39 | `7f0a05043` | feat(asr): Realtime 停止时提交音频等终稿 | 已等价实现 | `speech/.../OpenAIRealtimeASRController.kt:45-46,57-72,175-181`、`PendingTranscriptionTest` 3 例 |
| 40 | `4a05c4087` | chore: bump 3.3.4 | 不适用 | 同 #10 |
| 41 | `496c6311d` | fix(google): 模型列表缺 supportedGenerationMethods 崩溃 | 已等价实现 | `GoogleProvider.kt:162,165,170-171,177-179`，RM 比上游更严 |

## 2. 各任务的判断

- **RM-053 缺失功能**：41/41 已分类，意外缺失 0；`c08d72003` 是主动拒绝而不是漏同步。可以勾选。
- **RM-055 UI 改进保留定制**：UI 类提交共 4 条（#7 两行、#22 快速入门卡、#34/#38 滚动方式），
  逐条给了「保留/拒绝」与代码位置，没有「看过但没结论」的项。可以勾选。
- **RM-054 Bug 修复**：修复合计 13 条，11 条已在主线（含本轮补的 `6e709e04a`），
  2 条未落地：`87ab713d9`（纯注释，无功能）、`27f123daf`（长消息 Peek，有功能影响）。
  **不勾选**：只要还有一条有功能影响的修复没落地，就不能写成「全部回归」。

## 3. `27f123daf` 为什么没有直接照搬

RM 的滚动链路已经被 RM-002 改造成「窗口坐标 + 全局下标」的两套坐标（`ChatMessageWindowState`
换数组时用 `rebaseHistory` 平移窗口），上游的补丁是在「数组下标就是列表下标」的前提下写的。
直接照搬会在窗口切换那一帧把偏移算到另一条消息上——这正是 [P0 滚动跳转](2026-12-04-p0-scroll-jump.md)
修掉的缺陷类型。要做的是把 Peek 偏移接进 `ChatWindowCoordinates` 之后再补偏移，属于 RM-002 的滚动内核，
本轮不在没有真机滚动验收的情况下改。

## 4. 复跑方式

```bash
git fetch upstream master
MB=$(git merge-base upstream/master origin/master)
git rev-list --count upstream/master ^"$MB"          # 41
git log --reverse --format='%h %s' upstream/master ^"$MB"
git cherry origin/master upstream/master "$MB"        # 36 个 "+" 表示 patch 不完全相同，不等于未落地
```

`git cherry` 的 `-` 只有 5 条（`358e2931b` `e4646a77` `b7cf74dd` `48a68f87` `fbfb9926`），
说明**其余 36 条即使语义已等价，也不是逐字节同 patch**——这正是要逐条核对、而不是数 `+` 号的原因。
