package me.rerere.rikkahub.ui.pages.setting

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.FloatingToolbarDefaults.ScreenOffset
import androidx.compose.material3.FloatingToolbarDefaults.floatingToolbarVerticalNestedScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.ai.core.InputSchema
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.FloppyDisk
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Tools
import me.rerere.hugeicons.stroke.View
import me.rerere.hugeicons.stroke.ViewOff
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.mcp.McpStatus
import me.rerere.rikkahub.data.ai.mcp.McpTool
import me.rerere.rikkahub.data.ai.mcp.missingCredential
import me.rerere.rikkahub.data.presets.PresetAuth
import me.rerere.rikkahub.data.presets.PresetDefinition
import me.rerere.rikkahub.data.presets.PresetInstaller
import me.rerere.rikkahub.data.presets.toPresetAuth
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.PagerTab
import me.rerere.rikkahub.ui.components.ui.PagerTabs
import me.rerere.rikkahub.ui.components.ui.Tag
import me.rerere.rikkahub.ui.components.ui.TagType
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.ui.components.FormItem
import me.rerere.ui.components.RikkaConfirmDialog
import me.rerere.ui.components.Switch
import me.rerere.ui.components.SwitchSize
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

private enum class McpDetailTab(
    override val icon: ImageVector,
    @param:StringRes private val labelRes: Int,
) : PagerTab {
    BASIC(HugeIcons.Settings03, R.string.setting_mcp_page_basic_settings),
    TOOLS(HugeIcons.Tools, R.string.setting_mcp_page_tools);

    override val label: String
        @Composable get() = stringResource(labelRes)
}

@Composable
fun SettingMcpDetailPage(id: Uuid, vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val config = settings.mcpServers.find { it.id == id } ?: return
    val pager = rememberPagerState { McpDetailTab.entries.size }
    val toaster = LocalToaster.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val installer = koinInject<PresetInstaller>()
    val mcpManager = koinInject<McpManager>()
    val scope = rememberCoroutineScope()
    val runtimeStatus by mcpManager.syncingStatus.collectAsStateWithLifecycle()
    val status = runtimeStatus[id] ?: McpStatus.Idle
    val preset = remember(config, settings.presetExtensions) {
        installer.definitionForServer(id.toString())
    }
    // 草稿放在页面这一层，切到工具页再切回来不会丢掉没保存的修改
    var draft by remember { mutableStateOf(config) }

    val onSave = {
        // 只合并基础设置里能改的字段，工具列表和 OAuth 状态以后台同步写回的为准
        vm.updateSettings { latest ->
            latest.copy(
                mcpServers = latest.mcpServers.map { server ->
                    if (server.id == id) {
                        draft.clone(
                            commonOptions = server.commonOptions.copy(
                                enable = draft.commonOptions.enable,
                                name = draft.commonOptions.name,
                                headers = draft.commonOptions.headers,
                            )
                        )
                    } else {
                        server
                    }
                }
            )
        }
        // 预制项：用户改过地址/请求头后，升级不再覆盖
        preset?.let { definition -> scope.launch { installer.markUserModified(definition.id) } }
        toaster.show(
            resources.getString(R.string.setting_provider_page_save_success),
            type = ToastType.Success
        )
    }
    val onDelete = {
        vm.updateSettings { latest ->
            latest.copy(mcpServers = latest.mcpServers.filter { it.id != id })
        }
        navController.popBackStack()
    }
    val onToolChange = { tool: McpTool ->
        vm.updateSettings { latest ->
            latest.copy(
                mcpServers = latest.mcpServers.map { server ->
                    if (server.id == id) {
                        server.clone(
                            commonOptions = server.commonOptions.copy(
                                tools = server.commonOptions.tools.map {
                                    if (it.name == tool.name) {
                                        it.copy(enable = tool.enable, needsApproval = tool.needsApproval)
                                    } else {
                                        it
                                    }
                                }
                            )
                        )
                    } else {
                        server
                    }
                }
            )
        }
    }

    Scaffold(
        containerColor = CustomColors.topBarColors.containerColor,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    BackButton()
                },
                colors = CustomColors.topBarColors,
                title = {
                    Text(
                        text = config.commonOptions.name.ifBlank { "MCP" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(it)
                .consumeWindowInsets(it)
        ) {
            PagerTabs(
                pagerState = pager,
                tabs = McpDetailTab.entries,
                modifier = Modifier.padding(vertical = RmSpace.Xs.value),
                contentPadding = PaddingValues(horizontal = RmSpace.Lg.value),
            )

            HorizontalPager(
                state = pager,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { page ->
                when (McpDetailTab.entries[page]) {
                    McpDetailTab.BASIC -> {
                        McpBasicSettingsTab(
                            draft = draft,
                            status = status,
                            preset = preset,
                            onEdit = { draft = it },
                            onSave = onSave,
                            onDelete = onDelete,
                        )
                    }

                    McpDetailTab.TOOLS -> {
                        McpToolsConfigure(
                            config = config,
                            onToolChange = onToolChange,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun McpBasicSettingsTab(
    draft: McpServerConfig,
    status: McpStatus,
    preset: PresetDefinition?,
    onEdit: (McpServerConfig) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
) {
    var showDeleteDialog by remember { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(true) }
    val canSave = draft.commonOptions.name.isNotBlank() && isValidMcpName(draft.commonOptions.name)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        McpCommonOptionsConfigure(
            config = draft,
            status = status,
            preset = preset,
            update = onEdit,
            modifier = Modifier.floatingToolbarVerticalNestedScroll(
                expanded = expanded,
                onExpand = { expanded = true },
                onCollapse = { expanded = false },
            ),
        )

        // 键盘弹出时收起，不然会盖住正在输入的那一行
        AnimatedVisibility(
            visible = !WindowInsets.isImeVisible,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(y = -ScreenOffset),
            enter = fadeIn() + scaleIn(initialScale = 0.8f),
            exit = fadeOut() + scaleOut(targetScale = 0.8f),
        ) {
            HorizontalFloatingToolbar(
                expanded = expanded,
                colors = CustomColors.floatingToolbarColors,
                leadingContent = {
                    IconButton(
                        onClick = {
                            showDeleteDialog = true
                        },
                    ) {
                        Icon(HugeIcons.Delete01, stringResource(R.string.delete))
                    }
                },
            ) {
                Button(
                    onClick = onSave,
                    enabled = canSave,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            HugeIcons.FloppyDisk,
                            contentDescription = stringResource(R.string.setting_mcp_page_save)
                        )
                        AnimatedVisibility(expanded) {
                            Row {
                                Spacer(modifier = Modifier.size(RmSpace.Sm.value))
                                Text(stringResource(R.string.setting_mcp_page_save))
                            }
                        }
                    }
                }
            }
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
        Text(stringResource(R.string.common_delete_confirm_message, draft.commonOptions.name))
    }
}

@Composable
private fun McpCommonOptionsConfigure(
    config: McpServerConfig,
    status: McpStatus,
    preset: PresetDefinition?,
    update: (McpServerConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            // 底部留出悬浮工具栏的位置
            .padding(
                start = RmSpace.Lg.value,
                top = RmSpace.Lg.value,
                end = RmSpace.Lg.value,
                bottom = RmTheme.sizes.scrollContentBottomInset.dp
            ),
        verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value)
    ) {
        McpStatusBanner(config = config, status = status)

        if (preset != null && preset.auth != PresetAuth.NONE &&
            config.commonOptions.presetAuth != null
        ) {
            McpAuthSection(config = config, preset = preset, status = status)
            HorizontalDivider()
        }

        // 启用/禁用开关
        FormItem(
            label = {
                Text(stringResource(R.string.setting_mcp_page_enable))
            },
            description = {
                Text(stringResource(R.string.setting_mcp_page_enable_desc))
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.setting_mcp_page_enable))
                Spacer(Modifier.weight(1f))
                Switch(
                    checked = config.commonOptions.enable,
                    onCheckedChange = { enabled ->
                        update(
                            when (config) {
                                is McpServerConfig.SseTransportServer -> config.copy(
                                    commonOptions = config.commonOptions.copy(enable = enabled)
                                )

                                is McpServerConfig.StreamableHTTPServer -> config.copy(
                                    commonOptions = config.commonOptions.copy(enable = enabled)
                                )
                            }
                        )
                    }
                )
            }
        }

        HorizontalDivider()

        // 名称输入框
        FormItem(
            label = {
                Text(stringResource(R.string.setting_mcp_page_name))
            },
            description = {
                Text(stringResource(R.string.setting_mcp_page_name_desc))
            }
        ) {
            val nameInvalid = !isValidMcpName(config.commonOptions.name)
            OutlinedTextField(
                value = config.commonOptions.name,
                onValueChange = { name ->
                    update(
                        when (config) {
                            is McpServerConfig.SseTransportServer -> config.copy(
                                commonOptions = config.commonOptions.copy(name = name)
                            )

                            is McpServerConfig.StreamableHTTPServer -> config.copy(
                                commonOptions = config.commonOptions.copy(name = name)
                            )
                        }
                    )
                },
                label = { Text(stringResource(R.string.setting_mcp_page_name)) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.setting_mcp_page_name_placeholder)) },
                isError = nameInvalid,
                supportingText = if (nameInvalid) {
                    { Text(stringResource(R.string.setting_mcp_page_name_invalid)) }
                } else {
                    null
                }
            )
        }

        HorizontalDivider()

        // 传输类型选择
        FormItem(
            label = {
                Text(stringResource(R.string.setting_mcp_page_transport_type))
            },
            description = {
                Text(stringResource(R.string.setting_mcp_page_transport_type_desc))
            }
        ) {
            val transportTypes = listOf(
                "Streamable HTTP",
                "SSE"
            )
            val currentTypeIndex = when (config) {
                is McpServerConfig.StreamableHTTPServer -> 0
                is McpServerConfig.SseTransportServer -> 1
            }

            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth()
            ) {
                transportTypes.forEachIndexed { index, type ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(index, transportTypes.size),
                        onClick = {
                            if (index != currentTypeIndex) {
                                val newConfig = when (index) {
                                    0 -> McpServerConfig.StreamableHTTPServer(
                                        id = config.id,
                                        commonOptions = config.commonOptions,
                                        url = when (config) {
                                            is McpServerConfig.SseTransportServer -> config.url
                                            is McpServerConfig.StreamableHTTPServer -> config.url
                                        }
                                    )

                                    1 -> McpServerConfig.SseTransportServer(
                                        id = config.id,
                                        commonOptions = config.commonOptions,
                                        url = when (config) {
                                            is McpServerConfig.SseTransportServer -> config.url
                                            is McpServerConfig.StreamableHTTPServer -> config.url
                                        }
                                    )

                                    else -> config
                                }
                                update(newConfig)
                            }
                        },
                        selected = index == currentTypeIndex
                    ) {
                        Text(type)
                    }
                }
            }
        }

        HorizontalDivider()

        // 服务器地址配置
        FormItem(
            label = {
                Text(stringResource(R.string.setting_mcp_page_server_url))
            },
            description = {
                Text(
                    when (config) {
                        is McpServerConfig.SseTransportServer -> stringResource(R.string.setting_mcp_page_sse_url_desc)
                        is McpServerConfig.StreamableHTTPServer -> stringResource(
                            R.string.setting_mcp_page_streamable_http_url_desc
                        )
                    }
                )
            }
        ) {
            OutlinedTextField(
                value = when (config) {
                    is McpServerConfig.SseTransportServer -> config.url
                    is McpServerConfig.StreamableHTTPServer -> config.url
                },
                onValueChange = { url ->
                    update(
                        when (config) {
                            is McpServerConfig.SseTransportServer -> config.copy(url = url)
                            is McpServerConfig.StreamableHTTPServer -> config.copy(url = url)
                        }
                    )
                },
                label = { Text(stringResource(R.string.setting_mcp_page_url_label)) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        when (config) {
                            is McpServerConfig.SseTransportServer -> stringResource(
                                R.string.setting_mcp_page_sse_url_placeholder
                            )
                            is McpServerConfig.StreamableHTTPServer -> stringResource(
                                R.string.setting_mcp_page_streamable_http_url_placeholder
                            )
                        }
                    )
                }
            )
        }

        HorizontalDivider()

        // 请求头配置
        FormItem(
            label = {
                Text(stringResource(R.string.setting_mcp_page_custom_headers))
            },
            description = {
                Text(stringResource(R.string.setting_mcp_page_custom_headers_desc))
            }
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)
            ) {
                config.commonOptions.headers.forEachIndexed { index, header ->
                    var headerName by remember(header.first) { mutableStateOf(header.first) }
                    var headerValue by remember(header.second) { mutableStateOf(header.second) }
                    var headerValueVisible by rememberSaveable { mutableStateOf(false) }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            OutlinedTextField(
                                value = headerName,
                                onValueChange = {
                                    headerName = it
                                    val updatedHeaders =
                                        config.commonOptions.headers.toMutableList()
                                    updatedHeaders[index] =
                                        it.trim() to updatedHeaders[index].second
                                    update(
                                        when (config) {
                                            is McpServerConfig.SseTransportServer -> config.copy(
                                                commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                            )

                                            is McpServerConfig.StreamableHTTPServer -> config.copy(
                                                commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                            )
                                        }
                                    )
                                },
                                label = { Text(stringResource(R.string.setting_mcp_page_header_name)) },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = {
                                    Text(
                                        stringResource(R.string.setting_mcp_page_header_name_placeholder)
                                    )
                                }
                            )
                            Spacer(Modifier.height(RmSpace.Sm.value))
                            OutlinedTextField(
                                value = headerValue,
                                onValueChange = {
                                    headerValue = it
                                    val updatedHeaders =
                                        config.commonOptions.headers.toMutableList()
                                    updatedHeaders[index] = updatedHeaders[index].first to it.trim()
                                    update(
                                        when (config) {
                                            is McpServerConfig.SseTransportServer -> config.copy(
                                                commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                            )

                                            is McpServerConfig.StreamableHTTPServer -> config.copy(
                                                commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                            )
                                        }
                                    )
                                },
                                label = { Text(stringResource(R.string.setting_mcp_page_header_value)) },
                                modifier = Modifier.fillMaxWidth(),
                                visualTransformation = if (headerValueVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { headerValueVisible = !headerValueVisible }) {
                                        Icon(
                                            if (headerValueVisible) HugeIcons.ViewOff else HugeIcons.View,
                                            contentDescription = null
                                        )
                                    }
                                },
                                placeholder = {
                                    Text(
                                        stringResource(R.string.setting_mcp_page_header_value_placeholder)
                                    )
                                }
                            )
                        }
                        IconButton(onClick = {
                            val updatedHeaders = config.commonOptions.headers.toMutableList()
                            updatedHeaders.removeAt(index)
                            update(
                                when (config) {
                                    is McpServerConfig.SseTransportServer -> config.copy(
                                        commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                    )

                                    is McpServerConfig.StreamableHTTPServer -> config.copy(
                                        commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                    )
                                }
                            )
                        }) {
                            Icon(
                                HugeIcons.Delete01,
                                contentDescription = stringResource(R.string.setting_mcp_page_delete_header)
                            )
                        }
                    }
                }

                Button(
                    onClick = {
                        val updatedHeaders = config.commonOptions.headers.toMutableList()
                        updatedHeaders.add("" to "")
                        update(
                            when (config) {
                                is McpServerConfig.SseTransportServer -> config.copy(
                                    commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                )

                                is McpServerConfig.StreamableHTTPServer -> config.copy(
                                    commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                )
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        HugeIcons.Add01,
                        contentDescription = stringResource(R.string.setting_mcp_page_add_header)
                    )
                    Spacer(Modifier.width(RmSpace.Xs.value))
                    Text(stringResource(R.string.setting_mcp_page_add_header))
                }
            }
        }
    }
}

@Composable
private fun McpToolsConfigure(
    config: McpServerConfig,
    onToolChange: (McpTool) -> Unit,
) {
    val mcpManager = koinInject<McpManager>()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(RmSpace.Lg.value),
        verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (mcpManager.getClient(config) == null) {
            item {
                Text(stringResource(R.string.setting_mcp_page_tools_unavailable_message))
            }
        }
        // 工具名在同一 server 内唯一；每张卡片自带折叠状态，没有 key 时刷新会串状态
        items(config.commonOptions.tools, key = { it.name }) { tool ->
            McpToolCard(
                tool = tool,
                onEnableChange = { onToolChange(tool.copy(enable = it)) },
                onNeedsApprovalChange = { onToolChange(tool.copy(needsApproval = it)) },
            )
        }
    }
}

@Composable
private fun McpToolCard(
    tool: McpTool,
    onEnableChange: (Boolean) -> Unit,
    onNeedsApprovalChange: (Boolean) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Surface(
        color = CustomColors.listItemColors.containerColor,
        shape = RoundedCornerShape(RmTheme.shapes.md.dp),
    ) {
        Column(
            modifier = Modifier
                .animateContentSize()
                .fillMaxWidth()
                .padding(RmSpace.Sm.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
        ) {
            // 第一行：工具名字和3个按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tool.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 需要审批开关
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                ) {
                    Text(
                        text = stringResource(R.string.setting_mcp_page_needs_approval),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Switch(
                        checked = tool.needsApproval,
                        onCheckedChange = onNeedsApprovalChange,
                        size = SwitchSize.Small
                    )
                }
                // 启用开关
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                ) {
                    Text(
                        text = "启用",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Switch(
                        checked = tool.enable,
                        onCheckedChange = onEnableChange,
                        size = SwitchSize.Small
                    )
                }
                // 展开/收起按钮
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.size(RmTheme.sizes.actionTarget.dp)
                ) {
                    Icon(
                        if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                        contentDescription = null,
                        modifier = Modifier.size(RmTheme.sizes.icon.dp)
                    )
                }
            }
            // 展开后显示描述和参数
            if (expanded) {
                // 描述
                if (!tool.description.isNullOrBlank()) {
                    Text(
                        text = tool.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    )
                }
                // 参数标签
                tool.inputSchema?.let { it as? InputSchema.Obj }?.let { schema ->
                    if (schema.properties.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                            verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                        ) {
                            schema.properties.forEach { (key, _) ->
                                Tag(
                                    type = if (schema.required?.contains(key) == true) TagType.INFO else TagType.DEFAULT
                                ) {
                                    Text(
                                        text = key,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 顶部状态条：开关状态与真实连接状态分开说，错误只给一句可操作提示。 */
@Composable
private fun McpStatusBanner(config: McpServerConfig, status: McpStatus) {
    val effective = if (!config.commonOptions.enable) McpStatus.Disabled else status
    var showError by remember { mutableStateOf(false) }
    val color = mcpStatusColor(effective)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value),
    ) {
        Box(
            modifier = Modifier
                .size(RmTheme.sizes.statusDot.dp)
                .drawWithContent { drawCircle(color = color) }
        )
        Text(
            text = mcpStatusLabel(config, effective),
            style = MaterialTheme.typography.bodyMedium,
            color = color,
            modifier = Modifier.weight(1f),
        )
        if (effective is McpStatus.Error) {
            TextButton(onClick = { showError = true }) {
                Text(stringResource(R.string.setting_mcp_error_details))
            }
        }
    }
    if (showError && effective is McpStatus.Error) {
        McpErrorDetailDialog(
            title = config.commonOptions.name.ifBlank { "MCP" },
            error = effective,
            onDismiss = { showError = false },
        )
    }
}

/**
 * 预制项认证入口。
 *
 * PAT / API Key 直接写进预制凭据（不要求用户自己拼 Authorization 头）；
 * OAuth 只给“登录/重新授权/退出登录”，待授权是正常状态，不当作故障。
 */
@Composable
private fun McpAuthSection(
    config: McpServerConfig,
    preset: PresetDefinition,
    status: McpStatus,
) {
    val installer = koinInject<PresetInstaller>()
    val mcpManager = koinInject<McpManager>()
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val context = LocalContext.current
    // 文案在组合期取：Configuration 变化时会跟着重组，回调里再 context.getString 会拿旧值
    // （Lint LocalContextGetResourceValueCall）。
    val authClearedMessage = stringResource(R.string.setting_mcp_auth_cleared)
    val authSavedMessage = stringResource(R.string.setting_mcp_auth_saved)
    val auth = config.commonOptions.presetAuth ?: preset.toPresetAuth(null)
    var credential by remember(config.id, auth.credential) {
        mutableStateOf(auth.credential.orEmpty())
    }
    var visible by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    FormItem(
        label = { Text(stringResource(R.string.setting_mcp_auth_title)) },
        description = {
            Text(
                preset.authField?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.setting_mcp_auth_default_field)
            )
        },
    ) {
        if (auth.allowsOAuth) {
            Column(verticalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value)) {
                Text(
                    text = stringResource(R.string.setting_mcp_auth_oauth_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value)) {
                    Button(onClick = { mcpManager.startAuthorization(config, context) }) {
                        Text(
                            stringResource(
                                if (config.commonOptions.oauth?.isAuthorized == true) {
                                    R.string.setting_mcp_auth_oauth_relogin
                                } else {
                                    R.string.setting_mcp_auth_oauth_login
                                }
                            )
                        )
                    }
                    if (config.commonOptions.oauth?.isAuthorized == true ||
                        status == McpStatus.NeedsAuthorization
                    ) {
                        TextButton(onClick = {
                            scope.launch {
                                mcpManager.clearAuthorization(config)
                                toaster.show(
                                    authClearedMessage,
                                    type = ToastType.Success,
                                )
                            }
                        }) {
                            Text(stringResource(R.string.setting_mcp_auth_oauth_clear))
                        }
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value)) {
                OutlinedTextField(
                    value = credential,
                    onValueChange = { credential = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = {
                        Text(
                            preset.authField?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.setting_mcp_auth_default_field)
                        )
                    },
                    visualTransformation = if (visible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                if (visible) HugeIcons.ViewOff else HugeIcons.View,
                                contentDescription = null,
                            )
                        }
                    },
                    supportingText = {
                        Text(
                            if (preset.authOptional) {
                                stringResource(R.string.setting_mcp_auth_optional_hint)
                            } else {
                                stringResource(R.string.setting_mcp_auth_saved_hint)
                            }
                        )
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value)) {
                    Button(
                        onClick = {
                            scope.launch {
                                saving = true
                                installer.setCredential(preset.id, credential)
                                saving = false
                                toaster.show(
                                    authSavedMessage,
                                    type = ToastType.Success,
                                )
                            }
                        },
                        enabled = !saving,
                    ) {
                        Text(stringResource(R.string.setting_mcp_auth_save))
                    }
                    if (credential.isNotBlank()) {
                        TextButton(onClick = {
                            credential = ""
                            scope.launch { installer.setCredential(preset.id, null) }
                        }) {
                            Text(stringResource(R.string.setting_mcp_auth_clear))
                        }
                    }
                }
            }
        }
    }
}

private fun isValidMcpName(name: String): Boolean {
    return name.isEmpty() || name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
}
