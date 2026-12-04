# RM-054 上游 fix 覆盖审计（2026-12-04）

口径：上游 `rikkahub/rikkahub` 最近 50 个提交里的 14 条 `fix:`；本仓库 fork 已大幅改造，因此判定标准是「行为等价或更严」，不要求代码逐字相同。

| 上游 | 主题 | 本仓库状态 | 证据 |
| --- | --- | --- | --- |
| `496c6311d` | Google 模型列表缺 `supportedGenerationMethods` 崩溃 | 更稳 | `GoogleProvider.kt` 用 `"generateContent" in supportedGenerationMethods` 的集合判断，缺字段时走 else 分支 |
| `27f123daf` | 发送后用户消息不置顶、长消息只露底部 | 等效 | `ChatScrollAnchor.anchorNextUserMessage/anchorTurnOf` 按用户消息重新锚定；`ChatWindowScrollRegressionTest` 覆盖跳回与跟随 |
| `562b9427d` | `conversation_search` 只搜当前助手 | 已覆盖 | `ConversationTools.kt:72` `searchMessages(..., assistantId)`；后台整理走 `searchMessagesOfAssistants(assistantIds)` |
| `a45e43674` | 发送图片长边降到 8000px | 已覆盖 | `FileEncoder.MAX_IMAGE_DIMENSION = 8_000`、`MAX_IMAGE_PIXELS = 4_000_000` |
| `3aade2e59` | 长时间工具调用中途定期落库 | 已覆盖 | `ChatService` 在工具执行完按 `TurnCheckpointInterval` 调 `saveTurnCheckpoint`，只存完整步 |
| `b2b4eca6a` | 悬浮球阴影缓存无限增长 OOM | 不适用 | 本仓库用 `DropShadowPainter.drawBehind` 每帧绘制，没有按尺寸缓存 `Shadow` 的 Map |
| `1fb091529` | 连接测试用模型的提供商配置 | 等效 | `ProviderConnectionTester` 以所选模型所属 chunk 重建测试配置 |
| `f37f66b31` | 降低图片像素上限 + OOM 提示 | 已覆盖 | 同上 `MAX_IMAGE_PIXELS`；发送失败走错误分类提示 |
| `fbfb9926f` | Google 缺 `displayName` 回退 modelId | 已覆盖 | `GoogleProvider.kt:184-186`：`contentOrNull?.takeIf { isNotBlank() } ?: modelId` |
| `48a68f873` | 模型名最多两行 | 更严 | `ModelList.kt` 多处 `maxLines = 1` |
| `b7cf74ddc` | 识别被系统停掉的 Phone Use 服务 | 已覆盖 | `PhoneController.isPhoneUseCheckedInSystem` + `PhoneUseTool.awaitController`（2000ms 等绑定，区分「没开」与「开了但被停」） |
| `ce0e3607a` | 允许删除内置默认助手，至少留一个 | 已覆盖 | `AssistantVM.removeAssistant` 在同一次 `saveSettings` 内按最新列表判断 `size <= 1`，允许删内置 |
| `a8508e232` | 导入含 `#` 文件名的 DeepSeek 记录崩溃（Android 9/10） | 已覆盖 | `StringUtils.guessMimeTypeFromFileName` 只把扩展名交给 `URLConnection`，`DeepSeekImporter` / `RemoteFileStore` 均改用它 |
| `2cd6acac2` | 开 VPN 时更新包下载失败 | 已覆盖 | 本仓库 `UpdateChecker`/`UpdateDownloadService` 未设置 `setAllowedNetworkTypes`，不受 VPN 网络类型不匹配影响 |

结论：这 14 条在上游已无「本仓库缺失且需要适配」的项；回归依靠既有 `ChatWindowScrollRegressionTest`、`FileEncoder` 系列、`PhoneUseToolTest`、`AssistantPage` 删除用例与导入器测试。

局限：只覆盖最近 50 个提交（2026-11-18 ~ 2026-12-03）。更早的历史 fix 未逐条回溯，因此本审计不能宣称「上游历史全部 fix 已回归」。
