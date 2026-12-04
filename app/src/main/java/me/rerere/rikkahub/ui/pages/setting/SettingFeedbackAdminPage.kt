package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.feedback.Announcement
import me.rerere.rikkahub.data.feedback.FeedbackAdminDetail
import me.rerere.rikkahub.data.feedback.FeedbackAdminItem
import me.rerere.rikkahub.data.feedback.FeedbackClient
import me.rerere.rikkahub.data.feedback.FeedbackResult
import me.rerere.rikkahub.data.feedback.FeedbackStats
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.DeveloperOptions
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.components.ui.RmSurfaceCard

private val ADMIN_STATUS_FILTERS = listOf(
    null to "全部",
    "open" to "待处理",
    "replied" to "已回复",
    "resolved" to "已完成",
)

/**
 * 开发者模式里的反馈管理后台。
 *
 * 与「统计数据」「技术诊断」共用同一个管理员令牌：输过一次就存在本地，
 * 三个模块都直接复用，不另建账号体系。
 */
@Composable
fun SettingFeedbackAdminPage(client: FeedbackClient = remember { FeedbackClient() }) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var token by remember { mutableStateOf(DeveloperOptions.adminToken(context).orEmpty()) }
    var tokenInput by remember { mutableStateOf(token) }
    var editingToken by remember { mutableStateOf(token.isBlank()) }
    var tab by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var statusFilter by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf<List<FeedbackAdminItem>>(emptyList()) }
    var stats by remember { mutableStateOf<FeedbackStats?>(null) }
    var announcements by remember { mutableStateOf<List<Announcement>>(emptyList()) }
    var detailId by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<Announcement?>(null) }
    var creating by remember { mutableStateOf(false) }

    fun loadFeedback(useToken: String, status: String?) {
        if (useToken.isBlank()) return
        scope.launch {
            loading = true
            error = null
            when (val reply = client.adminList(useToken, status = status)) {
                is FeedbackResult.Ok -> {
                    page = reply.value.items
                    stats = reply.value.stats
                    token = useToken
                    DeveloperOptions.setAdminToken(context, useToken)
                    editingToken = false
                }

                is FeedbackResult.Failed -> {
                    error = reply.message
                    if (reply.code == 401 || reply.code == 403) editingToken = true
                }

                is FeedbackResult.Offline -> error = reply.message
            }
            loading = false
        }
    }

    fun loadAnnouncements(useToken: String) {
        if (useToken.isBlank()) return
        scope.launch {
            error = null
            when (val reply = client.adminAnnouncements(useToken)) {
                is FeedbackResult.Ok -> announcements = reply.value
                is FeedbackResult.Failed -> error = reply.message
                is FeedbackResult.Offline -> error = reply.message
            }
        }
    }

    LaunchedEffect(token, statusFilter, tab) {
        if (token.isBlank()) return@LaunchedEffect
        if (tab == 0) loadFeedback(token, statusFilter) else loadAnnouncements(token)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("反馈管理") },
                navigationIcon = { BackButton() },
                actions = {
                    if (!editingToken && token.isNotBlank()) {
                        TextButton(onClick = { editingToken = true }) { Text("更换令牌") }
                    }
                },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
        ) {
            if (editingToken) {
                Column(
                    modifier = Modifier.padding(RmSpace.Lg.value),
                    verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                ) {
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("管理员令牌") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                    Text(
                        "与其他管理模块共用的 TELEMETRY_ADMIN_TOKEN，只存在本机。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                        TextButton(
                            enabled = tokenInput.isNotBlank() && !loading,
                            onClick = {
                                token = tokenInput.trim()
                                loadFeedback(token, statusFilter)
                            },
                        ) { Text("连接") }
                        if (token.isNotBlank()) {
                            TextButton(onClick = { editingToken = false }) { Text("取消") }
                        }
                    }
                }
            }

            if (!editingToken && token.isNotBlank()) {
                TabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("反馈") })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("公告") })
                }

                if (error != null) {
                    Text(
                        error!!,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(RmSpace.Lg.value),
                    )
                }

                if (tab == 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = RmSpace.Md.value, vertical = RmSpace.Sm.value),
                        horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                    ) {
                        ADMIN_STATUS_FILTERS.forEach { (value, label) ->
                            FilterChip(
                                selected = statusFilter == value,
                                onClick = { statusFilter = value },
                                label = { Text(label) },
                            )
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
                    ) {
                        stats?.let { summary ->
                            item {
                                Text(
                                    "共 ${summary.total} 条 · 待处理 ${summary.byStatus["open"] ?: 0} · " +
                                        "已回复 ${summary.byStatus["replied"] ?: 0} · " +
                                        "已完成 ${summary.byStatus["resolved"] ?: 0}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (loading && page.isEmpty()) {
                            item { CircularProgressIndicator(modifier = Modifier.padding(RmSpace.Lg.value)) }
                        }
                        if (!loading && page.isEmpty()) {
                            item {
                                Text(
                                    "没有符合条件的反馈",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        items(page, key = { it.id }) { item ->
                            RmSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(RmSpace.Lg.value),
                                    verticalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
                                ) {
                                    Row {
                                        Text(
                                            feedbackCategoryLabel(item.category),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            feedbackStatusLabel(item.status),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(item.body, style = MaterialTheme.typography.bodyMedium, maxLines = 3)
                                    Text(
                                        "${item.publicId} · v${item.appVersion} · ${item.createdAt.take(10)}" +
                                            (if (item.hasContact) " · 有联系方式" else "") +
                                            (if (item.attachments > 0) " · 截图 ${item.attachments}" else ""),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    TextButton(onClick = { detailId = item.id }) { Text("处理") }
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
                    ) {
                        item {
                            TextButton(onClick = { creating = true }) { Text("发布公告") }
                        }
                        items(announcements, key = { it.id }) { announcement ->
                            RmSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(RmSpace.Lg.value),
                                    verticalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
                                ) {
                                    Text(
                                        announcement.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(announcement.body, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        (if (announcement.pinned) "已置顶 · " else "") +
                                            (if (announcement.published) "已发布" else "草稿"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                                        TextButton(onClick = { editing = announcement }) { Text("编辑") }
                                        TextButton(
                                            onClick = {
                                                scope.launch {
                                                    when (
                                                        client.adminUpdateAnnouncement(
                                                            token,
                                                            announcement.id,
                                                            announcement.title,
                                                            announcement.body,
                                                            !announcement.pinned,
                                                            announcement.published,
                                                        )
                                                    ) {
                                                        is FeedbackResult.Ok -> loadAnnouncements(token)
                                                        is FeedbackResult.Failed -> error = "操作失败"
                                                        is FeedbackResult.Offline -> error = "网络不可用"
                                                    }
                                                }
                                            },
                                        ) { Text(if (announcement.pinned) "取消置顶" else "置顶") }
                                        TextButton(
                                            onClick = {
                                                scope.launch {
                                                    when (
                                                        client.adminDeleteAnnouncement(token, announcement.id)
                                                    ) {
                                                        is FeedbackResult.Ok -> loadAnnouncements(token)
                                                        else -> error = "删除失败"
                                                    }
                                                }
                                            },
                                        ) { Text("删除") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    detailId?.let { id ->
        FeedbackAdminDialog(
            id = id,
            token = token,
            client = client,
            onDismiss = { detailId = null },
            onChanged = { loadFeedback(token, statusFilter) },
        )
    }

    if (creating) {
        AnnouncementEditor(
            initial = null,
            onDismiss = { creating = false },
            onSave = { title, body, pinned, published ->
                scope.launch {
                    when (
                        val reply = client.adminCreateAnnouncement(token, title, body, pinned, published)
                    ) {
                        is FeedbackResult.Ok -> {
                            creating = false
                            loadAnnouncements(token)
                        }

                        is FeedbackResult.Failed -> error = reply.message
                        is FeedbackResult.Offline -> error = reply.message
                    }
                }
            },
        )
    }

    editing?.let { announcement ->
        AnnouncementEditor(
            initial = announcement,
            onDismiss = { editing = null },
            onSave = { title, body, pinned, published ->
                scope.launch {
                    when (
                        val reply = client.adminUpdateAnnouncement(
                            token,
                            announcement.id,
                            title,
                            body,
                            pinned,
                            published,
                        )
                    ) {
                        is FeedbackResult.Ok -> {
                            editing = null
                            loadAnnouncements(token)
                        }

                        is FeedbackResult.Failed -> error = reply.message
                        is FeedbackResult.Offline -> error = reply.message
                    }
                }
            },
        )
    }
}

@Composable
private fun FeedbackAdminDialog(
    id: Int,
    token: String,
    client: FeedbackClient,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf<FeedbackAdminDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reply by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun load() {
        scope.launch {
            when (val result = client.adminDetail(token, id)) {
                is FeedbackResult.Ok -> detail = result.value
                is FeedbackResult.Failed -> error = result.message
                is FeedbackResult.Offline -> error = result.message
            }
        }
    }

    LaunchedEffect(id) { load() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(detail?.publicId ?: "反馈详情") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            ) {
                val current = detail
                if (current == null) {
                    if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
                    else CircularProgressIndicator()
                } else {
                    Text(
                        "${feedbackCategoryLabel(current.category)} · ${feedbackStatusLabel(current.status)} · " +
                            "v${current.appVersion}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(current.body, style = MaterialTheme.typography.bodyMedium)
                    current.contact?.let {
                        Text("联系方式：$it", style = MaterialTheme.typography.bodySmall)
                    }
                    if (current.attachments.isNotEmpty()) {
                        Text(
                            "截图 ${current.attachments.size} 张（在服务器上，需带管理员令牌查看）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    current.diagnostics?.let {
                        Text("诊断：$it", style = MaterialTheme.typography.labelSmall)
                    }
                    if (current.messages.isNotEmpty()) {
                        Text("往来消息", style = MaterialTheme.typography.titleSmall)
                        current.messages.forEach { message ->
                            Text(
                                (if (message.role == "admin") "开发者：" else "用户：") + message.body,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    OutlinedTextField(
                        value = reply,
                        onValueChange = { reply = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("回复用户") },
                        minLines = 2,
                    )
                    if (error != null) {
                        Text(error!!, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && reply.trim().isNotEmpty(),
                onClick = {
                    busy = true
                    scope.launch {
                        when (val result = client.adminReply(token, id, reply)) {
                            is FeedbackResult.Ok -> {
                                reply = ""
                                load()
                                onChanged()
                            }

                            is FeedbackResult.Failed -> error = result.message
                            is FeedbackResult.Offline -> error = result.message
                        }
                        busy = false
                    }
                },
            ) { Text("回复") }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = {
                        scope.launch {
                            val next = if (detail?.status == "resolved") "open" else "resolved"
                            when (client.adminSetStatus(token, id, next)) {
                                is FeedbackResult.Ok -> {
                                    load()
                                    onChanged()
                                }

                                else -> error = "状态更新失败"
                            }
                        }
                    },
                ) {
                    Text(if (detail?.status == "resolved") "重新打开" else "标记完成")
                }
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        },
    )
}

@Composable
private fun AnnouncementEditor(
    initial: Announcement?,
    onDismiss: () -> Unit,
    onSave: (String, String, Boolean, Boolean) -> Unit,
) {
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var body by remember { mutableStateOf(initial?.body.orEmpty()) }
    var pinned by remember { mutableStateOf(initial?.pinned ?: false) }
    var published by remember { mutableStateOf(initial?.published ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "发布公告" else "编辑公告") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("标题") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("正文") },
                    minLines = 4,
                )
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("置顶", modifier = Modifier.weight(1f))
                    Switch(checked = pinned, onCheckedChange = { pinned = it })
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("立即发布", modifier = Modifier.weight(1f))
                    Switch(checked = published, onCheckedChange = { published = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank() && body.isNotBlank(),
                onClick = { onSave(title.trim(), body.trim(), pinned, published) },
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
