package me.rerere.rikkahub.ui.pages.feedback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.feedback.Announcement
import me.rerere.rikkahub.data.feedback.FeedbackItem
import me.rerere.rikkahub.data.feedback.FeedbackRepository
import me.rerere.rikkahub.data.feedback.PublicFeedbackItem
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme

/**
 * 回到前台时是否重拉列表：进页面本身那次 ON_RESUME 不算「返回」，
 * 只有从提交/详情页回来才刷新，避免每次进页面都多打一次列表接口。
 */
internal fun shouldRefreshOnResume(firstResume: Boolean): Boolean = !firstResume

/**
 * #695 反馈中心。
 *
 * 「全部」= 公告 + 服务端公开信息流（只读摘要，没有正文/联系方式/截图）；
 * 「我的」= 本机保存的查询凭证逐条查状态，点进去可以补充说明或删除。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedbackCenterPage() {
    val context = LocalContext.current
    val navController = LocalNavController.current
    val scope = rememberCoroutineScope()
    val repository = remember { FeedbackRepository(context) }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var announcements by remember { mutableStateOf<List<Announcement>>(emptyList()) }
    var publicState by remember { mutableStateOf(PublicFeedState()) }
    var publicJob by remember { mutableStateOf<Job?>(null) }
    var mine by remember { mutableStateOf<List<FeedbackItem>>(emptyList()) }
    var mineRefreshing by remember { mutableStateOf(false) }
    var mineFailed by remember { mutableStateOf(false) }
    var mineJob by remember { mutableStateOf<Job?>(null) }
    val listState = rememberLazyListState()

    fun loadPublic(reset: Boolean) {
        val next = publicState.begin(reset) ?: return
        val requestId = next.requestId
        val before = if (reset) null else next.cursor
        val beforePinned = if (reset) null else next.cursorPinned
        val querySnapshot = next.query
        publicState = next
        // 刷新会取消尚未回来的「加载更多」，避免两个分页响应抢同一个列表。
        if (reset) publicJob?.cancel()
        publicJob = scope.launch {
            val result = repository.publicFeed(
                query = querySnapshot,
                before = before,
                beforePinned = beforePinned,
            )
            publicState = publicState.applyResult(result, reset, requestId)
        }
    }

    fun loadMine() {
        if (mineRefreshing) return
        mineRefreshing = true
        mineFailed = false
        mineJob?.cancel()
        mineJob = scope.launch {
            try {
                // 本地凭证历史里若残留重复编号，先去重再进 LazyColumn，避免重复 key。
                mine = runCatching { repository.refreshMine() }
                    .getOrElse {
                        mineFailed = true
                        mine
                    }
                    .filter { item -> item.publicId.isNotBlank() }
                    .distinctBy { item -> item.publicId }
            } finally {
                mineRefreshing = false
            }
        }
    }

    LaunchedEffect(Unit) {
        announcements = repository.announcements().getOrDefault(emptyList())
    }

    // 换页签或换搜索词都重新拉：搜索是独立的一条流，游标绝不跨查询复用。
    LaunchedEffect(tab, query) {
        if (tab == 0) {
            publicState = publicState.forQuery(query)
            if (query.isNotBlank()) delay(SEARCH_DEBOUNCE_MS)
            loadPublic(reset = true)
        } else {
            publicJob?.cancel()
            publicState = publicState.abandonRequest()
            loadMine()
        }
    }

    // 从提交页 / 详情页返回时重新拉一次当前页签，否则新提交或刚删除的条目要杀进程才出现
    var firstResume by rememberSaveable { mutableStateOf(true) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (shouldRefreshOnResume(firstResume)) {
                    if (tab == 0) loadPublic(reset = true) else loadMine()
                } else {
                    firstResume = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 滚到接近底部自动续页；按钮只是可见的兜底，两者共用同一套单飞保护。
    LaunchedEffect(tab, listState, publicState.hasMore, publicState.items.size) {
        if (tab != 0) return@LaunchedEffect
        snapshotFlow {
            val info = listState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) to info.totalItemsCount
        }
            .distinctUntilChanged()
            .collect { (lastVisible, total) ->
                if (total > 0 && lastVisible >= total - SCROLL_PREFETCH_DISTANCE) {
                    loadPublic(reset = false)
                }
            }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feedback_title)) },
                navigationIcon = { BackButton() },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { navController.navigate(Screen.FeedbackCompose) },
                text = { Text(stringResource(R.string.feedback_submit)) },
                icon = {},
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            ) {
                FilterChip(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    label = { Text(stringResource(R.string.feedback_tab_all)) },
                )
                FilterChip(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    label = { Text(stringResource(R.string.feedback_tab_mine)) },
                )
            }
            if (tab == 0) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(60) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    singleLine = true,
                    label = { Text(stringResource(R.string.feedback_search_hint)) },
                    shape = MaterialTheme.shapes.large,
                )
            }
            if (tab == 0) {
                PublicFeedContent(
                    state = publicState,
                    announcements = announcements,
                    listState = listState,
                    showAnnouncements = query.isBlank(),
                    onRefresh = { loadPublic(reset = true) },
                    onLoadMore = { loadPublic(reset = false) },
                    onOpen = { navController.navigate(Screen.FeedbackDetail(it)) },
                )
            } else {
                MineFeedContent(
                    items = mine,
                    refreshing = mineRefreshing,
                    failed = mineFailed,
                    onRefresh = { loadMine() },
                    onOpen = { navController.navigate(Screen.FeedbackDetail(it)) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PublicFeedContent(
    state: PublicFeedState,
    announcements: List<Announcement>,
    listState: LazyListState,
    showAnnouncements: Boolean,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (String) -> Unit,
) {
    if (state.items.isEmpty() && state.refreshing) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Snug.value),
        ) {
            if (state.refreshFailed && state.items.isNotEmpty()) {
                item("refresh-failed") { LoadFailedBanner(onRetry = onRefresh) }
            }
            if (showAnnouncements && announcements.isNotEmpty()) {
                item("announcements") {
                    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                        Text(
                            text = stringResource(R.string.feedback_announcements),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        announcements.forEach { AnnouncementCard(it) }
                    }
                }
            }
            if (state.items.isEmpty() && state.refreshFailed) {
                item("error") { LoadErrorBlock(onRetry = onRefresh) }
            } else if (state.items.isEmpty() && !state.refreshing) {
                item("empty") {
                    Text(
                        text = stringResource(R.string.feedback_empty),
                        modifier = Modifier.padding(vertical = 32.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(state.items, key = { it.publicId }) { item ->
                PublicFeedbackCard(item, onClick = { onOpen(item.publicId) })
            }
            if (state.loadingMore) {
                item("loading-more") {
                    Box(
                        Modifier.fillMaxWidth().padding(RmSpace.Md.value),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp))
                    }
                }
            } else if (state.loadMoreFailed) {
                item("more-failed") { LoadFailedBanner(onRetry = onLoadMore) }
            } else if (state.hasMore) {
                // 没有下一页时整行都不渲染：不再用一个永远失败的按钮骗点击。
                item("more") {
                    TextButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.feedback_load_more))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MineFeedContent(
    items: List<FeedbackItem>,
    refreshing: Boolean,
    failed: Boolean,
    onRefresh: () -> Unit,
    onOpen: (String) -> Unit,
) {
    if (items.isEmpty() && refreshing) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Snug.value),
        ) {
            if (failed && items.isNotEmpty()) {
                item("refresh-failed") { LoadFailedBanner(onRetry = onRefresh) }
            }
            if (items.isEmpty() && failed) {
                item("error") { LoadErrorBlock(onRetry = onRefresh) }
            } else if (items.isEmpty() && !refreshing) {
                item("empty") {
                    Text(
                        text = stringResource(R.string.feedback_mine_empty),
                        modifier = Modifier.padding(vertical = 32.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(items, key = { it.publicId }) { item ->
                MyFeedbackCard(item) { onOpen(item.publicId) }
            }
        }
    }
}

@Composable
private fun LoadFailedBanner(onRetry: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
    ) {
        Text(
            text = stringResource(R.string.feedback_load_failed),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        TextButton(onClick = onRetry) { Text(stringResource(R.string.feedback_retry)) }
    }
}

@Composable
private fun LoadErrorBlock(onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
    ) {
        Text(stringResource(R.string.feedback_load_failed), color = MaterialTheme.colorScheme.error)
        TextButton(onClick = onRetry) { Text(stringResource(R.string.feedback_retry)) }
    }
}

private const val SEARCH_DEBOUNCE_MS = 250L
private const val SCROLL_PREFETCH_DISTANCE = 3

@Composable
private fun AnnouncementCard(announcement: Announcement) {
    FeedbackBlock(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Column(Modifier.padding(RmSpace.Lg.value), verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
            Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Tight.value), verticalAlignment = Alignment.CenterVertically) {
                if (announcement.pinned) {
                    Text(
                        text = stringResource(R.string.feedback_pinned),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = announcement.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(announcement.body, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun PublicFeedbackCard(item: PublicFeedbackItem, onClick: () -> Unit) {
    // 公开条目可以点开看开发者回复；只读详情，不出现回复/删除
    FeedbackBlock(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(RmSpace.Lg.value), verticalArrangement = Arrangement.spacedBy(RmSpace.Tight.value)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                Text(
                    text = feedbackCategoryLabel(item.categoryEnum),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                FeedbackStatusBadge(item.statusEnum)
                Text(
                    text = formatFeedbackTime(item.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (item.replies > 0) {
                    Text(
                        text = stringResource(R.string.feedback_has_reply),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (item.pinned) {
                Text(
                    text = stringResource(R.string.feedback_pinned),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            item.title?.takeIf { it.isNotBlank() }?.let { title ->
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = item.excerpt,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (item.title.isNullOrBlank()) 5 else 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MyFeedbackCard(item: FeedbackItem, onClick: () -> Unit) {
    FeedbackBlock(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(RmSpace.Lg.value), verticalArrangement = Arrangement.spacedBy(RmSpace.Tight.value)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                FeedbackStatusBadge(item.statusEnum)
                Text(
                    text = feedbackCategoryLabel(item.categoryEnum),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formatFeedbackTime(item.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (item.isPublic) {
                    Text(
                        text = stringResource(R.string.feedback_public_switch),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            item.title?.takeIf { it.isNotBlank() }?.let { title ->
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = item.body ?: item.excerpt.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.feedback_number, item.publicId),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun feedbackStatusLabel(status: me.rerere.rikkahub.data.feedback.FeedbackStatus): String = stringResource(
    when (status) {
        me.rerere.rikkahub.data.feedback.FeedbackStatus.OPEN -> R.string.feedback_status_open
        me.rerere.rikkahub.data.feedback.FeedbackStatus.REPLIED -> R.string.feedback_status_replied
        me.rerere.rikkahub.data.feedback.FeedbackStatus.RESOLVED -> R.string.feedback_status_resolved
    }
)

@Composable
fun feedbackCategoryLabel(category: me.rerere.rikkahub.data.feedback.FeedbackCategory): String = stringResource(
    when (category) {
        me.rerere.rikkahub.data.feedback.FeedbackCategory.BUG -> R.string.feedback_category_bug
        me.rerere.rikkahub.data.feedback.FeedbackCategory.FEATURE -> R.string.feedback_category_feature
        me.rerere.rikkahub.data.feedback.FeedbackCategory.UI -> R.string.feedback_category_ui
        me.rerere.rikkahub.data.feedback.FeedbackCategory.PERFORMANCE -> R.string.feedback_category_performance
        me.rerere.rikkahub.data.feedback.FeedbackCategory.OTHER -> R.string.feedback_category_other
    }
)

@Composable
fun FeedbackStatusBadge(status: me.rerere.rikkahub.data.feedback.FeedbackStatus) {
    val container = when (status) {
        me.rerere.rikkahub.data.feedback.FeedbackStatus.OPEN -> MaterialTheme.colorScheme.secondaryContainer
        me.rerere.rikkahub.data.feedback.FeedbackStatus.REPLIED -> MaterialTheme.colorScheme.tertiaryContainer
        me.rerere.rikkahub.data.feedback.FeedbackStatus.RESOLVED -> MaterialTheme.colorScheme.primaryContainer
    }
    val content = when (status) {
        me.rerere.rikkahub.data.feedback.FeedbackStatus.OPEN -> MaterialTheme.colorScheme.onSecondaryContainer
        me.rerere.rikkahub.data.feedback.FeedbackStatus.REPLIED -> MaterialTheme.colorScheme.onTertiaryContainer
        me.rerere.rikkahub.data.feedback.FeedbackStatus.RESOLVED -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(RmTheme.shapes.card.dp),
        color = container,
        contentColor = content,
    ) {
        Text(
            text = feedbackStatusLabel(status),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

fun formatFeedbackTime(raw: String): String =
    if (raw.length < 16) raw else raw.substring(0, 16).replace('T', ' ')
