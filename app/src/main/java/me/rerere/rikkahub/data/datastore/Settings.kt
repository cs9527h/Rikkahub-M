package me.rerere.rikkahub.data.datastore

import me.rerere.rikkahub.data.ai.memory.MemoryEmbeddingConfig
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.ProviderSetting
import me.rerere.asr.ASRProviderSetting
import me.rerere.mediagen.provider.MediaGenerationProviderSetting
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.presets.PresetExtensionState
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_OCR_PROMPT
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_SUGGESTION_PROMPT
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_TITLE_PROMPT
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_TRANSLATION_PROMPT
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.data.model.Lorebook
import me.rerere.rikkahub.data.model.PromptInjection
import me.rerere.rikkahub.data.model.QuickMessage
import me.rerere.rikkahub.data.model.Tag
import me.rerere.rikkahub.data.sync.s3.S3Config
import me.rerere.rikkahub.ui.theme.CustomTheme
import me.rerere.rikkahub.ui.theme.PresetThemes
import me.rerere.search.SearchCommonOptions
import me.rerere.search.SearchServiceOptions
import me.rerere.tts.provider.TTSProviderSetting
import kotlin.uuid.Uuid

@Serializable
data class Settings(
    @Transient
    val init: Boolean = false,
    val dynamicColor: Boolean = true,
    val themeId: String = PresetThemes[0].id,
    val customThemes: List<CustomTheme> = emptyList(),
    val developerMode: Boolean = false,
    val displaySetting: DisplaySetting = DisplaySetting(),
    val networkSetting: NetworkSetting = NetworkSetting(),
    val favoriteModels: List<Uuid> = emptyList(),
    val chatModelId: Uuid = Uuid.random(),
    val fastModelId: Uuid = DEFAULT_AUTO_MODEL_ID,
    val fastModelReasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    // 记忆整理用的模型，没设置时用快速模型
    val memoryModelId: Uuid? = null,
    /** 单次整理的估算 Token 上限，0 表示不限制。达到上限时会暂停并等用户确认。 */
    val memoryRunTokenBudget: Int = 0,
    /** 每天整理的估算 Token 预算，0 表示不限制。 */
    val memoryDailyTokenBudget: Int = 0,
    val memoryModelReasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    val imageGenerationModelId: Uuid = Uuid.random(),
    val enableAutoTitle: Boolean = true,
    val titlePrompt: String = DEFAULT_TITLE_PROMPT,
    val translateModeId: Uuid = Uuid.random(),
    val translatePrompt: String = DEFAULT_TRANSLATION_PROMPT,
    val translateThinkingBudget: Int = 0,
    // 翻译页的目标语言，存 BCP 47 语言标签
    val translateTargetLanguage: String = "zh-CN",
    val enableSuggestion: Boolean = true,
    val suggestionPrompt: String = DEFAULT_SUGGESTION_PROMPT,
    // 抽屉顶部「每日一句」：默认关闭，只有用户显式开启并选了模型（或留空跟随快速模型）才会请求。
    // 文案与日期一起存，跨天才会重新生成一次；关掉后回到按时段的内置问候。
    val dailyQuoteEnabled: Boolean = false,
    /**
     * 每日一句是否先用当前搜索服务找一点当天素材。
     * 只发送日期、语言和题材词，不发送聊天、记忆或附件；搜索失败会自动退回纯模型生成。
     */
    val dailyQuoteSearchEnabled: Boolean = true,
    val dailyQuoteModelId: Uuid? = null,
    val dailyQuoteText: String = "",
    /** 已生成内容对应的时段键：`yyyy-MM-dd-AM/PM`，每天 00:00 与 12:00 各换一次。 */
    val dailyQuoteSlot: String = "",
    val dailyQuoteUpdatedAt: Long = 0L,
    /** 最近一次失败的简短原因（已脱敏），用于设置页展示；成功时清空。 */
    val dailyQuoteError: String = "",
    val dailyQuoteAttemptAt: Long = 0L,
    /**
     * 最近 30 条已展示过的句子（按时间先后排列，新句在末尾），用于去重：既不重复原句，
     * 也不让高度相似的改写反复出现。只存这一句话本身，不含聊天、记忆或模型输出原文。
     */
    val dailyQuoteHistory: List<String> = emptyList(),
    // 回复结束后上下文占用达到聊天模型上下文窗口的 autoCompressThreshold 时自动压缩历史
    val enableAutoCompress: Boolean = true,
    val autoCompressThreshold: Float = 0.8f,
    val ocrModelId: Uuid = Uuid.random(),
    val ocrPrompt: String = DEFAULT_OCR_PROMPT,
    val assistantId: Uuid = DEFAULT_ASSISTANT_ID,
    val providers: List<ProviderSetting> = DEFAULT_PROVIDERS,
    val assistants: List<Assistant> = DEFAULT_ASSISTANTS,
    val assistantTags: List<Tag> = emptyList(),
    val searchServices: List<SearchServiceOptions> = listOf(SearchServiceOptions.DEFAULT),
    val searchCommonOptions: SearchCommonOptions = SearchCommonOptions(),
    val searchServiceSelected: Int = 0,
    val mcpServers: List<McpServerConfig> = emptyList(),
    val webDavConfig: WebDavConfig = WebDavConfig(),
    val s3Config: S3Config = S3Config(),
    // RemoteFileStore 上传临时素材用的桶，和备份的 s3Config 互不影响；items 字段在这里不使用
    val uploadS3Config: S3Config = S3Config(),
    val mediaGenerationProviders: List<MediaGenerationProviderSetting> = emptyList(),
    val ttsProviders: List<TTSProviderSetting> = DEFAULT_TTS_PROVIDERS,
    val selectedTTSProviderId: Uuid = DEFAULT_SYSTEM_TTS_ID,
    val defaultTTSPlaybackSpeed: Float = 1.0f,
    val asrProviders: List<ASRProviderSetting> = emptyList(),
    val selectedASRProviderId: Uuid? = null,
    val modeInjections: List<PromptInjection.ModeInjection> = DEFAULT_MODE_INJECTIONS,
    val lorebooks: List<Lorebook> = emptyList(),
    val quickMessages: List<QuickMessage> = emptyList(),
    val webServerEnabled: Boolean = false,
    val webServerPort: Int = 8080,
    val webServerJwtEnabled: Boolean = false,
    /**
     * 内置助手是否已经从旧版 Mate 的「李鱼 + 🐟」迁移到上游默认（名字留空 = 界面显示「默认助手」）。
     * 只迁移一次：之后用户把名字改回「李鱼」或换头像都不再被覆盖。
     */
    val defaultAssistantMigrated: Boolean = false,
    val webServerAccessPassword: String = "",
    val webServerLocalhostOnly: Boolean = false,
    val backupReminderConfig: BackupReminderConfig = BackupReminderConfig(),
    /** RM-038：语义向量召回的全局配置。默认关闭，关闭时召回与纯关键词逐字节一致。 */
    val memoryEmbedding: MemoryEmbeddingConfig = MemoryEmbeddingConfig(),
    /**
     * 官方预制扩展的用户选择（删除/禁用/改过/已装版本）。
     * 放在 Settings 里而不是独立 prefs：随备份/恢复一起走，换机后删过的不会复活。
     */
    val presetExtensions: List<PresetExtensionState> = emptyList(),
    /** 微信读书 Agent API Key（用户自填，wrk- 开头）。只存在本机 Settings，不进日志与诊断。 */
    val wereadApiKey: String = "",
) {
    companion object {
        // 构造一个用于初始化的settings, 但它不能用于保存，防止使用初始值存储
        fun dummy() = Settings(init = true)
    }
}

@Serializable
data class NetworkSetting(
    val userAgent: String = "",
    val proxyUrl: String = "",
    val proxyUsername: String = "",
    val proxyPassword: String = "",
    val enableAutoRetry: Boolean = true,
)

@Serializable
enum class ChatFontFamily {
    @SerialName("default")
    DEFAULT,

    @SerialName("serif")
    SERIF,

    @SerialName("monospace")
    MONOSPACE,

    @SerialName("custom")
    CUSTOM,
}

@Serializable
enum class BackgroundEffectType {
    @SerialName("blur")
    BLUR,

    @SerialName("glass")
    GLASS,
}

@Serializable
enum class ConversationSortOrder {
    @SerialName("update_time")
    UPDATE_TIME,

    @SerialName("create_time")
    CREATE_TIME,
}

@Serializable
data class DisplaySetting(
    val userAvatar: Avatar = Avatar.Dummy,
    val userNickname: String = "",
    val showUserAvatar: Boolean = true,
    val showAssistantBubble: Boolean = false,
    val splitAssistantBubbleByParagraph: Boolean = false,
    val bubbleOpacity: Float = 1.0f,
    val showModelIcon: Boolean = true,
    val showModelName: Boolean = true,
    val showDateTimeInMessage: Boolean = false,
    val showTokenUsage: Boolean = true,
    val showThinkingContent: Boolean = true,
    val autoCloseThinking: Boolean = true,
    val updateCheckDisabledUntilEpochMillis: Long = 0L,
    val showMessageJumper: Boolean = true,
    val messageJumperOnLeft: Boolean = false,
    val fontSizeRatio: Float = 1.0f,
    val enableMessageGenerationHapticEffect: Boolean = false,
    val skipCropImage: Boolean = true,
    val enableNotificationOnMessageGeneration: Boolean = false,
    val enableLiveUpdateNotification: Boolean = false,
    val enableFloatingChatWindow: Boolean = false,
    val codeBlockAutoWrap: Boolean = false,
    val codeBlockAutoCollapse: Boolean = false,
    val showLineNumbers: Boolean = false,
    val ttsOnlyReadQuoted: Boolean = false,
    val ttsOnlyReadOutsideBrackets: Boolean = false,
    val autoPlayTTSAfterGeneration: Boolean = false,
    val voiceModeListenWhileReplying: Boolean = true,
    val pasteLongTextAsFile: Boolean = false,
    val pasteLongTextThreshold: Int = 1000,
    val sendOnEnter: Boolean = false,
    val enableAutoScroll: Boolean = true,
    val swipeToConversationMap: Boolean = true,
    val enableLatexRendering: Boolean = true,
    val enableQuoteHighlight: Boolean = false,
    val enableBlurEffect: Boolean = false,
    val backgroundEffectType: BackgroundEffectType = BackgroundEffectType.BLUR,
    val chatFontFamily: ChatFontFamily = ChatFontFamily.DEFAULT,
    val chatCustomFontPath: String = "",
    val chatCustomFontName: String = "",
    val enableVolumeKeyScroll: Boolean = false,
    val volumeKeyScrollRatio: Float = 1.0f,
    val conversationSortOrder: ConversationSortOrder = ConversationSortOrder.UPDATE_TIME,
)

@Serializable
data class WebDavConfig(
    val url: String = "",
    val username: String = "",
    val password: String = "",
    val path: String = "Rikkahub-M_backups",
    val items: List<BackupItem> = listOf(
        BackupItem.DATABASE,
        BackupItem.FILES
    ),
) {
    @Serializable
    enum class BackupItem {
        DATABASE,
        FILES,
    }
}

@Serializable
enum class BackupTarget { LOCAL, WEBDAV, S3 }

@Serializable
data class BackupReminderConfig(
    val enabled: Boolean = false,
    val intervalDays: Int = 7,
    val lastBackupTime: Long = 0L,
    // 用户主动开启后，自动备份使用已配置的 HTTPS WebDAV/S3 存储。
    val autoBackupOnAppLifecycle: Boolean = false,
    val lastAutoBackupTime: Long = 0L,
    val lastAutoBackupError: String = "",
    val autoSettingsIntervalHours: Int = 6,
    val autoChatsIntervalHours: Int = 72,
    /** 0 表示保留全部自动版本；只影响自动生成的同类型归档，不动手动备份。 */
    val autoRetainVersions: Int = 0,
    val autoBackupStates: Map<String, me.rerere.rikkahub.data.sync.AutoBackupState> = emptyMap(),
    /** 立即备份/恢复默认使用的存储位置；连接配置仍然分别保存在 WebDAV/S3 设置里。 */
    val backupTarget: BackupTarget = BackupTarget.LOCAL,
    /** 本机文件备份/恢复使用的范围，持久化后下次打开仍是同一份选择。 */
    val localBackupItems: List<WebDavConfig.BackupItem> = WebDavConfig.BackupItem.entries,
    /**
     * 备份时排除 API Key / OAuth 等凭据。
     *
     * 默认 false，保持 0.9.16 以来的行为：明文备份带凭据，换机后不用重新配置。
     * 打开后 settings.json 里只保留非凭据字段，恢复出来的助手需要重新填 Key。
     * 只影响设置里的凭据字段；聊天记录和附件不受影响。
     */
    val excludeCredentialsFromBackup: Boolean = false,
) {
    /** Shared by manual and scheduled archives; already exported backups are unchanged. */
    val includeCredentialsInBackup: Boolean get() = !excludeCredentialsFromBackup
}
