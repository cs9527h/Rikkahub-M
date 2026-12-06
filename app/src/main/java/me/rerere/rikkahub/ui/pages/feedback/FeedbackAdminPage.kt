package me.rerere.rikkahub.ui.pages.feedback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.feedback.Announcement
import me.rerere.rikkahub.data.feedback.ArchivedFeedbackItem
import me.rerere.rikkahub.data.feedback.AdminFeedbackItem
import me.rerere.rikkahub.data.feedback.FeedbackItem
import me.rerere.rikkahub.data.feedback.FeedbackRepository
import me.rerere.rikkahub.data.feedback.FeedbackStats
import me.rerere.rikkahub.data.feedback.FeedbackStatus
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme

/**
 * 开发者模式里的反馈管理。
 *
 * 普通「开发者选项」开关不构成权限：没有服务端令牌时只有登录框；令牌由服务端逐请求校验，
 * 与统计/诊断后台共用同一个 TELEMETRY_ADMIN_TOKEN。客户端无任何内置管理员密码。
 */
@Composable
fun FeedbackAdminPage() {
    val context = LocalContext.current
    val navController = LocalNavController.current
    val scope = rememberCoroutineScope()
    val repository = remember { FeedbackRepository(context) }

    var token by remember { mutableStateOf(repository.adminToken().orEmpty()) }
    var input by remember { mutableStateOf("") }
    var verifying by remember { mutableStateOf(false) }
    var authFailed by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var statusFilter by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var feedbackItems by remember { mutableStateOf<List<AdminFeedbackItem>>(emptyList()) }
    var stats by remember { mutableStateOf(FeedbackStats()) }
    var announcements by remember { mutableStateOf<List<Announcement>>(emptyList()) }
    var archiveItems by remember { mutableStateOf<List<ArchivedFeedbackItem>>(emptyList()) }
    var archiveQuery by remember { mutableStateOf("") }
    var restoringId by remember { mutableStateOf<Long?>(null) }
    var loading by remember { mutableStateOf(false) }
    var showAnnouncementEditor by remember { mutableStateOf<Announcement?>(null) }
    var showNewAnnouncement by remember { mutableStateOf(false) }

    suspend fun loadRest() {
        if (token.isBlank() || loading) return
        loading = true
        if (tab == 0) {
            repository.adminList(status = statusFilter, query = query)
                .onSuccess {
                    feedbackItems = it.items
                    stats = it.stats
                    authFailed = false
                }
                .onFailure { authFailed = true }
        } else if (tab == 1) {
            repository.adminAnnouncements()
                .onSuccess { announcements = it; authFailed = false }
                .onFailure { authFailed = true }
        } else {
            // 180 天到期归档的反馈：默认不展示，需要时手动恢复
            repository.adminArchive(query = archiveQuery)
                .onSuccess { archiveItems = it; authFailed = false }
                .onFailure { authFailed = true }
        }
        loading = false
    }

    LaunchedEffect(token, tab, statusFilter, archiveQuery) {
        if (token.isBlank()) return@LaunchedEffect
        // 归档搜索按输入防抖，避免每敲一个字都打一次管理接口
        if (tab == 2 && archiveQuery.isNotBlank()) kotlinx.coroutines.delay(350)
        loadRest()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feedback_admin_title)) },
                navigationIcon = { BackButton() },
                actions = {
                    if (token.isNotBlank()) {
                        TextButton(onClick = {
                            repository.clearAdminToken()
                            token = ""
                            feedbackItems = emptyList()
                            announcements = emptyList()
                        }) { Text(stringResource(R.string.feedback_admin_logout)) }
                    }
                },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        if (token.isBlank()) {
            Column(
                Modifier.fillMaxSize().padding(innerPadding).padding(RmSpace.Lg.value),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
            ) {
                Text(stringResource(R.string.feedback_admin_token_hint), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.feedback_admin_token)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    shape = MaterialTheme.shapes.large,
                )
                Button(
                    enabled = input.isNotBlank() && !verifying,
                    onClick = {
                        scope.launch {
                            verifying = true
                            authFailed = false
                            repository.verifyAdmin(input.trim())
                                .onSuccess {
                                    repository.saveAdminToken(input.trim())
                                    token = input.trim()
                                    input = ""
                                }
                                .onFailure { authFailed = true }
                            verifying = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (verifying) CircularProgressIndicator(Modifier.size(18.dp))
                    else Text(stringResource(R.string.feedback_admin_login))
                }
                if (authFailed) {
                    Text(
                        stringResource(R.string.feedback_admin_auth_failed),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(innerPadding)) {
                TabRow(selectedTabIndex = tab) {
                    Tab(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        text = { Text(stringResource(R.string.feedback_tab_feedback)) },
                    )
                    Tab(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        text = { Text(stringResource(R.string.feedback_announcements)) },
                    )
                    Tab(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        text = { Text(stringResource(R.string.feedback_admin_tab_archive)) },
                    )
                }
                if (tab == 2) {
                    OutlinedTextField(
                        value = archiveQuery,
                        onValueChange = { archiveQuery = it.take(60) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        singleLine = true,
                        label = { Text(stringResource(R.string.feedback_admin_archive_search_hint)) },
                        shape = MaterialTheme.shapes.large,
                    )
                }
                if (tab == 0) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it.take(60) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        singleLine = true,
                        label = { Text(stringResource(R.string.feedback_search_hint)) },
                        shape = MaterialTheme.shapes.large,
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                    ) {
                        val filters: List<Pair<String?, Int?>> =
                            listOf(null to R.string.feedback_tab_all) +
                                FeedbackStatus.entries.map { it.wire to null }
                        filters.forEach { (wire, labelRes) ->
                            FilterChip(
                                selected = statusFilter == wire,
                                onClick = { statusFilter = wire },
                                label = {
                                    Text(
                                        if (labelRes != null) stringResource(labelRes)
                                        else feedbackStatusLabel(FeedbackStatus.fromWire(wire))
                                    )
                                },
                            )
                        }
                    }
                }
                when {
                    loading -> Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) { CircularProgressIndicator() }

                    authFailed -> Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(stringResource(R.string.feedback_admin_auth_failed), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { scope.launch { loadRest() } }) {
                            Text(stringResource(R.string.feedback_retry))
                        }
                    }

                    tab == 0 -> LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                    ) {
                        item("stats") { StatsCard(stats) }
                        items(feedbackItems, key = { it.id ?: it.publicId.hashCode().toLong() }) { item ->
                            AdminFeedbackCard(item) {
                                item.id?.let { id ->
                                    navController.navigate(Screen.FeedbackAdminDetail(id))
                                }
                            }
                        }
                    }

                    tab == 1 -> LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                    ) {
                        item("new") {
                            Button(
                                onClick = { showNewAnnouncement = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.feedback_admin_new_announcement)) }
                        }
                        items(announcements, key = { it.id }) { announcement ->
                            AnnouncementAdminRow(
                                announcement = announcement,
                                onTogglePublished = {
                                    scope.launch {
                                        repository.adminUpdateAnnouncement(
                                            announcement.id,
                                            announcement.title,
                                            announcement.body,
                                            announcement.pinned,
                                            !announcement.published,
                                        ).onSuccess { loadRest() }
                                    }
                                },
                                onEdit = { showAnnouncementEditor = announcement },
                                onDelete = {
                                    scope.launch {
                                        repository.adminDeleteAnnouncement(announcement.id).onSuccess { loadRest() }
                                    }
                                },
                            )
                        }
                    }

                    else -> LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                    ) {
                        if (archiveItems.isEmpty()) {
                            item("archive-empty") {
                                Text(
                                    text = stringResource(R.string.feedback_admin_archive_empty),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        items(archiveItems, key = { it.archiveId }) { item ->
                            ArchivedFeedbackCard(
                                item = item,
                                restoring = restoringId == item.archiveId,
                                onRestore = {
                                    scope.launch {
                                        restoringId = item.archiveId
                                        repository.adminRestoreArchive(item.archiveId)
                                            .onSuccess { loadRest() }
                                            .onFailure { authFailed = true }
                                        restoringId = null
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showNewAnnouncement || showAnnouncementEditor != null) {
        val editing = showAnnouncementEditor
        AnnouncementDialog(
            initial = editing,
            onDismiss = { showNewAnnouncement = false; showAnnouncementEditor = null },
            onSubmit = { title, body, pinned, published ->
                scope.launch {
                    val result = if (editing == null) {
                        repository.adminCreateAnnouncement(title, body, pinned)
                    } else {
                        repository.adminUpdateAnnouncement(editing.id, title, body, pinned, published)
                    }
                    result.onSuccess {
                        showNewAnnouncement = false
                        showAnnouncementEditor = null
                        loadRest()
                    }.onFailure { authFailed = true }
                }
            },
        )
    }
}

@Composable
private fun StatsCard(stats: FeedbackStats) {
    FeedbackBlock(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(RmSpace.Md.value), verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
            Text(
                text = stringResource(R.string.feedback_admin_stats_total, stats.total),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            val statusLine = FeedbackStatus.entries.map { status ->
                "${feedbackStatusLabel(status)} ${stats.byStatus[status.wire] ?: 0}"
            }.joinToString("  ")
            Text(
                text = statusLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            stats.oldestOpen?.let {
                Text(
                    text = stringResource(R.string.feedback_admin_oldest_open, formatFeedbackTime(it)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AdminFeedbackCard(item: AdminFeedbackItem, onClick: () -> Unit) {
    FeedbackBlock(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(RmSpace.Md.value), verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                Text(
                    text = "#${item.id}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FeedbackStatusBadge(item.statusEnum)
                Text(
                    text = feedbackCategoryLabel(item.categoryEnum),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (item.hasContact) {
                    Text(
                        text = stringResource(R.string.feedback_admin_contact),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = formatFeedbackTime(item.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!item.title.isNullOrBlank()) {
                Text(
                    text = (if (item.pinned) "📌 " else "") + item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = item.body,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (item.title.isNullOrBlank()) 3 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${item.publicId} · ${item.appVersion.orEmpty()} · API ${item.sdkMajor ?: "-"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AnnouncementAdminRow(
    announcement: Announcement,
    onTogglePublished: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                text = (if (announcement.pinned) "[${stringResource(R.string.feedback_pinned)}] " else "") +
                    announcement.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (announcement.published) stringResource(R.string.feedback_admin_published)
                else stringResource(R.string.feedback_admin_unpublished),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onTogglePublished) {
            Text(
                if (announcement.published) stringResource(R.string.feedback_admin_unpublish)
                else stringResource(R.string.feedback_admin_publish)
            )
        }
        TextButton(onClick = onEdit) { Text(stringResource(R.string.feedback_edit)) }
        TextButton(onClick = onDelete) {
            Text(stringResource(R.string.feedback_delete), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun AnnouncementDialog(
    initial: Announcement?,
    onDismiss: () -> Unit,
    onSubmit: (String, String, Boolean, Boolean) -> Unit,
) {
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var body by remember { mutableStateOf(initial?.body.orEmpty()) }
    var pinned by remember { mutableStateOf(initial?.pinned ?: false) }
    var published by remember { mutableStateOf(initial?.published ?: true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initial == null) R.string.feedback_admin_new_announcement else R.string.feedback_edit
                )
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(120) },
                    label = { Text(stringResource(R.string.feedback_field_title)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it.take(4000) },
                    label = { Text(stringResource(R.string.feedback_field_body)) },
                    minLines = 4,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.feedback_pinned), modifier = Modifier.weight(1f))
                    Switch(checked = pinned, onCheckedChange = { pinned = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.feedback_admin_published), modifier = Modifier.weight(1f))
                    Switch(checked = published, onCheckedChange = { published = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank() && body.isNotBlank(),
                onClick = { onSubmit(title, body, pinned, published) },
            ) { Text(stringResource(R.string.feedback_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.feedback_close)) }
        },
    )
}

/** 管理员详情：状态流转、回复、截图与诊断查看、删除。 */
@Composable
fun FeedbackAdminDetailPage(feedbackId: Long) {
    val context = LocalContext.current
    val navController = LocalNavController.current
    val scope = rememberCoroutineScope()
    val repository = remember { FeedbackRepository(context) }

    var detail by remember { mutableStateOf<FeedbackItem?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var reply by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    suspend fun reload() {
        loading = true
        repository.adminDetail(feedbackId)
            .onSuccess { detail = it; failed = false }
            .onFailure { failed = true }
        loading = false
    }

    LaunchedEffect(feedbackId) { reload() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feedback_admin_detail_title)) },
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
                    item("head") {
                        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(RmSpace.Tight.value)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                                Text(
                                    "#${value.id} · ${value.publicId}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FeedbackStatusBadge(value.statusEnum)
                            }
                            Text(
                                "${feedbackCategoryLabel(value.categoryEnum)} · " +
                                    formatFeedbackTime(value.createdAt) +
                                    " · ${value.appVersion.orEmpty()} / API ${value.sdkMajor ?: "-"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(value.body.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (!value.contact.isNullOrBlank()) {
                        item("contact") {
                            Text(
                                text = stringResource(R.string.feedback_admin_contact) + ": " + value.contact,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                    item("status") {
                        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(RmSpace.Tight.value)) {
                            Text(stringResource(R.string.feedback_admin_status), style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                                FeedbackStatus.entries.forEach { status ->
                                    FilterChip(
                                        selected = value.statusEnum == status,
                                        onClick = {
                                            scope.launch {
                                                busy = true
                                                repository.adminSetStatus(feedbackId, status)
                                                    .onSuccess { reload() }
                                                    .onFailure { failed = true }
                                                busy = false
                                            }
                                        },
                                        label = { Text(feedbackStatusLabel(status)) },
                                    )
                                }
                            }
                        }
                    }
                    item("pinned") {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.feedback_pinned),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            FilterChip(
                                selected = value.pinned,
                                enabled = !busy,
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        repository.adminSetPinned(feedbackId, !value.pinned)
                                            .onSuccess { reload() }
                                            .onFailure { failed = true }
                                        busy = false
                                    }
                                },
                                label = {
                                    Text(
                                        stringResource(
                                            if (value.pinned) R.string.feedback_admin_unpin
                                            else R.string.feedback_admin_pin
                                        )
                                    )
                                },
                            )
                        }
                    }
                    value.attachments.forEach { attachment ->
                        item("attachment-${attachment.id}") {
                            AdminAttachmentImage(repository, feedbackId, attachment.id)
                        }
                    }
                    if (value.messages.isNotEmpty()) {
                        item("timeline") {
                            Text(
                                stringResource(R.string.feedback_timeline),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                        value.messages.forEachIndexed { index, message ->
                            item("m-$index") { FeedbackMessageRow(message.role, message.body, message.createdAt) }
                        }
                    }
                    item("reply") {
                        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                            OutlinedTextField(
                                value = reply,
                                onValueChange = { reply = it.take(4_000) },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 2,
                                label = { Text(stringResource(R.string.feedback_admin_reply_hint)) },
                                shape = MaterialTheme.shapes.large,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                                TextButton(
                                    enabled = reply.isNotBlank() && !busy,
                                    onClick = {
                                        scope.launch {
                                            busy = true
                                            repository.adminReply(feedbackId, reply)
                                                .onSuccess { detail = it; reply = "" }
                                                .onFailure { failed = true }
                                            busy = false
                                        }
                                    },
                                ) { Text(stringResource(R.string.feedback_reply)) }
                                TextButton(enabled = !busy, onClick = { confirmDelete = true }) {
                                    Text(
                                        stringResource(R.string.feedback_delete),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                    value.diagnostics?.let {
                        item("diagnostics") {
                            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                                Text(
                                    stringResource(R.string.feedback_admin_diagnostics),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(it.toString().take(2_000), style = MaterialTheme.typography.bodySmall)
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
                        repository.adminDelete(feedbackId)
                            .onSuccess { navController.popBackStack() }
                            .onFailure { failed = true }
                    }
                }) { Text(stringResource(R.string.feedback_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.feedback_close)) }
            },
        )
    }
}

@Composable
private fun AdminAttachmentImage(repository: FeedbackRepository, feedbackId: Long, attachmentId: Long) {
    val context = LocalContext.current
    val file by androidx.compose.runtime.produceState<java.io.File?>(initialValue = null, attachmentId) {
        value = repository.adminAttachment(feedbackId, attachmentId).getOrNull()?.let { bytes ->
            java.io.File(context.cacheDir, "feedback-admin-${feedbackId}-${attachmentId}.img").also {
                runCatching { it.writeBytes(bytes) }
            }
        }
    }
    file?.let { target ->
        val bitmap = android.graphics.BitmapFactory.decodeFile(target.absolutePath)
        if (bitmap != null) {
            androidx.compose.foundation.Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.padding(horizontal = 16.dp).size(200.dp),
            )
        }
    }
}


@Composable
private fun ArchivedFeedbackCard(
    item: ArchivedFeedbackItem,
    restoring: Boolean,
    onRestore: () -> Unit,
) {
    FeedbackBlock(modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(RmSpace.Lg.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                FeedbackStatusBadge(item.statusEnum)
                Text(
                    text = feedbackCategoryLabel(item.categoryEnum),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formatFeedbackTime(item.archivedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item.title?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(item.excerpt, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(
                text = stringResource(R.string.feedback_number, item.publicId),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(enabled = !restoring, onClick = onRestore) {
                Text(stringResource(R.string.feedback_admin_restore))
            }
        }
    }
}
