package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Edit02
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.Play
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.mcp.McpStatus
import me.rerere.rikkahub.data.presets.PresetCatalogLoader
import me.rerere.rikkahub.data.presets.PresetDefinition
import me.rerere.rikkahub.data.presets.PresetExtensionState
import me.rerere.rikkahub.data.presets.PresetInstaller
import me.rerere.rikkahub.data.presets.PresetKind
import me.rerere.rikkahub.data.presets.isNative
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupScope
import me.rerere.rikkahub.ui.components.ui.ItemAction
import me.rerere.rikkahub.ui.components.ui.ItemActionMenu
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * 官方预制扩展管理页。
 *
 * 预制项与用户自建项分区展示；删除/禁用写进 Settings，随备份走，
 * 升级和重启都不会把用户删掉的项加回来。MCP 行同时显示“开关”和“真实连接状态”。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingPresetsPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val installer = koinInject<PresetInstaller>()
    val mcpManager = koinInject<McpManager>()
    val runtimeStatus by mcpManager.syncingStatus.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val scope = rememberCoroutineScope()
    // 这些文案在回调（协程）里使用，不能在回调内用 LocalContext 取资源——本地化值必须跟着
    // Configuration 走，Lint 的 LocalContextGetResourceValueCall 专门拦这个。放到组合期取。
    val msgAllEnabled = stringResource(R.string.setting_presets_toast_all_enabled)
    val msgAllDisabled = stringResource(R.string.setting_presets_toast_all_disabled)
    val msgAllEnabledSkipRemoved = stringResource(R.string.setting_presets_toast_all_enabled_skip_removed)
    val msgWereadMissingKey = stringResource(R.string.setting_presets_toast_weread_missing_key)
    val msgSkillReady = stringResource(R.string.setting_presets_toast_skill_ready)
    val msgSequentialNative = stringResource(R.string.setting_presets_toast_sequential_native)
    val msgNativeNoRuntime = stringResource(R.string.setting_presets_toast_native_no_runtime)
    val msgNotInstalled = stringResource(R.string.setting_presets_toast_not_installed)
    val msgSaved = stringResource(R.string.setting_presets_saved)
    // 带计数的提示：模板在组合期取好（跟着 Configuration 变），数字在回调里再格式化。
    val msgRestoredPrefix = stringResource(R.string.setting_presets_toast_restored_count)
    val msgRemovedPrefix = stringResource(R.string.setting_presets_toast_removed_count)
    val msgRestoredOnePrefix = stringResource(R.string.setting_presets_toast_restored_one)
    val msgRestored: (String) -> String = { name -> String.format(msgRestoredOnePrefix, name) }

    val snackbar = remember { SnackbarHostState() }
    val definitions = remember { installer.definitions() }
    val states = settings.presetExtensions.associateBy { it.id }

    var pendingDelete by remember { mutableStateOf<PresetDefinition?>(null) }
    var pendingRemoveAll by remember { mutableStateOf(false) }
    var configureWeread by remember { mutableStateOf(false) }
    var showBatchMenu by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_presets_page_title)) },
                navigationIcon = { BackButton() },
                actions = {
                    Column {
                        IconButton(onClick = { showBatchMenu = true }) {
                            Icon(HugeIcons.MoreVertical, stringResource(R.string.more_options))
                        }
                        DropdownMenu(
                            expanded = showBatchMenu,
                            onDismissRequest = { showBatchMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.setting_presets_action_enable_all)) },
                                onClick = {
                                    showBatchMenu = false
                                    scope.launch {
                                        definitions.forEach { installer.setEnabled(it.id, true) }
                                        snackbar.showSnackbar(msgAllEnabled)
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.setting_presets_action_disable_all)) },
                                onClick = {
                                    showBatchMenu = false
                                    scope.launch {
                                        definitions.forEach { installer.setEnabled(it.id, false) }
                                        snackbar.showSnackbar(msgAllDisabled)
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.setting_presets_action_restore_all)) },
                                onClick = {
                                    showBatchMenu = false
                                    scope.launch {
                                        val n = installer.restoreAll()
                                        snackbar.showSnackbar(String.format(msgRestoredPrefix, n))
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.setting_presets_action_delete_all)) },
                                onClick = {
                                    showBatchMenu = false
                                    pendingRemoveAll = true
                                },
                            )
                        }
                    }
                },
                colors = CustomColors.topBarColors,
                scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(
                start = RmTheme.spacing.screenPadding.value,
                end = RmTheme.spacing.screenPadding.value,
                top = RmTheme.spacing.screenPadding.value,
                bottom = RmTheme.spacing.screenPadding.value,
            ),
            verticalArrangement = Arrangement.spacedBy(RmTheme.spacing.sectionGap.value),
        ) {
            item {
                Text(
                    stringResource(R.string.setting_presets_page_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                SectionTitle("Skills · ${definitions.count { it.kind == PresetKind.SKILL }}")
                CardGroup {
                    definitions.filter { it.kind == PresetKind.SKILL }.forEach { item ->
                        val state = states[item.id]
                        presetItem(
                            definition = item,
                            state = state,
                            statusText = {
                                stringResource(
                                    when {
                                        state?.removed == true -> R.string.setting_presets_state_removed
                                        state?.disabled == true -> R.string.setting_presets_state_disabled
                                        else -> R.string.setting_presets_state_enabled
                                    }
                                )
                            },
                            statusColor = {
                                when {
                                    state?.removed == true -> MaterialTheme.colorScheme.error
                                    state?.disabled == true -> MaterialTheme.colorScheme.outline
                                    else -> MaterialTheme.colorScheme.primary
                                }
                            },
                            onToggle = { enabled -> scope.launch { installer.setEnabled(item.id, enabled) } },
                            onConfigure = {
                                when {
                                    item.id == "skill.weread" -> configureWeread = true
                                    else -> navController.navigate(Screen.Skills)
                                }
                            },
                            onTest = {
                                scope.launch {
                                    val msg = if (item.id == "skill.weread" && settings.wereadApiKey.isBlank()) {
                                        msgWereadMissingKey
                                    } else {
                                        msgSkillReady
                                    }
                                    snackbar.showSnackbar(msg)
                                }
                            },
                            onDelete = { pendingDelete = item },
                            onRestore = {
                                scope.launch {
                                    installer.restore(item.id)
                                    snackbar.showSnackbar(msgRestored(item.name))
                                }
                            },
                        )
                    }
                }
            }
            item {
                SectionTitle("MCP · ${definitions.count { it.kind == PresetKind.MCP }}")
                CardGroup {
                    definitions.filter { it.kind == PresetKind.MCP }.forEach { item ->
                        val state = states[item.id]
                        val serverId = state?.serverId ?: PresetCatalogLoader.stableServerId(item.id)
                        val server = settings.mcpServers.firstOrNull { it.id.toString() == serverId }
                        val status = when {
                            item.isNative -> McpStatus.NotConfigured(
                                me.rerere.rikkahub.data.ai.mcp.McpConfigIssue.COVERED_BY_NATIVE
                            )

                            server == null -> McpStatus.NotConfigured(
                                me.rerere.rikkahub.data.ai.mcp.McpConfigIssue.MISSING_URL
                            )

                            !server.commonOptions.enable -> McpStatus.Disabled
                            else -> runtimeStatus[server.id] ?: McpStatus.Idle
                        }
                        presetItem(
                            definition = item,
                            state = state,
                            statusText = {
                                when {
                                    state?.removed == true -> stringResource(R.string.setting_presets_state_removed)
                                    item.isNative -> stringResource(R.string.setting_presets_state_native)
                                    server == null -> stringResource(R.string.setting_presets_state_not_installed)
                                    else -> mcpStatusLabel(server, status)
                                }
                            },
                            statusColor = {
                                when {
                                    state?.removed == true -> MaterialTheme.colorScheme.error
                                    item.isNative -> MaterialTheme.colorScheme.primary
                                    server == null -> MaterialTheme.colorScheme.outline
                                    else -> mcpStatusColor(status)
                                }
                            },
                            onToggle = { enabled -> scope.launch { installer.setEnabled(item.id, enabled) } },
                            onConfigure = {
                                scope.launch {
                                    installer.sync()
                                    if (item.isNative) {
                                        snackbar.showSnackbar(msgSequentialNative)
                                    } else {
                                        navController.navigate(Screen.SettingMcpDetail(serverId))
                                    }
                                }
                            },
                            onTest = {
                                scope.launch {
                                    installer.sync()
                                    if (item.isNative) {
                                        snackbar.showSnackbar(msgNativeNoRuntime)
                                    } else {
                                        val target = settings.mcpServers.firstOrNull {
                                            it.id.toString() == serverId
                                        }
                                        if (target == null) {
                                            snackbar.showSnackbar(msgNotInstalled)
                                        } else {
                                            navController.navigate(Screen.SettingMcpDetail(serverId))
                                        }
                                    }
                                }
                            },
                            onDelete = { pendingDelete = item },
                            onRestore = {
                                scope.launch {
                                    installer.restore(item.id)
                                    snackbar.showSnackbar(msgRestored(item.name))
                                }
                            },
                        )
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value),
                ) {
                    TextButton(onClick = { navController.navigate(Screen.SettingMcp) }) {
                        Text(stringResource(R.string.setting_presets_action_add_mcp))
                    }
                    TextButton(onClick = { navController.navigate(Screen.Skills) }) {
                        Text(stringResource(R.string.setting_presets_action_manage_skills))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = RmTheme.spacing.inlineGap.value),
                    horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value),
                ) {
                    TextButton(onClick = {
                        scope.launch {
                            installer.setAllEnabled(true)
                            snackbar.showSnackbar(msgAllEnabledSkipRemoved)
                        }
                    }) { Text(stringResource(R.string.setting_presets_action_enable_everything)) }
                    TextButton(onClick = {
                        scope.launch {
                            installer.setAllEnabled(false)
                            snackbar.showSnackbar(msgAllDisabled)
                        }
                    }) { Text(stringResource(R.string.setting_presets_action_disable_everything)) }
                }
            }
        }
    }

    pendingDelete?.let { item ->
        val deletedMessage = stringResource(R.string.setting_presets_deleted, item.name)
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.setting_presets_delete_title, item.name)) },
            text = { Text(stringResource(R.string.setting_presets_delete_message)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        installer.remove(item.id)
                        snackbar.showSnackbar(deletedMessage)
                    }
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (pendingRemoveAll) {
        AlertDialog(
            onDismissRequest = { pendingRemoveAll = false },
            title = { Text(stringResource(R.string.setting_presets_remove_all_title)) },
            text = { Text(stringResource(R.string.setting_presets_remove_all_message)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingRemoveAll = false
                    scope.launch {
                        val n = installer.removeAllPresets()
                        snackbar.showSnackbar(String.format(msgRemovedPrefix, n))
                    }
                }) { Text(stringResource(R.string.setting_presets_remove_all_confirm)) }
            },
            dismissButton = { TextButton(onClick = { pendingRemoveAll = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (configureWeread) {
        var draft by remember { mutableStateOf(settings.wereadApiKey) }
        AlertDialog(
            onDismissRequest = { configureWeread = false },
            title = { Text(stringResource(R.string.setting_presets_weread_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value)) {
                    Text(
                        stringResource(R.string.setting_presets_weread_help),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text("WEREAD_API_KEY") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.updateSettings { it.copy(wereadApiKey = draft.trim()) }
                    configureWeread = false
                    scope.launch { snackbar.showSnackbar(msgSaved) }
                }) { Text(stringResource(R.string.setting_presets_save)) }
            },
            dismissButton = { TextButton(onClick = { configureWeread = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(bottom = RmTheme.spacing.inlineGap.value, start = 8.dp),
    )
}

/** 紧凑行：图标 + 名称/状态 + 开关 + 更多操作；不放大段描述与协议标签。 */
private fun CardGroupScope.presetItem(
    definition: PresetDefinition,
    state: PresetExtensionState?,
    statusText: @Composable () -> String,
    statusColor: @Composable () -> Color,
    onToggle: (Boolean) -> Unit,
    onConfigure: () -> Unit,
    onTest: () -> Unit,
    onDelete: () -> Unit,
    onRestore: () -> Unit,
) {
    val removed = state?.removed == true
    val disabled = state?.disabled == true
    item(
        onClick = if (removed) null else onConfigure,
        leadingContent = {
            Text(definition.icon.ifBlank { "•" }, style = MaterialTheme.typography.titleMedium)
        },
        headlineContent = {
            Text(
                text = definition.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
            ) {
                Text(
                    text = statusText(),
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor(),
                    maxLines = 1,
                )
                if (state?.userModified == true) {
                    Text(
                        text = stringResource(R.string.setting_presets_state_modified),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (removed) {
                    TextButton(onClick = onRestore) {
                        Text(stringResource(R.string.setting_presets_action_restore))
                    }
                } else {
                    Switch(
                        checked = !disabled,
                        onCheckedChange = onToggle,
                    )
                    ItemActionMenu(
                        actions = listOf(
                            ItemAction(
                                text = stringResource(R.string.setting_mcp_action_configure),
                                icon = HugeIcons.Edit02,
                                onClick = onConfigure,
                            ),
                            ItemAction(
                                text = stringResource(R.string.setting_presets_action_test),
                                icon = HugeIcons.Play,
                                onClick = onTest,
                            ),
                            ItemAction(
                                text = stringResource(R.string.delete),
                                icon = HugeIcons.Delete01,
                                destructive = true,
                                onClick = onDelete,
                            ),
                        )
                    )
                }
            }
        },
    )
}
