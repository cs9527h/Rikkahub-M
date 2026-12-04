package me.rerere.rikkahub.ui.pages.admin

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.feedback.FeedbackStatus
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.pages.feedback.StatusChip
import me.rerere.rikkahub.ui.pages.feedback.TagChip
import me.rerere.rikkahub.ui.pages.feedback.relativeTime
import me.rerere.rikkahub.ui.pages.feedback.statusLabel
import me.rerere.rikkahub.ui.pages.feedback.typeLabel
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.androidx.compose.koinViewModel

@Composable
fun AdminConsolePage(vm: AdminConsoleVM = koinViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.admin_console_title)) },
                navigationIcon = { BackButton() },
                actions = {
                    if (ui.authorized) {
                        TextButton(onClick = vm::logout) { Text(stringResource(R.string.admin_logout)) }
                    }
                },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (!ui.authorized) {
                TokenGate(ui = ui, vm = vm)
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    TabRow(selectedTabIndex = ui.tab.ordinal) {
                        AdminTab.entries.forEach { tab ->
                            Tab(
                                selected = ui.tab == tab,
                                onClick = { vm.setTab(tab) },
                                text = {
                                    Text(
                                        stringResource(
                                            when (tab) {
                                                AdminTab.STATS -> R.string.admin_tab_stats
                                                AdminTab.DIAGNOSTICS -> R.string.admin_tab_diagnostics
                                                AdminTab.FEEDBACK -> R.string.admin_tab_feedback
                                            }
                                        ),
                                        maxLines = 1,
                                    )
                                },
                            )
                        }
                    }
                    when (ui.tab) {
                        AdminTab.STATS -> StatsTab(ui)
                        AdminTab.DIAGNOSTICS -> DiagnosticsTab(ui, vm)
                        AdminTab.FEEDBACK -> FeedbackTab(ui, vm)
                    }
                }
            }
            ui.selected?.let { item ->
                FeedbackAdminSheet(ui = ui, vm = vm, onDismiss = vm::closeDetail)
            }
            ui.exportText?.let { text ->
                ExportDialog(text = text, onDismiss = vm::clearExport)
            }
            if (ui.selectedLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
private fun TokenGate(ui: AdminUi, vm: AdminConsoleVM) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.admin_gate_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = stringResource(R.string.admin_gate_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = ui.token,
            onValueChange = vm::setTokenInput,
            label = { Text(stringResource(R.string.admin_token_label)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
        ui.authError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
        }
        Button(
            onClick = { vm.authorize() },
            enabled = ui.token.isNotBlank() && !ui.checking,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(
                if (ui.checking) stringResource(R.string.admin_verifying) else stringResource(R.string.admin_login)
            )
        }
        Text(
            text = stringResource(R.string.admin_gate_note),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatsTab(ui: AdminUi) {
    val stats = ui.stats ?: return LoadingRow()
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard(stringResource(R.string.admin_stat_installs), stats.installsTotal.toString(), Modifier.weight(1f))
                MetricCard(stringResource(R.string.admin_stat_new), stats.newInstalls30d.toString(), Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("DAU", stats.dau.toString(), Modifier.weight(1f))
                MetricCard("WAU", stats.wau.toString(), Modifier.weight(1f))
                MetricCard("MAU", stats.mau.toString(), Modifier.weight(1f))
            }
        }
        if (stats.paused) {
            item {
                Text(
                    text = stringResource(R.string.admin_stats_paused),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        item { SectionTitle(stringResource(R.string.admin_stat_trend)) }
        item {
            val recent = stats.series.takeLast(14)
            val max = recent.maxOfOrNull { it.active }?.coerceAtLeast(1) ?: 1
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                recent.forEach { point ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(point.day.takeLast(5), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(48.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(10.dp)
                                .padding(end = 8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth((point.active.toFloat() / max).coerceIn(0f, 1f))
                                    .height(10.dp)
                                    .padding(0.dp),
                            ) {
                                Card(
                                    modifier = Modifier.fillMaxSize(),
                                    colors = CustomColors.cardColorsOnSurfaceContainer,
                                ) {}
                            }
                        }
                        Text(point.active.toString(), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.admin_stat_versions)) }
        items(stats.versions.entries.toList()) { (version, count) ->
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(version, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Text(count.toString(), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun DiagnosticsTab(ui: AdminUi, vm: AdminConsoleVM) {
    val report = ui.report
    if (report == null) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.admin_diag_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = vm::loadReport, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.admin_load))
            }
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(
                text = "${report.range.from} → ${report.range.to} · ${report.samples} 批样本",
                style = MaterialTheme.typography.labelMedium,
            )
        }
        item {
            Text(
                text = report.privacy,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item { SectionTitle(stringResource(R.string.admin_diag_metrics)) }
        if (report.metrics.isEmpty()) {
            item { Text(stringResource(R.string.admin_diag_empty), style = MaterialTheme.typography.bodySmall) }
        }
        items(report.metrics.entries.toList()) { (key, block) ->
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text(key, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Text(
                    "P50 ${block.p50.toInt()} · P95 ${block.p95.toInt()} · n=${block.count}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { SectionTitle(stringResource(R.string.admin_diag_errors)) }
        items(report.errors.take(20)) { error ->
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(error.code, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Text("${error.count} · ${error.versions} 版本", style = MaterialTheme.typography.labelSmall)
            }
        }
        item { SectionTitle(stringResource(R.string.admin_diag_versions)) }
        items(report.versions) { version ->
            Text(
                "${version.version} · ${version.samples} 批 · tier ${version.deviceTier}",
                style = MaterialTheme.typography.labelSmall,
            )
        }
        item {
            Text(
                text = stringResource(R.string.admin_diag_suppressed, report.suppressedGroups, report.suppressThreshold),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FeedbackTab(ui: AdminUi, vm: AdminConsoleVM) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.admin_feedback_total, ui.total),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { vm.loadFeedback(reset = true) }) {
                Text(stringResource(R.string.admin_refresh))
            }
            TextButton(onClick = vm::export) { Text(stringResource(R.string.admin_export)) }
        }
        ui.error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(ui.feedback, key = { it.no }) { item ->
                Card(
                    onClick = { vm.open(item.no) },
                    colors = CustomColors.cardColors,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.no, style = MaterialTheme.typography.labelSmall)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                item.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusChip(item.feedbackStatus)
                            TagChip(typeLabel(item.feedbackType))
                            TagChip(item.publicState)
                            Spacer(Modifier.weight(1f))
                            Text(relativeTime(item.createdAt), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            item {
                if (ui.feedback.size < ui.total) {
                    OutlinedButton(
                        onClick = vm::nextPage,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.admin_load_more)) }
                }
            }
        }
    }
}

@Composable
private fun FeedbackAdminSheet(ui: AdminUi, vm: AdminConsoleVM, onDismiss: () -> Unit) {
    val item = ui.selected ?: return
    var reply by remember(item.no) { mutableStateOf("") }
    var replyPublic by remember(item.no) { mutableStateOf(true) }
    var version by remember(item.no) { mutableStateOf(item.resolvedVersion.orEmpty()) }
    var announcing by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("#${item.no} ${item.title}", maxLines = 2) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusChip(item.feedbackStatus)
                    TagChip(typeLabel(item.feedbackType))
                    TagChip(item.publicState)
                }
                Text(item.body, style = MaterialTheme.typography.bodySmall)
                item.contact?.let {
                    Text("联系方式：$it", style = MaterialTheme.typography.labelSmall)
                }
                item.diagnostics?.let {
                    Text("诊断：${it.metrics} ${it.appVersion}", style = MaterialTheme.typography.labelSmall)
                }
                HorizontalDivider()
                item.messages.forEach { message ->
                    Text(
                        text = "[${message.author}] ${message.body}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                HorizontalDivider()
                OutlinedTextField(
                    value = reply,
                    onValueChange = { reply = it },
                    label = { Text(stringResource(R.string.admin_reply_hint)) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = replyPublic,
                        onClick = { replyPublic = !replyPublic },
                        label = { Text(stringResource(R.string.admin_reply_public)) },
                    )
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = { vm.reply(reply, replyPublic); reply = "" },
                        enabled = reply.trim().length >= 2,
                    ) { Text(stringResource(R.string.admin_send)) }
                }
                SectionTitle(stringResource(R.string.admin_status_title))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FeedbackStatus.entries.forEach { status ->
                        FilterChip(
                            selected = item.feedbackStatus == status,
                            onClick = { vm.setStatus(status, version.ifBlank { null }) },
                            label = { Text(statusLabel(status), style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
                OutlinedTextField(
                    value = version,
                    onValueChange = { version = it.take(32) },
                    label = { Text(stringResource(R.string.admin_fixed_version)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { vm.setPublic("approve") }) { Text(stringResource(R.string.admin_approve)) }
                    OutlinedButton(onClick = { vm.setPublic("hide") }) { Text(stringResource(R.string.admin_hide)) }
                    OutlinedButton(onClick = { vm.setPublic("reject") }) { Text(stringResource(R.string.admin_reject)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = vm::togglePin) {
                        Text(stringResource(if (item.pinned) R.string.admin_unpin else R.string.admin_pin))
                    }
                    OutlinedButton(onClick = { announcing = true }) {
                        Text(stringResource(R.string.admin_publish_announcement))
                    }
                    TextButton(onClick = { vm.delete(item.no) }) {
                        Text(stringResource(R.string.admin_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.feedback_close)) }
        },
    )

    if (announcing) {
        AnnouncementDialog(
            onDismiss = { announcing = false },
            onSubmit = { kind, title, body, ver, pinned ->
                vm.publishAnnouncement(kind, title, body, ver, pinned)
                announcing = false
            },
        )
    }
}

@Composable
private fun AnnouncementDialog(
    onDismiss: () -> Unit,
    onSubmit: (String, String, String, String?, Boolean) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var version by remember { mutableStateOf("") }
    var pinned by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.admin_publish_announcement)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(120) },
                    label = { Text(stringResource(R.string.admin_announcement_title)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it.take(5000) },
                    label = { Text(stringResource(R.string.admin_announcement_body)) },
                    minLines = 4,
                )
                OutlinedTextField(
                    value = version,
                    onValueChange = { version = it.take(32) },
                    label = { Text(stringResource(R.string.admin_fixed_version)) },
                    singleLine = true,
                )
                FilterChip(
                    selected = pinned,
                    onClick = { pinned = !pinned },
                    label = { Text(stringResource(R.string.admin_pin)) },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.trim().isNotEmpty() && body.trim().isNotEmpty(),
                onClick = { onSubmit("announcement", title.trim(), body.trim(), version.ifBlank { null }, pinned) },
            ) { Text(stringResource(R.string.admin_publish)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ExportDialog(text: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.admin_export_title)) },
        text = {
            Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.admin_export_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(text.take(4000), style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.feedback_close)) } },
    )
}

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, colors = CustomColors.cardColors) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun LoadingRow() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}
