# Rikkahub-M

**为 Android 打造的开源 AI 工作空间。**

连接你选择的模型，构建专属助手，让对话、记忆与文件在同一个应用中协同工作。

简体中文 · [English](README_EN.md) · [繁體中文](README_ZH_TW.md)

[下载安装](https://github.com/cs9527h/Rikkahub-M/releases) · [更新日志](CHANGELOG_MATE.md) · [使用指南](docs/MATE_USER_GUIDE.md) · [问题反馈](https://github.com/cs9527h/Rikkahub-M/issues)

<!-- RELEASE-BLOCK:BEGIN -->
> **最新正式版：v2.3.1**（2026-12-07，commit `24bb79f7`）
>
> 安装包：[Rikkahub-M-2.3.1.apk](https://github.com/cs9527h/Rikkahub-M/releases/download/v2.3.1/Rikkahub-M-2.3.1.apk) · 18.8 MB · universal（arm64-v8a + x86_64）
>
> SHA-256：`e7666312b758c269cb3f07a7bf21ee20265b7c72c309da5786362fb44b81e0f3`
>
> 本版摘要：侧栏顶部那句每日一句按两行重新设计：中文 12～24 字、正常字号最多两行；题材换成生活感悟、诗词文学、趣味知识、哲学思考、温暖鼓励和节气自然，最近 30 条自动去重，只有需要事实或时效的题材才联网取材，其余直接生成。同一版还精简了备份中的弹窗文案、把消息时间并进操作行，并同步了上游一批修复与两项新能力。
>
> 完整说明见 [v2.3.1 更新日志](docs/releases/2.3.1.md)。
<!-- RELEASE-BLOCK:END -->

## 快速开始

1. 从 Releases 下载 APK 并安装。
2. 在设置中添加模型服务商，填写 API 地址与凭据，选择可用模型。
3. 创建助手并开始对话。详细操作见[使用指南](docs/MATE_USER_GUIDE.md)。

## 核心能力

| 模块 | 体验 |
| --- | --- |
| 模型接入 | 直连 OpenAI、Gemini、Claude 兼容接口、DeepSeek、NewAPI 及自定义 API 地址，无需额外网关 |
| AI 助手 | 自定义模型、头像、人格与提示词，支持 Markdown、TXT、JSON 规则导入及注入顺序设置 |
| 聊天体验 | 会话搜索、消息分支、收藏、翻译、朗读、语音识别及个性化背景 |
| 长期记忆 | 本地记忆提取、整理、编辑与召回，支持独立管理其他助手的记忆设置 |
| 文件管理 | 按助手归类附件，搜索、筛选、预览、导出及关联保护清理；头像独立管理 |
| 文档预览 | 图片缩放、PDF 翻页、文本与 Markdown，以及 DOCX、PPTX、EPUB 文字预览 |
| 备份迁移 | 本机、WebDAV、S3 与自动备份，支持导入原版 RikkaHub、Chatbox、DeepSeek、Cherry Studio |
| 应用更新 | 多源回退下载，安装前校验 SHA-256、包名、版本码与签名 |

## 数据与迁移

完整备份包含设置、聊天记录、附件与 API 凭据，采用普通 ZIP 格式，无需口令或恢复密钥。备份未加密，请妥善保管，不要公开分享。旧版加密备份已不受支持；本项目的完整备份不保证能恢复至原版 RikkaHub。

## 隐私

RM 不收集聊天、记忆、文件、模型与 API Key，也不保存 IP。匿名使用统计**默认开启**，可在「开发者选项」关闭：开启后，每天最多发送一次随机安装标识、应用版本、Android 版本与活跃日期，用于判断版本分布和留存；可随时在同一处关闭或删除已上报的数据。规范见[匿名使用统计](docs/TELEMETRY.md)，协议与威胁模型见[协议文档](docs/TELEMETRY_PROTOCOL.md)。统计服务尚未部署到任何服务器，当前版本打开开关也不会发出请求。

## 产品与发布

- 采用 Kotlin、Jetpack Compose 与 Material 3 Expressive，持续改善交互、性能和稳定性。
- 独立包名 `com.rikkahub.mate`、签名与发布流程，提供 arm64-v8a + x86_64 通用 APK。
- 正式发布经过自动化测试、Lint、签名及覆盖升级检查。真机验收与性能测量的边界见各版本说明。

## 参与开发

[开发环境与调试编译](docs/DEVELOPMENT.md) · [贡献指南](CONTRIBUTING.md) · [安全策略](SECURITY.md) · [优化清单](docs/OPTIMIZATION_PLAN.md)

没有正式签名密钥也能编译 Debug 包、跑单测与 Lint；请在提交前跑通 `python3 -m pytest scripts -q`，并遵守「不删用户数据、不做假功能、不删测试换绿灯」三条底线。

## 开发方向

持续推进聊天体验、长期记忆、文件管理、数据安全与工程质量。计划中的功能及验收标准见[优化清单](docs/OPTIMIZATION_PLAN.md)，不代表已经交付。

## 更多文档

[历史记忆](docs/HISTORY_MEMORY.md) · [版本说明](docs/releases/) · [质量台账](docs/QUALITY_LEDGER.md) · [备份架构](docs/STANDALONE_BACKUP_ONLY.md)


[文档中心](docs/README.md) · [产品路线图](docs/ROADMAP.md) · [发布规范](docs/RELEASE_POLICY.md) · [品牌规范](docs/BRAND.md)

## 开源许可

本项目基于 [RikkaHub](https://github.com/rikkahub/rikkahub) 修改并独立维护；保留原作者版权及署名。

采用 [AGPL-3.0](LICENSE)，保留上游 RikkaHub 版权与署名。修改与分发须遵守相同许可。
