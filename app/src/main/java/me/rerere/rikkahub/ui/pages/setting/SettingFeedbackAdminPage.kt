package me.rerere.rikkahub.ui.pages.setting

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.feedback.AdminApiException
import me.rerere.rikkahub.data.feedback.AdminErrorKind
import me.rerere.rikkahub.data.feedback.AdminFeedbackDetail
import me.rerere.rikkahub.data.feedback.AdminFeedbackItem
import me.rerere.rikkahub.data.feedback.AdminFeedbackList
import me.rerere.rikkahub.data.feedback.FeedbackAdminClient
import me.rerere.rikkahub.data.feedback.FeedbackAnnouncement
import me.rerere.rikkahub.data.feedback.FeedbackCategory
import me.rerere.rikkahub.data.feedback.FeedbackMessage
import me.rerere.rikkahub.data.feedback.FeedbackStatus
import me.rerere.rikkahub.data.feedback.FeedbackStatusFlow
import me.rerere.rikkahub.data.feedback.StatusTransition
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.Tag
import me.rerere.rikkahub.ui.components.ui.TagType
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.utils.DeveloperOptions
import me.rerere.rikkahub.utils.plus

private const val TAB_TICKETS = 0
private const val TAB_ANNOUNCEMENTS = 1

/**
 * 管理端的卡片容器：Shape/Color 都取 Expressive token，替掉 M3 裸卡片。
 * 圆角走 [RmTheme.shapes] 的 card 档，内边距走 [RmTheme.spacing.cardPadding]。
 */
@Composable
private fun AdminCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(RmTheme.shapes.card.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(RmTheme.spacing.cardPadding.value),
            content = content,
        )
    }
}

/**
 * 开发者模式 · 反馈管理后台（#695）。
 *
 * 三件事：工单列表/详情/回复与状态流转、公告增删改上下线、截图缩略。
 * 令牌与统计看板、技术诊断共用 [DeveloperOptions] 里那一枚：验证一次记住，页面内可重绑。
 *
 * 所有结果都来自服务端真实响应：401/403、429、5xx、网络与超时各自显示对应文案，
 * 不做假成功；没有数据就是空态，失败就给出可重试的真实错误。
 */
@Composable
fun SettingFeedbackAdminPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var token by remember { mutableStateOf(DeveloperOptions.adminToken(context).orEmpty()) }
    var password by remember { mutableStateOf("") }
    var editingToken by remember { mutableStateOf(false) }
    var binding by remember { mutableStateOf(false) }
    var tokenError by remember { mutableStateOf<String?>(null) }

    var tab by remember { mutableStateOf(TAB_TICKETS) }

    var page by remember { mutableStateOf<AdminFeedbackList?>(null) }
    var ticketsLoading by remember { mutableStateOf(false) }
    var ticketsError by remember { mutableStateOf<String?>(null) }
    var statusFilter by remember { mutableStateOf<FeedbackStatus?>(null) }
    var searchInput by remember { mutableStateOf("") }
    var appliedQuery by remember { mutableStateOf("") }

    var announcements by remember { mutableStateOf<List<FeedbackAnnouncement>?>(null) }
    var announcementsLoading by remember { mutableStateOf(false) }
    var announcementsError by remember { mutableStateOf<String?>(null) }

    var openTicketId by remember { mutableStateOf<Long?>(null) }
    var detail by remember { mutableStateOf<AdminFeedbackDetail?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var actionBusy by remember { mutableStateOf(false) }
    var replyText by remember { mutableStateOf("") }
    var previewBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    var editingAnnouncement by remember { mutableStateOf<FeedbackAnnouncement?>(null) }
    var creatingAnnouncement by remember { mutableStateOf(false) }
    var pendingTicketDelete by remember { mutableStateOf<AdminFeedbackDetail?>(null) }
    var pendingAnnouncementDelete by remember { mutableStateOf<FeedbackAnnouncement?>(null) }

    val client = remember(token) {
        token.takeIf { it.isNotBlank() }?.let { FeedbackAdminClient(it) }
    }

    // 文案在 Composable 作用域解析后带进协程，避免配置变化后拿到旧值。
    val unauthorizedText = stringResource(R.string.feedback_admin_error_unauthorized)
    val rateLimitedText = stringResource(R.string.feedback_admin_error_rate_limited)
    val serverText = stringResource(R.string.feedback_admin_error_server)
    val networkText = stringResource(R.string.feedback_admin_error_network)
    val timeoutText = stringResource(R.string.feedback_admin_error_timeout)
    val unknownText = stringResource(R.string.feedback_admin_error_unknown)

    val refreshText = stringResource(R.string.feedback_admin_refresh)
    val refreshingText = stringResource(R.string.feedback_admin_refreshing)
    val loadingText = stringResource(R.string.feedback_admin_loading)
    val savedText = stringResource(R.string.feedback_admin_saved)
    val announcementUpdatedText = stringResource(R.string.feedback_admin_announcement_updated)
    val announcementDeletedText = stringResource(R.string.feedback_admin_announcement_deleted)
    val ticketDeletedText = stringResource(R.string.feedback_admin_ticket_deleted)
    val replySentText = stringResource(R.string.feedback_admin_reply_sent)
    val statusUpdatedText = stringResource(R.string.feedback_admin_status_updated)

    fun errorText(error: Throwable): String = when (error) {
        is AdminApiException -> when (error.kind) {
            AdminErrorKind.UNAUTHORIZED -> unauthorizedText
            AdminErrorKind.RATE_LIMITED -> rateLimitedText
            AdminErrorKind.SERVER -> listOfNotNull(serverText, error.detail).joinToString("：")
            AdminErrorKind.NETWORK -> networkText
            AdminErrorKind.TIMEOUT -> timeoutText
            AdminErrorKind.BAD_RESPONSE -> listOfNotNull(unknownText, error.detail).joinToString("：")
        }

        else -> error.message ?: unknownText
    }

    fun loadTickets() {
        val current = client ?: return
        if (ticketsLoading) return
        ticketsLoading = true
        ticketsError = null
        scope.launch {
            runCatching { current.listTickets(status = statusFilter, query = appliedQuery) }
                .onSuccess { page = it }
                .onFailure {
                    ticketsError = errorText(it)
                    if (it is AdminApiException && it.kind == AdminErrorKind.UNAUTHORIZED) {
                        tokenError = errorText(it)
                        editingToken = true
                    }
                }
            ticketsLoading = false
        }
    }

    fun loadAnnouncements() {
        val current = client ?: return
        if (announcementsLoading) return
        announcementsLoading = true
        announcementsError = null
        scope.launch {
            runCatching { current.listAnnouncements() }
                .onSuccess { announcements = it }
                .onFailure { announcementsError = errorText(it) }
            announcementsLoading = false
        }
    }

    fun loadDetail(id: Long) {
        val current = client ?: return
        detailLoading = true
        detailError = null
        scope.launch {
            runCatching { current.getTicket(id) }
                .onSuccess { detail = it }
                .onFailure { detailError = errorText(it) }
            detailLoading = false
        }
    }

    fun bindToken() {
        val typed = password.trim()
        if (typed.isBlank() || binding) return
        binding = true
        tokenError = null
        scope.launch {
            runCatching { FeedbackAdminClient(typed).listTickets(limit = 1) }
                .onSuccess {
                    DeveloperOptions.setAdminToken(context, typed)
                    token = typed
                    password = ""
                    editingToken = false
                    page = null
                    announcements = null
                }
                .onFailure { tokenError = errorText(it) }
            binding = false
        }
    }

    /**
     * 写操作统一走这里：服务端确认成功才提示成功并刷新，失败按分类展示真实原因。
     * 不做乐观更新——没拿到 2xx 就当没发生。
     */
    fun runAction(
        successText: String,
        onError: (String?) -> Unit,
        refreshDetail: Boolean = false,
        refreshAnnouncements: Boolean = false,
        block: suspend (FeedbackAdminClient) -> Unit,
    ) {
        val current = client ?: return
        if (actionBusy) return
        actionBusy = true
        scope.launch {
            runCatching { block(current) }
                .onSuccess {
                    onError(null)
                    snackbar.showSnackbar(successText)
                    if (refreshDetail) openTicketId?.let { loadDetail(it) }
                    if (refreshAnnouncements) loadAnnouncements()
                    loadTickets()
                }
                .onFailure { onError(errorText(it)) }
            actionBusy = false
        }
    }

    LaunchedEffect(token) {
        if (token.isNotBlank()) loadTickets()
    }

    LaunchedEffect(tab, token) {
        if (tab == TAB_ANNOUNCEMENTS && announcements == null && token.isNotBlank()) {
            loadAnnouncements()
        }
    }

    BackHandler(enabled = openTicketId != null) {
        openTicketId = null
        detail = null
        detailError = null
    }

    val needToken = token.isBlank() || editingToken

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (openTicketId != null) {
                            stringResource(R.string.feedback_admin_detail_title)
                        } else {
                            stringResource(R.string.feedback_admin_title)
                        },
                    )
                },
                navigationIcon = { BackButton() },
                actions = {
                    if (!needToken && openTicketId == null) {
                        val busy = ticketsLoading || announcementsLoading
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                if (tab == TAB_TICKETS) loadTickets() else loadAnnouncements()
                            },
                        ) { Text(if (busy) refreshingText else refreshText) }
                    }
                },
                colors = CustomColors.topBarColors,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
        ) {
            if (needToken) {
                item {
                    AdminTokenCard(
                        password = password,
                        onPasswordChange = { password = it },
                        error = tokenError,
                        binding = binding,
                        hasToken = token.isNotBlank(),
                        onBind = { bindToken() },
                        onCancel = {
                            editingToken = false
                            password = ""
                            tokenError = null
                        },
                    )
                }
                item {
                    Text(
                        stringResource(R.string.feedback_admin_need_token),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (openTicketId != null) {
                item {
                    TicketDetailCard(
                        client = client,
                        detail = detail,
                        loading = detailLoading,
                        error = detailError,
                        busy = actionBusy,
                        replyText = replyText,
                        onReplyTextChange = { replyText = it },
                        onBack = {
                            openTicketId = null
                            detail = null
                            detailError = null
                        },
                        onRetry = { openTicketId?.let { loadDetail(it) } },
                        onPreview = { previewBitmap = it },
                        onReply = { text ->
                            val id = openTicketId
                            if (id != null) {
                                runAction(
                                    successText = replySentText,
                                    onError = { detailError = it },
                                    refreshDetail = true,
                                    block = { admin -> admin.reply(id, text) },
                                )
                            }
                        },
                        onStatus = { transition ->
                            val id = openTicketId
                            if (id != null) {
                                runAction(
                                    successText = statusUpdatedText,
                                    onError = { detailError = it },
                                    refreshDetail = true,
                                    block = { admin -> admin.updateStatus(id, transition.target) },
                                )
                            }
                        },
                        onDelete = { ticket -> pendingTicketDelete = ticket },
                    )
                }
            } else {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value),
                    ) {
                        FilterChip(
                            selected = tab == TAB_TICKETS,
                            onClick = { tab = TAB_TICKETS },
                            label = { Text(stringResource(R.string.feedback_admin_tab_tickets)) },
                        )
                        FilterChip(
                            selected = tab == TAB_ANNOUNCEMENTS,
                            onClick = { tab = TAB_ANNOUNCEMENTS },
                            label = {
                                Text(stringResource(R.string.feedback_admin_tab_announcements))
                            },
                        )
                    }
                }

                if (tab == TAB_TICKETS) {
                    item {
                        StatusFilterRow(
                            page = page,
                            selected = statusFilter,
                            onSelect = {
                                statusFilter = it
                                loadTickets()
                            },
                        )
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = searchInput,
                                onValueChange = { searchInput = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                label = {
                                    Text(stringResource(R.string.feedback_admin_search_label))
                                },
                            )
                            TextButton(
                                enabled = !ticketsLoading,
                                onClick = {
                                    appliedQuery = searchInput.trim()
                                    loadTickets()
                                },
                            ) { Text(stringResource(R.string.feedback_admin_search_action)) }
                        }
                    }

                    page?.stats?.let { stats ->
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value)) {
                                Text(
                                    stringResource(
                                        R.string.feedback_admin_stats_total,
                                        stats.total,
                                        stats.attachments,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                stats.oldestOpen?.takeIf { it.isNotBlank() }?.let { oldest ->
                                    Text(
                                        stringResource(
                                            R.string.feedback_admin_oldest_open,
                                            prettyTime(oldest),
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    if (ticketsLoading && page == null) {
                        item { LoadingRow(loadingText) }
                    }

                    ticketsError?.let { message ->
                        item { ErrorRow(message = message, onRetry = { loadTickets() }) }
                    }

                    val tickets = page?.items.orEmpty()
                    if (tickets.isEmpty() && !ticketsLoading && ticketsError == null) {
                        item {
                            EmptyRow(
                                title = stringResource(R.string.feedback_admin_empty_tickets),
                                hint = stringResource(R.string.feedback_admin_empty_hint),
                            )
                        }
                    }

                    items(tickets, key = { it.id }) { ticket ->
                        TicketRow(
                            ticket = ticket,
                            onClick = {
                                openTicketId = ticket.id
                                detail = null
                                detailError = null
                                replyText = ""
                                loadDetail(ticket.id)
                            },
                        )
                    }

                    item {
                        TextButton(
                            onClick = {
                                editingToken = true
                                password = ""
                                tokenError = null
                            },
                        ) { Text(stringResource(R.string.feedback_admin_token_change)) }
                    }
                } else {
                    if (announcementsLoading && announcements == null) {
                        item { LoadingRow(loadingText) }
                    }

                    announcementsError?.let { message ->
                        item { ErrorRow(message = message, onRetry = { loadAnnouncements() }) }
                    }

                    item {
                        TextButton(
                            enabled = !actionBusy,
                            onClick = {
                                creatingAnnouncement = true
                                editingAnnouncement = null
                            },
                        ) { Text(stringResource(R.string.feedback_admin_announcement_new)) }
                    }

                    if (creatingAnnouncement || editingAnnouncement != null) {
                        item {
                            AnnouncementEditorCard(
                                initial = editingAnnouncement,
                                busy = actionBusy,
                                onSave = { title, body, pinned, published ->
                                    val editing = editingAnnouncement
                                    creatingAnnouncement = false
                                    editingAnnouncement = null
                                    runAction(
                                        successText = savedText,
                                        onError = { announcementsError = it },
                                        refreshAnnouncements = true,
                                        block = { admin ->
                                            if (editing == null) {
                                                admin.createAnnouncement(
                                                    title,
                                                    body,
                                                    pinned,
                                                    published,
                                                )
                                            } else {
                                                admin.updateAnnouncement(
                                                    editing.id,
                                                    title,
                                                    body,
                                                    pinned,
                                                    published,
                                                )
                                            }
                                        },
                                    )
                                },
                                onCancel = {
                                    creatingAnnouncement = false
                                    editingAnnouncement = null
                                },
                            )
                        }
                    }

                    val list = announcements.orEmpty()
                    if (list.isEmpty() && !announcementsLoading && announcementsError == null) {
                        item {
                            EmptyRow(
                                title = stringResource(
                                    R.string.feedback_admin_empty_announcements,
                                ),
                                hint = stringResource(R.string.feedback_admin_empty_hint),
                            )
                        }
                    }

                    items(list, key = { it.id }) { announcement ->
                        AnnouncementRow(
                            announcement = announcement,
                            busy = actionBusy,
                            onToggle = { pinned, published ->
                                runAction(
                                    successText = announcementUpdatedText,
                                    onError = { announcementsError = it },
                                    refreshAnnouncements = true,
                                    block = { admin ->
                                        admin.updateAnnouncement(
                                            announcement.id,
                                            announcement.title,
                                            announcement.body,
                                            pinned,
                                            published,
                                        )
                                    },
                                )
                            },
                            onEdit = {
                                creatingAnnouncement = false
                                editingAnnouncement = announcement
                            },
                            onDelete = { pendingAnnouncementDelete = announcement },
                        )
                    }
                }
            }
        }
    }

    previewBitmap?.let { bitmap ->
        AlertDialog(
            onDismissRequest = { previewBitmap = null },
            title = { Text(stringResource(R.string.feedback_admin_attachment_hint)) },
            text = {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth(),
                    contentScale = ContentScale.Fit,
                )
            },
            confirmButton = {
                TextButton(onClick = { previewBitmap = null }) {
                    Text(stringResource(R.string.feedback_admin_attachment_close))
                }
            },
        )
    }

    pendingTicketDelete?.let { ticket ->
        AlertDialog(
            onDismissRequest = { if (!actionBusy) pendingTicketDelete = null },
            title = { Text(stringResource(R.string.feedback_admin_delete_ticket_title)) },
            text = {
                Text(
                    "${ticket.publicId}\n" +
                        stringResource(R.string.feedback_admin_delete_ticket_message),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !actionBusy,
                    onClick = {
                        pendingTicketDelete = null
                        openTicketId = null
                        detail = null
                        runAction(
                            successText = ticketDeletedText,
                            onError = { detailError = it },
                            block = { admin -> admin.deleteTicket(ticket.id) },
                        )
                    },
                ) { Text(stringResource(R.string.feedback_admin_delete)) }
            },
            dismissButton = {
                TextButton(
                    enabled = !actionBusy,
                    onClick = { pendingTicketDelete = null },
                ) { Text(stringResource(R.string.feedback_admin_announcement_cancel)) }
            },
        )
    }

    pendingAnnouncementDelete?.let { announcement ->
        AlertDialog(
            onDismissRequest = { if (!actionBusy) pendingAnnouncementDelete = null },
            title = { Text(stringResource(R.string.feedback_admin_delete_announcement_title)) },
            text = {
                Text(
                    "「${announcement.title}」\n" +
                        stringResource(R.string.feedback_admin_delete_announcement_message),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !actionBusy,
                    onClick = {
                        pendingAnnouncementDelete = null
                        runAction(
                            successText = announcementDeletedText,
                            onError = { announcementsError = it },
                            refreshAnnouncements = true,
                            block = { admin -> admin.deleteAnnouncement(announcement.id) },
                        )
                    },
                ) { Text(stringResource(R.string.feedback_admin_delete)) }
            },
            dismissButton = {
                TextButton(
                    enabled = !actionBusy,
                    onClick = { pendingAnnouncementDelete = null },
                ) { Text(stringResource(R.string.feedback_admin_announcement_cancel)) }
            },
        )
    }
}

@Composable
private fun AdminTokenCard(
    password: String,
    onPasswordChange: (String) -> Unit,
    error: String?,
    binding: Boolean,
    hasToken: Boolean,
    onBind: () -> Unit,
    onCancel: () -> Unit,
) {
    AdminCard {
        Column(
            verticalArrangement = Arrangement.spacedBy(RmSpace.Snug.value),
        ) {
            Text(
                stringResource(
                    if (hasToken) R.string.feedback_admin_token_rebind
                    else R.string.feedback_admin_token_title,
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.feedback_admin_token_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = password,
                onValueChange = onPasswordChange,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.feedback_admin_token_label)) },
                visualTransformation = PasswordVisualTransformation(),
            )
            error?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value)) {
                TextButton(
                    enabled = password.isNotBlank() && !binding,
                    onClick = onBind,
                ) {
                    Text(
                        stringResource(
                            if (binding) R.string.feedback_admin_token_checking
                            else R.string.feedback_admin_token_save,
                        ),
                    )
                }
                if (hasToken) {
                    TextButton(enabled = !binding, onClick = onCancel) {
                        Text(stringResource(R.string.feedback_admin_announcement_cancel))
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusFilterRow(
    page: AdminFeedbackList?,
    selected: FeedbackStatus?,
    onSelect: (FeedbackStatus?) -> Unit,
) {
    val byStatus = page?.stats?.byStatus.orEmpty()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value),
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = {
                Text(
                    stringResource(R.string.feedback_admin_filter_all) +
                        " ${page?.stats?.total ?: 0}",
                )
            },
        )
        FeedbackStatus.entries.forEach { status ->
            FilterChip(
                selected = selected == status,
                onClick = { onSelect(status) },
                label = { Text("${statusLabel(status)} ${byStatus[status.wire] ?: 0}") },
            )
        }
    }
}

@Composable
private fun TicketRow(
    ticket: AdminFeedbackItem,
    onClick: () -> Unit,
) {
    AdminCard(
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = ticket.publicId,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (ticket.visibility == "public") {
                    Tag(type = TagType.INFO) {
                        Text(stringResource(R.string.feedback_admin_visibility_public))
                    }
                }
                Tag(type = statusTagType(ticket.statusValue)) {
                    Text(statusLabel(ticket.statusValue))
                }
            }
            // 列表里只放摘要：契约没有标题字段，正文最多 4000 字，全塞进来会把列表撑成详情。
            Text(
                text = if (ticket.body.length > 160) ticket.body.take(160) + "…" else ticket.body,
                style = MaterialTheme.typography.bodyMedium,
            )
            // 资源要在 Composable 作用域里解析，先拼成大列表再 join，别在 buildString 里调 stringResource。
            val attachmentsText = if (ticket.attachments > 0) {
                stringResource(R.string.feedback_admin_attachments_count, ticket.attachments)
            } else {
                null
            }
            val contactBadge = if (ticket.hasContact) {
                stringResource(R.string.feedback_admin_has_contact)
            } else {
                null
            }
            Text(
                text = listOfNotNull(
                    categoryLabel(ticket.categoryValue),
                    prettyTime(ticket.createdAt),
                    attachmentsText,
                    contactBadge,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TicketDetailCard(
    client: FeedbackAdminClient?,
    detail: AdminFeedbackDetail?,
    loading: Boolean,
    error: String?,
    busy: Boolean,
    replyText: String,
    onReplyTextChange: (String) -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPreview: (ImageBitmap) -> Unit,
    onReply: (String) -> Unit,
    onStatus: (StatusTransition) -> Unit,
    onDelete: (AdminFeedbackDetail) -> Unit,
) {
    AdminCard {
        Column(
            verticalArrangement = Arrangement.spacedBy(RmSpace.Snug.value),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack, enabled = !busy) {
                    Text(stringResource(R.string.feedback_admin_back_to_list))
                }
                Box(modifier = Modifier.weight(1f))
                if (detail != null) {
                    Tag(type = statusTagType(detail.statusValue)) {
                        Text(statusLabel(detail.statusValue))
                    }
                }
            }

            if (loading && detail == null) {
                LoadingRow(stringResource(R.string.feedback_admin_loading))
            }

            error?.let { message ->
                ErrorRow(message = message, onRetry = onRetry)
            }

            detail?.let { ticket ->
                Text(ticket.publicId, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = stringResource(
                        R.string.feedback_admin_meta,
                        categoryLabel(ticket.categoryValue),
                        ticket.sdkMajor,
                        prettyTime(ticket.updatedAt),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider()
                // ifBlank 不是 inline，里面调 stringResource 会编译不过，先在外面取文案。
                val bodyText = if (ticket.body.isBlank()) {
                    stringResource(R.string.feedback_admin_no_body)
                } else {
                    ticket.body
                }
                Text(
                    text = bodyText,
                    style = MaterialTheme.typography.bodyMedium,
                )

                if (ticket.attachments.isNotEmpty()) {
                    Text(
                        text = stringResource(
                            R.string.feedback_admin_attachments_count,
                            ticket.attachments.size,
                        ) + " · " + stringResource(R.string.feedback_admin_attachment_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value),
                    ) {
                        ticket.attachments.forEach { attachment ->
                            AdminAttachmentThumb(
                                client = client,
                                ticketId = ticket.id,
                                attachmentId = attachment.id,
                                onPreview = onPreview,
                            )
                        }
                    }
                }

                Text(
                    text = contactText(ticket.contact),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                HorizontalDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                ) {
                    FeedbackStatusFlow.transitions(ticket.statusValue).forEach { transition ->
                        TextButton(
                            enabled = !busy,
                            onClick = { onStatus(transition) },
                        ) { Text(transitionLabel(transition)) }
                    }
                }

                Text(
                    stringResource(R.string.feedback_admin_replies_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                if (ticket.messages.isEmpty()) {
                    Text(
                        stringResource(R.string.feedback_admin_no_replies),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ticket.messages.forEach { message ->
                    MessageEntry(message)
                }

                OutlinedTextField(
                    value = replyText,
                    onValueChange = onReplyTextChange,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    label = { Text(stringResource(R.string.feedback_admin_reply_hint)) },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value)) {
                    TextButton(
                        enabled = !busy && replyText.isNotBlank(),
                        onClick = { onReply(replyText.trim()) },
                    ) {
                        Text(
                            stringResource(
                                if (busy) R.string.feedback_admin_reply_sending
                                else R.string.feedback_admin_reply_send,
                            ),
                        )
                    }
                    TextButton(
                        enabled = !busy,
                        onClick = { onDelete(ticket) },
                    ) {
                        Text(
                            stringResource(R.string.feedback_admin_delete),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageEntry(message: FeedbackMessage) {
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value)) {
        Text(
            text = authorLabel(message.role) + " · " + prettyTime(message.createdAt),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(message.body, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * 单张截图缩略图。
 *
 * 管理端取图要 Bearer 令牌，所以不把 URL 交给图片加载器：这里用 [FeedbackAdminClient]
 * 带令牌取字节、自己解码，令牌不进 URL、不进日志。失败就显示真实原因，不画占位假图。
 */
@Composable
private fun AdminAttachmentThumb(
    client: FeedbackAdminClient?,
    ticketId: Long,
    attachmentId: Long,
    onPreview: (ImageBitmap) -> Unit,
) {
    var bitmap by remember(attachmentId) { mutableStateOf<ImageBitmap?>(null) }
    var errorText by remember(attachmentId) { mutableStateOf<String?>(null) }
    var loading by remember(attachmentId) { mutableStateOf(true) }
    val failedText = stringResource(R.string.feedback_admin_attachment_failed)

    LaunchedEffect(client, ticketId, attachmentId) {
        if (client == null) {
            loading = false
            errorText = failedText
            return@LaunchedEffect
        }
        loading = true
        errorText = null
        try {
            val bytes = client.attachmentBytes(ticketId, attachmentId)
            val decoded = withContext(Dispatchers.IO) { decodeAdminBitmap(bytes) }
            if (decoded == null) {
                errorText = failedText
            } else {
                bitmap = decoded
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            errorText = error.message ?: failedText
        }
        loading = false
    }

    Box(
        modifier = Modifier
            .size(96.dp)
            .clip(RoundedCornerShape(RmTheme.shapes.sm.dp)),
        contentAlignment = Alignment.Center,
    ) {
        val current = bitmap
        when {
            current != null -> Image(
                bitmap = current,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { onPreview(current) },
                contentScale = ContentScale.Crop,
            )

            loading -> CircularProgressIndicator(modifier = Modifier.size(18.dp))

            else -> Text(
                text = errorText ?: failedText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun AnnouncementEditorCard(
    initial: FeedbackAnnouncement?,
    busy: Boolean,
    onSave: (String, String, Boolean, Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    var title by remember(initial) { mutableStateOf(initial?.title.orEmpty()) }
    var body by remember(initial) { mutableStateOf(initial?.body.orEmpty()) }
    var pinned by remember(initial) { mutableStateOf(initial?.pinned ?: false) }
    var published by remember(initial) { mutableStateOf(initial?.published ?: true) }

    AdminCard {
        Column(
            verticalArrangement = Arrangement.spacedBy(RmSpace.Snug.value),
        ) {
            Text(
                stringResource(
                    if (initial == null) R.string.feedback_admin_announcement_new
                    else R.string.feedback_admin_announcement_edit,
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.feedback_admin_announcement_title_label)) },
            )
            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4,
                label = { Text(stringResource(R.string.feedback_admin_announcement_body_label)) },
            )
            ToggleRow(
                label = stringResource(R.string.feedback_admin_pin),
                checked = pinned,
                enabled = !busy,
                onCheckedChange = { pinned = it },
            )
            ToggleRow(
                label = stringResource(R.string.feedback_admin_published),
                checked = published,
                enabled = !busy,
                onCheckedChange = { published = it },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value)) {
                TextButton(
                    enabled = !busy && title.isNotBlank() && body.isNotBlank(),
                    onClick = { onSave(title.trim(), body.trim(), pinned, published) },
                ) {
                    Text(
                        stringResource(
                            if (busy) R.string.feedback_admin_announcement_saving
                            else R.string.feedback_admin_announcement_save,
                        ),
                    )
                }
                TextButton(enabled = !busy, onClick = onCancel) {
                    Text(stringResource(R.string.feedback_admin_announcement_cancel))
                }
            }
        }
    }
}

@Composable
private fun AnnouncementRow(
    announcement: FeedbackAnnouncement,
    busy: Boolean,
    onToggle: (Boolean, Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    AdminCard {
        Column(
            verticalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = announcement.title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                )
                if (announcement.pinned) {
                    Tag(type = TagType.INFO) {
                        Text(stringResource(R.string.feedback_admin_pinned_badge))
                    }
                }
                if (!announcement.published) {
                    Tag(type = TagType.WARNING) {
                        Text(stringResource(R.string.feedback_admin_unpublished_badge))
                    }
                }
            }
            Text(
                text = announcement.body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ToggleRow(
                label = stringResource(R.string.feedback_admin_pin),
                checked = announcement.pinned,
                enabled = !busy,
                onCheckedChange = { onToggle(it, announcement.published) },
            )
            ToggleRow(
                label = stringResource(R.string.feedback_admin_published),
                checked = announcement.published,
                enabled = !busy,
                onCheckedChange = { onToggle(announcement.pinned, it) },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            ) {
                TextButton(enabled = !busy, onClick = onEdit) {
                    Text(stringResource(R.string.feedback_admin_announcement_edit))
                }
                TextButton(enabled = !busy, onClick = onDelete) {
                    Text(
                        stringResource(R.string.feedback_admin_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(RmTheme.spacing.inlineGap.value),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

@Composable
private fun LoadingRow(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(RmSpace.Snug.value),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp))
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ErrorRow(message: String, onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        TextButton(onClick = onRetry) {
            Text(stringResource(R.string.feedback_admin_retry))
        }
    }
}

@Composable
private fun EmptyRow(title: String, hint: String) {
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(
            hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun statusLabel(status: FeedbackStatus): String = stringResource(
    when (status) {
        FeedbackStatus.OPEN -> R.string.feedback_admin_status_open
        FeedbackStatus.REPLIED -> R.string.feedback_admin_status_replied
        FeedbackStatus.RESOLVED -> R.string.feedback_admin_status_resolved
    },
)

@Composable
private fun transitionLabel(transition: StatusTransition): String =
    if (transition.reopen) {
        stringResource(R.string.feedback_admin_action_reopen)
    } else {
        stringResource(
            when (transition.target) {
                FeedbackStatus.OPEN -> R.string.feedback_admin_status_open
                FeedbackStatus.REPLIED -> R.string.feedback_admin_action_replied
                FeedbackStatus.RESOLVED -> R.string.feedback_admin_action_resolved
            },
        )
    }

@Composable
private fun categoryLabel(category: FeedbackCategory): String = stringResource(
    when (category) {
        FeedbackCategory.BUG -> R.string.feedback_admin_category_bug
        FeedbackCategory.FEATURE -> R.string.feedback_admin_category_feature
        FeedbackCategory.UI -> R.string.feedback_admin_category_ui
        FeedbackCategory.PERFORMANCE -> R.string.feedback_admin_category_performance
        FeedbackCategory.OTHER -> R.string.feedback_admin_category_other
    },
)

@Composable
private fun authorLabel(role: String): String = stringResource(
    if (role == "admin") R.string.feedback_admin_author_admin
    else R.string.feedback_admin_author_user,
)

@Composable
private fun contactText(contact: String?): String =
    if (contact.isNullOrBlank()) {
        stringResource(R.string.feedback_admin_no_contact)
    } else {
        stringResource(R.string.feedback_admin_contact) + " " + contact
    }

private fun statusTagType(status: FeedbackStatus): TagType = when (status) {
    FeedbackStatus.OPEN -> TagType.WARNING
    FeedbackStatus.REPLIED -> TagType.INFO
    FeedbackStatus.RESOLVED -> TagType.SUCCESS
}

/** 服务端给的是 ISO 时间串，只做显示截断，不猜时区。 */
private fun prettyTime(raw: String): String =
    raw.replace('T', ' ').replace("Z", "").take(16).ifBlank { "—" }

/** 截图最长边缩一半再解码，避免 4 MiB 原图直接占满内存；失败返回 null 由调用方报错。 */
private fun decodeAdminBitmap(bytes: ByteArray): ImageBitmap? {
    val options = BitmapFactory.Options().apply { inSampleSize = 2 }
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
    return bitmap.asImageBitmap()
}
