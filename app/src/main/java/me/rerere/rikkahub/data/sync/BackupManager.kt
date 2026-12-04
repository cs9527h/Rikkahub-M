package me.rerere.rikkahub.data.sync

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.utils.DiagnosticsMetrics
import me.rerere.rikkahub.utils.timedMetric
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.migration.SettingsJsonMigrator
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.db.SQLiteConfiguration
import me.rerere.rikkahub.data.files.BackupFileLease
import me.rerere.rikkahub.data.files.FileFolders
import me.rerere.rikkahub.data.files.MediaCreationFiles
import me.rerere.rikkahub.data.model.Avatar
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Shared archive format and restore lifecycle for local, WebDAV and S3 backups. */
class BackupManager(
    private val context: Context,
    private val database: AppDatabase,
    private val settingsStore: SettingsStore,
    private val json: Json,
) {
    private val restoreMutex = Mutex()

    /**
     * 备份/恢复用的临时目录。
     *
     * 不用 cacheDir：这里的 zip 里可能带着 API Key 与 OAuth（本机导出传 includeCredentials=true），
     * 而 cacheDir 会被系统在低空间时直接清掉——正在上传的包被抽走，或者进程被杀后明文凭据长期留着。
     * noBackupFilesDir 不会被系统回收，也不进云备份；残留文件按时间在下次进入时清掉。
     */
    private fun tempWorkspace(): File =
        File(context.noBackupFilesDir, "backup-tmp").apply { mkdirs() }

    private fun sweepStaleTempFiles() {
        val cutoff = System.currentTimeMillis() - STALE_TEMP_MILLIS
        runCatching {
            tempWorkspace().listFiles()
                ?.filter { it.lastModified() < cutoff }
                ?.forEach { it.deleteRecursively() }
        }.onFailure { Log.w(TAG, "清理备份临时文件失败", it) }
    }

    suspend fun createBackup(
        includeDatabase: Boolean,
        includeFiles: Boolean,
        includeCredentials: Boolean = false,
        kind: BackupKind = BackupKind.FULL,
    ): File = timedMetric(DiagnosticsMetrics.MetricId.BACKUP_MS) {
        prepareBackup(includeDatabase, includeFiles, includeCredentials, kind).file
    }

    internal suspend fun prepareBackup(
        includeDatabase: Boolean,
        includeFiles: Boolean,
        includeCredentials: Boolean = false,
        kind: BackupKind = BackupKind.FULL,
    ): PreparedBackup = withContext(Dispatchers.IO) {
        restoreMutex.withLock {
            // 与上游一致：本机导出的明文 zip 可以携带 API Key / OAuth；
            // 远端（WebDAV/S3）与自动备份仍由调用方传 false，不会把凭据传到云上。
            sweepStaleTempFiles()
            val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
            val workspace = tempWorkspace()
            val archive = File.createTempFile("backup_${kind.wireName}_${timestamp}_", ".zip", workspace)
            val staging = Files.createTempDirectory(workspace.toPath(), "backup-").toFile()
            // The archive reads managed folders; a concurrent cleanup would silently drop files from it.
            val lease = BackupFileLease.acquire()
            try {
                val settings = settingsStore.awaitLoaded()
                val backupSettings = kind != BackupKind.CHATS
                val backupDatabase = kind == BackupKind.CHATS || (kind == BackupKind.FULL && includeDatabase)
                val coreAssets = if (backupSettings) {
                    val coroutineContext = currentCoroutineContext()
                    BackupAssetSnapshots.capture(
                        assets = localCoreAssetFiles(settings),
                        filesRoot = context.filesDir,
                        snapshotRoot = File(staging, "core-assets"),
                        onBlock = { coroutineContext.ensureActive() },
                    )
                } else {
                    emptyMap()
                }
                val entries = mutableListOf<BackupManifestEntry>()
                var settingsJsonForFingerprint: String? = null
                ZipOutputStream(FileOutputStream(archive)).use { zip ->
                    if (backupSettings) {
                        zip.putNextEntry(ZipEntry("settings.json"))
                        val settingsJson = portableSettings(json.parseToJsonElement(
                            json.encodeSettings(settings, settingsStore.launchCountFlow.first())
                        ).jsonObject, includeCredentials).toString()
                        val settingsBytes = settingsJson.toByteArray(Charsets.UTF_8)
                        zip.write(settingsBytes)
                        zip.closeEntry()
                        entries += BackupManifest.entry("settings.json", settingsBytes)
                        settingsJsonForFingerprint = settingsJson
                        if (!backupDatabase) {
                            val memories = database.memoryDao().getAllFiles().map { memory ->
                                MemoryBackupRecord(
                                    memory.assistantId,
                                    memory.path,
                                    memory.content,
                                    memory.updatedAt,
                                    memory.deletedAt,
                                )
                            }
                            val memoryBytes = MemoryBackupCodec.encode(memories).toByteArray(Charsets.UTF_8)
                            zip.putNextEntry(ZipEntry(MemoryBackupCodec.FILE_NAME))
                            zip.write(memoryBytes)
                            zip.closeEntry()
                            entries += BackupManifest.entry(MemoryBackupCodec.FILE_NAME, memoryBytes)
                        }
                    }
                    if (backupDatabase) {
                        val snapshot = File(staging, SQLiteConfiguration.DATABASE_NAME)
                        createDatabaseSnapshot(snapshot)
                        DatabaseBackup.stripLocalMemoryWork(context, snapshot)
                        entries += addFile(zip, snapshot, DatabaseBackup.ARCHIVE_DATABASE)
                    }
                    // Always archive the captured revision, even when full attachment export is enabled.
                    // A newer avatar may have replaced/deleted the live source while exporting settings/database.
                    for ((name, file) in coreAssets) {
                        entries += addFile(zip, file, name)
                    }
                    run {
                        val folders = when {
                            !backupSettings && includeFiles -> listOf(
                                FileFolders.UPLOAD,
                                FileFolders.MEDIA_CREATION,
                                FileFolders.AVATARS
                            )
                            !backupSettings -> emptyList()
                            includeFiles -> ATTACHMENT_FOLDERS
                            else -> CORE_ASSET_FOLDERS
                        }
                        for (folder in folders) {
                            val directory = File(context.filesDir, folder)
                            val files = if (folder in NESTED_ATTACHMENT_FOLDERS) {
                                directory.walkTopDown().asSequence()
                            } else {
                                directory.listFiles().orEmpty().asSequence()
                            }
                            for (file in files.filter { it.isFile }) {
                                currentCoroutineContext().ensureActive()
                                if (folder == FileFolders.AVATARS && file.name.endsWith(".partial")) continue
                                // A media result still being downloaded is incomplete and gets renamed when it finishes.
                                if (folder == FileFolders.MEDIA_CREATION &&
                                    file.name.endsWith(MediaCreationFiles.PARTIAL_SUFFIX)
                                ) {
                                    continue
                                }
                                val relative = file.relativeTo(directory).invariantSeparatorsPath
                                val name = "$folder/$relative"
                                if (name in coreAssets) continue // Already written from its private snapshot.
                                PendingRestore.resolveInside(directory, relative)
                                entries += addFile(zip, file, name)
                            }
                        }
                    }
                    zip.putNextEntry(ZipEntry(BackupManifest.FILE_NAME))
                    zip.write(
                        BackupManifest.encode(
                            entries,
                            System.currentTimeMillis(),
                            me.rerere.rikkahub.BuildConfig.VERSION_NAME,
                            kind,
                        ).toByteArray(Charsets.UTF_8)
                    )
                    zip.closeEntry()
                }
                val fingerprint = BackupFingerprint.calculate(kind, entries, settingsJsonForFingerprint)
                return@withLock PreparedBackup(archive, fingerprint, kind)
            } catch (e: Throwable) {
                archive.delete()
                throw e
            } finally {
                staging.deleteRecursively()
                lease.close()
            }
        }
    }

    /** 从输入流恢复：SAF/网络流直接落到临时文件（ZipFile 需要随机访问）。 */
    suspend fun stageRestoreFromStream(
        input: java.io.InputStream,
        includeDatabase: Boolean,
        includeFiles: Boolean,
        onProgress: ((Long, Long) -> Unit)? = null,
    ) = withContext(Dispatchers.IO) {
        sweepStaleTempFiles()
        val workspace = tempWorkspace()
        val staged = File.createTempFile("restore_input_", ".zip", workspace)
        try {
            // 复制阶段就要有上限：空间预检发生在 stageRestore 里，等它跑到时 /data 可能已经被写满。
            val usable = runCatching { workspace.usableSpace }.getOrDefault(0L)
            val cap = if (usable > BackupSpace.MARGIN_BYTES) {
                minOf(usable - BackupSpace.MARGIN_BYTES, MAX_RESTORE_INPUT_BYTES)
            } else {
                MAX_RESTORE_INPUT_BYTES
            }
            java.io.BufferedInputStream(input, 64 * 1024).use { stream ->
                java.io.FileOutputStream(staged).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var copied = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = stream.read(buffer)
                        if (read < 0) break
                        copied += read
                        require(copied <= cap) {
                            "备份文件过大或设备空间不足，已在 ${cap / (1024 * 1024)} MB 处中止"
                        }
                        out.write(buffer, 0, read)
                    }
                }
            }
            stageRestore(
                archive = staged,
                includeDatabase = includeDatabase,
                includeFiles = includeFiles,
                onProgress = onProgress,
            )
        } finally {
            staged.delete()
        }
    }

    suspend fun stageRestore(
        archive: File,
        includeDatabase: Boolean,
        includeFiles: Boolean,
        onProgress: ((Long, Long) -> Unit)? = null,
    ) =
        withContext(Dispatchers.IO) {
            restoreMutex.withLock {
                run {
                    val readable = archive
                    val restore = pendingRestore(context)
                    val staging = restore.createStagingDirectory()
                    try {
                        val payload = File(staging, "payload")
                        val stagedDatabase = File(payload, "database/${SQLiteConfiguration.DATABASE_NAME}")
                        val stagedWal = File(stagedDatabase.path + "-wal")
                        val seen = mutableSetOf<String>()
                        var restoredEntries = 0
                        var restoredSettings: Settings? = null
                        var restoredKind = BackupKind.FULL
                        var restoredLaunchCount = 0
                        ZipFile(readable).use { zip ->
                            val coroutineContext = currentCoroutineContext()
                            val verified = BackupManifest.verifyDetailed(zip) { coroutineContext.ensureActive() }
                            restoredKind = verified.kind
                            // Reject an impossible restore before writing anything into the staging area.
                            // 旧格式包没有清单（entries == null），此时按 zip 条目大小估算，不能让它们跳过预检。
                            val neededBytes = verified.entries?.sumOf { it.size }
                                ?: zip.entries().asSequence()
                                    .filter { !it.isDirectory }
                                    .sumOf { entry -> if (entry.size > 0) entry.size else 0L }
                            run {
                                val needed = neededBytes
                                val available = staging.usableSpace
                                // 0 means the platform cannot report free space.
                                if (needed > 0 && available > 0 && !BackupSpace.fits(needed, available)) {
                                    val required = BackupSpace.requiredBytes(needed) / (1024 * 1024)
                                    error(
                                        "设备存储空间不足：这份备份需要约 $required MB，当前可用约 " +
                                            "${available / (1024 * 1024)} MB。清理后再试。"
                                    )
                                }
                            }
                            // 进度总量：清单里的条目大小之和（未知大小按 0 计），用于百分比
                            var progressTotal = zip.entries().asSequence().sumOf { entry ->
                                if (entry.size > 0) entry.size else 0L
                            }
                            if (progressTotal <= 0L) progressTotal = 1L
                            var progressDone = 0L
                            onProgress?.invoke(0L, progressTotal)

                            when (verified.kind) {
                                BackupKind.SETTINGS -> require(
                                    zip.getEntry("settings.json") != null &&
                                        zip.getEntry(MemoryBackupCodec.FILE_NAME) != null &&
                                        zip.getEntry(DatabaseBackup.ARCHIVE_DATABASE) == null
                                ) { "设置备份的数据类型不完整或混入聊天数据库" }
                                BackupKind.CHATS -> {
                                    require(includeDatabase) {
                                        "该聊天备份包含完整聊天记录，请勾选“聊天记录”后再恢复"
                                    }
                                    require(
                                        zip.getEntry(DatabaseBackup.ARCHIVE_DATABASE) != null &&
                                            zip.getEntry("settings.json") == null &&
                                            zip.getEntry(MemoryBackupCodec.FILE_NAME) == null
                                    ) { "聊天备份的数据类型不完整或混入设置数据" }
                                }
                                BackupKind.FULL -> require(
                                    zip.getEntry(DatabaseBackup.ARCHIVE_DATABASE) == null ||
                                        zip.getEntry(MemoryBackupCodec.FILE_NAME) == null
                                ) { "完整备份含有重复的记忆数据源" }
                            }
                            zip.getEntry(MemoryBackupCodec.FILE_NAME)?.let { entry ->
                                require(entry.size in 1..MemoryBackupCodec.MAX_BYTES) { "记忆备份超过安全上限" }
                            }
                            val originalSettings = zip.getEntry("settings.json")?.let { entry ->
                                require(entry.size in 1..MAX_SETTINGS_BYTES) { "设置备份大小无效或超过 64 MiB" }
                                val text = zip.getInputStream(
                                    entry
                                ).bufferedReader(Charsets.UTF_8).use { it.readText() }
                                val migrated = SettingsJsonMigrator.migrate(text)
                                restoredLaunchCount = CrossDeviceRestore.launchCountAfterRestore(
                                    json.launchCountOf(migrated)
                                )
                                json.decodeFromString<Settings>(migrated).also { require(!it.init) }
                            }
                            val coreAssetPaths = originalSettings?.let(::coreAssetUris).orEmpty()
                                .mapNotNull { BackupFileUris.relativePath(it, ATTACHMENT_FOLDERS.toSet()) }.toSet()
                            for (entry in zip.entries()) {
                                currentCoroutineContext().ensureActive()
                                if (entry.isDirectory) continue
                                val target = when (entry.name) {
                                    "settings.json" -> File(staging, "settings.json")
                                    MemoryBackupCodec.FILE_NAME -> File(staging, MemoryBackupCodec.FILE_NAME)
                                    DatabaseBackup.ARCHIVE_DATABASE -> if (includeDatabase) stagedDatabase else null
                                    DatabaseBackup.WAL -> if (includeDatabase) stagedWal else null
                                    DatabaseBackup.SHM -> null // Rebuilt by SQLite; never restore shared-memory state.
                                    else -> if (isAttachment(entry.name) && (
                                            includeFiles || entry.name in coreAssetPaths ||
                                                entry.name.substringBefore('/') in CORE_ASSET_FOLDERS
                                            )) {
                                        PendingRestore.resolveInside(File(payload, "files"), entry.name)
                                    } else {
                                        null
                                    }
                                } ?: continue
                                require(seen.add(entry.name)) { "Duplicate backup entry: ${entry.name}" }
                                check(target.parentFile!!.isDirectory || target.parentFile!!.mkdirs()) {
                                    "Cannot create backup staging directory"
                                }
                                // 暂存区是中间产物：进程被杀会由 PendingRestore 清理重做，
                                // 因此不做逐文件 fsync —— 一个 200MB 的备份要 sync 上千个文件，
                                // 在中低端机上就是几分钟的纯等待。
                                var copiedForEntry = 0L
                                zip.getInputStream(entry).use { input ->
                                    FileOutputStream(target).use { output ->
                                        val buffer = ByteArray(64 * 1024)
                                        while (true) {
                                            val read = input.read(buffer)
                                            if (read < 0) break
                                            output.write(buffer, 0, read)
                                            copiedForEntry += read
                                            progressDone += read
                                            onProgress?.invoke(progressDone, progressTotal)
                                        }
                                    }
                                }
                                restoredEntries++
                            }
                            if (verified.kind == BackupKind.SETTINGS) {
                                // Typed settings archives promise to carry their managed visual assets.
                                // Never bind restored settings to an unrelated same-name live file.
                                BackupFileUris.requireStagedCoreAssets(coreAssetPaths, seen)
                            }
                            restoredSettings = originalSettings?.let { restoredSettingsFor(it, seen) }
                        }
                        require(restoredEntries > 0) { "No selected data found in the backup" }
                        require(
                            !stagedWal.exists() || stagedDatabase.exists()
                        ) { "Backup WAL has no matching database" }
                        if (stagedDatabase.exists()) {
                            DatabaseBackup.normalize(context, stagedDatabase)
                            // Reject unsupported schemas before publishing; run supported old migrations on the copy.
                            val room = AppDatabaseFactory.create(context, stagedDatabase.absolutePath)
                            try {
                                val staged = room.openHelper.writableDatabase
                                DatabaseBackup.stripLocalMemoryWork(staged)
                                DatabaseBackup.checkpoint(staged)
                            } finally {
                                room.close()
                            }
                            DatabaseBackup.removeSidecars(stagedDatabase)
                        }

                        restoredSettings?.let { settings ->
                            // Preserve generated IDs and user-authored text; only managed asset references are relocated.
                            PendingRestore.writeDurably(
                                File(staging, "settings.json"),
                                json.encodeSettings(settings, restoredLaunchCount)
                            )
                        }
                        val memories = File(staging, MemoryBackupCodec.FILE_NAME)
                        if (memories.isFile) {
                            require(memories.length() <= MemoryBackupCodec.MAX_BYTES) { "记忆备份超过安全上限" }
                            MemoryBackupCodec.decode(memories.readText())
                        }
                        PendingRestore.writeDurably(
                            File(staging, PartialMemoryRestore.KIND_FILE),
                            restoredKind.wireName
                        )
                        currentCoroutineContext().ensureActive()
                        restore.publish(staging)
                    } finally {
                        staging.deleteRecursively()
                    }
                }
            }
        }

    private fun coreAssetUris(settings: Settings): List<String> = buildList {
        (settings.displaySetting.userAvatar as? Avatar.Image)?.let { add(it.url) }
        for (assistant in settings.assistants) {
            (assistant.avatar as? Avatar.Image)?.let { add(it.url) }
            assistant.background?.let(::add)
        }
    }

    private fun localCoreAssetFiles(settings: Settings): Map<String, File> = buildMap {
        val root = context.filesDir.canonicalFile
        for (value in coreAssetUris(settings)) {
            if (!value.startsWith("file:", ignoreCase = true)) continue
            val relative = requireNotNull(BackupFileUris.relativePath(value, ATTACHMENT_FOLDERS.toSet())) {
                "头像或背景不在托管目录，请重新选择后备份"
            }
            require(isAttachment(relative)) { "头像或背景引用无效" }
            val file = File(java.net.URI(value)).canonicalFile
            require(file.path.startsWith(root.path + File.separator) && file.isFile) {
                "头像或背景文件缺失，请重新选择后备份"
            }
            put(relative, file)
        }
    }

    /** 恢复后的设置：托管文件引用与设备相关字段的判定都在 [CrossDeviceRestore] 里（RM-046）。 */
    private fun restoredSettingsFor(settings: Settings, staged: Set<String>): Settings =
        CrossDeviceRestore.settingsAfterRestore(
            settings = settings,
            filesDir = context.filesDir,
            folders = ATTACHMENT_FOLDERS.toSet(),
            staged = staged,
        )

    /**
     * 备份数据库。正常走 Room 的 VACUUM INTO；迁移失败或降级安装时 Room 打不开库，
     * 改为只读打开盘上的库文件拍快照，保留原 schema 版本，恢复时再走迁移。
     * 两条路径都不改动原库数据。
     */
    private fun createDatabaseSnapshot(destination: File) {
        try {
            DatabaseBackup.createSnapshot(database.openHelper.writableDatabase, destination)
        } catch (e: Exception) {
            Log.w(TAG, "Room snapshot failed, snapshotting the database file instead", e)
            check(!destination.exists() || destination.delete()) { "无法清理未完成的快照" }
            try {
                DatabaseBackup.createSnapshot(
                    context,
                    context.getDatabasePath(SQLiteConfiguration.DATABASE_NAME),
                    destination,
                )
            } catch (fallback: Exception) {
                e.addSuppressed(fallback)
                throw e
            }
        }
    }

    private fun isAttachment(name: String): Boolean {
        val folder = name.substringBefore('/')
        if (folder !in ATTACHMENT_FOLDERS || '/' !in name) return false
        val relative = name.substringAfter('/')
        require(relative.isNotBlank()) { "Invalid backup attachment: $name" }
        require(folder in NESTED_ATTACHMENT_FOLDERS || '/' !in relative) { "Invalid backup attachment: $name" }
        return true
    }

    private suspend fun addFile(zip: ZipOutputStream, file: File, name: String): BackupManifestEntry {
        zip.putNextEntry(ZipEntry(name))
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        var size = 0L
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                zip.write(buffer, 0, count)
                digest.update(buffer, 0, count)
                size += count
            }
        }
        zip.closeEntry()
        return BackupManifestEntry(name, size, BackupManifest.hex(digest.digest()))
    }

    companion object {
        private const val MAX_SETTINGS_BYTES = 64L * 1024 * 1024

        /** 恢复输入包的硬上限，与清单允许的展开总量保持同一量级。 */
        private const val MAX_RESTORE_INPUT_BYTES = 32L * 1024 * 1024 * 1024

        /**
         * 进程中途被杀留下的临时包：超过这个时间就不再需要。
         * 留得比一次慢速上传更长（6 小时），避免另一份导出/恢复把正在传的包顺手删掉。
         */
        private const val STALE_TEMP_MILLIS = 6L * 60 * 60 * 1000

        private val CORE_ASSET_FOLDERS = listOf(FileFolders.SKILLS, FileFolders.FONTS, FileFolders.AVATARS)
        private const val TAG = "BackupManager"

        internal val ATTACHMENT_FOLDERS =
            listOf(
                FileFolders.UPLOAD,
                FileFolders.SKILLS,
                FileFolders.FONTS,
                FileFolders.MEDIA_CREATION,
                FileFolders.AVATARS
            )

        /** Backed up with their subdirectories; the other folders only contain top-level files. */
        private val NESTED_ATTACHMENT_FOLDERS = setOf(FileFolders.SKILLS, FileFolders.MEDIA_CREATION)

        // 启动次数不在 Settings 里，备份文件里仍放在 settings.json 的这个字段，和旧备份保持一致
        private const val LAUNCH_COUNT_KEY = "launchCount"

        // Apply only on archive export. Restore staging still accepts older archive formats.
        internal fun portableSettings(settings: JsonObject, includeCredentials: Boolean = false): JsonObject {
            val credentialFields = setOf(
                "apiKey", "accessKeyId", "secretAccessKey", "password", "proxyPassword",
                "privateKey", "passphrase", "credential", "oauth", "customHeaders", "headers",
                // 预制扩展的第三方凭据（微信读书 Agent API）：和 apiKey 同级，不能随「不含凭据」的备份外流。
                "wereadApiKey",
            )
            fun clean(value: JsonElement): JsonElement = when (value) {
                is JsonArray -> JsonArray(value.map(::clean))
                is JsonObject -> JsonObject(value.filterKeys { it !in credentialFields }.mapValues { (key, child) ->
                    // Tool schemas and user-authored JSON are data, not credential settings.
                    if (key in setOf("inputSchema", "parameters", "customBodies")) child else clean(child)
                })
                else -> value
            }
            val connections = setOf(
                "webDavConfig", "s3Config", "uploadS3Config", "providers", "searchServices",
                "mediaGenerationProviders", "ttsProviders", "asrProviders", "networkSetting", "mcpServers",
            )
            if (includeCredentials) {
                // 携带凭据（与上游 RikkaHub 一致）：只清空 Web 服务相关的本机设置。
                return JsonObject(settings.mapValues { (key, value) ->
                    if (key == "webServerEnabled") {
                        JsonPrimitive(false)
                    } else if (key == "webServerAccessPassword") {
                        JsonPrimitive("")
                    } else {
                        value
                    }
                })
            }
            return JsonObject(settings.mapValues { (key, value) ->
                when (key) {
                    "webServerEnabled" -> JsonPrimitive(false)
                    "webServerAccessPassword" -> JsonPrimitive("")
                    // 顶层第三方凭据：不含凭据的备份必须清空（连接组里的字段由 clean() 过滤，
                    // 顶层标量不会走到 clean()，漏了这里就等于把用户的 Key 写进备份文件）
                    "wereadApiKey" -> JsonPrimitive("")
                    "assistants" -> JsonArray((value as JsonArray).map { JsonObject(it.jsonObject - "customHeaders") })
                    in connections -> clean(value)
                    else -> value
                }
            })
        }

        private fun Json.encodeSettings(settings: Settings, launchCount: Int): String {
            val fields = encodeToJsonElement(settings).jsonObject + (LAUNCH_COUNT_KEY to JsonPrimitive(launchCount))
            return encodeToString(JsonObject(fields))
        }

        /** 备份包里的启动次数；更早的备份没有这个字段。恢复后的取值见 [CrossDeviceRestore.launchCountAfterRestore]。 */
        internal fun Json.launchCountOf(settingsJson: String): Int? =
            parseToJsonElement(settingsJson).jsonObject[LAUNCH_COUNT_KEY]?.jsonPrimitive?.intOrNull

        private fun pendingRestore(context: Context) = PendingRestore(
            root = File(context.noBackupFilesDir, "backup-restore"),
            databaseFile = context.getDatabasePath(SQLiteConfiguration.DATABASE_NAME),
            filesDir = context.filesDir,
        )

        /** Must finish before Koin, Room, SettingsStore or any background consumers are initialized. */
        suspend fun applyPendingRestore(context: Context, json: Json): Boolean =
            applyPendingRestore(context, json) { settings, launchCount ->
                SettingsStore.restoreBeforeInitialization(context, settings, launchCount)
            }

        // Explicit destination for isolated installs; production uses the context's startup settings store.
        internal suspend fun applyPendingRestore(
            context: Context,
            json: Json,
            writeSettings: suspend (Settings, Int) -> Unit,
        ): Boolean = withContext(Dispatchers.IO) {
            try {
                PartialMemoryRestore.prepare(context)
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException || error is RestoreFailedException) throw error
                val pending = File(context.noBackupFilesDir, "backup-restore/pending")
                if (!File(pending, "journal.json").exists() && !File(pending, "originals").exists()) {
                    pending.deleteRecursively()
                    throw RestoreFailedException(error)
                }
                throw error
            }
            pendingRestore(context).apply { settingsJson ->
                writeSettings(
                    json.decodeFromString<Settings>(settingsJson),
                    CrossDeviceRestore.launchCountAfterRestore(json.launchCountOf(settingsJson)),
                )
            }
        }
    }
}
