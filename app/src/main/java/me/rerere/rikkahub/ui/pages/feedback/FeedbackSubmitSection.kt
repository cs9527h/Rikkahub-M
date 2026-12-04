package me.rerere.rikkahub.ui.pages.feedback

import android.content.ClipData
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.ImageAdd01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.feedback.FeedbackApi
import me.rerere.rikkahub.data.feedback.FeedbackCategory
import me.rerere.rikkahub.data.feedback.FeedbackClient
import me.rerere.rikkahub.data.feedback.FeedbackDiagnostics
import me.rerere.rikkahub.data.feedback.FeedbackException
import me.rerere.rikkahub.data.feedback.FeedbackLocalStore
import me.rerere.rikkahub.data.feedback.FeedbackPolicy
import me.rerere.rikkahub.data.feedback.FeedbackScreenshots
import me.rerere.rikkahub.data.feedback.FeedbackVisibility
import me.rerere.rikkahub.data.feedback.MyFeedbackEntry
import me.rerere.rikkahub.data.feedback.SubmitFeedbackRequest
import me.rerere.rikkahub.data.feedback.SubmitFeedbackResponse
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import java.time.Instant
import java.util.Locale

/**
 * 提交反馈表单（#695）。
 *
 * 三条硬要求：
 * 1. **提交前必须展示服务端真值**：保留期与收集说明取自 `/v1/feedback/policy`，客户端不写死 180；
 *    读不到就明确报错并允许重试，不拿默认值假装成功。
 * 2. **技术诊断是单独授权**：默认不勾选，勾选后先把将要发送的白名单文本原样展示，再要一次确认。
 * 3. **截图重编码**：解码后重新压成 PNG，天然去掉 EXIF，并按 3 MiB / 张自检。
 *
 * 提交中禁用按钮防重复；失败显示真实错误并可手动重试；成功后展示服务端返回的编号与凭证。
 */
@Composable
internal fun FeedbackSubmitSection(
    client: FeedbackClient,
    store: FeedbackLocalStore,
    onOpenDetail: (String) -> Unit,
) {
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val clipboard = LocalClipboard.current
    val darkTheme = LocalDarkMode.current
    val scope = rememberCoroutineScope()

    var category by rememberSaveable { mutableStateOf(FeedbackCategory.BUG) }
    var body by rememberSaveable { mutableStateOf("") }
    var contact by rememberSaveable { mutableStateOf("") }
    var sharePublicly by rememberSaveable { mutableStateOf(false) }
    var screenshotUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var includeDiagnostics by rememberSaveable { mutableStateOf(false) }
    var diagnosticsConfirmed by rememberSaveable { mutableStateOf(false) }

    var submitting by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<SubmitFeedbackResponse?>(null) }
    var screenshotError by remember { mutableStateOf(false) }

    var policy by remember { mutableStateOf<FeedbackPolicy?>(null) }
    var policyLoading by remember { mutableStateOf(true) }
    var policyError by remember { mutableStateOf<String?>(null) }
    var policyReload by remember { mutableIntStateOf(0) }

    LaunchedEffect(policyReload) {
        policyLoading = true
        policyError = null
        try {
            policy = client.policy()
        } catch (error: FeedbackException) {
            policyError = error.message
        } finally {
            policyLoading = false
        }
    }

    val pickMedia = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(FeedbackApi.MAX_SCREENSHOTS),
    ) { uris ->
        val remaining = FeedbackApi.MAX_SCREENSHOTS - screenshotUris.size
        if (remaining <= 0 || uris.isEmpty()) return@rememberLauncherForActivityResult
        screenshotUris = (screenshotUris + uris.take(remaining)).take(FeedbackApi.MAX_SCREENSHOTS)
        screenshotError = false
    }

    val trimmedBody = body.trim()
    val bodyTooShort = trimmedBody.length < FeedbackApi.MIN_BODY_CHARS
    val bodyTooLong = body.length > FeedbackApi.MAX_BODY_CHARS
    val canSubmit = !submitting && policy != null && !bodyTooShort && !bodyTooLong

    val diagnosticsValues = remember(darkTheme, includeDiagnostics) {
        if (includeDiagnostics) FeedbackDiagnostics.describe(darkTheme) else emptyMap()
    }

    val copiedText = stringResource(R.string.feedback_copied)

    fun copy(value: String) {
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("feedback", value)))
            toaster.show(copiedText)
        }
    }

    fun submit() {
        if (submitting) return
        val currentPolicy = policy ?: return
        submitting = true
        failure = null
        screenshotError = false
        scope.launch {
            try {
                val attachments = screenshotUris.map { uri -> FeedbackScreenshots.load(context, uri) }
                if (attachments.any { it == null }) {
                    screenshotError = true
                    return@launch
                }
                val request = SubmitFeedbackRequest(
                    category = category.wire,
                    body = trimmedBody,
                    contact = contact.trim().ifBlank { null },
                    appVersion = me.rerere.rikkahub.BuildConfig.VERSION_NAME,
                    sdkMajor = Build.VERSION.SDK_INT,
                    locale = Locale.getDefault().toLanguageTag(),
                    visibility = if (sharePublicly) {
                        FeedbackVisibility.PUBLIC.wire
                    } else {
                        FeedbackVisibility.PRIVATE.wire
                    },
                    diagnostics = if (includeDiagnostics && diagnosticsConfirmed) diagnosticsValues else null,
                    attachments = attachments.filterNotNull(),
                )
                val response = client.submit(request)
                // 本地索引写失败不该盖掉「已经提交成功」这个事实：服务端那条反馈是真的，
                // 凭证也已经在手里，最多是「我的」少一条记录。
                runCatching {
                    store.add(
                        MyFeedbackEntry(
                            publicId = response.publicId,
                            queryToken = response.queryToken,
                            category = category.wire,
                            excerpt = trimmedBody.take(80),
                            submittedAt = response.createdAt.ifBlank { Instant.now().toString() },
                            retentionDays = response.retentionDays.takeIf { it > 0 }
                                ?: currentPolicy.retentionDays,
                        )
                    )
                }
                result = response
            } catch (error: FeedbackException) {
                failure = error.message
            } finally {
                submitting = false
            }
        }
    }

    val completed = result

    if (completed != null) {
        FeedbackSubmitSuccess(
            response = completed,
            onCopy = ::copy,
            onOpenDetail = { onOpenDetail(completed.publicId) },
        )
        return
    }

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
        item(key = "policy") {
            FeedbackSurfaceCard {
                FeedbackSectionTitle(title = stringResource(R.string.feedback_submit_policy_title))
                when {
                    policyLoading -> Text(
                        text = stringResource(R.string.feedback_submit_policy_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    policyError != null -> FeedbackErrorLine(
                        message = policyError.orEmpty(),
                        onRetry = { policyReload++ },
                    )

                    policy != null -> {
                        val loaded = policy
                        if (loaded != null && loaded.notice.isNotBlank()) {
                            Text(
                                text = loaded.notice,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = stringResource(
                                R.string.feedback_submit_policy_retention,
                                loaded?.retentionDays ?: FeedbackApi.DEFAULT_RETENTION_DAYS,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = stringResource(R.string.feedback_submit_policy_access),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item(key = "category") {
            CardGroup(title = { Text(stringResource(R.string.feedback_submit_category)) }) {
                FeedbackCategory.entries.forEach { option ->
                    item(
                        onClick = { category = option },
                        headlineContent = { Text(feedbackCategoryLabel(option)) },
                        trailingContent = {
                            RadioButton(
                                selected = category == option,
                                onClick = null,
                            )
                        },
                    )
                }
            }
        }

        item(key = "body") {
            CardGroup(title = { Text(stringResource(R.string.feedback_submit_body_label)) }) {
                formItem {
                    OutlinedTextField(
                        value = body,
                        onValueChange = { if (it.length <= FeedbackApi.MAX_BODY_CHARS) body = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 5,
                        placeholder = { Text(stringResource(R.string.feedback_submit_body_hint)) },
                        isError = bodyTooShort && body.isNotEmpty(),
                        supportingText = {
                            Text(
                                stringResource(
                                    R.string.feedback_submit_counter,
                                    body.length,
                                    FeedbackApi.MAX_BODY_CHARS,
                                )
                            )
                        },
                    )
                    if (bodyTooShort && body.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.feedback_submit_required, FeedbackApi.MIN_BODY_CHARS),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }

        item(key = "contact") {
            CardGroup(title = { Text(stringResource(R.string.feedback_submit_contact_label)) }) {
                formItem {
                    OutlinedTextField(
                        value = contact,
                        onValueChange = {
                            if (it.length <= FeedbackApi.MAX_CONTACT_CHARS) contact = it
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.feedback_submit_contact_hint)) },
                    )
                }
            }
        }

        item(key = "visibility") {
            CardGroup(title = { Text(stringResource(R.string.feedback_submit_visibility)) }) {
                switchItem(
                    checked = sharePublicly,
                    onCheckedChange = { sharePublicly = it },
                    headlineContent = {
                        Text(
                            if (sharePublicly) {
                                stringResource(R.string.feedback_submit_visibility_public)
                            } else {
                                stringResource(R.string.feedback_submit_visibility_private)
                            }
                        )
                    },
                    supportingContent = {
                        Text(stringResource(R.string.feedback_submit_visibility_public_desc))
                    },
                )
            }
        }

        item(key = "screenshots") {
            CardGroup(
                title = {
                    Text(stringResource(R.string.feedback_submit_screenshots, FeedbackApi.MAX_SCREENSHOTS))
                },
            ) {
                formItem {
                    Text(
                        text = stringResource(R.string.feedback_submit_screenshots_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    screenshotUris.forEachIndexed { index, uri ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                        ) {
                            AsyncImage(
                                model = uri,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(MaterialTheme.shapes.medium),
                            )
                            TextButton(
                                onClick = {
                                    screenshotUris = screenshotUris.filterIndexed { i, _ -> i != index }
                                    screenshotError = false
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(HugeIcons.Delete01, contentDescription = null)
                                Text(stringResource(R.string.feedback_submit_screenshots_remove))
                            }
                        }
                    }
                    if (screenshotError) {
                        Text(
                            text = stringResource(R.string.feedback_submit_screenshots_failed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (screenshotUris.size < FeedbackApi.MAX_SCREENSHOTS) {
                        TextButton(
                            onClick = {
                                pickMedia.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(HugeIcons.ImageAdd01, contentDescription = null)
                            Text(stringResource(R.string.feedback_submit_screenshots_add))
                        }
                    }
                }
            }
        }

        item(key = "diagnostics") {
            CardGroup(title = { Text(stringResource(R.string.feedback_submit_diagnostics)) }) {
                formItem {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.feedback_submit_diagnostics_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = includeDiagnostics,
                            onCheckedChange = {
                                includeDiagnostics = it
                                if (!it) diagnosticsConfirmed = false
                            },
                        )
                    }
                    if (includeDiagnostics) {
                        Text(
                            text = FeedbackDiagnostics.preview(diagnosticsValues),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { diagnosticsConfirmed = !diagnosticsConfirmed },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = diagnosticsConfirmed, onCheckedChange = null)
                            Text(
                                text = stringResource(R.string.feedback_submit_diagnostics_confirm),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }

        item(key = "failure") {
            val message = failure
            if (message != null) {
                FeedbackErrorLine(message = message)
            }
        }

        item(key = "submit") {
            Button(
                onClick = ::submit,
                enabled = canSubmit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                if (submitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(stringResource(R.string.feedback_submit_action))
                }
            }
            if (submitting) {
                Text(
                    text = stringResource(R.string.feedback_submit_action_sending),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FeedbackSubmitSuccess(
    response: SubmitFeedbackResponse,
    onCopy: (String) -> Unit,
    onOpenDetail: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(RmTheme.spacing.screenPadding.value),
        verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
    ) {
        FeedbackSurfaceCard {
            Text(
                text = stringResource(R.string.feedback_submit_success_code, response.publicId),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            ) {
                Text(
                    text = stringResource(R.string.feedback_submit_success_token, response.queryToken),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onCopy(response.queryToken) }) {
                    Icon(
                        imageVector = HugeIcons.Copy01,
                        contentDescription = stringResource(R.string.feedback_copy),
                    )
                }
            }
            Text(
                text = stringResource(R.string.feedback_submit_success_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(
                    R.string.feedback_submit_policy_retention,
                    response.retentionDays,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(
            onClick = onOpenDetail,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.feedback_submit_success_open))
        }
    }
}
