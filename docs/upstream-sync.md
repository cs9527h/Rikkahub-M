# 上游同步台账与操作顺序

## 本次基线

- 本地发布基线：`717d8ccf`（1.1.6发布证据）。
- 上游：`rikkahub/rikkahub`，本次核对到`c08d720036857445038249220a9168009e3160a0`，2026-11-27。
- 共同祖先：`ce0e3607a8dc8a450abe5309e12d30f727a6c54a`。
- 当时Git祖先差异为上游22、本地510；510是本地定制历史，不是“漏同步510个上游提交”。某些补丁已被本地手工移植，单凭祖先计数也不代表功能缺失。
- 试合并发现17个冲突文件（8个资源文件），试验工作树已清理；本轮采用语义移植，不整仓覆盖。

## 22项取舍

| 上游提交 | 项目 | 本轮处理 |
|---|---|---|
| `c08d7200` | 移除未配模型提示卡 | 保留本地快速导入产品行为 |
| `55a0631f` | Shell可选description及步骤标题 | 本轮移植，等待审批仍显示实际命令；之前关键词命中不是已有功能证据 |
| `2afc907d` | 发送回合顶部锚点 | 适配本地键盘、拖动、重新生成和返回底部 |
| `3aade2e5` | 工具步骤30秒检查点 | 移植，保留会话flush与取消保护 |
| `b2b4eca6` | 悬浮球阴影缓存OOM | 移植不经缓存的绘制 |
| `1fb09152` | 模型重写提供商连接测试 | 移植 |
| `e258d9de` | 媒体轮询5秒 | 移植 |
| `22b3473d` | APIMart图像/视频 | 移植并保留本地能力/模型规则 |
| `eb417de2` | 电池优化入口 | 移植，权限仅Github渠道 |
| `7f11a5f1` | 压缩会话后台执行 | 适配本地任务槽/分支与元数据保护 |
| `cc873543` | 录音保持亮屏 | 移植，复用同一个可释放的常亮组件 |
| `f37f66b3` | 4MP图片预算与OOM提示 | 移植，保留EXIF处理与编码缓存键 |
| `2435dbdf` | 上游版本3.3.1 | 保留本地独立版本 |
| `2d93676e` | 安全模式导入导出 | 本地已有实现，保留更完整本地备份逻辑 |
| `fbfb9926` | Google模型显示名回退 | 本地已有，保留空白名处理 |
| `48a68f87` | 模型名两行 | 本地已有 |
| `b7cf74dd` | 无障碍被停提示重开 | 本地已有生命周期重检和回归 |
| `e4646a77` | Markdown消息时间 | 本地已有 |
| `a2479770` | tag发布工作流 | 保留本地完整签名/升级/发布门禁 |
| `358e2931` | bettertext 0.1.6 | 本地已更新 |
| `1ed0a77c` | 商汤/NVIDIA图标 | 本地已有 |
| `a9e9e53a` | 移除issue自动关闭 | 保留本地仓库维护取舍 |

## 后续同步流程

1. 手动拉取上游并固定SHA；先列出相对本台账新增提交，不以提交标题或关键词替代代码对比。
2. 按修复、功能、依赖、发布策略分组；先查本地等价补丁和测试，再决定移植或保留差异。
3. 在独立工作树试合并，记录冲突；生产数据/备份/并发代码采用本地不变量而不是机械取上游版本。
4. 按不重叠文件范围分工；先冻结写入再统一格式、编译和测试，逐项保留可复现失败及修正记录。
5. 验证同值数据库失效、后台任务取消、头像/备份引用、分支与网页同步、UI滚动；新增功能补回归而非只改实现。
6. 更新本台账、实际结果和剩余实测边界；用户要求发布时再处理版本、提交、签名构建与产物核验。

## 月度审查机制实施检查点

- 检查点1：已落盘独立计划/应用脚本。仅固定URL取上游、仅新建月度分支；已审基线保持人工推进。后续补齐workflow、machine state及真实临时Git回归，再记录运行结果。本节更新不改变上方22项已审取舍。
- 检查点2：已补月度Actions与独立state：每月1日UTC01:00（中国09:00），支持手动触发；任务仅checkout默认分支，输出外部artifact并新建隔离审查分支/草稿PR。正在补真实临时Git测试，尚未声明远端CI已验证。
- 检查点3：18项真实临时Git回归首跑17项通过、1项fixture失败：orphan分支继承暂存索引，测试的`git rm`需显式清空该临时索引；生产计划/应用代码未失败。正在修复fixture并重跑，保留该失败证据。
- 检查点4：fixture已修复；21项真实临时Git回归全部通过（6.498秒）。新增真实merge、伪装源码的binary、非法UTF-8路径及PR权限拒绝完整CLI/artifact回归；工作区`git diff --check`通过。本地未运行Gradle、未改项目Git历史。
- 检查点5：最终22项真实临时Git回归通过（7.167秒，exit 0），补正常PR返回URL记录和同月重跑不覆盖验证；已有PyYAML解析并校验cron/手动入口/最小权限/always artifacts/state基线通过（exit 0）。未安装actionlint，未实际触发远端Actions；部署权限验证明确交Lead统一提交后完成。
- 本机制不自动合并、不自动发布；定时执行和PR创建须以仓库Actions权限及实际运行结果为准。

## 每月自动审查的使用与失败处理

- 入口：[月度工作流](<../.github/workflows/upstream-review.yml>)；每月1日UTC01:00（中国09:00）及`workflow_dispatch`，只从仓库默认分支执行。并发任务串行，不取消正在进行的审查。
- [机器状态](<upstream-sync-state.json>)中的`reviewed_upstream`固定为本轮已审SHA；脚本的计划、clean-pick或PR合并均**不自动推进已审基线**。处理完所有manual/conflict/blocked项后，由人工另行更新基线并说明保留差异，避免跳过尚未评估的功能。
- 上游URL在[独立脚本](<../scripts/upstream_review.py>)内固定为`https://github.com/rikkahub/rikkahub.git`，每次fetch后固定`FETCH_HEAD`完整SHA。历史被重写、不含已审基线时停止，不猜测新共同祖先。
- 只新建`sync/upstream-YYYY-MM`。本地或远端同名分支已存在时停止并上传错误；推送还带“远端原OID必须为空”的原子lease，既不追加也不覆盖已有月分支。重跑时先检查已有PR，不自动删除/重置分支；需要重新审查时由维护者明确处理，或等下一月。
- 自动候选必须为非breaking Conventional Commit `fix:`/`fix(scope):`，且仅触及白名单模块源码文本。feature、merge/root、binary、symlink/gitlink/可执行位、异常路径、CI/构建/依赖/版本/发布、脚本，以及本地数据/会话服务/workspace不变量均转manual；跟随较早manual项修改同一路径的fix也转manual。
- clean-pick仅表示补丁可干净应用，**不表示已验证语义或编译通过**。bot不执行上游任何构建/测试/脚本，不自动批准/合并/发布。上游标题、路径、正文全部通过argv和转义报告处理，不插入shell命令。
- 每次应用前确认分支和干净工作树；冲突立即`cherry-pick --abort`并停止后续候选，后续项记blocked。保留先前成功项和错误证据，生成需人工处理的草稿PR；该次任务仍以非零exit失败。abort失败时保留现场并停止，不强制reset。
- 新分支会记录[最新审查台账](<audit/upstream-review.md>)和state中的`last_review`，每项包含完整SHA、分类、应用状态、理由、变更路径；应用项另记本地SHA，冲突另有有界git证据。master不被脚本直接修改。
- 输出`review.md`、`review.json`、`status.json`在runner临时目录，并通过always步骤上传90天artifact与job summary；实际PR URL只在`gh pr create`成功并返回合法URL后记录。创建PR权限被禁时任务明确失败，分支可能已推送，此时可手动开PR或处理权限后再检查已有分支，不伪称成功。
- job只有`contents: write`与`pull-requests: write`；仓库另需允许Actions创建PR。使用GITHUB_TOKEN创建的分支/PR通常不再触发其它Actions：维护者必须显式运行已有完整测试/升级/发布门禁，不能把缺少自动检查当通过。

### 本地验证（不联网、不跑Gradle）

```bash
python3 -B -m unittest discover -s scripts -p test_upstream_review.py -v
```

脚本默认只计划；需要在**干净的独立克隆**中才可使用`--apply`。本地plan也会fetch固定上游；`--output-dir`必须在仓库外。`--publish`额外要求`--apply`、有效`GITHUB_REPOSITORY`与Git/gh推送凭据。

### 尚待上线验证

1. Lead统一提交/推送本次文件后，实际`workflow_dispatch`，保存Actions运行URL、artifact与PR URL（若有新增提交）。
2. 同基线无增量时应成功且不建分支/PR；这只能证明取数和无变化路径，PR创建权限仍需后续有增量的真实运行证明。
3. 仓库Actions开关、分支保护和bot凭据属于真实GitHub环境；本地临时仓库回归未验证这些远端条件，本节不声称月度机制已在远端运行成功。

## 2026-12-03 手动复核：`17739023` → `496c6311`

上游 HEAD 取 `496c6311d395fefb21458535071ced6bbb694d2e`，RM 基线取 `b0303745e4bb72bb16c523665f1497a4a3621595`，新增提交 7 条全部评估：

- `496c6311` Google 模型列表缺 `supportedGenerationMethods` 的 NPE：RM `GoogleProvider.kt:166-183` 已是安全读取并且单个畸形条目只跳过自身，不合入。
- `7f0a0504` Realtime 听写停止提交音频并等最终转写：RM `OpenAIRealtimeASRController.kt` 已有同等实现（`FINAL_TRANSCRIPT_TIMEOUT_MS`、`PendingTranscription`、`input_audio_buffer.commit`），不合入。
- `dfcf07dc` 发送后滚动方式默认改为跟随回复：与 RM `ChatScrollAnchor` 的钉住用户消息产品行为冲突，拒绝。
- `3bb5cf8d` `417545ca` `6d2b2ba6` 赞助商文档与 `4a05c408` 上游版本号：按 `NO_ADS_POLICY.md` 与独立版本号拒绝。

完整文件差异实测 1193 个文件、+124,313 / −15,024 行，目录明细与逐条理由见 [2026-12-04 上游复核](audit/2026-12-04-upstream-496c6311.md)。本轮没有候选需要 cherry-pick，`reviewed_upstream` 不自动前移，等人工确认后再改机器状态。

## 2026-12-03 RM-053~059 四域复核：`17739023` → `496c6311`

上游 HEAD 仍是 `496c6311d395fefb21458535071ced6bbb694d2e`（`compare/17739023...master` 实测 `total_commits=7`，无越界新提交）；RM 基线 `48e729f3957468e6ab8612a363da601b77fd88d2`。本轮不再只看标题，而是把 `workspace/`、`mediagen/`、`app/.../phoneuse/`、`app/.../data/ai/mcp/` 四个域与上游 `--depth 1` 克隆逐文件对比。

逐提交结论：移植 0 ／ 已有等价 2（`496c6311` Google 模型列表空数组、`7f0a0504` Realtime 最终转写）／ 不适用 1（`4a05c408` 上游版本号）／ 拒绝 4（`dfcf07dc` 滚动默认与 `ChatScrollAnchor` 钉住行为冲突；`3bb5cf8d` `417545ca` `6d2b2ba6` 赞助商文档违反 `NO_ADS_POLICY.md`）。

四个域的差异文件数：`workspace/` 5（RM 独有 `FileTreeDelete.kt`，软链不跟随删除）、`mediagen/` 6（RM 改用 `runCatchingCancellable`，取消不再变成失败 Result）、`phoneuse/` 0（逐字节一致）、`data/ai/mcp/` 5（RM 独有 `McpStatusStore.kt`、`McpClientCleanup.kt`）。上游独有的 UI 只有 `McpPickerButton`，RM 的 MCP 选择在输入框「+」面板里，属于聊天页产品分叉，不移植。

本轮实际代码改动 1 处，属于 RM 自己的边界修复（上游同缺陷，不是移植）：`WorkspaceFileSystem.glob()` 现在和 `grep()` 同口径过滤越界软链，不再把指向工作区外的文件/目录当成正常结果返回；用例 `WorkspaceFileSystemBoundaryTest.globOnlyReturnsPathsThatResolveInsideTheWorkspaceRoot`。详情与证据见 [2026-12-03 四域复核](audit/2026-12-03-rm053-059-upstream-domains.md)。

`reviewed_upstream` 仍为 `c08d7200`，本轮不自动前移；`last_review` 的 `base_head` 已更新到 `48e729f`。本机无 JDK/Android SDK，编译与用例结论以 PR 的 Actions 运行为准，台账不写未实测的验收结论。

## 2026-12-04 RM-053~055 全量复核：`eb417de21` → `496c6311`（27 条）

前几轮只覆盖 `17739023..496c6311` 的 7 条；本轮从分叉基点 `eb417de21175a55d9b6096d9c1d8bef1465c81df` 起把 **27 条全部**逐条 `git log`/`git show`，再对每个改动文件用 `git rev-parse <sha>:<path>` 与 RM `origin/master` 同路径比对（三态 SAME/DIFF/ABSENT）后人工读语义。RM 基线 `d632fe29cc3ed067c585845f8f4bbb896eafe3a4`（PR 已 rebase 到 `23d2604e5`，master 期间前进的 7 条未触及本 PR 文件）。

分类结果：**需要移植 4 ／ 已等价 12 ／ 不适用 8 ／ 冲突 3**，逐条证据（上游行号 + RM `file:line`）在 [全量差异矩阵](audit/2026-12-04-rm053-055-upstream-full-matrix.md)，机器状态见 `upstream-sync-state.json` 的 `full_range_review`。

- 本轮实际落地 2 条：`6e709e04a`（Interactions API 的 XHIGH/MAX 仍被压成 `high`，与同模块 `GoogleProvider` 不同口径）、`702ee1c14`（泰语，按 RM 自有 key 集生成 1777/30/5/15 条，并在 `app/build.gradle.kts` 的 `localeFilters` 加 `th`，否则新语言会被裁掉）。
- 2 条判定「需要移植」但落在并行执行者目录，只给补丁点不在本分支改：`87ab713d9`（`service/ChatService.kt:217/659/677` 的复述注释，纯整理）、`27f123daf`（IME 门闩已等价，缺长消息 Peek/偏移/二次校正，文件在 `ui/pages/chat/`）。
- 3 条冲突按产品红线拒绝：`c08d72003`（保留快速导入卡片）、`17739023e` 与 `dfcf07dcb`（不引入可关闭置顶的滚动模式，且不接受「默认跟随回复」）。
- 8 条不适用：4 个上游版本号 + 3 个赞助商文档（`NO_ADS_POLICY.md`、独立版本线）+ `b4d72df22`（删上游自己的 `.agents/skills` 文档；RM 侧同目录 96 个文件是 RM 自己跟踪的内容，不在同步范围，本轮曾照搬删除后已全量恢复）。
- `463ac23c7` 判为已等价（RM 自有 `data/chat/ChatDraftStore`），但 RM 有意只持久化文本、不恢复附件与编辑态，理由写在 `ChatDraftStore.kt:6-11`；这是 RM-018 的既有决定，不计为缺失。

`reviewed_upstream` 仍停在 `c08d7200`，本轮不自动前移：27 条结论需要人工确认，其中 2 条待他人模块配合。
