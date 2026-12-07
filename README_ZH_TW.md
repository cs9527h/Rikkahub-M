# Rikkahub-M

**為 Android 打造的開源 AI 工作空間。**

連接你選擇的模型，建立專屬助手，讓對話、記憶與檔案在同一個應用程式中協同運作。

[简体中文](README.md) · [English](README_EN.md) · 繁體中文

[下載安裝](https://github.com/cs9527h/Rikkahub-M/releases) · [更新日誌](CHANGELOG_MATE.md) · [使用指南](docs/MATE_USER_GUIDE.md) · [回報問題](https://github.com/cs9527h/Rikkahub-M/issues)

<!-- RELEASE-BLOCK:BEGIN -->
> **最新正式版：v2.3.1**（2026-12-07，commit `24bb79f7`）
>
> 安裝包：[Rikkahub-M-2.3.1.apk](https://github.com/cs9527h/Rikkahub-M/releases/download/v2.3.1/Rikkahub-M-2.3.1.apk) · 18.8 MB · universal（arm64-v8a + x86_64）
>
> SHA-256：`e7666312b758c269cb3f07a7bf21ee20265b7c72c309da5786362fb44b81e0f3`
>
> 本版摘要：侧栏顶部那句每日一句按两行重新设计：中文 12～24 字、正常字号最多两行；题材换成生活感悟、诗词文学、趣味知识、哲学思考、温暖鼓励和节气自然，最近 30 条自动去重，只有需要事实或时效的题材才联网取材，其余直接生成。同一版还精简了备份中的弹窗文案、把消息时间并进操作行，并同步了上游一批修复与两项新能力。
>
> 完整說明見 [v2.3.1 更新日誌](docs/releases/2.3.1.md)。
<!-- RELEASE-BLOCK:END -->

## 快速開始

1. 從 Releases 下載 APK 並安裝。
2. 在設定中新增模型服務商，填寫 API 位址與憑證，選擇可用模型。
3. 建立助手並開始對話。詳見[使用指南](docs/MATE_USER_GUIDE.md)。

## 核心能力

| 模組 | 體驗 |
| --- | --- |
| 模型接入 | 直連 OpenAI、Gemini、Claude 相容介面、DeepSeek、NewAPI 及自訂 API 位址，無需額外閘道 |
| AI 助手 | 自訂模型、頭像、人格與提示詞，支援 Markdown、TXT、JSON 規則匯入及注入順序設定 |
| 聊天體驗 | 工作階段搜尋、訊息分支、收藏、翻譯、朗讀、語音辨識及個人化背景 |
| 長期記憶 | 本地記憶擷取、整理、編輯與召回，支援獨立管理其他助手的記憶設定 |
| 檔案管理 | 依助手分類附件、搜尋、篩選、預覽、匯出及關聯保護清理；頭像獨立管理 |
| 文件預覽 | 圖片縮放、PDF 翻頁、文字與 Markdown，以及 DOCX、PPTX、EPUB 文字預覽 |
| 備份遷移 | 本機、WebDAV、S3 與自動備份，支援匯入原版 RikkaHub、Chatbox、DeepSeek、Cherry Studio |
| 應用程式更新 | 多來源備援下載，安裝前驗證 SHA-256、套件名稱、版本碼與簽章 |

## 資料與遷移

完整備份包含設定、聊天記錄、附件與 API 憑證，採用一般 ZIP 格式，無需密碼或還原金鑰。備份未加密，請妥善保管，勿公開分享。舊版加密備份已不受支援；本專案的完整備份不保證能還原至原版 RikkaHub。

## 產品與發佈

- 採用 Kotlin、Jetpack Compose 與 Material 3 Expressive，持續改善操作體驗、效能與穩定性。
- 獨立套件名稱 `com.rikkahub.mate`、簽章與發佈流程，提供 arm64-v8a + x86_64 通用 APK。
- 正式發佈經過自動化測試、Lint、簽章及覆蓋升級檢查。實機驗收與效能量測的限制見各版本說明。

## 開發方向

持續改善聊天、長期記憶、檔案管理、資料安全與工程品質。[最佳化清單](docs/OPTIMIZATION_PLAN.md)記錄規劃及驗收標準，不代表功能已交付。

[開發環境](docs/DEVELOPMENT.md) · [貢獻指南](CONTRIBUTING.md) · [安全策略](SECURITY.md)

## 更多文件

[歷史記憶](docs/HISTORY_MEMORY.md) · [版本說明](docs/releases/) · [品質台帳](docs/QUALITY_LEDGER.md) · [備份架構](docs/STANDALONE_BACKUP_ONLY.md)


[文件中心](docs/README.md) · [產品路線圖](docs/ROADMAP.md) · [發佈規範](docs/RELEASE_POLICY.md) · [品牌規範](docs/BRAND.md)

## 開源授權

本專案基於 [RikkaHub](https://github.com/rikkahub/rikkahub) 修改並獨立維護，保留原作者版權與署名。

採用 [AGPL-3.0](LICENSE)，保留上游 RikkaHub 版權與署名。修改與散佈須遵守相同授權。
