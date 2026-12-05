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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Refresh
import me.rerere.hugeicons.stroke.Settings01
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
                title = { Text("预制扩展") },
                navigationIcon = { BackButton() },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            val n = installer.restoreAll()
                            snackbar.showSnackbar("已恢复 $n 个预制项")
                        }
                    }) { Icon(HugeIcons.Refresh, "恢复全部") }
                    IconButton(onClick = { pendingRemoveAll = true }) {
                        Icon(HugeIcons.Delete01, "删除全部预制")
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
                    "开箱可用：免费、无需账号，已实测可连接。可选安装：需要你自己的账号或 API Key，默认关闭，填好凭据再开启。删掉的不会在升级后自动回来。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            item {
                val count = definitions.count { it.kind == PresetKind.SKILL && !it.isOptional }
                SectionTitle("开箱可用 · Skills $count")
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
                    onTest = {
                        scope.launch {
                            snackbar.showSnackbar("技能文件已就位；模型调用时按需读取正文")
                        }
                    },
                    onDelete = { pendingDelete = item },
                    onRestore = {
                        scope.launch {
                            installer.restore(item.id)
                            snackbar.showSnackbar("${item.name} 已恢复")
                        }
                    },
                )
            }

            item { SectionTitle("开箱可用 · MCP ${definitions.count { it.kind == PresetKind.MCP && !it.isOptional }}") }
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
                    onRestore = {
                        scope.launch {
                            installer.restore(item.id)
                            snackbar.showSnackbar("${item.name} 已恢复")
                        }
                    },
                )
            }

            item {
                SectionTitle("可选安装 · Skills ${definitions.count { it.kind == PresetKind.SKILL && it.isOptional }}")
                Hint("需要你自己的账号或 Key，默认不安装。开启前请先点「配置」填好凭据。")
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
                                "微信读书未配置 WEREAD_API_KEY，调用会明确报错"
                            } else {
                                "技能文件已就位；模型调用时按需读取正文"
                            }
                            snackbar.showSnackbar(msg)
                        }
                    },
                    onDelete = { pendingDelete = item },
                    onRestore = {
                        scope.launch {
                            installer.restore(item.id)
                            snackbar.showSnackbar("${item.name} 已恢复")
                        }
                    },
                )
            }

            item {
                SectionTitle("可选安装 · MCP ${definitions.count { it.kind == PresetKind.MCP && it.isOptional }}")
                Hint("需要 Key 或 OAuth 的服务放在这里，默认不连接、不注入工具。选中后按提示填写凭据。")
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
                    onRestore = {
                        scope.launch {
                            installer.restore(item.id)
                            snackbar.showSnackbar("${item.name} 已恢复")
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
                        Text("导入自己的 MCP")
                    }
                    TextButton(onClick = { navController.navigate(Screen.Skills) }) {
                        Text("管理自己的 Skills")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = RmTheme.spacing.inlineGap.value),
                    horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value),
                ) {
                    TextButton(onClick = {
                        scope.launch {
                            installer.setAllEnabled(true)
                            snackbar.showSnackbar("已启用全部预制项（已删除的会跳过）")
                        }
                    }) { Text("全部启用") }
                    TextButton(onClick = {
                        scope.launch {
                            installer.setAllEnabled(false)
                            snackbar.showSnackbar("已禁用全部预制项")
                        }
                    }) { Text("全部禁用") }
                }
            }
        }
    }

    pendingDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除 ${item.name}？") },
            text = { Text("会停止加载并移除它的配置与本地文件。之后只能由你手动恢复；其他扩展与聊天记录不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        installer.remove(item.id)
                        snackbar.showSnackbar("${item.name} 已删除，升级与重启都不会再自动添加")
                    }
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }

    if (pendingRemoveAll) {
        AlertDialog(
            onDismissRequest = { pendingRemoveAll = false },
            title = { Text("删除全部预制扩展？") },
            text = { Text("只删除官方预制项，你自己的 MCP 与 Skills 会保留。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingRemoveAll = false
                    scope.launch {
                        val n = installer.removeAllPresets()
                        snackbar.showSnackbar("已删除 $n 个预制项")
                    }
                }) { Text("全部删除") }
            },
            dismissButton = { TextButton(onClick = { pendingRemoveAll = false }) { Text("取消") } },
        )
    }

    if (configureWeread) {
        var draft by remember { mutableStateOf(settings.wereadApiKey) }
        AlertDialog(
            onDismissRequest = { configureWeread = false },
            title = { Text("微信读书授权") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value)) {
                    Text(
                        "在 weread.qq.com/r/weread-skills 扫码获取 wrk- 开头的 Key。它只保存在本机，不进入聊天、日志或诊断。",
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
                    scope.launch {
                        installer.setEnabled("skill.weread", true)
                        snackbar.showSnackbar("已保存并启用")
                    }
                    configureWeread = false
                }) { Text("保存并启用") }
            },
            dismissButton = { TextButton(onClick = { configureWeread = false }) { Text("取消") } },
        )
    }

    configureCredential?.let { item ->
        var draft by remember(item.id) { mutableStateOf(credentialOf(item)) }
        val label = item.authField ?: "API Key"
        AlertDialog(
            onDismissRequest = { configureCredential = null },
            title = { Text("${item.name} 凭据") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value)) {
                    Text(
                        "凭据只保存在本机，用来直接向官方服务发起请求；不会进入聊天、日志或诊断。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text(label) },
                        singleLine = true,
                    )
                    item.dependency?.let {
                        Text("依赖：$it", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        installer.setCredential(item.id, draft)
                        snackbar.showSnackbar(
                            if (draft.isBlank()) "已清除凭据" else "凭据已保存，正在重新连接"
                        )
                    }
                    configureCredential = null
                }) { Text("保存并启用") }
            },
            dismissButton = { TextButton(onClick = { configureCredential = null }) { Text("取消") } },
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
    onRestore: () -> Unit,
) {
    val removed = state?.removed == true
    val disabled = state?.disabled == true
    val userModified = state?.userModified == true
    val needsCredential = (item.auth == PresetAuth.API_KEY || item.auth == PresetAuth.PAT) &&
        item.authField != null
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
                                " 可选",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (removed) {
                            Text(
                                " 已删除",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else if (disabled) {
                            Text(
                                " 已禁用",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (userModified) {
                            Text(
                                " 已自定义",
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
                    append(
                        when (item.auth) {
                            PresetAuth.NONE -> "无需授权"
                            PresetAuth.API_KEY -> "需要 ${item.authField ?: "API Key"}"
                            PresetAuth.OAUTH -> "需要 OAuth 登录"
                            PresetAuth.PAT -> "需要个人访问令牌"
                        }
                    )
                    if (needsCredential) {
                        append(if (credential.isBlank()) " · 未填写" else " · 已填写")
                    }
                    item.dependency?.let { append(" · 依赖 $it") }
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
                    TextButton(onClick = onRestore) { Text("恢复") }
                } else {
                    TextButton(onClick = onConfigure) {
                        Icon(HugeIcons.Settings01, null)
                        Text(if (needsCredential) " 填凭据" else " 配置")
                    }
                    TextButton(onClick = onTest) { Text("测试") }
                    TextButton(onClick = onDelete) { Text("删除") }
                }
            }
        }
    }
}
