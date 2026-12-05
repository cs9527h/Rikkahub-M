package me.rerere.rikkahub.ui.activity

import me.rerere.common.util.formatExceptionForLog

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.sync.BackupManager
import me.rerere.rikkahub.data.feedback.CrashReportUploader
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.pages.backup.components.BackupDialog
import me.rerere.rikkahub.ui.hooks.writeStringPreference
import me.rerere.rikkahub.ui.theme.RikkahubTheme
import me.rerere.rikkahub.RouteActivity
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.utils.CrashHandler
import me.rerere.rikkahub.utils.CrashReport
import me.rerere.rikkahub.utils.CrashReportSanitizer
import me.rerere.rikkahub.utils.CrashStage
import me.rerere.rikkahub.utils.DiagnosticsMetrics
import org.koin.android.ext.android.inject
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.uuid.Uuid

private const val TAG = "SafeModeActivity"

// 盘上单个字段超过这么多字符才算「超大」：正常使用到不了这个量级，到了就可能在读写设置时撑爆内存
private const val LARGE_FIELD_MIN_CHARS = 5_000_000

class SafeModeActivity : ComponentActivity() {
    private val settingsStore by inject<SettingsStore>()

    // 主界面进不去时的最后一道抢救手段：只用磁盘上的库文件与设置，不要求 Room 能打开
    private val backupManager by inject<BackupManager>()

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val crashRecord = CrashHandler.getRecord(this)
        CrashHandler.clearCrashed(this)
        enableEdgeToEdge()
        setContent {
            RikkahubTheme {
                val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
                var showAssistantPicker by remember { mutableStateOf(false) }
                val largeFields by remember { settingsStore.largeStoredFieldsFlow(LARGE_FIELD_MIN_CHARS) }
                    .collectAsStateWithLifecycle(emptyList())
                var pendingClearKey by remember { mutableStateOf<String?>(null) }
                var clearing by remember { mutableStateOf(false) }
                var exporting by remember { mutableStateOf(false) }
                var importing by remember { mutableStateOf(false) }
                var showImportConfirm by remember { mutableStateOf(false) }
                var restoreStaged by remember { mutableStateOf(false) }
                var showFullStack by remember { mutableStateOf(false) }
                var showCrashConfirm by remember { mutableStateOf(false) }
                var crashUpload by remember { mutableStateOf<CrashUploadState>(CrashUploadState.Idle) }
                val busy = exporting || importing
                val scope = rememberCoroutineScope()
                val context = LocalContext.current
                val crashReport = remember(crashRecord) {
                    crashRecord?.let { record ->
                        CrashReportSanitizer.build(
                            raw = record.stackTrace,
                            stage = record.stage,
                            appVersion = BuildConfig.VERSION_NAME,
                            versionCode = BuildConfig.VERSION_CODE.toIntOrNull() ?: 0,
                            sdkMajor = android.os.Build.VERSION.SDK_INT,
                            abi = DiagnosticsMetrics.primaryAbi(),
                        )
                    }
                }
                val crashUploader = remember(context) { CrashReportUploader(context.applicationContext) }

                val exportLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("application/zip")
                ) { uri ->
                    if (uri == null) return@rememberLauncherForActivityResult
                    exporting = true
                    scope.launch {
                        try {
                            val archive = backupManager.createBackup(includeDatabase = true, includeFiles = true)
                            try {
                                withContext(Dispatchers.IO) {
                                    val output = contentResolver.openOutputStream(uri)
                                        ?: error("无法写入所选文件")
                                    output.use { out ->
                                        archive.inputStream().use { input ->
                                            val buffer = ByteArray(64 * 1024)
                                            while (true) {
                                                val count = input.read(buffer)
                                                if (count <= 0) break
                                                out.write(buffer, 0, count)
                                            }
                                        }
                                    }
                                }
                            } finally {
                                archive.delete()
                            }
                            Toast.makeText(context, getString(R.string.backup_page_backup_success), Toast.LENGTH_SHORT).show()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.e(TAG, formatExceptionForLog("SafeMode.export", e))
                            Toast.makeText(context, "导出失败：" + (e.message ?: "未知错误"), Toast.LENGTH_LONG).show()
                        } finally {
                            exporting = false
                        }
                    }
                }

                // 先校验并暂存，下次启动时在 Room 打开库之前替换；当前库已损坏也能恢复
                val importLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri == null) return@rememberLauncherForActivityResult
                    importing = true
                    scope.launch {
                        try {
                            val archive = withContext(Dispatchers.IO) {
                                File.createTempFile("safe_mode_restore_", ".zip", cacheDir).also { file ->
                                    try {
                                        val input = contentResolver.openInputStream(uri)
                                            ?: error("无法读取所选文件")
                                        input.use { stream ->
                                            file.outputStream().use { out ->
                                                val buffer = ByteArray(64 * 1024)
                                                while (true) {
                                                    val count = stream.read(buffer)
                                                    if (count <= 0) break
                                                    out.write(buffer, 0, count)
                                                }
                                            }
                                        }
                                    } catch (e: Throwable) {
                                        file.delete()
                                        throw e
                                    }
                                }
                            }
                            try {
                                backupManager.stageRestore(archive, includeDatabase = true, includeFiles = true)
                            } finally {
                                archive.delete()
                            }
                            restoreStaged = true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.e(TAG, formatExceptionForLog("SafeMode.import", e))
                            val message = e.message ?: "未知错误"
                            Toast.makeText(
                                context,
                                "导入失败：$message",
                                Toast.LENGTH_LONG,
                            ).show()
                        } finally {
                            importing = false
                        }
                    }
                }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    topBar = {
                        TopAppBar(title = { Text(stringResource(R.string.safe_mode_title)) })
                    }
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(RmSpace.Lg.value),
                        verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)
                    ) {
                        Text(
                            text = stringResource(
                                if (crashRecord?.stage == CrashStage.RUNTIME) {
                                    R.string.safe_mode_description_runtime
                                } else {
                                    R.string.safe_mode_description
                                }
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Text(
                            text = stringResource(
                                R.string.safe_mode_current_assistant,
                                settings.getCurrentAssistant().name.ifEmpty { stringResource(R.string.safe_mode_default_assistant) }),
                            style = MaterialTheme.typography.bodyLarge,
                        )

                        Button(
                            onClick = {
                                startActivity(Intent(this@SafeModeActivity, RouteActivity::class.java))
                                finish()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.safe_mode_enter_app))
                        }

                        OutlinedButton(
                            onClick = { showAssistantPicker = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.safe_mode_switch_assistant))
                        }

                        OutlinedButton(
                            onClick = {
                                val timestamp = LocalDateTime.now()
                                    .format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
                                exportLauncher.launch("Rikkahub-M-backup-$timestamp.zip")
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                stringResource(
                                    if (exporting) R.string.backup_page_exporting else R.string.backup_page_export_desc
                                )
                            )
                        }

                        OutlinedButton(
                            onClick = { showImportConfirm = true },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                stringResource(
                                    if (importing) R.string.backup_page_importing else R.string.backup_page_import_desc
                                )
                            )
                        }

                        if (largeFields.isNotEmpty()) {
                            CardGroup(
                                modifier = Modifier.fillMaxWidth(),
                                title = { Text("Oversized data") },
                            ) {
                                largeFields.forEach { (key, chars) ->
                                    item(
                                        headlineContent = { Text(storedFieldLabel(key)) },
                                        supportingContent = {
                                            Text("%.1f million characters".format(chars / 1_000_000f))
                                        },
                                        trailingContent = {
                                            FilledTonalButton(
                                                onClick = { pendingClearKey = key },
                                                enabled = !clearing,
                                            ) {
                                                Text("Clear")
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        if (crashRecord != null && crashReport != null) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
                                ) {
                                    Text(
                                        text = stringResource(R.string.safe_mode_crash_report),
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        text = crashRecord.stage.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                                    OutlinedButton(onClick = { copyToClipboard(context, crashRecord.stackTrace) }) {
                                        Text(stringResource(R.string.safe_mode_copy))
                                    }
                                    OutlinedButton(onClick = { showFullStack = true }) {
                                        Text("查看全文")
                                    }
                                }
                                Button(
                                    onClick = { showCrashConfirm = true },
                                    enabled = crashUpload !is CrashUploadState.Uploading,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        if (crashUpload is CrashUploadState.Uploading) "正在上传…"
                                        else "上传崩溃报告"
                                    )
                                }
                                when (val state = crashUpload) {
                                    is CrashUploadState.Done -> Text(
                                        text = "已提交：${state.publicId}。可在「设置 → 帮助与反馈 → 我的」查看进度或删除。",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    is CrashUploadState.Failed -> {
                                        Text(
                                            text = "上传失败：${state.message}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                        TextButton(onClick = { showCrashConfirm = true }) { Text("重试") }
                                    }
                                    else -> Unit
                                }
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                                    )
                                ) {
                                    // 自动换行 + 可选择：长异常信息不再被横向裁掉，也不用左右拖
                                    SelectionContainer {
                                        Text(
                                            text = crashRecord.stackTrace,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(RmSpace.Md.value)
                                                .verticalScroll(rememberScrollState()),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = FontFamily.Monospace,
                                            softWrap = true,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (showImportConfirm) {
                    AlertDialog(
                        onDismissRequest = { showImportConfirm = false },
                        title = { Text(stringResource(R.string.backup_page_local_backup_import)) },
                        text = { Text(stringResource(R.string.backup_page_import_overwrite_confirm)) },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showImportConfirm = false
                                    importLauncher.launch(arrayOf("application/zip"))
                                }
                            ) { Text(stringResource(R.string.confirm)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { showImportConfirm = false }) {
                                Text(stringResource(R.string.cancel))
                            }
                        },
                    )
                }

                if (restoreStaged) {
                    BackupDialog()
                }

                if (showFullStack && crashRecord != null) {
                    AlertDialog(
                        onDismissRequest = { showFullStack = false },
                        title = { Text("完整崩溃堆栈") },
                        text = {
                            Box(
                                modifier = Modifier
                                    .heightIn(max = RmTheme.sizes.sheetMaxHeight.dp)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = crashRecord.stackTrace,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                copyToClipboard(context, crashRecord.stackTrace)
                                showFullStack = false
                            }) { Text(stringResource(R.string.safe_mode_copy)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { showFullStack = false }) {
                                Text(stringResource(R.string.cancel))
                            }
                        },
                    )
                }

                if (showCrashConfirm && crashReport != null) {
                    AlertDialog(
                        onDismissRequest = { showCrashConfirm = false },
                        title = { Text("上传崩溃报告？") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                                Text(
                                    text = CrashReportUploader.privacyNotice(crashReport.appVersion),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Text("将提交的内容（已脱敏）：", style = MaterialTheme.typography.labelSmall)
                                Box(
                                    modifier = Modifier
                                        .heightIn(max = RmTheme.sizes.multilineEditorHeightWide.dp)
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    Text(
                                        text = crashReport.body(),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                showCrashConfirm = false
                                crashUpload = CrashUploadState.Uploading
                                scope.launch {
                                    crashUploader.upload(crashReport).fold(
                                        onSuccess = { receipt ->
                                            crashUpload = CrashUploadState.Done(receipt.publicId)
                                            Toast.makeText(context, receipt.hint, Toast.LENGTH_LONG).show()
                                        },
                                        onFailure = { error ->
                                            crashUpload = CrashUploadState.Failed(
                                                error.message ?: "未知错误"
                                            )
                                        },
                                    )
                                }
                            }) { Text("确认上传") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showCrashConfirm = false }) {
                                Text(stringResource(R.string.cancel))
                            }
                        },
                    )
                }

                pendingClearKey?.let { key ->
                    AlertDialog(
                        onDismissRequest = { pendingClearKey = null },
                        title = { Text("Clear ${storedFieldLabel(key)}?") },
                        text = {
                            Text(
                                "This data is large enough to make the app run out of memory. " +
                                    "Clearing resets it to the default and cannot be undone."
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    pendingClearKey = null
                                    clearing = true
                                    scope.launch {
                                        try {
                                            settingsStore.resetStoredField(key)
                                        } finally {
                                            clearing = false
                                        }
                                    }
                                }
                            ) {
                                Text("Clear", color = MaterialTheme.colorScheme.error)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingClearKey = null }) { Text("Cancel") }
                        },
                    )
                }

                if (showAssistantPicker) {
                    AssistantPickerSheet(
                        settings = settings,
                        onAssistantSelected = { assistantId ->
                            scope.launch { settingsStore.selectAssistant(assistantId) }
                            context.writeStringPreference("lastConversationId", null)
                            showAssistantPicker = false
                        },
                        onDismiss = { showAssistantPicker = false }
                    )
                }
            }
        }
    }
}

// 认得的 key 显示成界面上的名字，其余直接显示 key
@Composable
private fun storedFieldLabel(key: String): String = when (key) {    SettingsStore.LOREBOOKS.name -> stringResource(R.string.prompt_page_lorebook_tab)
    SettingsStore.ASSISTANTS.name -> stringResource(R.string.safe_mode_assistants)
    else -> key
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssistantPickerSheet(
    settings: Settings,
    onAssistantSelected: (Uuid) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    var selectedTagIds by remember { mutableStateOf(emptySet<Uuid>()) }
    val filteredAssistants = remember(settings.assistants, selectedTagIds) {
        if (selectedTagIds.isEmpty()) settings.assistants
        else settings.assistants.filter { it.tags.any { id -> id in selectedTagIds } }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.8f)
                .padding(RmSpace.Lg.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)
        ) {
            Text(
                text = stringResource(R.string.safe_mode_assistants),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = RmSpace.Sm.value)
            )

            if (settings.assistantTags.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                    contentPadding = PaddingValues(bottom = RmSpace.Sm.value)
                ) {
                    items(settings.assistantTags, key = { it.id }) { tag ->
                        FilterChip(
                            onClick = {
                                selectedTagIds = if (tag.id in selectedTagIds) {
                                    selectedTagIds - tag.id
                                } else {
                                    selectedTagIds + tag.id
                                }
                            },
                            label = { Text(tag.name) },
                            selected = tag.id in selectedTagIds,
                            shape = RoundedCornerShape(50),
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            ) {
                items(filteredAssistants, key = { it.id }) { assistant ->
                    val checked = assistant.id == settings.assistantId
                    Card(
                        onClick = {
                            scope.launch {
                                sheetState.hide()
                                onAssistantSelected(assistant.id)
                            }
                        },
                        modifier = Modifier.animateItem(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = if (checked) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surface,
                            contentColor = if (checked) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Text(
                            text = assistant.name.ifEmpty { stringResource(R.string.safe_mode_default_assistant) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(RmSpace.Lg.value),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
    }
}

private sealed interface CrashUploadState {
    data object Idle : CrashUploadState
    data object Uploading : CrashUploadState
    data class Done(val publicId: String) : CrashUploadState
    data class Failed(val message: String) : CrashUploadState
}

private fun copyToClipboard(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    manager.setPrimaryClip(ClipData.newPlainText("crash", text))
    Toast.makeText(context, "已复制崩溃堆栈", Toast.LENGTH_SHORT).show()
}
