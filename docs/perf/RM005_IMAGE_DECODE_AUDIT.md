# RM-005 图片按显示尺寸解码审计

> 口径说明：本审计基于源码静态核查 + JVM 纯逻辑用例 + 模拟器仪器化缓存用例。
> **真机重复加载的堆/PSS 趋势尚未测量**，表内不填造真机数字；模拟器结论仅作趋势参考。

## 解码尺寸策略

- 显示位解码盒统一由 `utils/ImageDecodeSizing.kt` 计算：
  - 固定高度缩略图：宽 = min(可用宽, 高度 × 最大宽高比 4)；
  - 高自适应：宽 = 可用宽，长边封顶 `MAX_DISPLAY_EDGE = 2048`；
  - 发送/内联原图长边上限 `MAX_UPLOAD_EDGE = 8000`。
- Coil 全局缓存（`RouteActivity.kt`）：内存缓存限可用堆 15%，磁盘缓存 256MB，位置在 cache 目录，系统可回收。

## 走显式解码盒的路径（高风险：列表行 / 可滚动容器）

| 路径 | 组件 | 解码方式 |
| --- | --- | --- |
| 聊天内联 Markdown / 消息图片 | `richtext/ZoomableAsyncImage.kt` | `ImageRequest.size(decodeBox.w, decodeBox.h)` + `Precision.INEXACT`，盒由 `ImageDecodeSizing.displayBox` 算出 |
| 预览大图对话框 | `ui/components/ui/ImagePreviewRequest.kt` / `ImagePreviewViewport.kt` | 视口实测像素边界，不回退原图尺寸 |
| 工具结果图片 | `ChatMessageTools.kt` / `ToolUI.kt` / `Markdown.kt` | 复用 `ZoomableAsyncImage` |

## 依赖布局约束解码的路径（低风险：父容器尺寸有界）

下列 `AsyncImage` 的 `model` 为数据值（String / Uri / File），未显式 `.size(...)`；
其父 `Modifier` 均为 `size(...)` / `fillMaxSize()` / `fillMaxWidth()` 配固定高度，布局约束有限，
Coil 按测量到的边界解码，不会退化成原图尺寸。

| 调用点 | 父容器约束 | 备注 |
| --- | --- | --- |
| `ui/components/ai/AttachmentChips.kt:152` | chip `size(34.dp)` | 附件缩略图 |
| `ui/components/message/tools/BuiltinToolUIs.kt:808` | 列宽有界 | 工具返回图片 |
| `ui/components/ui/AIIcon.kt:64/122/124` | 图标位有界 | 模型图标 / 内置图 |
| `ui/components/ui/Favicon.kt:36` | `size(20.dp)` | 站点图标 |
| `ui/components/ui/UIAvatar.kt:172` | `fillMaxSize()` 于头像框 | 头像 |
| `ui/pages/assistant/detail/BackgroundPicker.kt:70` | 选择器网格项 | 背景图预览 |
| `ui/pages/chat/Background.kt:27` | `fillMaxSize()` 于聊天根 | 助手背景 |
| `ui/pages/chat/ConversationExport.kt:733` | `sizeIn(maxHeight=300.dp)` | 导出预览 |
| `ui/pages/extensions/workspace/WorkspaceDetailPage.kt:1057` | `size(40.dp)` 框 | 工作区文件缩略图 |
| `ui/pages/imggen/ImgGenPage.kt:311/514/707` | 生成结果网格/详情框 | 生成图 |
| `ui/pages/mediacreation/MediaCreationCommon.kt:233` | 媒体卡片框 | 媒体海报 |
| `ui/pages/setting/SettingFilesPage.kt:415` | `aspectRatio(4/3)` 框 | 文件管理缩略图 |
| `ui/pages/share/handler/ShareHandlerPage.kt:72` | 分享预览列宽 | 分享图 |

## 重复加载内存

- 缓存有界性与复用：`ImagePreviewCacheStressTest`（androidTest，API 35 模拟器）验证 12 张图两轮加载，
  LRU 条目数与字节数不超预算，近期文件命中内存缓存，淘汰后回源。
- 尺寸计算无状态：`ImageDecodeSizingTest` 覆盖退化输入、长边钳制、2 的幂采样与万条会话一致性。

## 未完成 / 阻塞

- **真机**重复加载同一长会话图片序列的堆与 PSS 趋势未采集；本审计不提供该数字。
- 若后续在 `LazyRow` / 高度无界容器里新增图片位，必须复用 `ZoomableAsyncImage` 的显式解码盒，
  不能直接放裸 `AsyncImage(model = data)`。
