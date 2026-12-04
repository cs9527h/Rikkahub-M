package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.feedback.FeedbackClient
import me.rerere.rikkahub.data.feedback.FeedbackDetail
import me.rerere.rikkahub.data.feedback.FeedbackResult
import me.rerere.rikkahub.data.feedback.MyFeedbackStore
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmShapeTokens
import me.rerere.rikkahub.ui.components.ui.RmSurfaceCard

/**
 * 单条反馈详情：状态、往来消息、补充说明、删除。
 *
 * 只有本地存着凭证的反馈才进得来；没有凭证时明确提示「本机没有这条反馈的查询凭证」，
 * 而不是拿编号去撞服务端。
 */
@Composable
fun SettingFeedbackDetailPage(
    publicId: String,
    client: FeedbackClient = remember { FeedbackClient() },
) {
    val context = LocalContext.current
    val navController = LocalNavController.current
    val scope = rememberCoroutineScope()

    val record = remember(publicId) { MyFeedbackStore.find(context, publicId) }
    var detail by remember { mutableStateOf<FeedbackDetail?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun refresh() {
        val current = record ?: return
        scope.launch {
            loading = true
            error = null
            when (val reply = client.fetch(current.publicId, current.token)) {
                is FeedbackResult.Ok -> {
                    detail = reply.value
                    MyFeedbackStore.updateStatus(context, current.publicId, reply.value.status)
                }

                is FeedbackResult.Failed -> error = reply.message
                is FeedbackResult.Offline -> error = reply.message
            }
            loading = false
        }
    }

    LaunchedEffect(publicId) { refresh() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("反馈详情") },
                navigationIcon = { BackButton() },
                actions = {
                    if (error == null) {
                        TextButton(onClick = { confirmDelete = true }) { Text("删除") }
                    }
                },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        if (record == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(RmSpace.Xxl.value),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
            ) {
                Text("本机没有这条反馈的查询凭证", style = MaterialTheme.typography.titleMedium)
                Text(
                    "查询私密反馈必须同时带编号与提交时生成的凭证。换过设备或清过应用数据后，凭证无法恢复。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Scaffold
        }
        val self = record

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    Text(
                        "${self.publicId} · ${feedbackCategoryLabel(self.category)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            when {
                loading && detail == null -> item {
                    Row(modifier = Modifier.fillMaxWidth().padding(RmSpace.Xxl.value)) {
                        CircularProgressIndicator()
                    }
                }

                error != null -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                        Text(error!!, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { refresh() }) { Text("重试") }
                    }
                }

                detail != null -> {
                    val current = detail!!
                    item {
                        RmSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(RmSpace.Lg.value),
                                verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                            ) {
                                Text(
                                    feedbackStatusLabel(current.status),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(current.body, style = MaterialTheme.typography.bodyMedium)
                                if (current.attachments.isNotEmpty()) {
                                    Text(
                                        "截图 ${current.attachments.size} 张（仅你与开发者可见）",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    current.createdAt.take(16).replace('T', ' '),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (current.messages.isNotEmpty()) {
                        item { Text("往来消息", style = MaterialTheme.typography.titleSmall) }
                        items(current.messages) { message ->
                            RmSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(RmSpace.Md.value),
                                    verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                                ) {
                                    Text(
                                        if (message.role == "admin") "开发者" else "我",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (message.role == "admin") {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                    Text(message.body, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        message.createdAt.take(16).replace('T', ' '),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(RmShapeTokens().card.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(RmSpace.Md.value),
                            verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                        ) {
                            OutlinedTextField(
                                value = note,
                                onValueChange = { note = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("补充说明") },
                                minLines = 2,
                            )
                            TextButton(
                                enabled = !sending && note.trim().isNotEmpty(),
                                onClick = {
                                    sending = true
                                    scope.launch {
                                        when (
                                            val reply = client.addMessage(
                                                current.publicId,
                                                self.token,
                                                note,
                                            )
                                        ) {
                                            is FeedbackResult.Ok -> {
                                                detail = reply.value
                                                note = ""
                                            }

                                            is FeedbackResult.Failed -> error = reply.message
                                            is FeedbackResult.Offline -> error = reply.message
                                        }
                                        sending = false
                                    }
                                },
                            ) { Text(if (sending) "发送中…" else "发送补充") }
                        }
                    }
                }
            }
        }
    }

    val target = if (confirmDelete) record else null
    if (target != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除这条反馈？") },
            text = { Text("服务端会连同回复与截图一起删除，无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        scope.launch {
                            when (val reply = client.deleteOwn(target.publicId, target.token)) {
                                is FeedbackResult.Ok -> {
                                    MyFeedbackStore.remove(context, target.publicId)
                                    navController.popBackStack()
                                }

                                is FeedbackResult.Failed -> error = reply.message
                                is FeedbackResult.Offline -> error = reply.message
                            }
                        }
                    },
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }
}
