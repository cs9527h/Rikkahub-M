package me.rerere.rikkahub.ui.pages.feedback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.Book01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.MessageQuestion
import me.rerere.hugeicons.stroke.Megaphone01
import me.rerere.hugeicons.stroke.Rocket01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Time02
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.feedback.FeedbackAnnouncement
import me.rerere.rikkahub.data.feedback.FeedbackCategory
import me.rerere.rikkahub.data.feedback.FeedbackClient
import me.rerere.rikkahub.data.feedback.FeedbackException
import me.rerere.rikkahub.data.feedback.FeedbackFeedItem
import me.rerere.rikkahub.data.feedback.FeedbackLocalStore
import me.rerere.rikkahub.data.feedback.FeedbackStatus
import me.rerere.rikkahub.data.feedback.MyFeedbackEntry
import me.rerere.rikkahub.data.feedback.displayTimestamp
import me.rerere.rikkahub.data.feedback.filterAnnouncements
import me.rerere.rikkahub.data.feedback.sortAnnouncements
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.PagerTab
import me.rerere.rikkahub.ui.components.ui.PagerTabs
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.utils.openUrl

/**
 * 设置 → 关于 → 帮助与反馈（#695）用户端。
 *
 * 页面内只有三态：首页页签（全部 / 我的）、提交表单、反馈详情。**不新增 Screen 路由**，
 * 表单与详情都是本页内部状态，返回键先退内部状态再退页面。
 *
 * 数据全部来自真实服务端：公告走 `/v1/feedback/announcements`，信息流走 `/v1/feedback/public`，
 * 「我的」逐条凭本机保存的 `query_token` 拉详情。没有本地假数据兜底，失败就显示真实错误。
 */
@Composable
fun HelpFeedbackPage() {
    val context = LocalContext.current
    val navController = LocalNavController.current
    val client = remember { FeedbackClient() }
    val store = remember(context) { FeedbackLocalStore.create(context) }
    val scope = rememberCoroutineScope()

    var formVisible by rememberSaveable { mutableStateOf(false) }
    var detailPublicId by rememberSaveable { mutableStateOf<String?>(null) }
    val pagerState = rememberPagerState { HelpFeedbackTab.entries.size }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    // 从提交成功或「我的」点进详情时，回来要落在「我的」页签上
    fun openDetail(publicId: String) {
        formVisible = false
        detailPublicId = publicId
        scope.launch { pagerState.animateScrollToPage(HelpFeedbackTab.MINE.ordinal) }
    }

    val insidePage = formVisible || detailPublicId != null

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value)) {
                        Text(
                            text = when {
                                detailPublicId != null -> stringResource(R.string.feedback_detail_title)
                                formVisible -> stringResource(R.string.feedback_submit_title)
                                else -> stringResource(R.string.feedback_page_title)
                            },
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (!insidePage) {
                            Text(
                                text = stringResource(R.string.feedback_page_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (insidePage) {
                        InnerBackButton(
                            onBack = {
                                formVisible = false
                                detailPublicId = null
                            },
                        )
                    } else {
                        BackButton()
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            val publicId = detailPublicId
            when {
                publicId != null -> FeedbackDetailSection(
                    client = client,
                    store = store,
                    publicId = publicId,
                    onDeleted = {
                        detailPublicId = null
                        scope.launch { pagerState.animateScrollToPage(HelpFeedbackTab.MINE.ordinal) }
                    },
                )

                formVisible -> FeedbackSubmitSection(
                    client = client,
                    store = store,
                    onOpenDetail = { openDetail(it) },
                )

                else -> HomePager(
                    client = client,
                    store = store,
                    pagerState = pagerState,
                    onSubmit = {
                        detailPublicId = null
                        formVisible = true
                    },
                    onOpenDetail = { openDetail(it) },
                    onOpenMine = {
                        scope.launch { pagerState.animateScrollToPage(HelpFeedbackTab.MINE.ordinal) }
                    },
                    onOpenQuickStart = { navController.navigate(Screen.QuickStart) },
                    onOpenChangelog = { navController.navigate(Screen.MateChangelog) },
                    onOpenBackup = { navController.navigate(Screen.Backup) },
                    onOpenAbout = { navController.navigate(Screen.SettingAbout) },
                    onOpenProject = { context.openUrl(PROJECT_URL) },
                )
            }
        }
    }
}

private const val PROJECT_URL = "https://github.com/cs9527h/Rikkahub-M"

/** 界面测试用标签：页签会同时持有两页的按钮，靠文字找会撞重。 */
internal const val FEEDBACK_SUBMIT_ENTRY_TAG = "feedback_submit_entry"
internal const val FEEDBACK_MINE_SUBMIT_TAG = "feedback_mine_submit"

private enum class HelpFeedbackTab(override val icon: ImageVector) : PagerTab {
    ALL(HugeIcons.Megaphone01),
    MINE(HugeIcons.MessageQuestion),
    ;

    override val label: String
        @Composable get() = when (this) {
            ALL -> stringResource(R.string.feedback_tab_all)
            MINE -> stringResource(R.string.feedback_tab_mine)
        }
}

@Composable
private fun HomePager(
    client: FeedbackClient,
    store: FeedbackLocalStore,
    pagerState: PagerState,
    onSubmit: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenMine: () -> Unit,
    onOpenQuickStart: () -> Unit,
    onOpenChangelog: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenProject: () -> Unit,
) {
    // 搜索词提到页签外面：切到「我的」再切回来时不该丢
    var query by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Column(modifier = Modifier.fillMaxSize()) {
        PagerTabs(
            pagerState = pagerState,
            tabs = HelpFeedbackTab.entries,
            modifier = Modifier.padding(vertical = 4.dp),
            contentPadding = PaddingValues(horizontal = RmTheme.spacing.screenPadding.value),
        )
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) { page ->
            when (HelpFeedbackTab.entries[page]) {
                HelpFeedbackTab.ALL -> AllTab(
                    client = client,
                    query = query,
                    onQueryChange = { query = it },
                    onSubmit = onSubmit,
                    onOpenQuickStart = onOpenQuickStart,
                    onOpenChangelog = onOpenChangelog,
                    onOpenProject = onOpenProject,
                    onOpenBackup = onOpenBackup,
                    onOpenAbout = onOpenAbout,
                    onOpenMine = {
                        onOpenMine()
                        scope.launch { pagerState.animateScrollToPage(HelpFeedbackTab.MINE.ordinal) }
                    },
                )

                HelpFeedbackTab.MINE -> MineTab(
                    store = store,
                    onSubmit = onSubmit,
                    onOpenDetail = onOpenDetail,
                )
            }
        }
    }
}

@Composable
private fun AllTab(
    client: FeedbackClient,
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onOpenQuickStart: () -> Unit,
    onOpenChangelog: () -> Unit,
    onOpenProject: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenMine: () -> Unit,
) {
    var announcements by remember { mutableStateOf<List<FeedbackAnnouncement>>(emptyList()) }
    var announcementsLoading by remember { mutableStateOf(true) }
    var announcementsError by remember { mutableStateOf<String?>(null) }

    var feed by remember { mutableStateOf<List<FeedbackFeedItem>>(emptyList()) }
    var feedLoading by remember { mutableStateOf(true) }
    var feedError by remember { mutableStateOf<String?>(null) }

    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(reload) {
        announcementsLoading = true
        announcementsError = null
        try {
            announcements = sortAnnouncements(client.announcements())
        } catch (error: FeedbackException) {
            announcementsError = error.message
        } finally {
            announcementsLoading = false
        }
    }

    // 信息流跟着搜索词走：服务端支持 q，本地只做 300ms 去抖，避免边打字边打接口
    LaunchedEffect(query, reload) {
        feedLoading = true
        feedError = null
        if (query.isNotBlank()) delay(300)
        try {
            feed = client.publicFeed(query = query)
        } catch (error: FeedbackException) {
            feedError = error.message
        } finally {
            feedLoading = false
        }
    }

    val visibleAnnouncements = remember(announcements, query) {
        filterAnnouncements(announcements, query)
    }

    val pinnedColor = MaterialTheme.colorScheme.secondaryContainer
    val pinnedContent = MaterialTheme.colorScheme.onSecondaryContainer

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
        item(key = "search") {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.feedback_search_placeholder)) },
                leadingIcon = { Icon(HugeIcons.Search01, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = HugeIcons.Cancel01,
                                contentDescription = stringResource(R.string.feedback_search_clear),
                            )
                        }
                    }
                } else {
                    null
                },
                singleLine = true,
            )
        }

        item(key = "submit") {
            FilledTonalButton(
                onClick = onSubmit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag(FEEDBACK_SUBMIT_ENTRY_TAG),
            ) {
                Text(stringResource(R.string.feedback_submit_action))
            }
        }

        item(key = "announcements-header") {
            FeedbackSectionTitle(title = stringResource(R.string.feedback_section_announcements))
        }

        when {
            announcementsLoading -> item(key = "announcements-loading") {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            announcementsError != null -> item(key = "announcements-error") {
                FeedbackErrorLine(
                    message = announcementsError.orEmpty(),
                    onRetry = { reload++ },
                )
            }

            visibleAnnouncements.isEmpty() -> item(key = "announcements-empty") {
                Text(
                    text = stringResource(R.string.feedback_section_announcements_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            else -> items(visibleAnnouncements, key = { "announcement-${it.id}" }) { item ->
                AnnouncementCard(item)
            }
        }

        item(key = "feed-header") {
            FeedbackSectionTitle(
                title = stringResource(R.string.feedback_section_feed),
                description = stringResource(R.string.feedback_section_feed_desc),
            )
        }

        when {
            feedLoading -> item(key = "feed-loading") {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            feedError != null -> item(key = "feed-error") {
                FeedbackErrorLine(message = feedError.orEmpty(), onRetry = { reload++ })
            }

            feed.isEmpty() -> item(key = "feed-empty") {
                Text(
                    text = stringResource(R.string.feedback_section_feed_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            else -> items(feed, key = { "feed-${it.publicId}" }) { item ->
                FeedRow(item)
            }
        }

        item(key = "help") {
            CardGroup(title = { Text(stringResource(R.string.feedback_section_help)) }) {
                item(
                    onClick = onOpenQuickStart,
                    leadingContent = {
                        CardGroupIcon(HugeIcons.Rocket01, containerColor = pinnedColor, contentColor = pinnedContent)
                    },
                    supportingContent = { Text(stringResource(R.string.feedback_help_quickstart_desc)) },
                    headlineContent = { Text(stringResource(R.string.feedback_help_quickstart)) },
                )
                item(
                    onClick = onOpenChangelog,
                    leadingContent = {
                        CardGroupIcon(HugeIcons.Time02, containerColor = pinnedColor, contentColor = pinnedContent)
                    },
                    supportingContent = { Text(stringResource(R.string.feedback_help_changelog_desc)) },
                    headlineContent = { Text(stringResource(R.string.feedback_help_changelog)) },
                )
                item(
                    onClick = onOpenProject,
                    leadingContent = {
                        CardGroupIcon(HugeIcons.Book01, containerColor = pinnedColor, contentColor = pinnedContent)
                    },
                    supportingContent = { Text(stringResource(R.string.feedback_help_project_desc)) },
                    headlineContent = { Text(stringResource(R.string.feedback_help_project)) },
                )
            }
        }

        faqItem(
            query = query,
            onOpenQuickStart = onOpenQuickStart,
            onOpenBackup = onOpenBackup,
            onOpenAbout = onOpenAbout,
            onOpenMine = onOpenMine,
        )
    }
}

/**
 * 常见问题：本地条目，全部是应用里真实存在的路径与行为（快速入门、备份、检查更新、凭证查询）。
 * 不在这里编造文档链接；搜索框按标题与正文做本地过滤。
 */
private fun LazyListScope.faqItem(
    query: String,
    onOpenQuickStart: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenMine: () -> Unit,
) {
    item(key = "faq") {
        val entries = listOf(
            FaqEntry(
                title = stringResource(R.string.feedback_faq_start_title),
                body = stringResource(R.string.feedback_faq_start_body),
                action = onOpenQuickStart,
            ),
            FaqEntry(
                title = stringResource(R.string.feedback_faq_backup_title),
                body = stringResource(R.string.feedback_faq_backup_body),
                action = onOpenBackup,
            ),
            FaqEntry(
                title = stringResource(R.string.feedback_faq_update_title),
                body = stringResource(R.string.feedback_faq_update_body),
                action = onOpenAbout,
            ),
            FaqEntry(
                title = stringResource(R.string.feedback_faq_feedback_title),
                body = stringResource(R.string.feedback_faq_feedback_body),
                action = onOpenMine,
            ),
        )
        val keyword = query.trim()
        val visible = if (keyword.isEmpty()) {
            entries
        } else {
            entries.filter {
                it.title.contains(keyword, ignoreCase = true) || it.body.contains(keyword, ignoreCase = true)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
            FeedbackSectionTitle(title = stringResource(R.string.feedback_section_faq))
            if (visible.isEmpty()) {
                Text(
                    text = stringResource(R.string.feedback_section_faq_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                CardGroup {
                    visible.forEach { entry ->
                        item(
                            onClick = entry.action,
                            supportingContent = { Text(entry.body) },
                            headlineContent = { Text(entry.title) },
                        )
                    }
                }
            }
        }
    }
}

private data class FaqEntry(
    val title: String,
    val body: String,
    val action: () -> Unit,
)

@Composable
private fun AnnouncementCard(item: FeedbackAnnouncement) {
    FeedbackSurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        ) {
            if (item.pinned) {
                Text(
                    text = stringResource(R.string.feedback_announcement_pinned),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .padding(horizontal = RmSpace.Sm.value, vertical = RmSpace.Hairline.value),
                )
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (item.body.isNotBlank()) {
            Text(
                text = item.body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FeedbackMetaLine(displayTimestamp(item.updatedAt))
    }
}

@Composable
private fun FeedRow(item: FeedbackFeedItem) {
    FeedbackSurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        ) {
            Text(
                text = feedbackCategoryLabel(FeedbackCategory.fromWire(item.category)),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            FeedbackStatusChip(FeedbackStatus.fromWire(item.status))
            FeedbackMetaLine(displayTimestamp(item.createdAt))
        }
        Text(
            text = item.excerpt,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (item.replies > 0) {
            FeedbackMetaLine(stringResource(R.string.feedback_feed_replies, item.replies))
        }
    }
}

@Composable
private fun MineTab(
    store: FeedbackLocalStore,
    onSubmit: () -> Unit,
    onOpenDetail: (String) -> Unit,
) {
    val entries by store.entries.collectAsStateWithLifecycle(initialValue = emptyList<MyFeedbackEntry>())

    if (entries.isEmpty()) {
        EmptyMineState(onSubmit = onSubmit)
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
        verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
    ) {
        item(key = "mine-header") {
            FeedbackSectionTitle(title = stringResource(R.string.feedback_tab_mine))
        }
        items(entries, key = { it.publicId }) { entry ->
            MineRow(entry = entry, onOpen = { onOpenDetail(entry.publicId) })
        }
    }
}

@Composable
private fun MineRow(entry: MyFeedbackEntry, onOpen: () -> Unit) {
    CardGroup {
        item(
            onClick = onOpen,
            supportingContent = {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value)) {
                    Text(entry.excerpt)
                    Text(
                        text = stringResource(
                            R.string.feedback_mine_meta,
                            displayTimestamp(entry.submittedAt),
                            entry.retentionDays,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.feedback_mine_open_desc),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            headlineContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                ) {
                    Text(
                        text = entry.publicId,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = feedbackCategoryLabel(FeedbackCategory.fromWire(entry.category)),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            },
        )
    }
}

@Composable
private fun EmptyMineState(onSubmit: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(RmTheme.spacing.screenPadding.value),
        verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = HugeIcons.MessageQuestion,
            contentDescription = null,
            modifier = Modifier.size(40.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.feedback_mine_empty),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.feedback_mine_empty_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        FilledTonalButton(
            onClick = onSubmit,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag(FEEDBACK_MINE_SUBMIT_TAG),
        ) {
            Text(stringResource(R.string.feedback_submit_action))
        }
    }
}

@Composable
private fun InnerBackButton(onBack: () -> Unit) {
    FilledTonalIconButton(
        onClick = onBack,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = CustomColors.listItemColors.containerColor,
        ),
    ) {
        Icon(
            imageVector = HugeIcons.ArrowLeft01,
            contentDescription = stringResource(R.string.feedback_back),
        )
    }
}
