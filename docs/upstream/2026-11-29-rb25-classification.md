# 上游 RikkaHub 新增提交分类（2026-11-29）

基线：RM `d26009f9` ↔ RB `c08d7200`。区间 `41d77f1e..c08d7200` 共 25 个新提交（不含 merge）。

分类口径（与 `docs/RM_VS_RB.md` 第五节一致）：

- **已有等效**：RM 已有等价实现或已提前移植，不重复开发。
- **需移植**：RM 缺该行为，且属于真实缺陷或用户可感知缺口。
- **待复核**：只看代码特征无法定论，需要读上游 diff 与 RM 对应实现逐行比对。
- **不适用**：与 RM 的定位/流水线冲突。

> 本轮只做了「特征级」核实（`grep` + 目标文件实读），未逐条读 diff。标「待复核」的条目**不得**直接合并或宣称已具备。

| 上游提交 | 主题 | RM 判断 | 证据 / 说明 |
|---|---|---|---|
| `c08d720` | 移除聊天页未配置模型时的快速入门卡片 | 待复核 | 需确认 RM 的 `ChatPage` 空模型态是否仍显示引导卡 |
| `55a0631` | Workspace Shell 工具新增可选 `description` 作为步骤标题 | 待复核 | `ai/src/main/java/me/rerere/ai/core/Tool.kt` 有 `description` 字段，但未确认执行时把该参数透传到步骤标题 |
| `2afc907` | 发消息后用户消息滚顶、回复在下方展开 | 待复核 | RM 有 `ChatScrollAnchor.kt`，滚动策略需与上游逐行比对 |
| `3aade2e` | 长工具调用中途定期落库，避免崩溃丢整轮 | **需移植（疑似真实缺陷）** | `ai/src/main/java/me/rerere/ai/agent/` 无周期性持久化入口；崩溃后工具轮次只存在内存 |
| `b2b4eca` | 修复悬浮球阴影缓存无限增长导致 OOM | 待复核 | RM 有 `ui/floating/ChatFloatingContent.kt`（含 Bitmap 使用），缓存上限未确认 |
| `1fb0915` | 连接测试使用模型的提供商重写配置 | 待复核 | 需读 `data/remote` 连接测试实现 |
| `e258d9d` | mediagen 轮询间隔 15s → 5s | 待复核 | `mediagen/` 内未检出固定 15s 轮询常量，可能用默认值 |
| `22b3473` | 新增 APIMart（GPT-Image / MiniMax H3 视频） | 已有等效 | `mediagen/.../providers/apimart/ApiMartImageGeneration.kt`、`MediaGenerationProviderSetting.kt:220`；MiniMax provider 亦在 `MediaGenerationManager.kt:28` |
| `eb417de` | 通知设置新增「忽略电池优化」入口 | 已有等效 | `ui/pages/setting/SettingPreferencesNotificationPage.kt` + `BatteryOptimizationContractTest.kt` |
| `7f11a5f` | 手动压缩上下文改为后台进行 | 待复核 | RM 有 `CompressContextDialog.kt`，是否为后台执行未确认 |
| `cc87354` | 语音输入录音时保持屏幕常亮 | 已有等效 | `ui/pages/chat/VoiceMode.kt:117-119` 保存并恢复 `keepScreenOn` |
| `f37f66b` | 降低发送图片像素上限并在 OOM 时提示 | **需移植（部分）** | `utils/ImageUtils.kt` 只有 `inSampleSize` 采样，无显式像素上限与 OOM 文案 |
| `a247977` | 打 tag 自动构建发布工作流 | 已有等效 | `release.yml:20-21` 已监听 `v*` tag |
| `358e293` | bettertext 升级 v0.1.6 | 待复核 | 版本差异需比对 `libs.versions.toml` |
| `1ed0a77` | 商汤日日新图标与 NVIDIA 匹配规则 | 已有等效 | `utils/AIIconMatcher.kt` 已含 senseNova/日日新关键字 |
| `a9e9e53` | 移除自动关闭未使用模板 Issue 的工作流 | 不适用（RM 本就没有） | `.github/workflows/` 无该类工作流 |
| `ce0e360` | 允许删除内置默认助手，至少保留一个 | 待复核 | 需确认 RM 删除助手时的「保底」逻辑 |
| `a8508e2` | 修复 Android 9/10 导入含 `#` 文件名附件的 DeepSeek 记录崩溃 | 待复核 | `importer/DeepSeekImporter.kt` 存在，未验证 `#`/URL 编码路径 |
| `2cd6aca` | 修复开启 VPN 时空应用内更新包无法下载 | 待复核 | 更新下载走多源回退，需读 `update/` 实现 |
| `2d93676` | 安全模式页支持导出/导入备份 | 已有等效 | `ui/activity/SafeModeActivity.kt:121,182` 调 `BackupManager.createBackup/stageRestore` |
| `fbfb992` | Google 模型列表缺 displayName 回退 modelId | 已有等效 | `ai/.../google/GoogleProvider.kt:180-181` 注释与回退逻辑一致 |
| `48a68f8` | 模型名最多两行 | 待复核 | UI 细节，需比对模型列表项 |
| `b7cf74d` | 识别被系统停掉的无障碍服务并提示重开 | 待复核 | `phoneuse/` 存在，未检出 `AccessibilityManager` 状态检测 |
| `e4646a7` | Markdown 导出写入消息时间 | 待复核 | 需读导出实现 |

## 下一轮动作

1. 对 15 个「待复核」逐条 `git show` 上游 diff + RM 对应文件比对，产出确定结论。
2. 优先处理两条「需移植」：`3aade2e`（工具轮次中途落库，防崩溃丢数据，涉及数据安全）与 `f37f66b`（图片像素上限，防 OOM）。
3. 移植必须单独提交，说明是否等价实现；每条附回归方式。
