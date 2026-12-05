package me.rerere.rikkahub.ui.pages.backup

import android.util.Log
import kotlinx.coroutines.CancellationException
import me.rerere.common.util.formatExceptionForLog
import me.rerere.rikkahub.ui.components.runUiOperation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid
import kotlinx.coroutines.withContext
import me.rerere.ai.provider.ProviderSetting
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.FileExport
import me.rerere.hugeicons.stroke.FileZip
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.Settings02
import me.rerere.hugeicons.stroke.SmartPhone01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.BackupReminderConfig
import me.rerere.rikkahub.data.datastore.BackupTarget
import me.rerere.rikkahub.data.datastore.WebDavConfig
import me.rerere.rikkahub.data.sync.S3BackupItem
import me.rerere.rikkahub.data.sync.webdav.WebDavBackupItem
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.CardGroupValue
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.ui.components.ui.s3ConnectionItems
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.pages.backup.components.BackupDialog
import me.rerere.rikkahub.ui.pages.backup.components.backupContentItem
import me.rerere.rikkahub.ui.pages.backup.components.webDavPlaintextWarningColors
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.UiState
import me.rerere.rikkahub.utils.fileSizeToString
import me.rerere.rikkahub.utils.toLocalDateTime
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.time.Instant
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import me.rerere.rikkahub.ui.theme.RmSpace


private val IntervalOptions = listOf(6, 12, 24, 72)
private val RetentionOptions = listOf(0, 5, 10, 20)
private val RestoreSections = listOf(BackupTarget.LOCAL, BackupTarget.WEBDAV, BackupTarget.S3)

@Composable
private fun BackupTarget.labelRes(): Int = when (this) {
    BackupTarget.LOCAL -> R.string.backup_page_target_local
    BackupTarget.WEBDAV -> R.string.backup_page_webdav
    BackupTarget.S3 -> R.string.backup_page_s3
}

/**
 * 单页「备份与恢复」：状态、立即备份、恢复、自动备份开关、存储位置、备份记录、高级设置。
 * 日常流程不出现任何备份口令输入框；旧口令归档只在恢复旧文件时弹一次。
 */
@Composable
fun BackupPage(vm: BackupVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val config = settings.backupReminderConfig
    val target = config.backupTarget
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val resources = LocalResources.current
    val webDavItems by vm.webDavBackupItems.collectAsStateWithLifecycle()
    val s3Items by vm.s3BackupItems.collectAsStateWithLifecycle()

    var busy by remember { mutableStateOf(false) }
    var busyLabel by remember { mutableStateOf(resources.getString(R.string.backup_page_busy_backing_up)) }
    var restoreFraction by remember { mutableStateOf<Float?>(null) }
    var showProgress by remember { mutableStateOf(false) }
    var showRestart by remember { mutableStateOf(false) }
    var showStorage by remember { mutableStateOf(false) }
    var showRecords by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var restoringName by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<Pair<String, (suspend () -> Unit)?>?>(null) }

    fun toast(message: String, error: Boolean = false) {
        toaster.show(message, type = if (error) ToastType.Error else ToastType.Success)
    }

    val createLocalBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            restoreFraction = null
            busyLabel = resources.getString(R.string.backup_page_busy_packing)
            runUiOperation("Backup.exportLocal", { Log.e("BackupPage", it) }, { busy = false }) {
                val export = vm.exportToFile()
                try {
                    // 200MB 级的包写到 SAF 上必须离开主线程：原来这段同步 copy 直接把界面冻住，
                    // 用户看到的就是「一直显示备份中，然后不动了」。
                    busyLabel = resources.getString(R.string.backup_page_busy_writing)
                    withContext(Dispatchers.IO) {
                        requireNotNull(context.contentResolver.openOutputStream(uri)) { "无法写入所选位置" }
                            .use { out -> FileInputStream(export).use { copyTo(out, it) } }
                    }
                    vm.recordLocalExportSuccess()
                } finally {
                    export.delete()
                }
            }.onSuccess { toast(resources.getString(R.string.backup_page_saved)) }
                .onFailure { toast(resources.getString(R.string.backup_page_failed_prefix, it.message ?: resources.getString(R.string.backup_page_unknown_error)), error = true) }
            busy = false
        }
    }

    val pickLocalBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            restoreFraction = null
            busyLabel = resources.getString(R.string.backup_page_busy_restoring)
            try {
                vm.restoreFromStream({ context.contentResolver.openInputStream(uri) }) { done, total ->
                    if (total > 0) {
                        val next = (done.toFloat() / total).coerceIn(0f, 1f)
                        // 只在变化 >=1% 时更新，避免每 64KB 触发一次重组
                        if (restoreFraction == null || kotlin.math.abs(next - restoreFraction!!) >= 0.01f) {
                            restoreFraction = next
                        }
                    }
                }
                toast(resources.getString(R.string.backup_page_restore_success))
                showRestart = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("BackupPage", formatExceptionForLog("Backup.restoreLocal", e))
                toast(resources.getString(R.string.backup_page_restore_failed, e.message ?: resources.getString(R.string.backup_page_unknown_error)), error = true)
            } finally {
                busy = false
            }
        }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.backup_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = RmSpace.Lg.value, vertical = RmSpace.Sm.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Lg.value),
        ) {
            CardGroup {
                item(
                    leadingContent = { CardGroupIcon(HugeIcons.Clock01) },
                    headlineContent = { Text(stringResource(R.string.backup_page_status)) },
                    supportingContent = {
                        Column {
                            Text(
                                if (config.lastBackupTime == 0L) {
                                    stringResource(R.string.backup_page_reminder_no_record)
                                } else {
                                    stringResource(R.string.backup_page_last_backup_prefix, Instant.ofEpochMilli(config.lastBackupTime).toLocalDateTime().toString())
                                }
                            )
                            Text(stringResource(R.string.backup_page_storage_prefix, stringResource(target.labelRes())))
                            if (config.lastAutoBackupError.isNotBlank()) {
                                Text(stringResource(R.string.backup_page_last_auto_error_prefix, config.lastAutoBackupError))
                            }
                        }
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
            ) {
                Button(
                    onClick = {
                        if (busy) return@Button
                        when (target) {
                            BackupTarget.LOCAL -> createLocalBackup.launch(
                                "Rikkahub-M-backup-${System.currentTimeMillis()}.zip"
                            )
                            else -> scope.launch {
                                busy = true
                                runUiOperation("Backup.upload", { Log.e("BackupPage", it) }, { busy = false }) { vm.backupNow(target) }
                                    .onSuccess {
                                        toast(resources.getString(R.string.backup_page_backup_success))
                                        vm.loadBackupFileItems()
                                        vm.loadS3BackupFileItems()
                                    }
                                    .onFailure { toast(resources.getString(R.string.backup_page_failed_prefix, it.message ?: resources.getString(R.string.backup_page_unknown_error)), error = true) }
                                busy = false
                            }
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) { Text(if (busy) busyLabel else stringResource(R.string.backup_page_backup_now)) }
                FilledTonalButton(
                    onClick = {
                        vm.loadBackupFileItems()
                        vm.loadS3BackupFileItems()
                        showRecords = true
                    },
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.backup_page_restore_backup)) }
            }

            CardGroup {
                switchItem(
                    checked = config.autoBackupOnAppLifecycle,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            vm.setAutoBackupEnabled(enabled)
                            toast(resources.getString(if (enabled) R.string.backup_page_auto_on else R.string.backup_page_auto_off))
                        }
                    },
                    headlineContent = { Text(stringResource(R.string.backup_page_auto_backup)) },
                    supportingContent = { Text(stringResource(R.string.backup_page_auto_desc)) },
                )
                item(
                    onClick = { showStorage = true },
                    leadingContent = { CardGroupIcon(HugeIcons.SmartPhone01) },
                    headlineContent = { Text(stringResource(R.string.backup_page_storage_location)) },
                    supportingContent = { Text(stringResource(target.labelRes())) },
                )
                item(
                    onClick = {
                        vm.loadBackupFileItems()
                        vm.loadS3BackupFileItems()
                        showRecords = true
                    },
                    leadingContent = { CardGroupIcon(HugeIcons.FileZip) },
                    headlineContent = { Text(stringResource(R.string.backup_page_records)) },
                    supportingContent = { Text(stringResource(R.string.backup_page_records_desc)) },
                )
                item(
                    onClick = { showImport = true },
                    leadingContent = { CardGroupIcon(HugeIcons.Folder01) },
                    headlineContent = { Text(stringResource(R.string.backup_page_import_other)) },
                    supportingContent = { Text(stringResource(R.string.backup_page_import_other_desc)) },
                )
                item(
                    onClick = { showAdvanced = true },
                    leadingContent = { CardGroupIcon(HugeIcons.Settings02) },
                    headlineContent = { Text(stringResource(R.string.backup_page_advanced)) },
                    supportingContent = { Text(stringResource(R.string.backup_page_advanced_desc)) },
                )
            }
        }
    }

    if (showStorage) {
        StorageSheet(
            vm = vm,
            target = target,
            onSelect = { selected ->
                vm.updateSettings { it.copy(backupReminderConfig = it.backupReminderConfig.copy(backupTarget = selected)) }
            },
            onRestoreLocal = {
                showStorage = false
                pickLocalBackup.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
            },
            onDismiss = { showStorage = false },
        )
    }

    if (busy) {
        // 不用整屏铺色：一个带百分比的小对话框，背景页面保持可见
        AlertDialog(
            onDismissRequest = { /* 进行中不可点掉，避免半成品 */ },
            title = { Text(busyLabel) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    val fraction = restoreFraction
                    if (fraction != null) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text("${(fraction * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Text(
                        stringResource(R.string.backup_page_busy_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {},
        )
    }

    if (showRecords) {
        RecordsSheet(
            vm = vm,
            target = target,
            webDavItems = webDavItems,
            s3Items = s3Items,
            restoringName = restoringName,
            onLocalRestore = {
                showRecords = false
                pickLocalBackup.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
            },
            onRestore = { action ->
                restoringName = "restoring"
                showRecords = false
                scope.launch {
                    busy = true
                    busyLabel = resources.getString(R.string.backup_page_busy_downloading)
                    try {
                        action()
                        toast(resources.getString(R.string.backup_page_restore_success))
                        showRecords = false
                        showRestart = true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("BackupPage", formatExceptionForLog("Backup.restoreRemote", e))
                        toast(resources.getString(R.string.backup_page_restore_failed, e.message ?: resources.getString(R.string.backup_page_unknown_error)), error = true)
                    } finally {
                        restoringName = null
                        busy = false
                    }
                }
            },
            onDelete = { name, action ->
                deleteTarget = name to action
            },
            onDismiss = { showRecords = false },
        )
    }

    if (showAdvanced) {
        AdvancedSheet(
            vm = vm,
            onDismiss = { showAdvanced = false },
        )
    }

    if (showImport) {
        ImportSheet(
            vm = vm,
            onDone = { showImport = false },
            onRestart = { showImport = false; showRestart = true },
        )
    }

    deleteTarget?.let { (name, action) ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.backup_page_delete_title)) },
            text = { Text(stringResource(R.string.backup_page_delete_confirm, name)) },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    action?.let { runDelete ->
                        scope.launch {
                            runUiOperation("Backup.deleteRemote", { Log.e("BackupPage", it) }) { runDelete() }
                                .onSuccess {
                                    toast(resources.getString(R.string.backup_page_deleted))
                                    vm.loadBackupFileItems()
                                    vm.loadS3BackupFileItems()
                                }
                                .onFailure { toast(resources.getString(R.string.backup_page_delete_failed_prefix, it.message ?: resources.getString(R.string.backup_page_unknown_error)), error = true) }
                        }
                    }
                }) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (showRestart) {
        BackupDialog()
    }
}

@Composable
private fun StorageSheet(
    vm: BackupVM,
    target: BackupTarget,
    onSelect: (BackupTarget) -> Unit,
    onRestoreLocal: () -> Unit,
    onDismiss: () -> Unit,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val resources = LocalResources.current
    var testing by remember { mutableStateOf(false) }
    // CardGroup 的 item/formItem 是普通 DSL，不是 @Composable 上下文：MaterialTheme 和
    // ListItemDefaults.colors 都只能在组合期取，所以在这里先算好再传进去。
    val plaintextWarningColors = webDavPlaintextWarningColors(MaterialTheme.colorScheme)
    val plaintextWarningItemColors = ListItemDefaults.colors(containerColor = plaintextWarningColors.container)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = RmSpace.Lg.value, vertical = RmSpace.Sm.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Lg.value),
        ) {
            Text(stringResource(R.string.backup_page_storage_location), style = MaterialTheme.typography.titleLarge)
            CardGroup {
                RestoreSections.forEach { option ->
                    item(
                        onClick = { onSelect(option) },
                        leadingContent = { CardGroupIcon(HugeIcons.SmartPhone01) },
                        headlineContent = { Text(stringResource(option.labelRes())) },
                        supportingContent = { Text(stringResource(if (option == target) R.string.backup_page_in_use else R.string.backup_page_tap_switch)) },
                    )
                }
            }

            when (target) {
                BackupTarget.LOCAL -> Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    Text(stringResource(R.string.backup_page_local_desc))
                    Text(
                        stringResource(R.string.backup_page_local_full_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(onClick = onRestoreLocal) { Text(stringResource(R.string.backup_page_restore_local_file)) }
                    Text(
                        stringResource(R.string.backup_page_upstream_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = onRestoreLocal) { Text(stringResource(R.string.backup_page_import_upstream)) }
                }
                BackupTarget.WEBDAV -> CardGroup(title = { Text("WebDAV") }) {
                    // 明文地址 + Basic 认证 = 口令在局域网上裸奔，这里显式提示而不是静默拦下
                    val webDavUrl = settings.webDavConfig.url
                    val plaintextWarning = webDavUrl.startsWith("http://", ignoreCase = true) &&
                        settings.webDavConfig.password.isNotBlank()
                    formItem(headlineContent = { Text(stringResource(R.string.backup_page_webdav_url)) }) {
                        OutlinedTextField(
                            value = webDavUrl,
                            onValueChange = { value -> vm.updateSettings { it.copy(webDavConfig = it.webDavConfig.copy(url = value.trim())) } },
                            singleLine = true,
                            placeholder = { Text("https://dav.example.com") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (plaintextWarning) {
                        item(
                            colors = plaintextWarningItemColors,
                            headlineContent = {
                                Text(
                                    text = stringResource(R.string.backup_page_plaintext_warning),
                                    color = plaintextWarningColors.text,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            },
                        )
                    }
                    formItem(headlineContent = { Text(stringResource(R.string.backup_page_username)) }) {
                        OutlinedTextField(
                            value = settings.webDavConfig.username,
                            onValueChange = { value -> vm.updateSettings { it.copy(webDavConfig = it.webDavConfig.copy(username = value.trim())) } },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    formItem(headlineContent = { Text(stringResource(R.string.backup_page_password)) }) {
                        OutlinedTextField(
                            value = settings.webDavConfig.password,
                            onValueChange = { value -> vm.updateSettings { it.copy(webDavConfig = it.webDavConfig.copy(password = value)) } },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    formItem(headlineContent = { Text(stringResource(R.string.backup_page_webdav_path)) }) {
                        OutlinedTextField(
                            value = settings.webDavConfig.path,
                            onValueChange = { value -> vm.updateSettings { it.copy(webDavConfig = it.webDavConfig.copy(path = value.trim())) } },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    item(
                        onClick = {
                            scope.launch {
                                testing = true
                                runUiOperation("Backup.testWebDav", { Log.w("BackupPage", it) }, { testing = false }) { vm.testWebDav() }
                                    .onSuccess { toaster.show(resources.getString(R.string.backup_page_connection_success), type = ToastType.Success) }
                                    .onFailure { toaster.show(resources.getString(R.string.backup_page_connection_failed, it.message ?: ""), type = ToastType.Error) }
                                testing = false
                            }
                        },
                        headlineContent = { Text(if (testing) stringResource(R.string.backup_page_testing) else stringResource(R.string.backup_page_test_connection)) },
                    )
                }
                BackupTarget.S3 -> CardGroup(title = { Text("S3") }) {
                    s3ConnectionItems(settings.s3Config) { cfg -> vm.updateSettings { it.copy(s3Config = cfg) } }
                    item(
                        onClick = {
                            scope.launch {
                                testing = true
                                runUiOperation("Backup.testS3", { Log.w("BackupPage", it) }, { testing = false }) { vm.testS3() }
                                    .onSuccess { toaster.show(resources.getString(R.string.backup_page_connection_success), type = ToastType.Success) }
                                    .onFailure { toaster.show(resources.getString(R.string.backup_page_connection_failed, it.message ?: ""), type = ToastType.Error) }
                                testing = false
                            }
                        },
                        headlineContent = { Text(if (testing) stringResource(R.string.backup_page_testing) else stringResource(R.string.backup_page_test_connection)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordsSheet(
    vm: BackupVM,
    target: BackupTarget,
    webDavItems: UiState<List<WebDavBackupItem>>,
    s3Items: UiState<List<S3BackupItem>>,
    restoringName: String?,
    onLocalRestore: () -> Unit,
    onRestore: (suspend () -> Unit) -> Unit,
    onDelete: (String, suspend () -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val resources = LocalResources.current
    var section by remember { mutableStateOf(target) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = RmSpace.Lg.value, vertical = RmSpace.Sm.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
        ) {
            Text(stringResource(R.string.backup_page_restore_backup), style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                RestoreSections.forEach { option ->
                    FilledTonalButton(onClick = { section = option }) {
                        Text(stringResource(option.labelRes()) + if (section == option) " ●" else "")
                    }
                }
            }
            when (section) {
                BackupTarget.LOCAL -> Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    Text(stringResource(R.string.backup_page_restore_file_hint))
                    Button(onClick = onLocalRestore, enabled = restoringName == null) { Text(stringResource(R.string.backup_page_pick_file)) }
                }
                BackupTarget.WEBDAV -> BackupList(
                    state = webDavItems,
                    restoringName = restoringName,
                    describe = { "${it.displayName}" to "${it.size.fileSizeToString()} · ${it.lastModified.toLocalDateTime()}" },
                    onRestore = { item -> onRestore { vm.restore(item) } },
                    onDelete = { item -> onDelete(item.displayName) { vm.deleteWebDavBackupFile(item) } },
                )
                BackupTarget.S3 -> BackupList(
                    state = s3Items,
                    restoringName = restoringName,
                    describe = { "${it.displayName}" to "${it.size.fileSizeToString()} · ${it.lastModified.toLocalDateTime()}" },
                    onRestore = { item -> onRestore { vm.restoreFromS3(item) } },
                    onDelete = { item -> onDelete(item.displayName) { vm.deleteS3BackupFile(item) } },
                )
            }
        }
    }
}

@Composable
private fun <T> BackupList(
    state: UiState<List<T>>,
    restoringName: String?,
    describe: (T) -> Pair<String, String>,
    onRestore: (T) -> Unit,
    onDelete: (T) -> Unit,
) {
    when (state) {
        is UiState.Success -> if (state.data.isEmpty()) {
            Text(stringResource(R.string.backup_page_no_records))
        } else {
            state.data.forEach { item ->
                val (name, detail) = describe(item)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = RmSpace.Xs.value),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.titleSmall)
                        Text(detail, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { onRestore(item) }, enabled = restoringName == null) { Text(stringResource(R.string.backup_page_restore)) }
                    TextButton(onClick = { onDelete(item) }, enabled = restoringName == null) { Text(stringResource(R.string.common_delete)) }
                }
            }
        }
        is UiState.Error -> Text(stringResource(R.string.backup_page_list_failed_prefix, state.error.message ?: resources.getString(R.string.backup_page_network_error)))
        else -> Text(stringResource(R.string.backup_page_loading))
    }
}

@Composable
private fun AdvancedSheet(
    vm: BackupVM,
    onDismiss: () -> Unit,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val config = settings.backupReminderConfig
    val items by vm.localBackupItems.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val resources = LocalResources.current
    fun toast(message: String, error: Boolean = false) {
        toaster.show(message, type = if (error) ToastType.Error else ToastType.Success)
    }
    fun update(block: (BackupReminderConfig) -> BackupReminderConfig) {
        vm.updateSettings { it.copy(backupReminderConfig = block(it.backupReminderConfig)) }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = RmSpace.Lg.value, vertical = RmSpace.Sm.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Lg.value),
        ) {
            Text(stringResource(R.string.backup_page_advanced), style = MaterialTheme.typography.titleLarge)
            CardGroup(title = { Text(stringResource(R.string.backup_page_scope)) }) {
                backupContentItem(
                    options = WebDavConfig.BackupItem.entries,
                    selected = items,
                    onChange = { vm.updateLocalBackupItems(it) },
                ) { item -> stringResource(if (item == WebDavConfig.BackupItem.DATABASE) R.string.backup_page_scope_db else R.string.backup_page_scope_files) }
            }
            CardGroup(title = { Text(stringResource(R.string.backup_page_credentials)) }) {
                // 默认保持 0.9.16 以来的行为：带凭据，换机不用重配
                switchItem(
                    checked = config.includeCredentialsInBackup,
                    onCheckedChange = { include ->
                        update { it.copy(excludeCredentialsFromBackup = !include) }
                    },
                    headlineContent = { Text(stringResource(R.string.backup_page_include_credentials)) },
                    supportingContent = {
                        Text(stringResource(R.string.backup_page_include_credentials_desc))
                    },
                )
            }
            CardGroup(title = { Text(stringResource(R.string.backup_page_auto_backup)) }) {
                formItem(
                    headlineContent = { Text(stringResource(R.string.backup_page_auto_settings_interval)) },
                    trailingContent = { CardGroupValue(resources.getString(R.string.backup_page_hours, config.autoSettingsIntervalHours)) },
                ) {
                    ConnectedChoiceButtons(
                        options = IntervalOptions,
                        selected = config.autoSettingsIntervalHours,
                        onSelect = { hours -> update { it.copy(autoSettingsIntervalHours = hours) } },
                    ) { hours, selected -> ConnectedChoiceLabel(hours.toString(), selected) }
                }
                formItem(
                    headlineContent = { Text(stringResource(R.string.backup_page_auto_chats_interval)) },
                    trailingContent = { CardGroupValue(resources.getString(R.string.backup_page_hours, config.autoChatsIntervalHours)) },
                ) {
                    ConnectedChoiceButtons(
                        options = IntervalOptions,
                        selected = config.autoChatsIntervalHours,
                        onSelect = { hours -> update { it.copy(autoChatsIntervalHours = hours) } },
                    ) { hours, selected -> ConnectedChoiceLabel(hours.toString(), selected) }
                }
                formItem(
                    headlineContent = { Text(stringResource(R.string.backup_page_auto_retention)) },
                    trailingContent = {
                        CardGroupValue(if (config.autoRetainVersions == 0) stringResource(R.string.backup_page_retain_all) else stringResource(R.string.backup_page_retain_n, config.autoRetainVersions))
                    },
                ) {
                    ConnectedChoiceButtons(
                        options = RetentionOptions,
                        selected = config.autoRetainVersions,
                        onSelect = { keep -> update { it.copy(autoRetainVersions = keep) } },
                    ) { keep, selected -> ConnectedChoiceLabel(if (keep == 0) stringResource(R.string.backup_page_all) else keep.toString(), selected) }
                }
            }
        }
    }
}

@Composable
private fun ImportSheet(
    vm: BackupVM,
    onDone: () -> Unit,
    onRestart: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val resources = LocalResources.current
    var type by remember { mutableStateOf("chatbox") }
    var busy by remember { mutableStateOf(false) }
    var cherryPreview by remember { mutableStateOf<List<ProviderSetting>?>(null) }
    var cherryFile by remember { mutableStateOf<File?>(null) }
    var chatboxPreview by remember { mutableStateOf<ChatboxPreviewDraft?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val chosenType = type
        scope.launch {
            busy = true
            if (chosenType == "cherry") {
                val temp = File.createTempFile("cherry-preview-", ".zip", context.cacheDir)
                runUiOperation("Backup.previewCherryStudio", { Log.e("BackupPage", it) }, { busy = false }) {
                    withContext(Dispatchers.IO) {
                        requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                            FileOutputStream(temp).use { copyTo(it, input) }
                        }
                        vm.previewCherryStudioProviders(temp)
                    }
                }.onSuccess {
                    cherryFile = temp
                    cherryPreview = it
                    if (it.isEmpty()) toaster.show(resources.getString(R.string.backup_page_no_new_provider))
                }.onFailure {
                    temp.delete()
                    toaster.show(resources.getString(R.string.backup_page_cherry_read_failed), type = ToastType.Error)
                }
                return@launch
            }
            if (chosenType == "chatbox") {
                // 先只读预览，让用户看清会导入哪些会话与供应商，再执行写入。
                runUiOperation("Backup.previewChatbox", { Log.e("BackupPage", it) }, { busy = false }) {
                    withContext(Dispatchers.IO) {
                        val temp = File(context.cacheDir, "chatbox_${System.currentTimeMillis()}.zip")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(temp).use { copyTo(it, input) }
                        }
                        val preview = vm.previewChatbox(temp)
                        ChatboxPreviewDraft(temp, preview)
                    }
                }.onSuccess { draft ->
                    if (draft.preview.sessions.isEmpty() && draft.preview.providers.isEmpty()) {
                        draft.file.delete()
                        toaster.show(resources.getString(R.string.backup_page_import_empty))
                    } else {
                        chatboxPreview = draft
                    }
                }.onFailure {
                    toaster.show(resources.getString(R.string.backup_page_chatbox_read_failed), type = ToastType.Error)
                }
                return@launch
            }
            runUiOperation("Backup.import", { Log.e("BackupPage", it) }, { busy = false }) {
                when (chosenType) {
                    "chatbox" -> error("Chatbox import must be confirmed in the preview dialog")
                    "deepseek" -> vm.restoreFromDeepSeek(uri)
                    "upstream" -> vm.restoreFromStream({ context.contentResolver.openInputStream(uri) })
                    else -> error("Unsupported backup type")
                }
            }.onSuccess {
                toaster.show(resources.getString(R.string.backup_page_import_done), type = ToastType.Success)
                if (chosenType != "deepseek") onRestart() else onDone()
            }.onFailure {
                toaster.show(resources.getString(R.string.backup_page_import_failed_prefix, it.message ?: resources.getString(R.string.backup_page_unknown_error)), type = ToastType.Error)
            }
            busy = false
        }
    }
    ModalBottomSheet(
        onDismissRequest = { if (!busy && cherryPreview == null) onDone() },
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = RmSpace.Lg.value).padding(bottom = RmSpace.Xxxl.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
        ) {
            Text(stringResource(R.string.backup_page_import_other), style = MaterialTheme.typography.titleLarge)
            CardGroup {
                listOf(
                    "chatbox" to R.string.backup_page_import_chatbox,
                    "deepseek" to R.string.backup_page_import_deepseek,
                    "cherry" to R.string.backup_page_import_cherry,
                    "upstream" to R.string.backup_page_import_upstream_label,
                ).forEach { (key, labelRes) ->
                    item(
                        onClick = { type = key },
                        headlineContent = { Text(stringResource(labelRes)) },
                        supportingContent = { Text(if (type == key) stringResource(R.string.backup_page_selected) else stringResource(R.string.backup_page_tap_select)) },
                    )
                }
            }
            Button(
                onClick = { picker.launch(arrayOf("application/zip", "application/json", "*/*")) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (busy) stringResource(R.string.backup_page_processing) else if (type == "cherry") stringResource(R.string.backup_page_pick_preview) else stringResource(R.string.backup_page_pick_import)) }
        }
    }
    chatboxPreview?.let { draft ->
        ChatboxImportPreviewDialog(
            preview = draft.preview,
            busy = busy,
            onDismiss = {
                if (!busy) {
                    draft.file.delete()
                    chatboxPreview = null
                }
            },
            onConfirm = { conversationIds, providerIds ->
                if (!busy) {
                    busy = true
                    scope.launch {
                        runUiOperation("Backup.importChatbox", { Log.e("BackupPage", it) }, { busy = false }) {
                            try {
                                vm.restoreFromChatBox(
                                    file = draft.file,
                                    selectedConversationIds = conversationIds,
                                    selectedProviderIds = providerIds,
                                )
                            } finally {
                                draft.file.delete()
                            }
                        }.onSuccess { result ->
                            chatboxPreview = null
                            toaster.show(
                                resources.getString(R.string.backup_page_import_summary_chats, result.importedConversations, result.importedProviders),
                                type = ToastType.Success,
                            )
                            onRestart()
                        }.onFailure {
                            chatboxPreview = null
                            toaster.show(resources.getString(R.string.backup_page_import_failed_prefix, it.message ?: resources.getString(R.string.backup_page_unknown_error)), type = ToastType.Error)
                        }
                        busy = false
                    }
                }
            },
        )
    }
    cherryPreview?.let { providers ->
        CherryProviderPreview(
            providers = providers,
            busy = busy,
            onDismiss = {
                if (!busy) {
                    cherryPreview = null
                    cherryFile?.delete()
                    cherryFile = null
                }
            },
            onConfirm = { selection ->
                if (!busy) {
                    busy = true
                    val file = cherryFile
                    scope.launch {
                        runUiOperation("Backup.importCherryStudio", { Log.e("BackupPage", it) }, { busy = false }) {
                            val providerCount = vm.importCherryStudioProviders(selection)
                            val conversationResult = file?.let { vm.importCherryStudioConversations(it) }
                            providerCount to conversationResult
                        }.onSuccess { (providerCount, conversationResult) ->
                            cherryPreview = null
                            cherryFile = null
                            file?.delete()
                            val invalidReason = conversationResult?.invalidReason
                            if (invalidReason != null) {
                                toaster.show(resources.getString(R.string.backup_page_session_failed_prefix, invalidReason), type = ToastType.Error)
                            } else {
                                val importedConversations = conversationResult?.importedConversations ?: 0
                                val skippedConversations = conversationResult?.skippedExistingConversations ?: 0
                                val skippedSuffix =
                                    if (skippedConversations > 0) resources.getString(R.string.backup_page_skipped_suffix, skippedConversations) else ""
                                toaster.show(resources.getString(R.string.backup_page_import_summary_providers, providerCount, importedConversations, skippedSuffix))
                            }
                            onDone()
                        }.onFailure {
                            toaster.show(resources.getString(R.string.backup_page_cherry_failed), type = ToastType.Error)
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun CherryProviderPreview(
    providers: List<ProviderSetting>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (List<ProviderSetting>) -> Unit,
) {
    var selected by remember(providers) { mutableStateOf(emptySet<Int>()) }
    val hasProviders = providers.isNotEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_page_cherry_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                if (hasProviders) {
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items(providers.size) { index ->
                            val provider = providers[index]
                            val checked = index in selected
                            Row(
                                modifier = Modifier.fillMaxWidth().toggleable(
                                    value = checked,
                                    enabled = !busy,
                                    role = Role.Checkbox,
                                    onValueChange = { selected = if (it) selected + index else selected - index },
                                ).padding(vertical = RmSpace.Sm.value),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null, enabled = !busy)
                                Column {
                                    Text(provider.name)
                                    Text(stringResource(R.string.backup_page_models_count, provider.models.size))
                                }
                            }
                        }
                    }
                    TextButton(onClick = { selected = providers.indices.toSet() }, enabled = !busy) { Text(stringResource(R.string.backup_page_select_all)) }
                } else {
                    Text(stringResource(R.string.backup_page_no_new_providers))
                }
                Text(stringResource(R.string.backup_page_import_session_note))
            }
        },
        confirmButton = {
            TextButton(
                enabled = (!hasProviders || selected.isNotEmpty()) && !busy,
                onClick = { onConfirm(providers.filterIndexed { index, _ -> index in selected }) },
            ) { Text(if (hasProviders) stringResource(R.string.backup_page_import_selected) else stringResource(R.string.backup_page_import_sessions_only)) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

private data class ChatboxPreviewDraft(
    val file: File,
    val preview: me.rerere.rikkahub.data.sync.importer.ChatboxImportPreview,
)

/**
 * 导入前预览：列出会话与供应商、标出已存在的条目，允许按条勾选。
 * 已存在的会话/供应商默认不勾选，避免重复导入。
 */
@Composable
private fun ChatboxImportPreviewDialog(
    preview: me.rerere.rikkahub.data.sync.importer.ChatboxImportPreview,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Set<Uuid>, Set<Uuid>) -> Unit,
) {
    val importableConversations = remember(preview) {
        preview.sessions.filterNot { it.alreadyExists }.map { it.conversationId }.toSet()
    }
    val importableProviders = remember(preview) {
        preview.providers.filterNot { it.alreadyExists }.map { it.id }.toSet()
    }
    var selectedConversations by remember(preview) { mutableStateOf(importableConversations) }
    var selectedProviders by remember(preview) { mutableStateOf(importableProviders) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_page_chatbox_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                Text(
                    stringResource(R.string.backup_page_chatbox_summary, preview.sessions.size, preview.providers.size, preview.imageResourceCount),
                    style = MaterialTheme.typography.bodySmall,
                )
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (preview.providers.isNotEmpty()) {
                        item { Text(stringResource(R.string.backup_page_providers), style = MaterialTheme.typography.titleSmall) }
                        items(preview.providers.size) { index ->
                            val provider = preview.providers[index]
                            val checked = provider.id in selectedProviders
                            PreviewCheckRow(
                                title = provider.name,
                                subtitle = if (provider.alreadyExists) stringResource(R.string.backup_page_exists_skip) else stringResource(R.string.backup_page_models_count, provider.modelCount),
                                checked = checked,
                                enabled = !busy && !provider.alreadyExists,
                                onCheckedChange = { value ->
                                    selectedProviders = if (value) selectedProviders + provider.id
                                    else selectedProviders - provider.id
                                },
                            )
                        }
                    }
                    if (preview.sessions.isNotEmpty()) {
                        item { Text(stringResource(R.string.backup_page_sessions), style = MaterialTheme.typography.titleSmall) }
                        items(preview.sessions.size) { index ->
                            val session = preview.sessions[index]
                            val checked = session.conversationId in selectedConversations
                            PreviewCheckRow(
                                title = session.title,
                                subtitle = if (session.alreadyExists) stringResource(R.string.backup_page_exists_skip)
                                else stringResource(R.string.backup_page_messages_count, session.messageCount),
                                checked = checked,
                                enabled = !busy && !session.alreadyExists,
                                onCheckedChange = { value ->
                                    selectedConversations = if (value) selectedConversations + session.conversationId
                                    else selectedConversations - session.conversationId
                                },
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            selectedConversations = importableConversations
                            selectedProviders = importableProviders
                        },
                    ) { Text(stringResource(R.string.backup_page_select_all_new)) }
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            selectedConversations = emptySet()
                            selectedProviders = emptySet()
                        },
                    ) { Text(stringResource(R.string.backup_page_select_none)) }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && (selectedConversations.isNotEmpty() || selectedProviders.isNotEmpty()),
                onClick = { onConfirm(selectedConversations, selectedProviders) },
            ) { Text(if (busy) stringResource(R.string.backup_page_importing) else stringResource(R.string.backup_page_import_selected)) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun PreviewCheckRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Checkbox,
            onValueChange = onCheckedChange,
        ).padding(vertical = RmSpace.Sm.value),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** 字节流复制：不解码内容，避免大备份对象在内存里变形。 */
private fun copyTo(output: java.io.OutputStream, input: java.io.InputStream) {
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        output.write(buffer, 0, read)
    }
}




