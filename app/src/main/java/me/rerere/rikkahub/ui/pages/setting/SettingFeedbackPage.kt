package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.feedback.Announcement
import me.rerere.rikkahub.data.feedback.FeedbackClient
import me.rerere.rikkahub.data.feedback.FeedbackResult
import me.rerere.rikkahub.data.feedback.MyFeedback
import me.rerere.rikkahub.data.feedback.MyFeedbackStore
import me.rerere.rikkahub.data.feedback.PublicFeedback
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.DeveloperOptions
import me.rerere.rikkahub.utils.openUrl
import me.rerere.rikkahub.utils.plus
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.components.ui.RmSurfaceCard

/**
 * 设置「关于」→「帮助与反馈」。
 *
 * 两个页签沿用社区式信息流：全部（公告 + 别人公开的反馈）与我提交的（本地索引 + 凭证）。
 * 反馈正文永远是纯文本；公告只在服务端发布后才出现，客户端不内置任何文案。
 */
@Composable
fun SettingFeedbackPage(client: FeedbackClient = remember { FeedbackClient() }) {
    val context = LocalContext.current
    val navController = LocalNavController.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var feed by remember { mutableStateOf<List<PublicFeedback>>(emptyList()) }
    var announcements by remember { mutableStateOf<List<Announcement>>(emptyList()) }
    var mine by remember { mutableStateOf(MyFeedbackStore.load(context)) }
    var openAnnouncement by remember { mutableStateOf<Announcement?>(null) }

    val adminToken = remember { DeveloperOptions.adminToken(context) }

    // 从提交页/详情页返回时重新读本地索引，否则新提交的反馈要杀进程才出现
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                mine = MyFeedbackStore.load(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun loadFeed(search: String) {
        scope.launch {
            loading = true
            error = null
            when (val reply = client.publicFeed(query = search.takeIf { it.isNotBlank() })) {
                is FeedbackResult.Ok -> feed = reply.value
                is FeedbackResult.Failed -> error = reply.message
                is FeedbackResult.Offline -> error = reply.message
            }
            if (announcements.isEmpty()) {
                when (val reply = client.announcements()) {
                    is FeedbackResult.Ok -> announcements = reply.value
                    else -> Unit
                }
            }
            loading = false
        }
    }

    // 输入停顿 400ms 再搜，避免每敲一个字打一次服务端
    LaunchedEffect(query) {
        if (tab != 0) return@LaunchedEffect
        delay(400)
        loadFeed(query)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("帮助与反馈") },
                navigationIcon = { BackButton() },
                actions = {
                    if (adminToken != null) {
                        TextButton(onClick = { navController.navigate(Screen.FeedbackAdmin) }) {
                            Text("管理")
                        }
                    }
                },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
        floatingActionButton = {
            if (tab == 1) {
                ExtendedFloatingActionButton(
                    onClick = { navController.navigate(Screen.FeedbackCompose) },
                ) {
                    Text("提交反馈")
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
        ) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("全部") })
                Tab(
                    selected = tab == 1,
                    onClick = {
                        tab = 1
                        mine = MyFeedbackStore.load(context)
                    },
                    text = { Text("我的") },
                )
            }

            if (tab == 0) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = innerPadding + PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
                ) {
                    item {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("搜索公开反馈") },
                            singleLine = true,
                        )
                    }

                    // 帮助只复用真实存在的入口：快速上手指南与仓库文档，不另写一份「常见问题」
                    item {
                        RmSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(RmSpace.Lg.value),
                                verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                            ) {
                                Text(
                                    "帮助",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "快速上手指南",
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { navController.navigate(Screen.QuickStart) }) {
                                        Text("打开")
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "使用文档",
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = {
                                            context.openUrl("https://github.com/cs9527h/Rikkahub-M/blob/master/docs/MATE_USER_GUIDE.md")
                                        },
                                    ) { Text("打开") }
                                }
                            }
                        }
                    }

                    if (announcements.isNotEmpty()) {
                        item {
                            RmSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(RmSpace.Lg.value),
                                    verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                                ) {
                                    Text("公告", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    announcements.take(3).forEach { announcement ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = announcement.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.weight(1f),
                                            )
                                            TextButton(onClick = { openAnnouncement = announcement }) {
                                                Text("查看")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    when {
                        loading && feed.isEmpty() -> item { LoadingRow() }
                        error != null -> item {
                            InlineError(error!!) { loadFeed(query) }
                        }

                        feed.isEmpty() -> item {
                            EmptyHint("还没有公开的反馈。你提交时可以选择公开，帮助别人少走弯路。")
                        }

                        else -> items(feed, key = { it.publicId }) { item ->
                            PublicFeedbackCard(item)
                        }
                    }

                    if (error == null && feed.isNotEmpty()) {
                        item {
                            Text(
                                "公开信息流只展示用户主动选择公开的正文，联系方式与截图永不公开。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                if (mine.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
                            modifier = Modifier.padding(RmSpace.Xxxl.value),
                        ) {
                            Text("还没有提交过反馈", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "问题、建议、界面体验都可以在这里提交；默认只有你和开发者能看到。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { navController.navigate(Screen.FeedbackCompose) }) {
                                Text("去提交")
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = innerPadding + PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
                    ) {
                        items(mine, key = { it.publicId }) { record ->
                            RmSurfaceCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        navController.navigate(Screen.FeedbackDetail(record.publicId))
                                    },
                            ) {
                                Column(
                                    modifier = Modifier.padding(RmSpace.Lg.value),
                                    verticalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            feedbackCategoryLabel(record.category),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            feedbackStatusLabel(record.status),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(record.summary, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                                    Text(
                                        "${record.publicId} · ${record.createdAt.take(10)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    openAnnouncement?.let { announcement ->
        AlertDialog(
            onDismissRequest = { openAnnouncement = null },
            title = { Text(announcement.title) },
            text = { Text(announcement.body) },
            confirmButton = {
                TextButton(onClick = { openAnnouncement = null }) { Text("知道了") }
            },
        )
    }
}

@Composable
private fun PublicFeedbackCard(item: PublicFeedback) {
    RmSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(RmSpace.Lg.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    feedbackCategoryLabel(item.category),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                if (item.replies > 0) {
                    Text(
                        "开发者回复 ${item.replies}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(item.excerpt, style = MaterialTheme.typography.bodyMedium)
            Text(
                item.createdAt.take(10),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LoadingRow() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = RmSpace.Xxl.value),
        horizontalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(modifier = Modifier.padding(RmSpace.Sm.value))
    }
}

@Composable
private fun InlineError(message: String, onRetry: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(RmSpace.Lg.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        ) {
            Text(message, color = MaterialTheme.colorScheme.onErrorContainer)
            TextButton(onClick = onRetry) { Text("重试") }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = RmSpace.Xxxl.value),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal fun feedbackCategoryLabel(category: String): String = when (category) {
    "bug" -> "问题"
    "feature" -> "功能建议"
    "ui" -> "界面体验"
    "performance" -> "性能"
    else -> "其他"
}

internal fun feedbackStatusLabel(status: String): String = when (status) {
    "open" -> "待处理"
    "replied" -> "已回复"
    "resolved" -> "已完成"
    else -> status
}
