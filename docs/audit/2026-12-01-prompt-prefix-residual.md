# 请求前缀残余变化源审计（2026-12-01）

范围：`master` `4f46c95a` 之后的记忆召回与聊天请求前缀
结论级别：**代码 + 模拟器抓包已通过；真实 API 未对照；真机未验收**

本文件只回答一件事：一轮请求里，还有哪些地方会改到「已经发出去过的前缀」。按影响分三类，逐条给源码位置、是否随轮次变化、当前处置。

## A. 已经不随轮次变化（本轮抓包用例覆盖）

| 位置 | 来源 | 结论 |
|---|---|---|
| 系统消息正文 | `assistant.systemPrompt` 或会话 `customSystemPrompt` | 会话固定；切换助手或改人设才会变，属于用户主动变更 |
| 工具说明 | `Tool.systemPrompt(model, messages)` 按工具顺序拼接 | 工具集由助手/模型/工作区决定；同一轮内多步调用共用同一份 `tools` |
| 记忆工具规则 | `MemoryPrompts.buildMemoryToolRules()` | 纯常量，放在系统消息；召回数据不再进系统消息 |
| 历史消息 | `limitContext(...).withContinuationHint()` | 消息文本取自已发送内容，追加召回不回写历史 |
| 本轮召回 | `withRecallInjection` 追加到最新用户消息 parts 末尾 | 分叉点在本轮最新用户消息内部，之前的全部内容逐字相同 |
| 时间提醒 | `TimeReminderTransformer` 用每条消息自身 `createdAt` | 历史消息时间不变，注入位置稳定 |
| 截断点 | `limitMessageCount` 阶梯式（滞回）截断 | 截断点只在越过上限时前进一大步，之后连续多轮不动 |

模拟器抓包用例 `PromptPrefixRequestTest` 直接比较假 Provider 收到的 `messages`：三轮连续、重新生成、分支、关闭记忆、记忆库后台变化五种场景下，系统消息与已发送历史逐字一致。

## B. 仍可能导致前缀变化（按风险排序）

1. **动态占位符进系统提示词** — `PlaceholderTransformer` 每次请求重新解析 `{{cur_date}}`、`{{battery_level}}`、`{{locale}}`、`{{timezone}}`、`{{device_info}}`。
   - 人设或工具说明里写了 `{{cur_date}}` → 跨天失效；写了 `{{battery_level}}` → 每次请求都可能变，整段系统前缀失效。
   - 当前处置：只在 `PromptPrefixAudit` 里体现为「index 0 差异」；未改语义，因为把电池/日期冻结会改变用户可见行为。需要在设置页提示或在人设模板里避免使用。
2. **工作区提示** — `WorkspaceReminderTransformer` 每次请求读取 `AGENTS.md` 并拼接 shell/发行版信息。
   - 本地工作区：`AGENTS.md` 改动、`~/.agents` 新增文件都会改系统消息；远程工作区：shell/发行版有缓存，但连不上时会注入「不可达」说明，恢复后又变回来。
   - 当前处置：记录为已知源；工作区用户的前缀稳定性取决于工作区文件是否被改动。
3. **技能列表** — `SkillsTools` 的 `systemPrompt` 列出当前启用技能及描述。
   - 技能启停、第三方技能更新描述会改系统前缀。属于用户主动变更，量级小。
4. **提示词注入 / 世界书** — `PromptInjectionTransformer` 按消息内容匹配触发。
   - 历史已冻结时结果稳定；但注入位置若落在「最新用户消息之前」，本轮新增的触发会让分叉点前移一段。属于功能语义，不能消除。
5. **上下文压缩** — 压缩后把检查点放到历史开头，前缀整体更换一次。
   - 一次性代价，压缩请求本身已复用同一份系统提示词与工具定义，见 `generateCompressionSummary`。
6. **会话级快照（未实现）** — 当前是「每轮实时召回 + 动态内容后置」。
   - 若引入快照，必须同时实现「删除/隐私变更失效」和「显式刷新」，否则会把已删除的记忆继续发给模型。本轮不实现。

## C. 未逐一确认的 Provider 侧行为

- `ai` 模块各 Provider 在拿到 `StepRequest` 之后是否重排/合并消息（如把多条 system 合成一条、给 Anthropic 单独抽 `system` 字段）。本轮只确认了 `StepRequest` 边界，Provider 内部未逐行核对。
- Prompt cache 的计费口径（`prompt_tokens` 是否含 cache write）按 Provider 不同，统计页的「未命中」是推算值，不是账单值。

## D. 下一步

1. 真实 API 20K/40K/50K 对照：同一会话连续两轮，记录 `prompt`、`cached`、`cache write`、耗时与费用；没有数据前不写命中率。
2. 删除记忆、关闭记忆、隐私设置变更后的真实数据库 + UI 端到端验证。
3. 真机验证悬浮球双击与拖动手势、删除消息二次确认移除后的误删风险。
4. 若要处理 B1，需要先决定「动态占位符是否允许出现在系统提示词」，再做 UI 提示或冻结策略。
