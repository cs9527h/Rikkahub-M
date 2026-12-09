package me.rerere.rikkahub.ui.pages.extensions.workspace

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.ProjectTaskStatus
import me.rerere.rikkahub.data.repository.ProjectArtifactRepository
import me.rerere.rikkahub.data.repository.ProjectTaskRepository
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.ui.theme.rounded
import org.koin.compose.koinInject

private data class OverviewCounts(
    val totalTasks: Int = 0,
    val openTasks: Int = 0,
    val artifacts: Int = 0,
    val error: String? = null,
)

/**
 * 项目总览：把项目边界内的任务、成果、交互 UI、记忆和关联助手放在同一页。
 * 计数直接从工作区文件读取，不维护第二套统计缓存，避免项目复制/归档后数字失真。
 */
@Composable
fun WorkspaceOverviewPage(
    id: String,
    workspace: WorkspaceEntity?,
    onOpenTasks: () -> Unit,
    onOpenArtifacts: () -> Unit,
    onOpenGenUi: () -> Unit,
    onOpenMemory: (String?) -> Unit,
    onOpenAssistant: (String) -> Unit,
) {
    val taskRepository = koinInject<ProjectTaskRepository>()
    val artifactRepository = koinInject<ProjectArtifactRepository>()
    val settings = LocalSettings.current
    val assistants = settings.assistants.filter { it.workspaceId?.toString() == id }
    val counts by produceState(OverviewCounts(), id) {
        value = try {
            val tasks = withContext(Dispatchers.IO) { taskRepository.load(id) }
            val artifacts = withContext(Dispatchers.IO) { artifactRepository.load(id) }
            OverviewCounts(
                totalTasks = tasks.tasks.size,
                openTasks = tasks.tasks.count { it.status == ProjectTaskStatus.OPEN },
                artifacts = artifacts.artifacts.size,
            )
        } catch (error: Exception) {
            OverviewCounts(error = error.message ?: "读取项目数据失败")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(RmSpace.Lg.value),
        verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
    ) {
        Text(workspace?.name ?: "项目", style = MaterialTheme.typography.headlineSmall)
        Text(
            "${if (workspace?.isSsh() == true) "远程 SSH" else "本机"} · ${workspace?.root.orEmpty()}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Surface(
            shape = RmTheme.shapes.rounded(RmTheme.shapes.card),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(RmSpace.Lg.value),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Metric("待办任务", counts.openTasks.toString())
                Metric("全部任务", counts.totalTasks.toString())
                Metric("项目成果", counts.artifacts.toString())
                Metric("关联助手", assistants.size.toString())
            }
        }

        if (counts.error != null) {
            Text(counts.error ?: "", color = MaterialTheme.colorScheme.error)
        }

        Text("项目边界", style = MaterialTheme.typography.titleMedium)
        Text(
            "任务、成果、文件、交互 UI 都归属当前 workspace；记忆通过关联助手进入，避免跨项目串数据。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedButton(onClick = onOpenTasks, modifier = Modifier.fillMaxWidth()) {
            Text("打开项目任务（${counts.openTasks}/${counts.totalTasks}）")
        }
        OutlinedButton(onClick = onOpenArtifacts, modifier = Modifier.fillMaxWidth()) {
            Text("打开项目成果（${counts.artifacts}）")
        }
        OutlinedButton(onClick = onOpenGenUi, modifier = Modifier.fillMaxWidth()) {
            Text("打开交互式 UI")
        }
        OutlinedButton(
            onClick = { onOpenMemory(assistants.firstOrNull()?.id?.toString()) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (assistants.isEmpty()) "打开全局记忆中心" else "打开项目助手记忆")
        }

        Text("关联助手", style = MaterialTheme.typography.titleMedium)
        if (assistants.isEmpty()) {
            Text(
                "还没有助手绑定到本项目。绑定后，会话与记忆才会稳定落在项目作用域。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            assistants.forEach { assistant ->
                Surface(
                    shape = RmTheme.shapes.rounded(RmTheme.shapes.container),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenAssistant(assistant.id.toString()) },
                ) {
                    Text(
                        assistant.name,
                        modifier = Modifier.padding(RmTheme.spacing.cardPadding.value),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
