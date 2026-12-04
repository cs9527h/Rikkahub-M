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

private fun BackupTarget.label(): String = when (this) {
    BackupTarget.LOCAL -> "本机文件"
    BackupTarget.WEBDAV -> "WebDAV"
    BackupTarget.S3 -> "S3"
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
    val webDavItems by vm.webDavBackupItems.collectAsStateWithLifecycle()
    val s3Items by vm.s3BackupItems.collectAsStateWithLifecycle()

    var busy by remember { mutableStateOf(false) }
    var busyLabel by remember { mutableStateOf("备份中…") }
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
            busyLabel = "正在打包备份…"
            runUiOperation("Backup.exportLocal", { Log.e("BackupPage", it) }, { busy = false }) {
                val export = vm.exportToFile()
                try {
                    // 200MB 级的包写到 SAF 上必须离开主线程：原来这段同步 copy 直接把界面冻住，
                    // 用户看到的就是「一直显示备份中，然后不动了」。
                    busyLabel = "正在写入文件…"
                    withContext(Dispatchers.IO) {
                        requireNotNull(context.contentResolver.openOutputStream(uri)) { "无法写入所选位置" }
                            .use { out -> FileInputStream(export).use { copyTo(out, it) } }
                    }
                    vm.recordLocalExportSuccess()
                } finally {
                    export.delete()
                }
            }.onSuccess { toast("备份已保存") }
                .onFailure { toast("备份失败：" + (it.message ?: "未知错误"), error = true) }
            busy = false
        }
    }

    val pickLocalBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            restoreFraction = null
            busyLabel = "正在解压并校验备份…"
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
                toast("恢复完成")
                showRestart = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("BackupPage", formatExceptionForLog("Backup.restoreLocal", e))
                toast("恢复失败：" + (e.message ?: "未知错误"), error = true)
            } finally {
                busy = false
            }
        }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("备份与恢复") },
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
                    headlineContent = { Text("备份状态") },
                    supportingContent = {
                        Column {
                            Text(
                                if (config.lastBackupTime == 0L) {
                                    stringResource(R.string.backup_page_reminder_no_record)
                                } else {
                                    "最近备份：" + Instant.ofEpochMilli(config.lastBackupTime).toLocalDateTime()
                                }
                            )
                            Text("存储位置：" + target.label())
                            if (config.lastAutoBackupError.isNotBlank()) {
                                Text("上次自动备份失败：" + config.lastAutoBackupError)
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
                                        toast("备份已完成")
                                        vm.loadBackupFileItems()
                                        vm.loadS3BackupFileItems()
                                    }
                                    .onFailure { toast("备份失败：" + (it.message ?: "未知错误"), error = true) }
                                busy = false
                            }
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) { Text(if (busy) busyLabel else "立即备份") }
                FilledTonalButton(
                    onClick = {
                        vm.loadBackupFileItems()
                        vm.loadS3BackupFileItems()
                        showRecords = true
                    },
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) { Text("恢复备份") }
            }

            CardGroup {
                switchItem(
                    checked = config.autoBackupOnAppLifecycle,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            vm.setAutoBackupEnabled(enabled)
                            toast(if (enabled) "自动备份已开启" else "自动备份已关闭")
                        }
                    },
                    headlineContent = { Text(stringResource(R.string.backup_page_auto_backup)) },
                    supportingContent = { Text("保存聊天、助手、记忆和设置；需要可用的备份位置") },
                )
                item(
                    onClick = { showStorage = true },
                    leadingContent = { CardGroupIcon(HugeIcons.SmartPhone01) },
                    headlineContent = { Text("存储位置") },
                    supportingContent = { Text(target.label()) },
                )
                item(
                    onClick = {
                        vm.loadBackupFileItems()
                        vm.loadS3BackupFileItems()
                        showRecords = true
                    },
                    leadingContent = { CardGroupIcon(HugeIcons.FileZip) },
                    headlineContent = { Text("备份记录") },
                    supportingContent = { Text("恢复、删除、刷新") },
                )
                item(
                    onClick = { showImport = true },
                    leadingContent = { CardGroupIcon(HugeIcons.Folder01) },
                    headlineContent = { Text("从其他应用导入") },
                    supportingContent = { Text("Chatbox、DeepSeek、Cherry Studio") },
                )
                item(
                    onClick = { showAdvanced = true },
                    leadingContent = { CardGroupIcon(HugeIcons.Settings02) },
                    headlineContent = { Text("高级设置") },
                    supportingContent = { Text("备份范围、周期、保留份数") },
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
                        "大备份（几百 MB）需要几十秒到几分钟，请不要退出本页面。",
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
                    busyLabel = "正在下载并校验备份…"
                    try {
                        action()
                        toast("恢复完成")
                        showRecords = false
                        showRestart = true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("BackupPage", formatExceptionForLog("Backup.restoreRemote", e))
                        toast("恢复失败：" + (e.message ?: "未知错误"), error = true)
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
            title = { Text("删除备份") },
            text = { Text("删除「$name」后无法恢复，确定删除？") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    action?.let { runDelete ->
                        scope.launch {
                            runUiOperation("Backup.deleteRemote", { Log.e("BackupPage", it) }) { runDelete() }
                                .onSuccess {
                                    toast("已删除")
                                    vm.loadBackupFileItems()
                                    vm.loadS3BackupFileItems()
                                }
                                .onFailure { toast("删除失败：" + (it.message ?: "未知错误"), error = true) }
                        }
                    }
                }) { Text("删除") }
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
            Text("存储位置", style = MaterialTheme.typography.titleLarge)
            CardGroup {
                RestoreSections.forEach { option ->
                    item(
                        onClick = { onSelect(option) },
                        leadingContent = { CardGroupIcon(HugeIcons.SmartPhone01) },
                        headlineContent = { Text(option.label()) },
                        supportingContent = { Text(if (option == target) "当前使用" else "点击切换") },
                    )
                }
            }

            when (target) {
                BackupTarget.LOCAL -> Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    Text("本机备份保存为你选择的文件，是普通 zip，不加密、不需要口令。")
                    Text(
                        "导出即完整备份：设置 + 聊天记录 + 附件 + API Key，换机拷文件回来直接恢复。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(onClick = onRestoreLocal) { Text("从本机文件恢复") }
                    Text(
                        "原版 RikkaHub 导出的备份（settings.json + rikka_hub.db + 附件）也能直接导入，" +
                            "聊天记录会在 34→41 迁移后一起恢复。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = onRestoreLocal) { Text("导入原版 RikkaHub 备份") }
                }
                BackupTarget.WEBDAV -> CardGroup(title = { Text("WebDAV") }) {
                    // 明文地址 + Basic 认证 = 口令在局域网上裸奔，这里显式提示而不是静默拦下
                    val webDavUrl = settings.webDavConfig.url
                    val plaintextWarning = webDavUrl.startsWith("http://", ignoreCase = true) &&
                        settings.webDavConfig.password.isNotBlank()
                    formItem(headlineContent = { Text("地址") }) {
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
                                    text = "当前地址是 http://，用户名与密码会以明文传输。建议改用 https:// 地址。",
                                    color = plaintextWarningColors.text,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            },
                        )
                    }
                    formItem(headlineContent = { Text("用户名") }) {
                        OutlinedTextField(
                            value = settings.webDavConfig.username,
                            onValueChange = { value -> vm.updateSettings { it.copy(webDavConfig = it.webDavConfig.copy(username = value.trim())) } },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    formItem(headlineContent = { Text("密码") }) {
                        OutlinedTextField(
                            value = settings.webDavConfig.password,
                            onValueChange = { value -> vm.updateSettings { it.copy(webDavConfig = it.webDavConfig.copy(password = value)) } },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    formItem(headlineContent = { Text("目录") }) {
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
                        headlineContent = { Text(if (testing) "测试中…" else "测试连接") },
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
                        headlineContent = { Text(if (testing) "测试中…" else "测试连接") },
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
            Text("恢复备份", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                RestoreSections.forEach { option ->
                    FilledTonalButton(onClick = { section = option }) {
                        Text(option.label() + if (section == option) " ●" else "")
                    }
                }
            }
            when (section) {
                BackupTarget.LOCAL -> Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    Text("选择备份文件：本应用的完整备份、原版 RikkaHub 的备份（settings.json + rikka_hub.db + 附件）都能直接恢复，聊天记录会一起导入。")
                    Button(onClick = onLocalRestore, enabled = restoringName == null) { Text("选择文件") }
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
            Text("这里还没有备份记录。")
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
                    TextButton(onClick = { onRestore(item) }, enabled = restoringName == null) { Text("恢复") }
                    TextButton(onClick = { onDelete(item) }, enabled = restoringName == null) { Text("删除") }
                }
            }
        }
        is UiState.Error -> Text("无法读取备份列表：" + (state.error.message ?: "网络错误"))
        else -> Text("加载中…")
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
            Text("高级设置", style = MaterialTheme.typography.titleLarge)
            CardGroup(title = { Text("备份范围") }) {
                backupContentItem(
                    options = WebDavConfig.BackupItem.entries,
                    selected = items,
                    onChange = { vm.updateLocalBackupItems(it) },
                ) { item -> if (item == WebDavConfig.BackupItem.DATABASE) "聊天与数据库" else "附件与文件" }
            }
            CardGroup(title = { Text("凭据") }) {
                // 默认保持 0.9.16 以来的行为：带凭据，换机不用重配
                switchItem(
                    checked = config.includeCredentialsInBackup,
                    onCheckedChange = { include ->
                        update { it.copy(excludeCredentialsFromBackup = !include) }
                    },
                    headlineContent = { Text("备份包含 API 凭据") },
                    supportingContent = {
                        Text("关闭后，新生成的手动和自动备份会排除设置中的 API Key、OAuth 和密码。已有备份、聊天记录和附件不受影响。")
                    },
                )
            }
            CardGroup(title = { Text("自动备份") }) {
                formItem(
                    headlineContent = { Text(stringResource(R.string.backup_page_auto_settings_interval)) },
                    trailingContent = { CardGroupValue("${config.autoSettingsIntervalHours} 小时") },
                ) {
                    ConnectedChoiceButtons(
                        options = IntervalOptions,
                        selected = config.autoSettingsIntervalHours,
                        onSelect = { hours -> update { it.copy(autoSettingsIntervalHours = hours) } },
                    ) { hours, selected -> ConnectedChoiceLabel(hours.toString(), selected) }
                }
                formItem(
                    headlineContent = { Text(stringResource(R.string.backup_page_auto_chats_interval)) },
                    trailingContent = { CardGroupValue("${config.autoChatsIntervalHours} 小时") },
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
                        CardGroupValue(if (config.autoRetainVersions == 0) "保留全部" else "保留 ${config.autoRetainVersions} 份")
                    },
                ) {
                    ConnectedChoiceButtons(
                        options = RetentionOptions,
                        selected = config.autoRetainVersions,
                        onSelect = { keep -> update { it.copy(autoRetainVersions = keep) } },
                    ) { keep, selected -> ConnectedChoiceLabel(if (keep == 0) "全部" else keep.toString(), selected) }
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
                    if (it.isEmpty()) toaster.show("未发现可新增的提供商，确认后将只导入会话。")
                }.onFailure {
                    temp.delete()
                    toaster.show("无法读取 Cherry Studio 备份。", type = ToastType.Error)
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
                        toaster.show("这个备份里没有可导入的会话或提供商。")
                    } else {
                        chatboxPreview = draft
                    }
                }.onFailure {
                    toaster.show("无法读取 Chatbox 备份，现有数据未修改。", type = ToastType.Error)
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
                toaster.show("导入完成", type = ToastType.Success)
                if (chosenType != "deepseek") onRestart() else onDone()
            }.onFailure {
                toaster.show("导入失败：" + (it.message ?: "未知错误"), type = ToastType.Error)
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
            Text("从其他应用导入", style = MaterialTheme.typography.titleLarge)
            CardGroup {
                listOf(
                    "chatbox" to "Chatbox 备份",
                    "deepseek" to "DeepSeek 导出",
                    "cherry" to "Cherry Studio 备份",
                    "upstream" to "原版 RikkaHub 备份",
                ).forEach { (key, label) ->
                    item(
                        onClick = { type = key },
                        headlineContent = { Text(label) },
                        supportingContent = { Text(if (type == key) "已选择" else "点击选择") },
                    )
                }
            }
            Button(
                onClick = { picker.launch(arrayOf("application/zip", "application/json", "*/*")) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (busy) "处理中…" else if (type == "cherry") "选择文件并预览" else "选择文件并导入") }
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
                                "已导入 ${result.importedConversations} 个会话、${result.importedProviders} 个提供商",
                                type = ToastType.Success,
                            )
                            onRestart()
                        }.onFailure {
                            chatboxPreview = null
                            toaster.show("导入失败：" + (it.message ?: "未知错误"), type = ToastType.Error)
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
                                toaster.show("会话导入失败：$invalidReason", type = ToastType.Error)
                            } else {
                                val importedConversations = conversationResult?.importedConversations ?: 0
                                val skippedConversations = conversationResult?.skippedExistingConversations ?: 0
                                val skippedSuffix =
                                    if (skippedConversations > 0) "，跳过 $skippedConversations 个已存在会话" else ""
                                toaster.show("已导入 $providerCount 个提供商、$importedConversations 个会话$skippedSuffix")
                            }
                            onDone()
                        }.onFailure {
                            toaster.show("未能完成 Cherry Studio 导入。", type = ToastType.Error)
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
        title = { Text("Cherry Studio 导入预览") },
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
                                    Text("${provider.models.size} 个模型")
                                }
                            }
                        }
                    }
                    TextButton(onClick = { selected = providers.indices.toSet() }, enabled = !busy) { Text("全选") }
                } else {
                    Text("没有可新增的提供商。")
                }
                Text("备份中的会话会一并导入；已存在的会话自动跳过。")
            }
        },
        confirmButton = {
            TextButton(
                enabled = (!hasProviders || selected.isNotEmpty()) && !busy,
                onClick = { onConfirm(providers.filterIndexed { index, _ -> index in selected }) },
            ) { Text(if (hasProviders) "导入所选项" else "仅导入会话") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") } },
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
        title = { Text("确认导入 Chatbox 备份") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                Text(
                    "共 ${preview.sessions.size} 个会话、${preview.providers.size} 个提供商、" +
                        "${preview.imageResourceCount} 张图片资源，已勾选的新条目会被写入。",
                    style = MaterialTheme.typography.bodySmall,
                )
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (preview.providers.isNotEmpty()) {
                        item { Text("提供商", style = MaterialTheme.typography.titleSmall) }
                        items(preview.providers.size) { index ->
                            val provider = preview.providers[index]
                            val checked = provider.id in selectedProviders
                            PreviewCheckRow(
                                title = provider.name,
                                subtitle = if (provider.alreadyExists) "已存在，跳过" else "${provider.modelCount} 个模型",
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
                        item { Text("会话", style = MaterialTheme.typography.titleSmall) }
                        items(preview.sessions.size) { index ->
                            val session = preview.sessions[index]
                            val checked = session.conversationId in selectedConversations
                            PreviewCheckRow(
                                title = session.title,
                                subtitle = if (session.alreadyExists) "已存在，跳过"
                                else "${session.messageCount} 条消息",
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
                    ) { Text("全选新条目") }
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            selectedConversations = emptySet()
                            selectedProviders = emptySet()
                        },
                    ) { Text("全不选") }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && (selectedConversations.isNotEmpty() || selectedProviders.isNotEmpty()),
                onClick = { onConfirm(selectedConversations, selectedProviders) },
            ) { Text(if (busy) "导入中…" else "导入所选项") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") } },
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




