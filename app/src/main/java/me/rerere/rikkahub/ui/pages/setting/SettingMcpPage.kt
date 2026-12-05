package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
<<<<<<< HEAD
import androidx.compose.material3.Surface
=======
>>>>>>> 57a6c48bd (feat(presets): 合并 #763 预制 MCP/Skills 收敛（含原生 Sequential Thinking），去掉重复错误码实现)
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Edit02
import me.rerere.hugeicons.stroke.FileImport
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.mcp.McpCommonOptions
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.mcp.McpStatus
import me.rerere.rikkahub.data.ai.mcp.missingCredential
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.ItemAction
import me.rerere.rikkahub.ui.components.ui.ItemActionMenu
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.utils.writeClipboardText
import me.rerere.ui.components.RikkaConfirmDialog
import me.rerere.rikkahub.ui.theme.RmTheme
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Composable
fun SettingMcpPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val mcpConfigs = settings.mcpServers
    val navController = LocalNavController.current
    var showImportDialog by remember { mutableStateOf(false) }
    var showBatchMenu by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(stringResource(R.string.setting_mcp_page_title))
                },
                navigationIcon = {
                    BackButton()
                },
                actions = {
                    IconButton(onClick = { showImportDialog = true }) {
                        Icon(HugeIcons.FileImport, null)
                    }
                    Box {
                        IconButton(onClick = { showBatchMenu = true }) {
                            Icon(HugeIcons.MoreVertical, stringResource(R.string.more_options))
                        }
                        DropdownMenu(
                            expanded = showBatchMenu,
                            onDismissRequest = { showBatchMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.setting_mcp_action_enable_all)) },
                                onClick = {
                                    showBatchMenu = false
                                    vm.updateSettings { latest ->
                                        latest.copy(mcpServers = latest.mcpServers.map { it.withEnabled(true) })
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.setting_mcp_action_disable_all)) },
                                onClick = {
                                    showBatchMenu = false
                                    vm.updateSettings { latest ->
                                        latest.copy(mcpServers = latest.mcpServers.map { it.withEnabled(false) })
                                    }
                                },
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            // 名称为空的配置不会连接，先加进列表，具体配置到详情页里填
                            val config = McpServerConfig.StreamableHTTPServer()
                            vm.updateSettings { latest ->
                                latest.copy(mcpServers = latest.mcpServers + config)
                            }
                            navController.navigate(Screen.SettingMcpDetail(serverId = config.id.toString()))
                        }
                    ) {
                        Icon(HugeIcons.Add01, null)
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor
    ) { innerPadding ->
        val mcpManager = koinInject<McpManager>()
        val status by mcpManager.syncingStatus.collectAsStateWithLifecycle()
        val feedback = remember(mcpConfigs, status) { McpSettingsFeedback(mcpConfigs, status) }
        val scope = rememberCoroutineScope()
        val state = rememberPullToRefreshState()
        val layoutDirection = LocalLayoutDirection.current
        PullToRefreshBox(
            isRefreshing = feedback.refreshing,
            onRefresh = {
                scope.launch {
                    mcpManager.syncAll()
                }
            },
            state = state,
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value),
                contentPadding = PaddingValues(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    end = innerPadding.calculateEndPadding(layoutDirection),
                    bottom = innerPadding.calculateBottomPadding() + 24.dp,
                )
            ) {
                items(mcpConfigs, key = { it.id }) { mcpConfig ->
                    McpServerRow(
                        item = mcpConfig,
                        status = feedback.statusOf(mcpConfig.id),
                        onEdit = {
                            navController.navigate(Screen.SettingMcpDetail(serverId = mcpConfig.id.toString()))
                        },
                        onToggle = { enabled ->
                            vm.updateSettings { latest ->
                                latest.copy(
                                    mcpServers = latest.mcpServers.map { server ->
                                        if (server.id == mcpConfig.id) server.withEnabled(enabled) else server
                                    }
                                )
                            }
                        },
                        onDelete = {
                            vm.updateSettings { latest ->
                                latest.copy(
                                    mcpServers = latest.mcpServers.filter { it.id != mcpConfig.id }
                                )
                            }
                        },
                        modifier = Modifier.animateItem()
                    )
                }
            }

            if (mcpConfigs.isEmpty()) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(text = stringResource(R.string.setting_mcp_page_no_mcp_servers_found))
                    Text(
                        text = stringResource(R.string.setting_mcp_page_add_one_to_get_started),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
    if (showImportDialog) {
        McpImportModal(
            onDismiss = { showImportDialog = false },
            onImport = { newConfigs ->
                val existingIds = mcpConfigs.map { it.commonOptions.name }.toSet()
                val toAdd = newConfigs.filter {
                    it.commonOptions.name.isNotBlank() &&
                        it.commonOptions.name !in existingIds
                }
                vm.updateSettings { it.copy(mcpServers = it.mcpServers + toAdd) }
                showImportDialog = false
            }
        )
    }
}

/** 紧凑列表行：状态点 + 名称/状态 + 开关 + 更多操作；整行 ≥48dp 可点。 */
@Composable
private fun McpServerRow(
    item: McpServerConfig,
    status: McpStatus,
    modifier: Modifier = Modifier,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
) {
    val mcpManager = koinInject<McpManager>()
    var showDeleteDialog by remember { mutableStateOf(false) }
    var errorDetail by remember { mutableStateOf<McpStatus.Error?>(null) }
    val effectiveStatus = if (!item.commonOptions.enable) McpStatus.Disabled else status
    val statusColor = mcpStatusColor(effectiveStatus)

    errorDetail?.let { error ->
        McpErrorDetailDialog(
            title = item.commonOptions.name.ifBlank { "MCP" },
            error = error,
            onDismiss = { errorDetail = null },
        )
    }
<<<<<<< HEAD
    Surface(
        onClick = { onEdit(item) },
        modifier = modifier,
        color = CustomColors.listItemColors.containerColor,
        shape = RoundedCornerShape(RmTheme.shapes.md.dp),
    ) {
=======

    Column(modifier = modifier.fillMaxWidth()) {
>>>>>>> 57a6c48bd (feat(presets): 合并 #763 预制 MCP/Skills 收敛（含原生 Sequential Thinking），去掉重复错误码实现)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .clickable(onClick = onEdit)
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .drawWithContent { drawCircle(color = statusColor) }
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.commonOptions.name.ifBlank { "MCP" },
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
                ) {
                    if (effectiveStatus == McpStatus.Connecting ||
                        effectiveStatus == McpStatus.Authorizing ||
                        effectiveStatus is McpStatus.Reconnecting
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
                    }
                    Text(
                        text = mcpStatusLabel(item, effectiveStatus),
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (effectiveStatus is McpStatus.Error) {
                            Modifier.clickable { errorDetail = effectiveStatus }
                        } else {
                            Modifier
                        },
                    )
                }
            }
            if (effectiveStatus == McpStatus.NeedsAuthorization) {
                val context = LocalContext.current
                TextButton(onClick = { mcpManager.startAuthorization(item, context) }) {
                    Text(stringResource(R.string.setting_mcp_auth_oauth_login))
                }
            }
            Switch(
                checked = item.commonOptions.enable,
                onCheckedChange = onToggle,
            )
            ItemActionMenu(
                actions = listOf(
                    ItemAction(
                        text = stringResource(R.string.setting_mcp_action_configure),
                        icon = HugeIcons.Edit02,
                        onClick = onEdit,
                    ),
                    ItemAction(
                        text = stringResource(R.string.delete),
                        icon = HugeIcons.Delete01,
                        destructive = true,
                        onClick = { showDeleteDialog = true },
                    ),
                )
            )
        }
        if (effectiveStatus == McpStatus.NeedsAuthorization ||
            effectiveStatus is McpStatus.NotConfigured ||
            (effectiveStatus is McpStatus.Error && item.missingCredential)
        ) {
            Text(
                text = stringResource(R.string.setting_mcp_status_next_step),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onEdit)
                    .padding(start = 36.dp, end = 16.dp, bottom = 10.dp),
            )
        }
    }

    RikkaConfirmDialog(
        show = showDeleteDialog,
        title = stringResource(R.string.confirm_delete),
        confirmText = stringResource(R.string.delete),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            showDeleteDialog = false
            onDelete()
        },
        onDismiss = { showDeleteDialog = false },
    ) {
        Text(stringResource(R.string.common_delete_confirm_message, item.commonOptions.name))
    }
}

/** 技术详情弹窗：默认只给一句可操作的提示，原始异常折叠在下面，可复制，但不会主动显示凭据。 */
@Composable
internal fun McpErrorDetailDialog(
    title: String,
    error: McpStatus.Error,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var showDetail by remember { mutableStateOf(false) }
    val detailText = error.detail ?: error.message
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                Text(
                    text = mcpErrorActionLabel(error.code),
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = { showDetail = !showDetail }) {
                    Text(
                        if (showDetail) {
                            stringResource(R.string.setting_mcp_error_hide_details)
                        } else {
                            stringResource(R.string.setting_mcp_error_details)
                        }
                    )
                }
                if (showDetail) {
                    SelectionContainer {
                        Text(
                            text = detailText,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .heightIn(max = 260.dp)
                                .verticalScroll(rememberScrollState()),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    context.writeClipboardText(detailText)
                    onDismiss()
                }
            ) {
                Text(stringResource(R.string.copy))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

private fun McpServerConfig.withEnabled(enabled: Boolean): McpServerConfig =
    clone(commonOptions = commonOptions.copy(enable = enabled))

private fun parseMcpServersFromJson(json: String): List<McpServerConfig> {
    val root = Json.parseToJsonElement(json).jsonObject
    val mcpServers = root["mcpServers"]?.jsonObject ?: return emptyList()
    return mcpServers.entries.mapNotNull { (name, element) ->
        val obj = element.jsonObject
        val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: "streamable_http"
        val url = obj["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        val headers = obj["headers"]?.jsonObject?.entries?.map { (k, v) ->
            k to (v.jsonPrimitive.contentOrNull ?: "")
        } ?: emptyList()
        val commonOptions = McpCommonOptions(name = name, headers = headers)
        when (type) {
            "sse" -> McpServerConfig.SseTransportServer(commonOptions = commonOptions, url = url)
            else -> McpServerConfig.StreamableHTTPServer(commonOptions = commonOptions, url = url)
        }
    }
}

@Composable
private fun McpImportModal(
    onDismiss: () -> Unit,
    onImport: (List<McpServerConfig>) -> Unit,
) {
    var jsonText by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val noValidConfigMsg = stringResource(R.string.setting_mcp_page_import_no_valid_config)
    val parseErrorMsg = stringResource(R.string.setting_mcp_page_import_parse_error)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.7f)
                .padding(16.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value)
        ) {
            Text(stringResource(R.string.setting_mcp_page_import_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.setting_mcp_page_import_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = jsonText,
                onValueChange = {
                    jsonText = it
                    errorMessage = null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                placeholder = { Text("{ \"mcpServers\": { ... } }") },
                isError = errorMessage != null,
                supportingText = errorMessage?.let { msg -> { Text(msg, color = MaterialTheme.colorScheme.error) } }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value, Alignment.End)
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel))
                }
                Button(
                    onClick = {
                        try {
                            val configs = parseMcpServersFromJson(jsonText.trim())
                            if (configs.isEmpty()) {
                                errorMessage = noValidConfigMsg
                            } else {
                                onImport(configs)
                            }
                        } catch (e: Exception) {
                            reportSettingsFailure("settings.mcp.import", e)
                            errorMessage = parseErrorMsg.format(e.message ?: "")
                        }
                    }
                ) {
                    Text(stringResource(R.string.setting_mcp_page_import_confirm))
                }
            }
        }
    }
}
