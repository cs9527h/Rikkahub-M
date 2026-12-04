package me.rerere.rikkahub.ui.pages.feedback

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.feedback.FeedbackCategory
import me.rerere.rikkahub.data.feedback.FeedbackClient
import me.rerere.rikkahub.data.feedback.FeedbackException
import me.rerere.rikkahub.data.feedback.FeedbackLocalStore
import me.rerere.rikkahub.data.feedback.FeedbackMessage
import me.rerere.rikkahub.data.feedback.FeedbackStatus
import me.rerere.rikkahub.data.feedback.FeedbackTicket
import me.rerere.rikkahub.data.feedback.FeedbackVisibility
import me.rerere.rikkahub.data.feedback.MyFeedbackEntry
import me.rerere.rikkahub.data.feedback.displayTimestamp
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme

/**
 * 反馈详情（#695）：凭本机保存的 `query_token` 拉真实工单，展示状态、往来消息与附件数，
 * 支持复制凭证、补充说明、删除。凭证走请求头，不进 URL，也不在界面里明文铺开。
 */
@Composable
internal fun FeedbackDetailSection(
    client: FeedbackClient,
    store: FeedbackLocalStore,
    publicId: String,
    onDeleted: () -> Unit,
) {
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    val entries by store.entries.collectAsStateWithLifecycle(initialValue = emptyList<MyFeedbackEntry>())
    val entry = remember(entries, publicId) { entries.firstOrNull { it.publicId == publicId } }

    var ticket by remember { mutableStateOf<FeedbackTicket?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    var note by remember { mutableStateOf("") }
    var sendingNote by remember { mutableStateOf(false) }
    var noteSent by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    val queryToken = entry?.queryToken

    LaunchedEffect(publicId, queryToken, reload) {
        val token = queryToken ?: return@LaunchedEffect
        loading = true
        failure = null
        try {
            ticket = client.ticket(publicId, token)
        } catch (error: FeedbackException) {
            failure = error.message
        } finally {
            loading = false
        }
    }

    // 资源文本在 composable 作用域取一次：LocalContext.current.getString 不是 configuration-aware，
    // lint 的 LocalContextGetResourceValueCall 会直接报错（配置变更后拿到旧文案）。
    val copiedText = stringResource(R.string.feedback_copied)
    val deletedText = stringResource(R.string.feedback_detail_deleted)

    fun copyToken(token: String) {
        // LocalClipboard.setClipEntry 是 suspend：必须在协程里调用，否则编译期 ILLEGAL_SUSPEND_FUNCTION_CALL
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("feedback", token)))
            toaster.show(copiedText)
        }
    }

    val current = ticket

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = RmTheme.spacing.screenPadding.value,
            end = RmTheme.spacing.screenPadding.value,
            top = RmSpace.Sm.value,
            bottom = RmSpace.Xxxl.value,
        ),
        verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
    ) {
        item(key = "header") {
            FeedbackSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                ) {
                    Text(
                        text = publicId,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (current != null) {
                        FeedbackStatusChip(FeedbackStatus.fromWire(current.status))
                    } else if (loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                }
                if (current != null) {
                    FeedbackMetaLine(
                        listOfNotNull(
                            feedbackCategoryLabel(FeedbackCategory.fromWire(current.category)),
                            displayTimestamp(current.createdAt).takeIf { it.isNotBlank() },
                            if (current.visibility == FeedbackVisibility.PUBLIC.wire) {
                                stringResource(R.string.feedback_detail_visibility_public)
                            } else {
                                stringResource(R.string.feedback_detail_visibility_private)
                            },
                        ).joinToString(" · ")
                    )
                }
            }
        }

        if (failure != null) {
            item(key = "failure") {
                FeedbackErrorLine(message = failure.orEmpty(), onRetry = { reload++ })
            }
        }

        if (current != null) {
            item(key = "body") {
                FeedbackSurfaceCard {
                    Text(
                        text = current.body,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (current.attachments.isNotEmpty()) {
                        FeedbackMetaLine(
                            stringResource(
                                R.string.feedback_detail_attachments,
                                current.attachments.size,
                            )
                        )
                    }
                }
            }

            if (current.messages.isEmpty()) {
                item(key = "no-replies") {
                    Text(
                        text = stringResource(R.string.feedback_detail_no_replies),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                item(key = "messages-header") {
                    FeedbackSectionTitle(title = stringResource(R.string.feedback_detail_title))
                }
                items(current.messages.size, key = { "message-$it" }) { index ->
                    MessageRow(current.messages[index])
                }
            }

            item(key = "note") {
                FeedbackSurfaceCard {
                    FeedbackSectionTitle(title = stringResource(R.string.feedback_detail_note_label))
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        placeholder = { Text(stringResource(R.string.feedback_detail_note_hint)) },
                    )
                    Button(
                        onClick = {
                            val token = queryToken ?: return@Button
                            val text = note.trim()
                            if (text.isEmpty() || sendingNote) return@Button
                            sendingNote = true
                            noteSent = false
                            scope.launch {
                                try {
                                    client.addMessage(publicId, token, text)
                                    note = ""
                                    noteSent = true
                                    reload++
                                } catch (error: FeedbackException) {
                                    failure = error.message
                                } finally {
                                    sendingNote = false
                                }
                            }
                        },
                        enabled = note.isNotBlank() && !sendingNote,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.feedback_detail_note_send))
                    }
                    if (noteSent) {
                        Text(
                            text = stringResource(R.string.feedback_detail_note_sent),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        item(key = "token") {
            FeedbackSurfaceCard {
                FeedbackSectionTitle(title = stringResource(R.string.feedback_mine_token_label))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                ) {
                    Text(
                        text = queryToken?.let { maskedToken(it) } ?: "—",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { queryToken?.let(::copyToken) },
                        enabled = queryToken != null,
                    ) {
                        Icon(
                            imageVector = HugeIcons.Copy01,
                            contentDescription = stringResource(R.string.feedback_detail_copy_token),
                        )
                    }
                }
            }
        }

        item(key = "delete") {
            TextButton(
                onClick = { confirmingDelete = true },
                enabled = !deleting && queryToken != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(
                    text = stringResource(R.string.feedback_detail_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(stringResource(R.string.feedback_detail_delete)) },
            text = { Text(stringResource(R.string.feedback_detail_delete_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val token = queryToken ?: return@TextButton
                        confirmingDelete = false
                        deleting = true
                        scope.launch {
                            try {
                                client.delete(publicId, token)
                                store.remove(publicId)
                                toaster.show(deletedText)
                                onDeleted()
                            } catch (error: FeedbackException) {
                                failure = error.message
                            } finally {
                                deleting = false
                            }
                        }
                    },
                    enabled = !deleting,
                ) {
                    Text(
                        text = stringResource(R.string.feedback_detail_delete_action),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) {
                    Text(stringResource(R.string.feedback_cancel))
                }
            },
        )
    }
}

@Composable
private fun MessageRow(message: FeedbackMessage) {
    val fromAdmin = message.role == "admin"
    FeedbackSurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        ) {
            Text(
                text = if (fromAdmin) {
                    stringResource(R.string.feedback_detail_reply_admin)
                } else {
                    stringResource(R.string.feedback_detail_reply_user)
                },
                style = MaterialTheme.typography.labelLarge,
                color = if (fromAdmin) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            FeedbackMetaLine(displayTimestamp(message.createdAt))
        }
        Text(
            text = message.body,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** 凭证在界面上只露后 4 位：肩窥时看不到完整的，复制走按钮。 */
private fun maskedToken(token: String): String {
    val tail = token.takeLast(4)
    return "•".repeat(8) + tail
}
