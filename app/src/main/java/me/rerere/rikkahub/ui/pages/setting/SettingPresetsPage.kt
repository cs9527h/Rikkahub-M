package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Refresh
import me.rerere.hugeicons.stroke.Settings01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.presets.PresetAuth
import me.rerere.rikkahub.data.presets.PresetCatalogLoader
import me.rerere.rikkahub.data.presets.PresetDefinition
import me.rerere.rikkahub.data.presets.PresetInstaller
import me.rerere.rikkahub.data.presets.PresetKind
import me.rerere.rikkahub.data.presets.isOptional
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * 官方预制扩展管理页。
 *
 * 分两层展示：
 * - 「开箱可用」：免费、无需账号、已实测可用的项，随应用提供；
 * - 「可选安装」：需要用户自己的账号 / API Key / OAuth 的项，默认关闭，必须用户主动开启。
 *
 * 删除/禁用写进 Settings，随备份走；升级和重启都不会把用户删掉的项加回来。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingPresetsPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val installer = koinInject<PresetInstaller>()
    val navController = LocalNavController.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val definitions = remember { installer.definitions() }
    val states = settings.presetExtensions.associateBy { it.id }

    // stringResource 只能在组合上下文解析；下面这些文案先在组合体内取出，
    // 再带进协程回调里展示，避免在 launch 块里调用组合函数。
    val restoredFmt = stringResource(R.string.presets_restored_count)
    val removedFmt = stringResource(R.string.presets_removed_count)
    val allEnabledMsg = stringResource(R.string.presets_all_enabled)
    val allDisabledMsg = stringResource(R.string.presets_all_disabled)
    val skillReadyMsg = stringResource(R.string.presets_test_skill_ready)
    val wereadMissingKeyMsg = stringResource(R.string.presets_weread_missing_key)
    val credentialSavedMsg = stringResource(R.string.presets_credential_saved)
    val credentialClearedMsg = stringResource(R.string.presets_credential_cleared)

    var pendingDelete by remember { mutableStateOf<PresetDefinition?>(null) }
    var pendingRemoveAll by remember { mutableStateOf(false) }
    var configureWeread by remember { mutableStateOf(false) }
    var configureCredential by remember { mutableStateOf<PresetDefinition?>(null) }

    fun credentialOf(item: PresetDefinition): String {
        val state = states[item.id]
        val byId = state?.serverId?.let { id ->
            settings.mcpServers.firstOrNull { it.id.toString() == id }
        }
        val server = byId ?: settings.mcpServers.firstOrNull {
            it.commonOptions.presetAuth?.presetId == item.id
        }
        return server?.commonOptions?.presetAuth?.credential.orEmpty()
    }

    fun isOn(item: PresetDefinition): Boolean {
        val state = states[item.id]
        if (state?.removed == true || state?.disabled == true) return false
        return !item.isOptional || state?.optedIn == true
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.presets_page_title)) },
                navigationIcon = { BackButton() },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            val n = installer.restoreAll()
                            snackbar.showSnackbar(restoredFmt.format(n))
                        }
                    }) { Icon(HugeIcons.Refresh, stringResource(R.string.presets_action_restore_all)) }
                    IconButton(onClick = { pendingRemoveAll = true }) {
                        Icon(HugeIcons.Delete01, stringResource(R.string.presets_action_remove_all))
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
            contentPadding = androidx.compose.foundation.layout.PaddingValues(RmTheme.spacing.screenPadding.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Snug.value),
        ) {
            item {
                Text(
                    stringResource(R.string.presets_page_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            item {
                val count = definitions.count { it.kind == PresetKind.SKILL && !it.isOptional }
                SectionTitle(stringResource(R.string.presets_section_skills_default, count))
            }
            items(definitions.filter { it.kind == PresetKind.SKILL && !it.isOptional }, key = { it.id }) { item ->
                PresetRow(
                    item = item,
                    state = states[item.id],
                    checked = isOn(item),
                    credential = credentialOf(item),
                    onToggle = { enabled -> scope.launch { installer.setEnabled(item.id, enabled) } },
                    onConfigure = {
                        when {
                            item.id == "skill.weread" -> configureWeread = true
                            else -> navController.navigate(Screen.Skills)
                        }
                    },
                    onTest = { scope.launch { snackbar.showSnackbar(skillReadyMsg) } },
                    onDelete = { pendingDelete = item },
                    onRestore = { msg ->
                        scope.launch {
                            installer.restore(item.id)
                            snackbar.showSnackbar(msg)
                        }
                    },
                )
            }

            item {
                SectionTitle(
                    stringResource(
                        R.string.presets_section_mcp_default,
                        definitions.count { it.kind == PresetKind.MCP && !it.isOptional },
                    ),
                )
            }
            items(definitions.filter { it.kind == PresetKind.MCP && !it.isOptional }, key = { it.id }) { item ->
                PresetRow(
                    item = item,
                    state = states[item.id],
                    checked = isOn(item),
                    credential = credentialOf(item),
                    onToggle = { enabled -> scope.launch { installer.setEnabled(item.id, enabled) } },
                    onConfigure = { openMcpConfigure(item, states, installer, navController, scope) },
                    onTest = { openMcpConfigure(item, states, installer, navController, scope) },
                    onDelete = { pendingDelete = item },
                    onRestore = { msg ->
                        scope.launch {
                            installer.restore(item.id)
                            snackbar.showSnackbar(msg)
                        }
                    },
                )
            }

            item {
                SectionTitle(
                    stringResource(
                        R.string.presets_section_skills_optional,
                        definitions.count { it.kind == PresetKind.SKILL && it.isOptional },
                    ),
                )
                Hint(stringResource(R.string.presets_optional_skills_hint))
            }
            items(definitions.filter { it.kind == PresetKind.SKILL && it.isOptional }, key = { it.id }) { item ->
                PresetRow(
                    item = item,
                    state = states[item.id],
                    checked = isOn(item),
                    credential = credentialOf(item),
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
                                wereadMissingKeyMsg
                            } else {
                                skillReadyMsg
                            }
                            snackbar.showSnackbar(msg)
                        }
                    },
                    onDelete = { pendingDelete = item },
                    onRestore = { msg ->
                        scope.launch {
                            installer.restore(item.id)
                            snackbar.showSnackbar(msg)
                        }
                    },
                )
            }

            item {
                SectionTitle(
                    stringResource(
                        R.string.presets_section_mcp_optional,
                        definitions.count { it.kind == PresetKind.MCP && it.isOptional },
                    ),
                )
                Hint(stringResource(R.string.presets_optional_mcp_hint))
            }
            items(definitions.filter { it.kind == PresetKind.MCP && it.isOptional }, key = { it.id }) { item ->
                PresetRow(
                    item = item,
                    state = states[item.id],
                    checked = isOn(item),
                    credential = credentialOf(item),
                    onToggle = { enabled -> scope.launch { installer.setEnabled(item.id, enabled) } },
                    onConfigure = {
                        if (item.auth == PresetAuth.API_KEY || item.auth == PresetAuth.PAT) {
                            configureCredential = item
                        } else {
                            openMcpConfigure(item, states, installer, navController, scope)
                        }
                    },
                    onTest = { openMcpConfigure(item, states, installer, navController, scope) },
                    onDelete = { pendingDelete = item },
                    onRestore = { msg ->
                        scope.launch {
                            installer.restore(item.id)
                            snackbar.showSnackbar(msg)
                        }
                    },
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = RmTheme.spacing.inlineGap.value),
                    horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value),
                ) {
                    TextButton(onClick = { navController.navigate(Screen.SettingMcp) }) {
                        Text(stringResource(R.string.presets_import_own_mcp))
                    }
                    TextButton(onClick = { navController.navigate(Screen.Skills) }) {
                        Text(stringResource(R.string.presets_manage_own_skills))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = RmTheme.spacing.inlineGap.value),
                    horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value),
                ) {
                    TextButton(onClick = {
                        scope.launch {
                            installer.setAllEnabled(true)
                            snackbar.showSnackbar(allEnabledMsg)
                        }
                    }) { Text(stringResource(R.string.presets_enable_all)) }
                    TextButton(onClick = {
                        scope.launch {
                            installer.setAllEnabled(false)
                            snackbar.showSnackbar(allDisabledMsg)
                        }
                    }) { Text(stringResource(R.string.presets_disable_all)) }
                }
            }
        }
    }

    pendingDelete?.let { item ->
        val deletedMsg = stringResource(R.string.presets_removed_item, item.name)
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.presets_delete_title, item.name)) },
            text = { Text(stringResource(R.string.presets_delete_message)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        installer.remove(item.id)
                        snackbar.showSnackbar(deletedMsg)
                    }
                }) { Text(stringResource(R.string.presets_delete_confirm)) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (pendingRemoveAll) {
        AlertDialog(
            onDismissRequest = { pendingRemoveAll = false },
            title = { Text(stringResource(R.string.presets_remove_all_title)) },
            text = { Text(stringResource(R.string.presets_remove_all_message)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingRemoveAll = false
                    scope.launch {
                        val n = installer.removeAllPresets()
                        snackbar.showSnackbar(removedFmt.format(n))
                    }
                }) { Text(stringResource(R.string.presets_remove_all_confirm)) }
            },
            dismissButton = { TextButton(onClick = { pendingRemoveAll = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (configureWeread) {
        var draft by remember { mutableStateOf(settings.wereadApiKey) }
        AlertDialog(
            onDismissRequest = { configureWeread = false },
            title = { Text(stringResource(R.string.presets_weread_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value)) {
                    Text(
                        stringResource(R.string.presets_weread_message),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text(stringResource(R.string.presets_weread_field)) },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.updateSettings { it.copy(wereadApiKey = draft.trim()) }
                    scope.launch {
                        installer.setEnabled("skill.weread", true)
                        snackbar.showSnackbar(skillReadyMsg)
                    }
                    configureWeread = false
                }) { Text(stringResource(R.string.presets_save_enable)) }
            },
            dismissButton = { TextButton(onClick = { configureWeread = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    configureCredential?.let { item ->
        var draft by remember(item.id) { mutableStateOf(credentialOf(item)) }
        val label = item.authField ?: "API Key"
        AlertDialog(
            onDismissRequest = { configureCredential = null },
            title = { Text(stringResource(R.string.presets_credential_title, item.name)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value)) {
                    Text(
                        stringResource(R.string.presets_credential_message),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text(label) },
                        singleLine = true,
                    )
                    item.dependency?.let {
                        Text(stringResource(R.string.presets_dependency, it), style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        installer.setCredential(item.id, draft)
                        snackbar.showSnackbar(
                            if (draft.isBlank()) credentialClearedMsg else credentialSavedMsg,
                        )
                    }
                    configureCredential = null
                }) { Text(stringResource(R.string.presets_save_enable)) }
            },
            dismissButton = { TextButton(onClick = { configureCredential = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun openMcpConfigure(
    item: PresetDefinition,
    states: Map<String, me.rerere.rikkahub.data.presets.PresetExtensionState>,
    installer: PresetInstaller,
    navController: Navigator,
    scope: CoroutineScope,
) {
    scope.launch {
        installer.sync()
        val id = states[item.id]?.serverId ?: PresetCatalogLoader.stableServerId(item.id)
        navController.navigate(Screen.SettingMcpDetail(id))
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = RmSpace.Hairline.value),
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = RmTheme.spacing.inlineGap.value),
    )
}

@Composable
private fun PresetRow(
    item: PresetDefinition,
    state: me.rerere.rikkahub.data.presets.PresetExtensionState?,
    checked: Boolean,
    credential: String,
    onToggle: (Boolean) -> Unit,
    onConfigure: () -> Unit,
    onTest: () -> Unit,
    onDelete: () -> Unit,
    onRestore: (String) -> Unit,
) {
    val restoreMsg = stringResource(R.string.presets_restored_item, item.name)
    val removed = state?.removed == true
    val disabled = state?.disabled == true
    val userModified = state?.userModified == true
    val needsCredential = (item.auth == PresetAuth.API_KEY || item.auth == PresetAuth.PAT) &&
        item.authField != null
    val authLabel = when (item.auth) {
        PresetAuth.NONE -> stringResource(R.string.presets_auth_none)
        PresetAuth.API_KEY -> stringResource(R.string.presets_auth_api_key, item.authField ?: "API Key")
        PresetAuth.OAUTH -> stringResource(R.string.presets_auth_oauth)
        PresetAuth.PAT -> stringResource(R.string.presets_auth_pat)
    }
    val credentialLabel = if (needsCredential) {
        if (credential.isBlank()) {
            stringResource(R.string.presets_credential_unfilled)
        } else {
            stringResource(R.string.presets_credential_filled)
        }
    } else {
        ""
    }
    val dependencyLabel = item.dependency?.let {
        stringResource(R.string.presets_dependency, it)
    } ?: ""
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(RmSpace.Md.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.icon.ifBlank { "•" }, style = MaterialTheme.typography.titleLarge)
                Column(modifier = Modifier.weight(1f).padding(start = RmTheme.spacing.inlineGap.value)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.name, style = MaterialTheme.typography.titleMedium)
                        if (item.isOptional) {
                            Text(
                                stringResource(R.string.presets_row_optional),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (removed) {
                            Text(
                                stringResource(R.string.presets_row_removed),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else if (disabled) {
                            Text(
                                stringResource(R.string.presets_row_disabled),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (userModified) {
                            Text(
                                stringResource(R.string.presets_row_custom),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Text(
                        item.description,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = checked,
                    enabled = !removed,
                    onCheckedChange = onToggle,
                )
            }
            Text(
                buildString {
                    append("v${item.version} · ${item.category} · ")
                    append(authLabel)
                    append(credentialLabel)
                    append(dependencyLabel)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (item.sourceUrl.isNotBlank()) {
                Text(
                    item.sourceUrl,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                if (removed) {
                    TextButton(onClick = { onRestore(restoreMsg) }) {
                        Text(stringResource(R.string.presets_action_restore))
                    }
                } else {
                    TextButton(onClick = onConfigure) {
                        Icon(HugeIcons.Settings01, null)
                        Text(
                            if (needsCredential) {
                                stringResource(R.string.presets_action_fill_credential)
                            } else {
                                stringResource(R.string.presets_action_configure)
                            }
                        )
                    }
                    TextButton(onClick = onTest) { Text(stringResource(R.string.presets_action_test)) }
                    TextButton(onClick = onDelete) { Text(stringResource(R.string.presets_action_delete)) }
                }
            }
        }
    }
}
