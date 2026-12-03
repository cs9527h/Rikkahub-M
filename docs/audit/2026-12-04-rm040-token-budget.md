# RM-040 召回注入的 Token 预算：中文超预算修复（2026-12-04）

## 问题

`buildRecallInjection` 目前把 `memoryRecallTokenBudget` 折算成 `2 * budget` 个字符，
再把「字符数」当成预算的唯一口径。这个近似对英文接近（4 字符 ≈ 1 Token，2 字符已经偏保守），
对中文/日文/韩文是低估：同一段中文按项目自己的 `estimateTokenCount` 接近 1 字 1 Token，
`2 * budget` 个字符最多可以到配置预算的两倍。

设置里写「召回预算 500 Token」时，中文召回实际可能注入约 1000 Token，违反
RM-040 的验收条件「注入不超过配置」。

## 改动

- 保留 #239 的字符上限（`2 * tokenBudget`）与候选准入语义：转义后字符数放不下的高排名条目
  仍然整条跳过，不占用后续条目的机会；英文注入量不变。
- 在 `fitRecallDataPrompt` 上叠加 **Token 上限**：用 `me.rerere.ai.ui.estimateTokenCount`
  （与消息用量估算同一口径）对最终转义后的 JSON（说明、`\u003c` 转义、路径清单）计费，
  同时满足 `字符 ≤ 2 * budget` 与 `估算 Token ≤ budget` 才入选。
- 中文/日文/韩文因此会在同样预算下少注入一些正文；这是修正超预算后的预期行为。
- 偏好优先、检索排名、UTF-16 代理对不拆分、重复正文只保留实际入选的一条等行为不变。

## 验证

- `MemoryRecallInjectionTest`、`MemoryRecallCandidateBudgetTest` 的预算断言改为
  `estimateTokenCount(最终发出的文本) <= budget`，不再用字符数 × 1/2 间接推断。
- 新增中文用例：500 Token 预算下注入的估算 Token 不超过 500，并断言旧的
  「两字符一 Token」口径确实低估这段中文，防止回归到纯字符口径。
- 既有的候选准入用例（超长路径被拒后低排名条目仍能注入、未入选条目不抑制同文、
  无可用条目时消息列表不变）保持不变。
