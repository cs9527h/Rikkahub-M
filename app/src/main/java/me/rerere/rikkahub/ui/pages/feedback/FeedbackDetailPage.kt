package me.rerere.rikkahub.ui.pages.feedback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.feedback.FeedbackAttachmentRef
import me.rerere.rikkahub.data.feedback.FeedbackItem
import me.rerere.rikkahub.data.feedback.FeedbackRepository
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme

/** 本人反馈详情：状态、正文、截图、往来消息；可补充说明或永久删除。 */
@Composable
fun FeedbackDetailPage(publicId: String) {
    val context = LocalContext.current
    val navController = LocalNavController.current
    val scope = rememberCoroutineScope()
    val repository = remember { FeedbackRepository(context) }
    // 有本机凭证 = 本人反馈；否则是点开别人的公开条目，只读
    val isOwner = remember(publicId) { repository.hasLocalToken(publicId) }

    var detail by remember { mutableStateOf<FeedbackItem?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var actionFailed by remember { mutableStateOf(false) }
    var reply by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deleted by remember { mutableStateOf(false) }

    suspend fun reload() {
        loading = true
        repository.detail(publicId)
            .onSuccess { detail = it; failed = false; actionFailed = false }
            .onFailure { failed = true }
        loading = false
    }

    LaunchedEffect(publicId) { reload() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feedback_detail_title)) },
                navigationIcon = { BackButton() },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        when {
            loading -> Column(
                Modifier.fillMaxSize().padding(innerPadding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { CircularProgressIndicator() }

            failed || detail == null -> Column(
                Modifier.fillMaxSize().padding(innerPadding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.feedback_not_found), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { scope.launch { reload() } }) {
                    Text(stringResource(R.string.feedback_retry))
                }
            }

            else -> detail?.let { value ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = innerPadding,
                    verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
                ) {
                    if (actionFailed) {
                        item("action-failed") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                            ) {
                                Text(
                                    text = stringResource(R.string.error_title_operation),
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                TextButton(onClick = { actionFailed = false }) {
                                    Text(stringResource(R.string.feedback_close))
                                }
                            }
                        }
                    }
                    item("head") {
                        Column(
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FeedbackStatusBadge(value.statusEnum)
                                Text(
                                    text = feedbackCategoryLabel(value.categoryEnum),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = formatFeedbackTime(value.createdAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = stringResource(R.string.feedback_number, value.publicId),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = if (value.isPublic) {
                                    stringResource(R.string.feedback_public_hint)
                                } else {
                                    stringResource(R.string.feedback_private_hint)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    item("body") {
                        Text(
                            text = value.body.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    value.attachments.forEach { attachment ->
                        item("attachment-${attachment.id}") {
                            FeedbackAttachmentImage(
                                repository = repository,
                                publicId = value.publicId,
                                attachment = attachment,
                            )
                        }
                    }
                    if (value.messages.isNotEmpty()) {
                        item("timeline") {
                            Text(
                                text = stringResource(R.string.feedback_timeline),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                        value.messages.forEachIndexed { index, message ->
                            item("message-$index") {
                                FeedbackMessageRow(message.role, message.body, message.createdAt, asOwner = isOwner)
                            }
                        }
                    }
                    if (isOwner) item("reply") {
                        Column(
                            Modifier.padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                        ) {
                            OutlinedTextField(
                                value = reply,
                                onValueChange = { reply = it.take(4_000) },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 2,
                                label = { Text(stringResource(R.string.feedback_add_note)) },
                                shape = MaterialTheme.shapes.large,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                                TextButton(
                                    enabled = reply.isNotBlank() && !busy,
                                    onClick = {
                                        scope.launch {
                                            busy = true
                                            actionFailed = false
                                            repository.appendMessage(publicId, reply)
                                                .onSuccess { detail = it; reply = ""; actionFailed = false }
                                                // 补充说明失败只提示这一动作，不能把已经加载好的详情整页换掉
                                                .onFailure { actionFailed = true }
                                            busy = false
                                        }
                                    },
                                ) { Text(stringResource(R.string.feedback_send_note)) }
                                TextButton(enabled = !busy, onClick = { confirmDelete = true }) {
                                    Text(
                                        text = stringResource(R.string.feedback_delete),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.feedback_delete)) },
            text = { Text(stringResource(R.string.feedback_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        repository.delete(publicId)
                            .onSuccess { deleted = true }
                            .onFailure { actionFailed = true }
                    }
                }) { Text(stringResource(R.string.feedback_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.feedback_close)) }
            },
        )
    }

    if (deleted) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.feedback_delete_done)) },
            confirmButton = {
                TextButton(onClick = {
                    deleted = false
                    navController.popBackStack()
                }) { Text(stringResource(R.string.feedback_close)) }
            },
        )
    }
}

@Composable
internal fun FeedbackMessageRow(role: String, body: String, createdAt: String, asOwner: Boolean = true) {
    val official = role == "admin"
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
    ) {
        Text(
            text = (if (official) stringResource(R.string.feedback_developer) else if (asOwner) stringResource(R.string.feedback_you) else stringResource(R.string.feedback_user)) +
                " · " + formatFeedbackTime(createdAt),
            style = MaterialTheme.typography.labelSmall,
            color = if (official) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (official) FontWeight.SemiBold else FontWeight.Normal,
        )
        Text(body, style = MaterialTheme.typography.bodyMedium)
    }
}

/** 截图按 id 现取现显，缓存到私有 cacheDir；服务端返回 no-store。 */
@Composable
internal fun FeedbackAttachmentImage(
    repository: FeedbackRepository,
    publicId: String,
    attachment: FeedbackAttachmentRef,
) {
    val context = LocalContext.current
    val file by produceState<java.io.File?>(initialValue = null, attachment.id) {
        value = repository.attachment(publicId, attachment.id).getOrNull()?.let { bytes ->
            java.io.File(context.cacheDir, "feedback-${attachment.id}.img").also { target ->
                runCatching { target.writeBytes(bytes) }
            }
        }
    }
    file?.let {
        AsyncImage(
            model = it,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .size(220.dp)
                .clip(RoundedCornerShape(RmTheme.shapes.card.dp)),
        )
    }
}
