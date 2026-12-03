# 2026-12-03 第十轮：CI、API 兼容与工程质量的实测记录

基线：`4232b910e` → 本轮合并后 `master` 见文末。所有数字来自 GitHub Actions 产物或本地脚本输出，没有估算。

## 1. 在途 PR 收尾

| PR | 内容 | 最终 CI | 结果 |
| --- | --- | --- | --- |
| #100 | Provider 最终请求体覆盖矩阵（14 条） | run 47026388742：Build 12m25s / Instrumented 7m14s | 合并 `2ac705b205` |
| #106 | Lint 清理（12 个无用资源 + 2 处拼写 + 1 处硬编码路径标注） | run 47032540788：Build 12m29s / Instrumented 8m54s | 合并 `6d4e56ddc6` |

#100 期间有一次 instrumented 失败并非代码问题：#102 把数据库版本提到 43 但没提交 `43.json`，任何 PR 的模拟器用例都会报 `FileNotFoundException`。修复见第 5 节。

## 2. CI 第二阶段：专项入口实测

`ci-fast.yml` 五次真实 dispatch（同一提交、同一 runner 类型）：

| 专项 | 整轮耗时 | 其中测试步骤 | 说明 |
| --- | --- | --- | --- |
| provider | 3m42s | 170s | `--tests me.rerere.ai.provider.*`，14 条请求体用例 |
| ai | 4m08s | 180s | `:ai:testDebugUnitTest` 全模块 |
| app | 4m18s | 194s | `:app:testGithubDebugUnitTest` |
| telemetry | 1m39s | 56s | 模块小，主要开销是 setup |
| lint-unit | **10m+** | — | 只跑 `:app:lintGithubDebug`，没有前置编译产物可复用，反而比完整 job 还慢 |

冷/热缓存对照（provider 专项）：冷缓存 3m42s，热缓存 3m36s，只差 6 秒。原因很直接——3 分多钟里约 2 分钟是配置与编译 `:ai` 模块，缓存命中省不掉这部分。

结论：`lint-unit` 不是快速路径，它的用途是单独复现 lint 失败，不应作为日常反馈手段；日常反馈用 provider / ai / app 三个目标。

## 3. 全量 CI 的阶段数据

| 阶段 | 结构 | 整轮耗时 |
| --- | --- | --- |
| 改前（第九轮前） | 单 job 串行（含 lint、模拟器） | push 11.8m / PR 15.2m |
| 第九轮第一版 | 三个并行 job | PR 13m17s（lint job 自己重新编译，成了瓶颈） |
| 第九轮最终版 | 编译/单测/Lint 同 job + 模拟器并行 | PR 12m25s（run 47017586326） |
| 稳定后实测 | 同上 | PR 10m56s（run 47020621872）、12m25s~15m42s 波动（冷缓存） |

剩余主要耗时（run 47017586326，总 12m25s）：单元测试 235s、Lint 363s、装配 APK+benchmark 104s、setup 约 30s。Lint 与单测各占约三分之一，已经是编译器本身的时间，靠缓存很难再压。

## 4. Provider 覆盖矩阵（#100 后共 14 条，全部 PASS）

| 维度 | 用例 | 协议 |
| --- | --- | --- |
| 最终请求体 | openai chat completions request carries the final serialized body | Chat Completions |
| 字节稳定 | the same conversation serializes to the same bytes twice | Chat Completions |
| 记忆前缀 | memory appended to the last user message leaves the earlier prefix untouched | Chat Completions |
| 工具顺序 | tools keep their declared order in the request body | Chat Completions |
| 系统提示稳定 | system prompt bytes do not change when the new turn differs | Chat Completions |
| 记忆删除恢复 | removing memory restores the exact body it would send without memory | Chat Completions |
| 记忆更新 | updating memory keeps the prefix and only rewrites the memory block | Chat Completions |
| 分支确定性 | regenerated branch is deterministic and leaves the earlier prefix alone | Chat Completions |
| 参数 Schema | tool parameter schema keeps its structure and required list | Chat Completions |
| 大上下文 | twenty forty fifty kilobyte histories keep every message and order | Chat Completions |
| Responses | openai responses protocol sends its own body shape（`input` 而非 `messages`） | Responses |
| Claude | claude request keeps the system prompt out of the messages array | Claude |
| Gemini | google protocol targets generateContent and keeps contents | Gemini |
| 历史保序 | large histories keep every message in order | Chat Completions |

Gemini 思考等级另有 `GoogleThinkingConfigTest` 3 条（#101）：3/4 代按 `thinkingLevel` 且 XHIGH/MAX 原样传 `xhigh`，2.5 代按 `thinkingBudget`，3/4 代绝不发 budget。

**未覆盖（没有真实 API Key，也不该假装覆盖）**：真实缓存命中率、真实账单金额、Claude 的缓存写入字段、Gemini 各代模型对 level 的线上接受度。

## 5. 数据库迁移与门禁

真实故障：`AppDatabase.version = 43`，`app/schemas/.../` 只到 42.json。

- 43.json 取自 master 真实构建产物（run 47019815064 的 `CI-lint-results` → `app/schemas/**`），校验 `version=43`、22 个实体、`reasoning_tokens INTEGER NOT NULL DEFAULT 0`，见 `fa620db07`（#105）。
- 新门禁 `scripts/ci/check_db_schemas.py`：读 `AppDatabase.kt` 的版本号，要求 1..N 的 schema 连续、无超版本文件、文件内部 version 与文件名一致；缺文件时给出文件名并提示用真实构建补齐。
- 正反验证：当前树通过（43 个 schema）；把 43.json 临时移走后返回 1 并打印 `缺少 schema：43.json`；`scripts/test_check_db_schemas.py` 固化两个方向。

## 6. Lint 治理前后

| 阶段 | 总数 | 构成 |
| --- | --- | --- |
| 本轮重新统计（master 4232b910 前） | 284 | Warning 281 / Hint 3 / Error 0 |
| #104 排印批次后 | ~120 | — |
| #106 资源与拼写批次后（run 47032540788 的 lint XML） | **102** | Warning 99 / Hint 3 / Error 0 |

当前 Top：`PluralsCandidate` 37、`UseKtx` 17、`TypographyDashes` 10、`IconLauncherShape` 5、`IconLocation` 4、`InlinedApi` 3、`AutoboxingStateCreation` 3、`UsableSpace` 3、`EmptySuperCall` 2、`ModifierFactoryExtensionFunction` 2、`UnclosedTrace` 2、`Typos` 2。

剩余原因分类：

- **中文排版误报**：TypographyDashes（10）在中文语境下多为误报，逐条改会动文案，按用户要求不擅自改。
- **复数规则**：PluralsCandidate 37 需要逐语言判断是否真的需要 plurals 资源，属产品文案决策。
- **图标位置**：IconLauncherShape 5 / IconLocation 4 涉及 RM 品牌图标资源，保留现状。
- **可用 API 建议**：UseKtx 17、UsableSpace 3、AutoboxingStateCreation 3 属推荐性改写，需逐处回归，排在后续批次。
- **无法判断 / 需运行期证据**：InlinedApi 3、EmptySuperCall 2、UnclosedTrace 2。

未关闭任何 Lint 规则，未批量 suppress。

## 7. 依赖漏洞与 APK 体积

- OSV 扫描：`libs.versions.toml` 解析出 **104 个声明依赖**，逐版本查询 OSV → **0 条命中**，0 个无法检查；`.github/workflows/*.yml` 里的 **9 个 action 引用**（按 `uses: owner/repo@ref`）查 OSV 的 GitHub Actions 生态 → **0 条命中**。脚本 `scripts/ci/dependency_audit.py`：单包超时退避重试 3 次，仍失败则明确列为「未检查」，不会被当成 0。
- 这**不代表全仓绝对安全**：只覆盖声明依赖，传递依赖与 GitHub Actions 版本尚未纳入；Dependabot 在本仓库被关闭（API 403），没有平台侧告警可对照。
- APK（`githubDebug`，从 CI 产物 `CI-debug-apk` 取）：**63,002,286 字节**（约 60.1 MiB）。压缩后构成：dex 48.76 MB（77.7%，39 个 dex）、so 6.05 MB（9.6%）、res 5.24 MB（8.3%）、assets 1.67 MB（2.7%）、其他 1.07 MB（1.7%）。debug 未开 R8，dex 占大头属预期；本轮不做瘦身，只建立基线。

## 8. 上游逐提交评估（本轮核对部分）

| 上游 SHA | 实际功能 | RM 当前实现 | 结论 |
| --- | --- | --- | --- |
| `6e709e04a` | Gemini 支持 xhigh 推理 | 原先 XHIGH/MAX 都写成 `thinkingLevel=high`；#101 改为按代际映射，XHIGH/MAX → `xhigh` | 已合入 `12534d776` |
| `b2b4eca6a` | 悬浮球阴影缓存无限增长导致 OOM | `ui/components/ui/FloatingWindow.kt` 无阴影位图缓存路径 | 不适用（本项目无该缓存） |
| `3aade2e59` | 长时间工具调用中途落库 | `ChatService` 工具执行前后与消息更新处已有 `session.flush()`（509/671/805/869 等） | 已存在等效实现 |
| `1fb091529` | 连接测试使用模型的提供商重写配置 | `ProviderConnectionTester.kt` 已 `findProvider` 取重写后的 provider 再测 | 已存在等效实现 |
| `27f123daf` | 发送后用户消息置顶 | `ChatScrollAnchor.kt` 的 `pinned` + `awaitingUserMessage` | 已存在（#78 记录） |
| `a45e43674` | 图片长边 8000px | `FileEncoder.kt:123 MAX_IMAGE_DIMENSION = 8_000` | 已存在（#80 合入） |
| `463ac23c7` | 按会话持久化草稿 | `ChatDraftSession` 等（#90） | 已存在 |

尚未逐条评估：`7f0a05043`（ASR Realtime）、`dfcf07dcb`/`17739023e`（滚动方式设置，属产品行为）、`b4d72df22`（移除技能）等。

## 9. 验收变化

- RM-070（Lint）：重新统计 284 → 102，按类型分类并记录剩余原因，未关闭规则；勾选。
- RM-071（依赖漏洞）：保留 104 个声明依赖 0 命中的结果，传递依赖未覆盖，不勾选。
- RM-073（APK 瘦身）：建立 63,002,286 字节基线与构成，未做瘦身，不勾选。
- RM-065（数据库迁移）：补齐 43.json 并加 schema 门禁，仅验证 42→43 路径，不勾选。

## 10. 已知阻塞

- 无真实 API Key：缓存命中、真实账单无法验证，Mock 已覆盖请求体层面。
- 无物理设备：性能与真机项按原状保留。
- Dependabot 关闭：平台级漏洞告警缺失，只能用 OSV 自查声明依赖。

## 11. 第十轮收尾（并行合并后）

基线 `4232b910e` 到本轮最终 master，共合并 68 个 PR（含在途收尾与并行开发），正式勾选 16 → **32 / 85 = 37.6%**。

### 11.1 Lint

| 阶段 | 结果 |
| --- | --- |
| 本轮起点 | 0 error / 281 warning / 3 hint |
| #104 排印 | 约 120 warning |
| #106 资源与拼写 | 0 / 102 / 3 |
| #157 UnclosedTrace、Recycle、StaticFieldLeak、UseKtx | 0 / 85 / 3 |
| #164 SAF 流与剩余 KTX | **0 / 68 / 3**（run 47065605876 产物） |

#157 之后的剩余构成为 `PluralsCandidate` 38、`IconLauncherShape` 5、`IconLocation` 4、`UsableSpace` 3、`InlinedApi` 3、`Recycle` 2、其余 13。中文排印、复数、品牌图标与运行期 API 建议均未机械修改，也未关闭规则。`TypographyDashes` 的 10 条已在 #148 改为 en dash；`UseKtx` 17 条已在 #157/#164 清零。剩余 2 条 `Recycle` 是 suspend 导出流的静态误报：代码已在 `finally` 直接 `close()`，lint 仍要求 `.use`，保留为已知误报。

### 11.2 APK

`CI-debug-apk` 实测 **63,064,438 字节**：

| 组成 | 压缩后 | 占比 |
| --- | --- | --- |
| dex（39 个） | 46.55 MB | 74.1% |
| 原生库（x86_64 + arm64-v8a，各 13 个） | 5.76 MB | 9.2% |
| res（952 个） | 3.32 MB | 5.3% |
| assets（65 个） | 1.59 MB | 2.5% |
| 其他 | 2.67 MB | 4.2% |
| META-INF | 0.04 MB | 0.1% |

debug 未开 R8，dex 占比高属预期；#149 已把 debug/release 同口径测量接入 CI，本轮只建立基线，不做删除功能式瘦身。

### 11.3 大文件备份

master `75c962d` 手动 dispatch run [47057040818](https://github.com/cs9527h/Rikkahub-M/actions/runs/47057040818)：

| 夹具 | ZIP | 导出 | 流式暂存 | 应用 |
| --- | --- | --- | --- | --- |
| 200 MiB | 209,785,454 B | 8,401 ms | 1,116 ms | 35 ms |
| 1024 MiB | 1,074,075,635 B | 38,525 ms | 8,866 ms | 39 ms |

全程 64KB 缓冲，未整包进内存；产物为 `RM-042-200-MiB` 与 `RM-042-1-GiB`。

### 11.4 本轮新增勾选

RM-008、RM-012、RM-016、RM-022、RM-024、RM-029、RM-034、RM-035、RM-036、RM-037、RM-041、RM-042、RM-050、RM-051、RM-065、RM-070 共 16 项。其中 RM-070 在 #127 勾选，本轮继续把 102 条降到最终值。逐项证据见状态矩阵的「第十轮收尾」表。

### 11.5 仍未勾选的主项

RM-011/013/014/018/019/020/021 属 UI 与真机；RM-025 估算标注未合并；RM-028 故障切换未开发；RM-038/039 记忆检索与项目隔离仍缺；RM-047/048/049 迁移与预览只完成部分路径；RM-071 传递依赖未覆盖；RM-072 需要按修复清单逐项核自动化。
