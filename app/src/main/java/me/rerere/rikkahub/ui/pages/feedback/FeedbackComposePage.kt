package me.rerere.rikkahub.ui.pages.feedback

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.feedback.FeedbackAttachmentPayload
import me.rerere.rikkahub.data.feedback.FeedbackCategory
import me.rerere.rikkahub.data.feedback.FeedbackDraft
import me.rerere.rikkahub.data.feedback.FeedbackImagePreparer
import me.rerere.rikkahub.data.feedback.FeedbackPolicy
import me.rerere.rikkahub.data.feedback.FeedbackRepository
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.utils.plus

/**
 * 提交反馈。保留期、字数、附件上限全部来自 `/v1/feedback/policy`，不在客户端写死；
 * 默认私密，公开与诊断必须用户自己勾选，诊断可逐项预览。
 */
@Composable
fun FeedbackComposePage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { FeedbackRepository(context) }

    var policy by remember { mutableStateOf<FeedbackPolicy?>(null) }
    var category by remember { mutableStateOf(FeedbackCategory.BUG) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var publicVisible by remember { mutableStateOf(false) }
    var attachDiagnostics by remember { mutableStateOf(false) }
    var attachments by remember { mutableStateOf<List<Pair<Uri, FeedbackAttachmentPayload>>>(emptyList()) }
    var preparing by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf<String?>(null) }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var showDiagnosticsPreview by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        repository.policy().onSuccess { policy = it }
    }

    val maxAttachments = policy?.maxAttachments ?: FeedbackDraft.MAX_ATTACHMENTS
    val minBody = policy?.minBodyChars ?: FeedbackDraft.MIN_BODY
    val maxBody = policy?.maxBodyChars ?: FeedbackDraft.MAX_BODY

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxAttachments.coerceAtLeast(2))
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            preparing = true
            val accepted = attachments.toMutableList()
            for (uri in uris) {
                if (accepted.size >= maxAttachments) break
                FeedbackImagePreparer.prepare(context, uri).onSuccess { payload ->
                    accepted += uri to payload
                }.onFailure { errorRes = R.string.feedback_image_failed }
            }
            attachments = accepted
            preparing = false
        }
    }

    val draft = FeedbackDraft(
        category = category,
        title = title,
        body = body,
        contact = contact,
        visibilityPublic = publicVisible,
        attachDiagnostics = attachDiagnostics,
        attachments = attachments.map { it.second },
    )
    val validation = draft.validate(policy)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feedback_submit)) },
                navigationIcon = { BackButton() },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Lg.value),
        ) {
            item("category") {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    Text(stringResource(R.string.feedback_category), style = MaterialTheme.typography.titleSmall)
                    FeedbackCategory.entries.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                            row.forEach { option ->
                                FilterChip(
                                    selected = category == option,
                                    onClick = { category = option },
                                    label = { Text(feedbackCategoryLabel(option)) },
                                )
                            }
                        }
                    }
                }
            }
            item("fields") {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it.take(FeedbackDraft.MAX_TITLE) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(stringResource(R.string.feedback_field_title)) },
                        shape = MaterialTheme.shapes.large,
                    )
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it.take(maxBody) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 6,
                        label = { Text(stringResource(R.string.feedback_field_body)) },
                        supportingText = { Text("${body.trim().length}/$maxBody · min $minBody") },
                        shape = MaterialTheme.shapes.large,
                    )
                    OutlinedTextField(
                        value = contact,
                        onValueChange = { contact = it.take(FeedbackDraft.MAX_CONTACT) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(stringResource(R.string.feedback_field_contact)) },
                        shape = MaterialTheme.shapes.large,
                    )
                }
            }
            item("screenshots") {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    Text(stringResource(R.string.feedback_screenshots), style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                        attachments.forEach { (uri, _) ->
                            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value)) {
                                AsyncImage(
                                    model = uri,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(72.dp).clip(RoundedCornerShape(RmTheme.shapes.card.dp)),
                                )
                                TextButton(onClick = { attachments = attachments.filterNot { it.first == uri } }) {
                                    Text(stringResource(R.string.feedback_remove))
                                }
                            }
                        }
                        if (attachments.size < maxAttachments) {
                            TextButton(
                                enabled = !preparing,
                                onClick = {
                                    picker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                            ) {
                                if (preparing) CircularProgressIndicator(modifier = Modifier.size(18.dp))
                                else Text(stringResource(R.string.feedback_add_screenshot))
                            }
                        }
                    }
                    Text(
                        text = stringResource(R.string.feedback_screenshot_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item("privacy") {
                CardGroup {
                    switchItem(
                        checked = publicVisible,
                        onCheckedChange = { publicVisible = it },
                        headlineContent = { Text(stringResource(R.string.feedback_public_switch)) },
                        supportingContent = { Text(stringResource(R.string.feedback_public_desc)) },
                    )
                    switchItem(
                        checked = attachDiagnostics,
                        onCheckedChange = {
                            attachDiagnostics = it
                            if (it) showDiagnosticsPreview = true
                        },
                        headlineContent = { Text(stringResource(R.string.feedback_diagnostics_switch)) },
                        supportingContent = { Text(stringResource(R.string.feedback_diagnostics_desc)) },
                    )
                }
            }
            item("notice") {
                Text(
                    text = stringResource(
                        R.string.feedback_privacy_notice_days,
                        policy?.retentionDays ?: 180,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item("submit") {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    Button(
                        onClick = {
                            if (submitting) return@Button
                            errorRes = null
                            scope.launch {
                                submitting = true
                                repository.submit(draft, policy)
                                    .onSuccess { submitted = it.publicId }
                                    .onFailure { errorRes = friendlyErrorRes(it) }
                                submitting = false
                            }
                        },
                        enabled = validation == null && !submitting,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (submitting) CircularProgressIndicator(modifier = Modifier.size(18.dp))
                        else Text(stringResource(R.string.feedback_submit))
                    }
                    if (validation != null) {
                        Text(
                            text = stringResource(R.string.feedback_form_incomplete),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    errorRes?.let { res ->
                        Text(
                            text = stringResource(res),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(onClick = {
                            errorRes = null
                            scope.launch {
                                submitting = true
                                repository.submit(draft, policy)
                                    .onSuccess { submitted = it.publicId }
                                    .onFailure { errorRes = friendlyErrorRes(it) }
                                submitting = false
                            }
                        }) { Text(stringResource(R.string.feedback_retry)) }
                    }
                }
            }
        }
    }

    if (submitted != null) {
        AlertDialog(
            onDismissRequest = { submitted = null },
            title = { Text(stringResource(R.string.feedback_submitted)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    Text(stringResource(R.string.feedback_submitted_id, submitted.orEmpty()))
                    Text(
                        text = stringResource(
                            R.string.feedback_token_saved,
                            policy?.retentionDays ?: 180,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { submitted = null }) { Text(stringResource(R.string.feedback_close)) }
            },
        )
    }

    if (showDiagnosticsPreview) {
        AlertDialog(
            onDismissRequest = { showDiagnosticsPreview = false },
            title = { Text(stringResource(R.string.feedback_diagnostics_preview)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                    Text(
                        stringResource(R.string.feedback_diagnostics_preview_desc),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    FeedbackRepository.previewDiagnostics(context).forEach { (key, value) ->
                        Text("$key: $value", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDiagnosticsPreview = false }) {
                    Text(stringResource(R.string.feedback_close))
                }
            },
        )
    }
}

private fun friendlyErrorRes(error: Throwable): Int = when {
    error is me.rerere.rikkahub.data.feedback.FeedbackApiException -> when (error.code) {
        "rate_limited" -> R.string.feedback_error_rate_limited
        "payload_too_large" -> R.string.feedback_error_too_large
        "unauthorized" -> R.string.feedback_error_unauthorized
        else -> R.string.feedback_error_server
    }
    else -> R.string.feedback_error_network
}
