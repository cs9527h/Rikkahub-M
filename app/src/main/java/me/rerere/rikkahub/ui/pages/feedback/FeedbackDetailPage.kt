package me.rerere.rikkahub.ui.pages.feedback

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.feedback.FeedbackMessage
import me.rerere.feedback.PublicState
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.feedback.FeedbackRepository
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.androidx.compose.koinViewModel

@Composable
fun FeedbackDetailPage(no: String, vm: FeedbackDetailVM = koinViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val repository = remember(vm) { vm.repository }
    var showSupplement by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var supplement by remember { mutableStateOf("") }

    LaunchedEffect(ui.deleted) {
        if (ui.deleted) navController.popBackStack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = ui.item?.let { "#${it.no}" } ?: stringResource(R.string.feedback_detail_title),
                        maxLines = 1,
                    )
                },
                navigationIcon = { BackButton() },
                colors = CustomColors.topBarColors,
            )
        },
        bottomBar = {
            ui.item?.takeIf { it.isOwner }?.let { item ->
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { showSupplement = true },
                            enabled = !ui.busy,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.feedback_supplement)) }
                        if (item.publicStateEnum == PublicState.NONE) {
                            OutlinedButton(
                                onClick = { vm.requestPublic() },
                                enabled = !ui.busy,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) { Text(stringResource(R.string.feedback_request_public)) }
                        } else {
                            OutlinedButton(
                                onClick = { vm.withdrawPublic() },
                                enabled = !ui.busy,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) { Text(stringResource(R.string.feedback_withdraw_public)) }
                        }
                    }
                }
            }
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        when {
            ui.loading && ui.item == null -> Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) { LinearProgressIndicator() }

            ui.error != null && ui.item == null -> Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(ui.error!!, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = vm::load) { Text(stringResource(R.string.feedback_retry)) }
            }

            else -> ui.item?.let { item ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusChip(item.feedbackStatus)
                        Spacer(Modifier.width(6.dp))
                        TagChip(typeLabel(item.feedbackType))
                        Spacer(Modifier.width(6.dp))
                        TagChip(publicStateLabel(item.publicStateEnum))
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = relativeTime(item.createdAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }

                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )

                    if (item.body.isNotBlank()) {
                        Text(text = item.body, style = MaterialTheme.typography.bodyMedium)
                    }

                    if (item.images.isNotEmpty()) {
                        val rows = item.images.chunked(3)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            rows.forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    row.forEach { image ->
                                        FeedbackThumb(
                                            repository = repository,
                                            image = image,
                                            modifier = Modifier.width(104.dp).height(104.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item.resolvedVersion?.let { version ->
                        Text(
                            text = stringResource(R.string.feedback_resolved_in, version),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    if (item.isOwner) {
                        item.diagnostics?.let { diagnostics ->
                            Card(colors = CustomColors.cardColors) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = stringResource(R.string.feedback_attached_diagnostics),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                    Text(
                                        text = diagnostics.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider()

                    Text(
                        text = stringResource(R.string.feedback_timeline),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item.messages.forEachIndexed { index, message ->
                            TimelineRow(message = message, last = index == item.messages.lastIndex)
                        }
                    }

                    if (!item.isOwner && item.publicStateEnum == PublicState.APPROVED) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = vm::markHelpful) {
                                Text(stringResource(R.string.feedback_helpful, item.helpful))
                            }
                            OutlinedButton(onClick = vm::report) {
                                Text(stringResource(R.string.feedback_report))
                            }
                        }
                    }

                    if (item.isOwner) {
                        TextButton(
                            onClick = { confirmDelete = true },
                            enabled = !ui.busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.feedback_delete),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    ui.error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    if (showSupplement) {
        AlertDialog(
            onDismissRequest = { showSupplement = false },
            title = { Text(stringResource(R.string.feedback_supplement)) },
            text = {
                OutlinedTextField(
                    value = supplement,
                    onValueChange = { supplement = it.take(2000) },
                    minLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.feedback_supplement_hint)) },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = supplement.trim().length >= 2,
                    onClick = {
                        vm.addMessage(supplement) {
                            supplement = ""
                            showSupplement = false
                        }
                    },
                ) { Text(stringResource(R.string.feedback_send)) }
            },
            dismissButton = {
                TextButton(onClick = { showSupplement = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.feedback_delete)) },
            text = { Text(stringResource(R.string.feedback_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.delete {}
                }) { Text(stringResource(R.string.feedback_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun TimelineRow(message: FeedbackMessage, last: Boolean) {
    val (label, color) = when (message.author) {
        "dev" -> stringResource(R.string.feedback_author_dev) to MaterialTheme.colorScheme.primary
        "user" -> stringResource(R.string.feedback_author_user) to MaterialTheme.colorScheme.secondary
        else -> stringResource(R.string.feedback_author_system) to MaterialTheme.colorScheme.outline
    }
    Row(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.width(12.dp), contentAlignment = Alignment.TopCenter) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = color,
                modifier = Modifier.padding(top = 5.dp).width(8.dp).height(8.dp),
            ) {}
        }
        Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = label, style = MaterialTheme.typography.labelMedium, color = color)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = relativeTime(message.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
            Text(text = message.body, style = MaterialTheme.typography.bodySmall)
        }
    }
}
