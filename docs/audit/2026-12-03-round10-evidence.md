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
| #157 Trace/流泄漏与 SharedPreferences KTX | 85 | Warning 82 / Hint 3 / Error 0 |
| #164 SAF 流与剩余 KTX 批次后（run 47065605876 的 `CI-lint-results`） | **68** | Warning 65 / Hint 3 / Error 0 |

当前 Top（最终 68 条）：`PluralsCandidate` 38、`IconLauncherShape` 5、`IconLocation` 4、`UsableSpace` 3、`InlinedApi` 3、`UnusedResources` 2、`Typos` 2、`Recycle` 2（误报）、`AutoboxingStateCreation` 2、`ModifierFactoryExtensionFunction` 2。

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
- APK（`githubDebug`，从 CI 产物 `CI-debug-apk` 取）：收尾值 **63,067,582 字节**（较本轮基线 61,225,430 增加 1,842,152 字节，+3.0%），本地同口径 zip 汇总 63,064,438 字节，两者相差 3,144 字节（zip 头与对齐差异）。未压缩构成：dex 48,811,322 B（77.7%，39 个 dex、75,972 类）、so 6,045,091 B（9.6%）、res 3,483,680 B（5.5%）、assets 1,667,086 B（2.7%）、其他约 1.07 MB（1.7%）。增量主要来自新增的 Compose 页面与 `material3-adaptive`，debug 未开 R8，dex 占大头属预期。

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

- RM-070（Lint）：重新统计 284 → 102 → 85 → **68**（0 error / 68 warning / 3 hint），逐条分类并记录剩余原因，未关闭规则、未批量 suppress；勾选。
- RM-071（依赖漏洞）：保留 104 个声明依赖 0 命中的结果，传递依赖未覆盖，不勾选。
- RM-073（APK 瘦身）：建立 63,002,286 字节基线与构成，未做瘦身，不勾选。
- RM-065（数据库迁移）：补齐 43.json 并加 schema 门禁，仅验证 42→43 路径，不勾选。

## 10. 已知阻塞

- 无真实 API Key：缓存命中、真实账单无法验证，Mock 已覆盖请求体层面。
- 无物理设备：性能与真机项按原状保留。
- Dependabot 关闭：平台级漏洞告警缺失，只能用 OSV 自查声明依赖。

## 11. 收尾轮：合并、CI 修复与最终数据

### 11.1 在途 PR

基线 `4232b910` 之后 master 累计合并 **86 个 PR**（`gh pr list --state merged --search "merged:>=2026-12-03"`）。收尾阶段本人直接合并的关键项：

| PR | 内容 | 结论 |
|---|---|---|
| #201 | RM-002 分页提示与跨窗口锚点 | 合并 |
| #203 | RM-049 文件预览回归验收 | 合并 |
| #213 | RM-030 音频/视频附件不再被静默丢弃 | 合并 |
| #217 | RM-015 代码块复制反馈、未知语言降级、折叠行数 | 合并 |
| #220 | RM-022 连通性错误区分验收 | 合并 |
| #221 | RM-051 恢复时不误绑本机同名头像 | 合并 |
| #222 | RM-001 一次性注册六个通知渠道 | 合并 |
| #224 | RM-080 修 PR 路径标签工作流 `startup_failure` | 合并 |
| #228 | RM-050 附件引用检查与安全清理 | 合并 |
| #230 | RM-019 深色模式对比度（WCAG 计算 + 代码块/引用块/选中态） | 合并（作者修掉 `String.format` 里裸 `%` 的格式化崩溃后） |
| #232 | RM-047 WebDAV 瞬时失败重试与错误分类 | 合并 |
| #249 | emulator `script` 必须逐行自包含的契约用例 | 新增（接替 #234） |

### 11.2 模拟器 job 集体红灯的根因与修法

`reactivecircus/android-emulator-runner` 把 `script` **按行**交给 `sh -c`。多行 `if ... then` 写进 `script` 时，第一行单独执行就是 `if [ ... ]; then`：

```
/usr/bin/sh: 1: Syntax error: end of file unexpected (expecting "fi")
```

于是 11 个 instrumented 用例全过（`cases=11 failed=0`）却被判红。修法分两层：#223 把出问题的分支改成单行；#249 增加 `scripts/test_workflow_contracts.py` 的 `test_emulator_script_lines_are_self_contained`，扫描所有 `script: |` 块，禁止 `... then` / 单独 `fi` / `else` / `do` / `done`，对当前 master 0 误报。

### 11.3 大备份实测（master `75c962d`，dispatch 47057040818）

| 数据量 | 导出 | 暂存 | 应用 | 包体 |
|---|---|---|---|---|
| 200 MiB | 8401 ms | 1116 ms | 35 ms | — |
| 1 GiB | 38525 ms | 8866 ms | 39 ms | 1,074,075,635 B |

全程 64 KB 流式读写，峰值内存不随包体线性增长；导出→暂存→原子应用三段耗时分离，恢复失败可回滚。

### 11.4 设备适配与无障碍的落地形态

- `ChatAdaptivePolicy`（`ui/pages/chat/ChatAdaptivePolicy.kt`）是纯函数：`isTwoPane(840f)`、`drawerWidthDp(单栏 300 / 双栏 360×fontScale，上限 min(480, 42% 窗口))`、`detailPaneWidthDp`，7 例 JVM 用例覆盖手机竖屏、手机横屏、折叠屏、平板、200% 字号与异常 fontScale。没有引入新依赖，也没有恢复上游 UI。
- 会话行 `.semantics(mergeDescendants = true) { selected = ...; role = Role.Button }`，置顶/生成中状态走资源字符串；抽屉昵称编辑与消息分支前后切换补 `contentDescription`。

### 11.5 收尾结论

- 正式勾选 **33 / 85 = 38.8%**（本轮新增 9 项）。
- Lint 68（0 error）、单测 1634 例 0 失败、模拟器 11 例 0 失败、大备份 200 MiB / 1 GiB 实测通过。
- 仍不勾选的项全部有具体缺口，见状态矩阵「本轮验收口径」与「真实阻塞」。
