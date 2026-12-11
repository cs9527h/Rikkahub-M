package me.rerere.rikkahub.ui.pages.extensions.workspace

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.rikkahub.data.model.ProjectArtifact
import me.rerere.rikkahub.data.model.ProjectTask
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProjectArtifactsPage(workspaceId: String) {
    val vm: ProjectArtifactsVM = koinViewModel(parameters = { parametersOf(workspaceId) })
    val state by vm.state.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<ArtifactPreview?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("项目成果") },
                navigationIcon = { BackButton() },
                actions = {
                    IconButton(onClick = vm::refresh) {
                        Icon(HugeIcons.Refresh01, contentDescription = "刷新")
                    }
                },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }) {
                Icon(HugeIcons.Add01, contentDescription = "登记成果")
            }
        },
    ) { padding ->
        when {
            state.loading -> Column(
                modifier = Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { CircularProgressIndicator() }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(RmSpace.Lg.value),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
            ) {
                state.error?.let { message ->
                    item { Text(message, color = MaterialTheme.colorScheme.error) }
                }
                if (state.board.artifacts.isEmpty()) {
                    item {
                        Text(
                            "还没有成果。把项目里的文本文件登记为成果，每次登记都会保存可校验的快照。",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = RmSpace.Xxl.value),
                        )
                    }
                }
                items(state.board.artifacts, key = { it.id }) { artifact ->
                    ArtifactCard(
                        artifact = artifact,
                        enabled = !state.saving,
                        sourceTaskTitle = state.tasks.firstOrNull { it.id == artifact.sourceTaskId }?.title,
                        onNewVersion = { vm.createVersion(artifact.id) },
                        onPreview = { version -> vm.preview(artifact.id, version) },
                        onDelete = { vm.delete(artifact.id) },
                    )
                }
            }
        }
    }

    if (showAdd) {
        AddArtifactDialog(
            tasks = state.tasks,
            onDismiss = { showAdd = false },
            onConfirm = { title, path, taskId ->
                vm.create(title, path, taskId)
                showAdd = false
            },
        )
    }

    state.preview?.let { preview ->
        AlertDialog(
            onDismissRequest = vm::dismissPreview,
            title = { Text("${preview.title} · v${preview.version}") },
            text = {
                Column(modifier = Modifier.heightIn(max = RmSpace.Huge.value * 10).verticalScroll(rememberScrollState())) {
                    Text(
                        preview.text,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingRestore = preview }, enabled = !state.saving) {
                    Text("回滚到此版本")
                }
            },
            dismissButton = { TextButton(onClick = vm::dismissPreview) { Text("关闭") } },
        )
    }
    pendingRestore?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("回滚到 v${target.version}？") },
            text = {
                Text("会把该快照写回 ${target.title} 的源文件。当前源文件若已有未登记修改，会先自动保存为新版本，不会被静默覆盖。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.restoreVersion(target.artifactId, target.version)
                        vm.dismissPreview()
                        pendingRestore = null
                    },
                    enabled = !state.saving,
                ) { Text("确认回滚") }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("取消") } },
        )
    }
    if (state.previewLoading) {
        Text("正在读取快照…", modifier = Modifier.padding(RmSpace.Lg.value))
    }
}

@Composable
private fun ArtifactCard(
    artifact: ProjectArtifact,
    sourceTaskTitle: String?,
    enabled: Boolean,
    onNewVersion: () -> Unit,
    onPreview: (Int) -> Unit,
    onDelete: () -> Unit,
) {
    val latest = artifact.latestVersion
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = CustomColors.listItemColors.containerColor,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(RmSpace.Lg.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(artifact.title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        artifact.sourcePath,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDelete, enabled = enabled) {
                    Icon(HugeIcons.Delete01, contentDescription = "删除成果")
                }
            }
            Text(
                text = latest?.let {
                    "最新 v${it.version} · ${formatTime(it.createdAt)} · ${it.sizeBytes} B · ${it.sha256.take(12)}…"
                } ?: "尚无版本",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = sourceTaskTitle?.let { "来源任务：$it" } ?: "来源：手工登记",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                artifact.versions.forEach { version ->
                    TextButton(onClick = { onPreview(version.version) }, enabled = enabled) {
                        Text("v${version.version}")
                    }
                }
                TextButton(onClick = onNewVersion, enabled = enabled) { Text("保存新版本") }
            }
        }
    }
}

@Composable
private fun AddArtifactDialog(
    tasks: List<ProjectTask>,
    onDismiss: () -> Unit,
    onConfirm: (title: String, path: String, taskId: String) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var path by remember { mutableStateOf("") }
    var selectedTaskId by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("登记项目成果") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Snug.value)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("成果标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = { Text("工作区相对路径，如 docs/spec.md") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "来源任务（可选）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                ) {
                    FilterChip(
                        selected = selectedTaskId.isEmpty(),
                        onClick = { selectedTaskId = "" },
                        label = { Text("手工登记") },
                    )
                    tasks.forEach { task ->
                        FilterChip(
                            selected = selectedTaskId == task.id,
                            onClick = { selectedTaskId = task.id },
                            label = { Text(task.title, maxLines = 1) },
                        )
                    }
                }
                Text(
                    "当前只支持文本成果快照，每次保存都会写入独立快照并校验 SHA-256。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(title, path, selectedTaskId) }, enabled = title.isNotBlank() && path.isNotBlank()) {
                Text("登记")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun formatTime(epochMillis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(epochMillis))
