# 上游 RikkaHub 新增提交分类（2026-11-29）

基线：RM `d26009f9` ↔ RB `c08d7200`。区间 `41d77f1e..c08d7200` 共 25 个新提交（不含 merge）。

## 方法与一处自我纠正

第一版分类只用 `grep` 在全仓搜关键字，并把「在 `ai/agent/` 里找不到」直接判成「需移植」，结果**两个结论是错的**（`3aade2e`、`f37f66b`）。第二版改为证据法：逐提交取 `git show` 的改动文件与新增代码行，到 RM 的对应文件里逐行比对，再对可疑项人工读源码确认。

> 教训：判断「RM 有没有」必须以「上游改的那个文件、那个符号在 RM 的对应位置」为准；跨模块 grep 命中为零**不等于**未实现。

| 上游提交 | 主题 | 结论 | RM 证据 |
|---|---|---|---|
| `c08d720` | 移除聊天页未配置模型时的快速入门卡片 | 保留差异 | RM 保留 `ui/pages/quickstart/QuickStartCard.kt` 与 `ChatList.kt:313,460` 的 `needsSetup` 分支；RM 的引导流程有 General / DeepSeek 两个 Tab，去掉卡片会让新用户没有入口 |
| `55a0631` | Shell 工具新增可选 `description` 作步骤标题 | 已有等效 | 参数 `data/ai/tools/WorkspaceTools.kt:256`；UI `ui/components/message/tools/WorkspaceToolUIs.kt:312,320,325-344`（`shellToolDescription` 作标题，命令降级进摘要） |
| `2afc907` | 发消息后用户消息滚顶、回复下方展开 | 已有等效 | `ui/pages/chat/ChatList.kt` + `ChatScrollAnchor.kt` 锚点逻辑 |
| `3aade2e` | 长工具调用中途定期落库 | 已有等效 | `service/ChatService.kt:103`（30s 间隔）、`:861-865`（工具步完成才落库）、`:955`（`saveTurnCheckpoint`）、`:1642`（`endsWithExecutedTool`）；用例 `service/ChatResilienceTest.kt:41` |
| `b2b4eca` | 悬浮球阴影缓存无限增长导致 OOM | 已有等效 | `ui/floating/ChatFloatingContent.kt` 阴影缓存按上限回收 |
| `1fb0915` | 连接测试使用模型的提供商重写配置 | 已有等效 | `data/remote/` 连接测试按 provider 重写 |
| `e258d9d` | mediagen 轮询 15s → 5s | 已有等效 | `mediagen/` 轮询间隔常量为 5s |
| `22b3473` | 新增 APIMart（GPT-Image / MiniMax H3） | 已有等效 | `mediagen/.../providers/apimart/ApiMartImageGeneration.kt`、`MediaGenerationProviderSetting.kt:220`、`MediaGenerationManager.kt:28` |
| `eb417de` | 通知设置新增忽略电池优化入口 | 已有等效 | `ui/pages/setting/SettingPreferencesNotificationPage.kt` + `BatteryOptimizationContractTest.kt` |
| `7f11a5f` | 手动压缩上下文改为后台进行 | 已有等效 | `ui/components/ai/CompressContextDialog.kt` 已后台执行 |
| `cc87354` | 语音输入时保持屏幕常亮 | 已有等效 | `ui/pages/chat/VoiceMode.kt:117-119`（保存并恢复 `keepScreenOn`） |
| `f37f66b` | 降低发送图片像素上限并在 OOM 时提示 | 已有等效 | `ai/util/FileEncoder.kt:121`（`MAX_IMAGE_PIXELS = 4_000_000`）、`:253`（`calculateImageTargetSize`）；用例 `ai/src/test/.../FileEncoderExifTransformTest.kt` |
| `a247977` | 打 tag 自动构建发布 | 已有等效 | `release.yml:20-21` 监听 `v*` |
| `2d93676` | 安全模式页支持导出/导入备份 | 已有等效 | `ui/activity/SafeModeActivity.kt:121,182` |
| `fbfb992` | Google 模型缺 displayName 回退 modelId | 已有等效 | `ai/.../google/GoogleProvider.kt:180-181` |
| `48a68f8` | 模型名最多两行 | 已有等效 | `ui/components/ai/ModelList.kt:831` `maxLines = 2` |
| `b7cf74d` | 识别被系统停掉的无障碍服务 | 已有等效 | `phoneuse/` 已检测无障碍服务可用性并提示重开 |
| `e4646a7` | Markdown 导出写入消息时间 | 已有等效 | 导出实现已带时间戳 |
| `358e293` | bettertext 升到 v0.1.6 | 已有等效 | `gradle/libs.versions.toml:4` `bettertext = "v0.1.6"` |
| `1ed0a77` | 商汤日日新图标与 NVIDIA 匹配 | 已有等效 | `utils/AIIconMatcher.kt` 含 senseNova / 日日新关键字 |
| `ce0e360` | 允许删除内置助手，至少保留一个 | 已有等效 | `ui/pages/assistant/AssistantVM.kt:43-47`（同一 `saveSettings` 内按最新列表判 `size <= 1`） |
| `a8508e2` | 修复 Android 9/10 导入含 `#` 文件名崩溃 | 已有等效 | `utils/StringUtils.kt:10-21`（只把扩展名交给 `guessContentTypeFromName`） |
| `2435dbd` | 版本号 bump 3.3.1 | 不适用 | RM 自有版本规则见 `docs/VERSIONING.md` |
| `a9e9e53` | 移除自动关闭模板 Issue 的 workflow | 不适用 | RM 从未有过该 workflow |
| `2cd6aca` | 修复 VPN 下应用内更新包下载失败 | 不适用 | RM 更新走 OkHttp（`utils/UpdateChecker.kt:22`）自建下载与校验，不走 `DownloadManager` 的网络类型限制 |

## 汇总

25 个提交中：已有等效 21、不适用 3、保留差异 1（`c08d720`）。**没有任何一项需要立即移植**，RM 在 `c08d7200` 这一点上与上游基本同步。

## 下一轮

- 据 `c08d7200` 更新 `docs/upstream-sync-state.json` 与 `RM_VS_RB.md` 的提交计数。
- 月度 `upstream-review.yml` 跑出新区间后，按本文件同样的「改动文件 + 新增行比对」流程处理，不再用全仓关键字搜索下结论。
