package me.rerere.rikkahub.ui.pages.backup

import android.annotation.SuppressLint
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rerere.ai.provider.ProviderSetting
import me.rerere.common.util.formatExceptionForLog
import me.rerere.common.util.runCatchingCancellable
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.WebDavConfig
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.files.saveUploadFromBytes
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.sync.S3BackupItem
import me.rerere.rikkahub.data.sync.S3Sync
import me.rerere.rikkahub.data.sync.importer.ChatboxImportPreview
import me.rerere.rikkahub.data.sync.importer.ChatboxImporter
import me.rerere.rikkahub.data.sync.importer.CherryStudioConversationImportResult
import me.rerere.rikkahub.data.sync.importer.CherryStudioConversationImporter
import me.rerere.rikkahub.data.sync.importer.CherryStudioProviderImporter
import me.rerere.rikkahub.data.sync.importer.DeepSeekImportResult
import me.rerere.rikkahub.data.sync.importer.DeepSeekMigrator
import me.rerere.rikkahub.data.sync.webdav.WebDavBackupItem
import me.rerere.rikkahub.data.sync.webdav.WebDavSync
import me.rerere.rikkahub.utils.UiState
import java.io.File
import kotlin.uuid.Uuid

private const val TAG = "BackupVM"

internal suspend fun awaitLocalBackupItems(settingsStore: SettingsStore): List<WebDavConfig.BackupItem> =
    settingsStore.awaitLoaded().backupReminderConfig.localBackupItems

class BackupVM(
    private val settingsStore: SettingsStore,
    private val webDavSync: WebDavSync,
    private val s3Sync: S3Sync,
    private val conversationRepository: ConversationRepository,
    private val filesManager: FilesManager,
    private val deepSeekMigrator: DeepSeekMigrator,
    private val backupManager: me.rerere.rikkahub.data.sync.BackupManager,
    context: android.content.Context,
) : ViewModel() {
    // ViewModel 比页面活得久，只保存 Application Context；ViewModel 里没有 Activity 语义。
    @SuppressLint("StaticFieldLeak")
    private val appContext: android.content.Context = context.applicationContext

    val settings = settingsStore.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = Settings.dummy()
    )

    val webDavBackupItems = MutableStateFlow<UiState<List<WebDavBackupItem>>>(UiState.Idle)
    val s3BackupItems = MutableStateFlow<UiState<List<S3BackupItem>>>(UiState.Idle)
    val localBackupItems = MutableStateFlow(WebDavConfig.BackupItem.entries.toList())

    val lastRestoreMessage = MutableStateFlow<String?>(null)
    private val archiveMutex = Mutex()

    init {
        viewModelScope.launch {
            localBackupItems.value = awaitLocalBackupItems(settingsStore)
        }
        loadBackupFileItems()
        loadS3BackupFileItems()
    }

    /** 自动备份启用后交给 WorkManager；归档不使用备份口令。 */
    suspend fun setAutoBackupEnabled(enabled: Boolean) {
        settingsStore.update { current ->
            current.copy(
                backupReminderConfig = current.backupReminderConfig.copy(
                    autoBackupOnAppLifecycle = enabled,
                    // 同一个开关接管首页的「该备份了」提醒，不再单独给提醒一个入口。
                    enabled = enabled,
                    autoBackupStates = emptyMap(),
                )
            )
        }
        if (enabled) {
            me.rerere.rikkahub.mate.MateAutoBackupWorker.schedule(appContext)
        } else {
            me.rerere.rikkahub.mate.MateAutoBackupWorker.cancel(appContext)
        }
    }

    fun updateSettings(fn: (Settings) -> Settings) {
        viewModelScope.launch {
            settingsStore.update(fn)
        }
    }

    fun updateLocalBackupItems(items: List<WebDavConfig.BackupItem>) {
        if (items.isEmpty()) return
        localBackupItems.value = items
        viewModelScope.launch {
            settingsStore.update { current ->
                current.copy(backupReminderConfig = current.backupReminderConfig.copy(localBackupItems = items))
            }
        }
    }

    fun loadBackupFileItems() {
        viewModelScope.launch {
            runCatchingCancellable {
                webDavBackupItems.emit(UiState.Loading)
                webDavBackupItems.emit(
                    value = UiState.Success(
                        data = webDavSync.listBackupFiles(
                            config = settings.value.webDavConfig
                        ).sortedByDescending { it.lastModified }
                    )
                )
            }.onFailure {
                Log.e(TAG, formatExceptionForLog("Backup.listWebDav", it))
                webDavBackupItems.emit(UiState.Error(it))
            }
        }
    }

    suspend fun testWebDav() {
        webDavSync.testConnection(settings.value.webDavConfig)
    }

    // 与上游一致：备份不加密、不需要口令或密钥
    suspend fun backup() {
        val current = settingsStore.awaitLoaded()
        webDavSync.backup(
            current.webDavConfig,
            includeCredentials = current.backupReminderConfig.includeCredentialsInBackup,
        )
        recordBackupTime()
    }

    suspend fun backupNow(target: me.rerere.rikkahub.data.datastore.BackupTarget) {
        when (target) {
            me.rerere.rikkahub.data.datastore.BackupTarget.WEBDAV -> backup()
            me.rerere.rikkahub.data.datastore.BackupTarget.S3 -> backupToS3()
            me.rerere.rikkahub.data.datastore.BackupTarget.LOCAL -> Unit
        }
    }

    suspend fun restore(item: WebDavBackupItem) {
        webDavSync.restore(config = settings.value.webDavConfig, item = item)
    }

    suspend fun deleteWebDavBackupFile(item: WebDavBackupItem) {
        webDavSync.deleteBackupFile(settings.value.webDavConfig, item)
    }

    /** 导出本机备份：明文 zip（设置 + 聊天记录 + 附件），默认带凭据，可在高级设置里排除。 */
    suspend fun exportToFile(): File = withContext(Dispatchers.IO) {
        val current = settingsStore.awaitLoaded()
        webDavSync.prepareBackupFile(
            current.webDavConfig.copy(items = localBackupItems.value),
            includeCredentials = current.backupReminderConfig.includeCredentialsInBackup,
        )
    }

    suspend fun recordLocalExportSuccess() = recordBackupTime()

    suspend fun restoreFromLocalFile(
        file: File,
        onProgress: ((Long, Long) -> Unit)? = null,
    ) {
        webDavSync.restoreFromLocalFile(
            file,
            settings.value.webDavConfig.copy(items = localBackupItems.value),
            onProgress,
        )
    }

    /** 从 SAF/网络流直接恢复：边读边落盘，省掉整包复制到 cache 的一遍读写。 */
    suspend fun restoreFromStream(
        openStream: () -> java.io.InputStream?,
        onProgress: ((Long, Long) -> Unit)? = null,
    ) = withContext(Dispatchers.IO) {
        val items = localBackupItems.value
        val stream = requireNotNull(openStream()) { "无法读取备份文件" }
        try {
            me.rerere.rikkahub.utils.timedMetric(
                me.rerere.rikkahub.utils.DiagnosticsMetrics.MetricId.RESTORE_MS,
            ) {
                backupManager.stageRestoreFromStream(
                    input = stream,
                    includeDatabase = me.rerere.rikkahub.data.datastore.WebDavConfig.BackupItem.DATABASE in items,
                    includeFiles = me.rerere.rikkahub.data.datastore.WebDavConfig.BackupItem.FILES in items,
                    onProgress = onProgress,
                )
            }
        } finally {
            runCatchingCancellable { stream.close() }
        }
    }

    /** 只读预览：让用户在导入前看清会话、供应商与新资源数量。 */
    suspend fun previewChatbox(file: File): ChatboxImportPreview =
        withContext(Dispatchers.IO) {
            val currentSettings = settingsStore.awaitLoaded()
            ChatboxImporter.preview(
                file = file,
                existingProviders = currentSettings.providers,
                conversationExists = { conversationRepository.existsConversationById(it) },
            )
        }

    suspend fun restoreFromChatBox(
        file: File,
        selectedConversationIds: Set<Uuid>? = null,
        selectedProviderIds: Set<Uuid>? = null,
    ): ChatboxRestoreResult = withContext(Dispatchers.IO) {
        val currentSettings = settingsStore.awaitLoaded()
        var importedConversations = 0
        var skippedExistingConversations = 0
        val result = ChatboxImporter.importStreaming(
            file = file,
            assistantId = currentSettings.assistantId,
            providers = currentSettings.providers,
            shouldImportConversation = { conversationId ->
                if (selectedConversationIds != null && conversationId !in selectedConversationIds) {
                    false
                } else {
                    val exists = conversationRepository.existsConversationById(conversationId)
                    if (exists) skippedExistingConversations++
                    !exists
                }
            },
            shouldImportProvider = { provider ->
                selectedProviderIds == null || provider.id in selectedProviderIds
            },
            saveImage = { resource ->
                val entity = filesManager.saveUploadFromBytes(
                    bytes = resource.bytes,
                    displayName = resource.fileName,
                    mimeType = resource.mimeType,
                )
                filesManager.getFile(entity).toUri().toString()
            },
            onConversation = { conversation ->
                conversationRepository.insertConversation(conversation)
                importedConversations++
            }
        )

        val targetAssistantId = currentSettings.assistantId
        var addedProviders = 0
        settingsStore.update { latestSettings ->
            // The archive can deterministically reuse a provider ID from a previous import.
            // Resolve against current settings, including user edits made during archive parsing.
            val additions = chatboxProviderAdditions(latestSettings.providers, result.providers)
            addedProviders = additions.size
            latestSettings.copy(
                providers = latestSettings.providers + additions,
                assistants = latestSettings.assistants.map { assistant ->
                    if (result.hasConversationSystemPrompt && assistant.id == targetAssistantId) {
                        assistant.copy(allowConversationSystemPrompt = true)
                    } else {
                        assistant
                    }
                }
            )
        }

        val skippedConflictingProviders = result.providers.size - addedProviders
        Log.i(
            TAG,
            "restoreFromChatBox: import $addedProviders providers, keep $skippedConflictingProviders conflicts, " +
                "$importedConversations conversations, skip $skippedExistingConversations existing, " +
                "import ${result.importedImageParts} images, drop ${result.skippedImageParts} images, " +
                "skip ${result.skippedForkMessages} fork messages and ${result.skippedSessions} sessions"
        )
        ChatboxRestoreResult(
            importedProviders = addedProviders,
            skippedConflictingProviders = skippedConflictingProviders,
            importedConversations = importedConversations,
            skippedExistingConversations = skippedExistingConversations,
            importedImageParts = result.importedImageParts,
            skippedImageParts = result.skippedImageParts,
            skippedEmptyMessages = result.skippedEmptyMessages,
            skippedForkMessages = result.skippedForkMessages,
            skippedSessions = result.skippedSessions,
        )
    }

    suspend fun restoreFromDeepSeek(uri: Uri): DeepSeekImportResult = deepSeekMigrator.import(uri)

    suspend fun previewCherryStudioProviders(file: File): List<ProviderSetting> = withContext(Dispatchers.IO) {
        val imported = CherryStudioProviderImporter.importProviders(file)
        if (imported.isEmpty()) return@withContext emptyList()
        CherryStudioProviderImporter.newProviders(settingsStore.awaitLoaded().providers, imported)
    }

    suspend fun importCherryStudioProviders(selected: List<ProviderSetting>): Int {
        var imported = 0
        settingsStore.update { latest ->
            val additions = CherryStudioProviderImporter.newProviders(latest.providers, selected)
            imported = additions.size
            if (additions.isEmpty()) latest else latest.copy(providers = additions + latest.providers)
        }
        return imported
    }

    /**
     * 导入 Cherry Studio 备份里的会话（topic）。
     *
     * 与提供商导入分开：同一个备份文件可能只有会话、没有可新增的提供商；
     * 重复导入按会话 id 跳过，附件等无法映射的字段由 importer 降级成文本并计数。
     */
    suspend fun importCherryStudioConversations(file: File): CherryStudioConversationImportResult =
        withContext(Dispatchers.IO) {
            val currentSettings = settingsStore.awaitLoaded()
            CherryStudioConversationImporter.importStreaming(
                file = file,
                assistantId = currentSettings.assistantId,
                resolveModelId = { _, _ -> null },
                shouldImportConversation = { conversationId ->
                    !conversationRepository.existsConversationById(conversationId)
                },
                onConversation = { conversation ->
                    conversationRepository.insertConversation(conversation)
                },
            )
        }

    // S3 Backup methods
    fun loadS3BackupFileItems() {
        viewModelScope.launch {
            runCatchingCancellable {
                s3BackupItems.emit(UiState.Loading)
                s3BackupItems.emit(
                    value = UiState.Success(
                        data = s3Sync.listBackupFiles(
                            config = settings.value.s3Config
                        )
                    )
                )
            }.onFailure {
                Log.e(TAG, formatExceptionForLog("Backup.listS3", it))
                s3BackupItems.emit(UiState.Error(it))
            }
        }
    }

    suspend fun testS3() {
        s3Sync.testS3(settings.value.s3Config)
    }

    suspend fun backupToS3() {
        val current = settingsStore.awaitLoaded()
        s3Sync.backupToS3(
            current.s3Config,
            includeCredentials = current.backupReminderConfig.includeCredentialsInBackup,
        )
        recordBackupTime()
    }

    suspend fun restoreFromS3(item: S3BackupItem) {
        s3Sync.restoreFromS3(config = settings.value.s3Config, item = item)
    }

    suspend fun deleteS3BackupFile(item: S3BackupItem) {
        s3Sync.deleteS3BackupFile(settings.value.s3Config, item)
    }

    private suspend fun recordBackupTime() {
        settingsStore.update { settings ->
            settings.copy(
                backupReminderConfig = settings.backupReminderConfig.copy(
                    lastBackupTime = System.currentTimeMillis()
                )
            )
        }
    }
}

/** Append only profiles whose original provider and model UUIDs cannot shadow existing settings. */
internal fun chatboxProviderAdditions(
    existing: List<ProviderSetting>,
    imported: List<ProviderSetting>,
): List<ProviderSetting> {
    val providerIds = existing.mapTo(hashSetOf()) { it.id }
    val modelIds = existing.flatMapTo(hashSetOf()) { provider -> provider.models.map { it.id } }
    return imported.filter { candidate ->
        val candidateModels = candidate.models.map { it.id }
        if (candidate.id in providerIds || candidateModels.any { it in modelIds }) {
            false
        } else {
            providerIds += candidate.id
            modelIds += candidateModels
            true
        }
    }
}

data class ChatboxRestoreResult(
    val importedProviders: Int,
    val skippedConflictingProviders: Int,
    val importedConversations: Int,
    val skippedExistingConversations: Int,
    val importedImageParts: Int,
    val skippedImageParts: Int,
    val skippedEmptyMessages: Int,
    val skippedForkMessages: Int,
    val skippedSessions: Int,
)
