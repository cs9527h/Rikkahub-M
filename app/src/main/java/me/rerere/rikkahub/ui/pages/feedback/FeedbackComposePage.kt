package me.rerere.rikkahub.ui.pages.feedback

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollState as rememberHorizontalScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.feedback.FeedbackType
import me.rerere.feedback.FeedbackVisibility
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.feedback.FeedbackRepository
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.androidx.compose.koinViewModel

@Composable
fun FeedbackComposePage(vm: FeedbackComposeVM = koinViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val navController = LocalNavController.current
    var showDiagnostics by remember { mutableStateOf(false) }
    var confirmPublic by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(FeedbackRepository.MAX_IMAGES)
    ) { uris ->
        if (uris.isNotEmpty()) vm.addImages(context, uris)
    }

    // 成功才退回列表；失败留在原页并显示真实错误，用户可重试
    LaunchedEffect(ui.submit) {
        if (ui.submit is SubmitState.Done) {
            navController.popBackStack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feedback_compose_title)) },
                navigationIcon = { BackButton() },
                colors = CustomColors.topBarColors,
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(modifier = Modifier.navigationBarsPadding().imePadding()) {
                    (ui.submit as? SubmitState.Uploading)?.let { state ->
                        LinearProgressIndicator(
                            progress = { state.progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (ui.submit is SubmitState.Failed) {
                            Text(
                                text = (ui.submit as SubmitState.Failed).message,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Button(
                            onClick = { vm.submit() },
                            enabled = ui.draft.canSubmit && ui.submit !is SubmitState.Uploading,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                if (ui.submit is SubmitState.Uploading) {
                                    stringResource(R.string.feedback_submitting)
                                } else {
                                    stringResource(R.string.feedback_submit_now)
                                }
                            )
                        }
                    }
                }
            }
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.feedback_type_label),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(top = 8.dp),
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberHorizontalScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FeedbackType.entries.forEach { type ->
                    FilterChip(
                        selected = ui.draft.type == type,
                        onClick = { vm.setType(type) },
                        label = { Text(typeLabel(type)) },
                    )
                }
            }

            OutlinedTextField(
                value = ui.draft.title,
                onValueChange = vm::setTitle,
                label = { Text(stringResource(R.string.feedback_field_title)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("${ui.draft.title.length}/120") },
            )

            OutlinedTextField(
                value = ui.draft.description,
                onValueChange = vm::setDescription,
                label = { Text(stringResource(R.string.feedback_field_description)) },
                placeholder = { Text(stringResource(R.string.feedback_field_description_hint)) },
                minLines = 6,
                maxLines = 12,
                modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("${ui.draft.description.length}/5000") },
            )

            Text(
                text = stringResource(R.string.feedback_images_label, ui.draft.images.size, FeedbackRepository.MAX_IMAGES),
                style = MaterialTheme.typography.labelLarge,
            )
            if (ui.draft.images.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(ui.draft.images) { index, part ->
                        Box {
                            val bitmap = remember(part.fileName) {
                                runCatching {
                                    android.graphics.BitmapFactory.decodeByteArray(part.bytes, 0, part.bytes.size)
                                        ?.asImageBitmap()
                                }.getOrNull()
                            }
                            Box(
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            ) {
                                bitmap?.let {
                                    androidx.compose.foundation.Image(
                                        bitmap = it,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(2.dp)
                                    .size(22.dp)
                                    .clickable { vm.removeImage(index) },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("-", color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                enabled = ui.draft.images.size < FeedbackRepository.MAX_IMAGES,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.feedback_add_image))
            }
            ui.imageError?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                text = stringResource(R.string.feedback_image_privacy_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.feedback_diagnostics_title),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = stringResource(R.string.feedback_diagnostics_desc),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = ui.draft.attachDiagnostics,
                    onCheckedChange = { vm.setAttachDiagnostics(it) },
                )
            }
            TextButton(onClick = { showDiagnostics = true }) {
                Text(stringResource(R.string.feedback_diagnostics_preview))
            }

            OutlinedTextField(
                value = ui.draft.contact,
                onValueChange = vm::setContact,
                label = { Text(stringResource(R.string.feedback_field_contact)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = stringResource(R.string.feedback_visibility_label),
                style = MaterialTheme.typography.labelLarge,
            )
            VisibilityRow(
                selected = ui.draft.visibility == FeedbackVisibility.PRIVATE,
                title = stringResource(R.string.feedback_visibility_private),
                desc = stringResource(R.string.feedback_visibility_private_desc),
                onClick = { vm.setVisibility(FeedbackVisibility.PRIVATE) },
            )
            VisibilityRow(
                selected = ui.draft.visibility == FeedbackVisibility.PUBLIC,
                title = stringResource(R.string.feedback_visibility_public),
                desc = stringResource(R.string.feedback_visibility_public_desc),
                onClick = {
                    if (ui.draft.visibility == FeedbackVisibility.PUBLIC) {
                        vm.setVisibility(FeedbackVisibility.PRIVATE)
                    } else {
                        confirmPublic = true
                    }
                },
            )

            ui.policy?.let { policy ->
                Card(colors = CustomColors.cardColors) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.feedback_policy_title),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = buildString {
                                append(stringResource(R.string.feedback_policy_receiver)).append(policy.receiver).append('\n')
                                append(stringResource(R.string.feedback_policy_purpose)).append(policy.purpose).append('\n')
                                append(stringResource(R.string.feedback_policy_delete)).append(policy.delete).append('\n')
                                append(
                                    stringResource(
                                        R.string.feedback_policy_retention,
                                        policy.resolvedDays,
                                        policy.unresolvedDays,
                                    )
                                )
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showDiagnostics) {
        AlertDialog(
            onDismissRequest = { showDiagnostics = false },
            title = { Text(stringResource(R.string.feedback_diagnostics_preview)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.feedback_diagnostics_preview_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(vm.diagnosticsReadable(), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { showDiagnostics = false }) {
                    Text(stringResource(R.string.feedback_close))
                }
            },
        )
    }

    if (confirmPublic) {
        AlertDialog(
            onDismissRequest = { confirmPublic = false },
            title = { Text(stringResource(R.string.feedback_public_confirm_title)) },
            text = { Text(stringResource(R.string.feedback_public_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.setVisibility(FeedbackVisibility.PUBLIC)
                    confirmPublic = false
                }) { Text(stringResource(R.string.feedback_public_confirm_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmPublic = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun VisibilityRow(selected: Boolean, title: String, desc: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                desc,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
