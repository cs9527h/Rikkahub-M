# 上游 2026-12 增量审阅（rb27）

- 上游仓库：`https://github.com/rikkahub/rikkahub.git`
- 区间：`8dd1d582419857d843b854947981d0a1707e77d8..ef18caf8184f95c07b00e236a4f2dc374ec1b007`
- 提交数：17
- 本仓基线：`release/3.0.1`（自 `master@60ff8905b`），同一批次也已提交到 `feat/rm-3.1-full`
- 结论：移植 8 / 不适用 2 / 延后 6 / 保留差异 1

## 逐项结论

| SHA | 标题 | 分类 | 处理 |
|---|---|---|---|
| `836d04014` | fix(prompt): 修复导入大段系统提示词后切后台闪退 | port | 已移植：`AssistantPromptPage` 改 `remember { TextFieldState(...) }`，`ConversationSystemPromptCard` 改 `remember`，不再把整段提示词与撤销历史写进 saved state |
| `92a2ca626` | fix(translate): 翻译提示词的目标语言改用英文语言名 | port | 已移植：抽出 `Locale.translationTargetName()`，传 `getDisplayName(Locale.ENGLISH)`；新增 `TranslationTargetNameTest` |
| `ab5acac8e` | feat(chat): 新增左滑进入对话地图的设置开关 | port | 已移植：`DisplaySetting.swipeToConversationMap`、`ChatList` 手势门控、设置页开关、9 种语言文案 |
| `29d9dd13c` | fix(web): Web 端遵循关闭 LaTeX 渲染设置 | port | 已移植：`markdown.tsx` 按 `enableLatexRendering` 切换 rehype 插件，关闭时行内/块级公式按源码显示；`settings.ts` 补字段 |
| `b46848bed` | feat(mediagen): 阿里云默认模型新增 happywan 视频模型 | port | 已移植；新增 `AliyunDefaultModelsTest` |
| `be3c8ba21` | feat(icon): 为 happywan 模型匹配通义图标 | port | 已移植；`AIIconMatcherTest` 补正例 |
| `82855e960` | feat(provider): 为 MIMO 提供商添加默认余额查询 | port | 已移植；`StandaloneDefaultsTest` 补断言 |
| `360b8ea7e` | chore(ai): 将 Codex 客户端版本升级到 0.174.0 | port | 已移植：`CODEX_CLIENT_VERSION` 0.163.0 → 0.174.0 |
| `ef18caf81` | chore(provider): 移除内置 AiHubMix | not-applicable | 本仓从未内置 AiHubMix |
| `cead9c200` | chore(provider): 移除随想AI网关 | not-applicable | 本仓默认提供商列表无此条目，无需删除 |
| `38da3b042` | feat(provider): 内置 Sean AI | deferred | 新增第三方聚合/中转服务属于产品收录决策，且需图标资产与法务核对；本版不改默认提供商集合 |
| `c900684ca` | feat(provider): 内置钠API | deferred | 同上 |
| `83800635a` | feat(provider): 新增小力孩文游AI | deferred | 同上；附带 97KB 图标资产，需评估包体 |
| `619fe7c75` | fix(build): 库模块 compileSdk 升到 37.2 | deferred | 本仓 `composeBom = 2026.09.00`，未触发 Compose 1.13 的 37.1 门槛；app 模块已是 37.2，等依赖整体升级时一并处理库模块 |
| `556a687fa` | chore(deps): 升级依赖版本 | deferred | 20 项依赖整体升级，需独立跑 ABI/行为验证与全量仪器化，不能混在维护版里 |
| `6e59d1837` | feat(chat): 思考链新增文本样式 | deferred | 516 行 UI 改造，涉及本仓已自研的 `ChainOfThought`/`ChatMessageReasoning`/`ChatMessageTools`，需独立移植并做截图对比验收 |
| `da47c6296` | feat(chat): 消息默认不显示模型图标和名称 | retained-difference | 本仓保留自有默认（默认显示模型图标与名称），不改已有用户的显示习惯 |

## 说明

- 本次只移植「单文件或小组件、行为可回归、不改变产品边界」的修复与小特性；任何涉及默认值、依赖大版本、UI 重构的上游改动都留在待办，不混进维护版。
- `556a687fa` 与 `6e59d1837` 是下一轮的重点：前者决定 `619fe7c75` 是否必须跟进，后者需要独立分支与视觉证据。
- 已拒绝的上游项（滚动策略、赞助商 README 等）不再重复评估。
