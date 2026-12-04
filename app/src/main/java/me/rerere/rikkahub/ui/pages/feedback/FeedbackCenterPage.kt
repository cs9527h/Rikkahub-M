package me.rerere.rikkahub.ui.pages.feedback

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.feedback.FeedbackStatus
import me.rerere.feedback.FeedbackType
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.Screen
import org.koin.androidx.compose.koinViewModel

@Composable
fun FeedbackCenterPage(vm: FeedbackCenterVM = koinViewModel()) {
    val repository = vm.repository
    val ui by vm.ui.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val listState = rememberLazyListState()
    val pullState = rememberPullToRefreshState()

    // 滚到接近底部就预取下一页，不做无限列表的空白等待
    LaunchedEffect(listState, ui.items.size, ui.endReached) {
        if (ui.endReached || ui.items.isEmpty()) return@LaunchedEffect
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: return@LaunchedEffect
        if (lastVisible >= ui.items.size - 2) vm.loadMore()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val tabs = listOf(
                            FeedbackTab.ALL to stringResource(R.string.feedback_tab_all),
                            FeedbackTab.MINE to stringResource(R.string.feedback_tab_mine),
                        )
                        tabs.forEachIndexed { index, (tab, label) ->
                            SegmentedButton(
                                selected = ui.tab == tab,
                                onClick = { vm.setTab(tab) },
                                shape = SegmentedButtonDefaults.itemShape(index, tabs.size),
                                label = { Text(label, maxLines = 1) },
                            )
                        }
                    }
                },
                navigationIcon = { BackButton() },
                colors = CustomColors.topBarColors,
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Button(
                    onClick = { navController.navigate(Screen.FeedbackCompose) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.feedback_submit_button))
                }
            }
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            OutlinedTextField(
                value = ui.query,
                onValueChange = vm::setQuery,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                placeholder = {
                    Text(
                        stringResource(
                            if (ui.tab == FeedbackTab.MINE) R.string.feedback_search_mine else R.string.feedback_search_hint
                        )
                    )
                },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
            )

            FilterRow(ui = ui, vm = vm)

            PullToRefreshBox(
                isRefreshing = ui.refreshing,
                onRefresh = vm::refresh,
                state = pullState,
                modifier = Modifier.fillMaxSize(),
            ) {
                when {
                    ui.loading -> CenterMessage(string = stringResource(R.string.feedback_loading))
                    ui.error != null && ui.items.isEmpty() -> ErrorState(message = ui.error!!, onRetry = vm::refresh)
                    ui.isEmpty -> CenterMessage(
                        string = stringResource(
                            if (ui.tab == FeedbackTab.MINE) R.string.feedback_empty_mine else R.string.feedback_empty_all
                        ),
                    )
                    else -> LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(ui.items, key = { it.no }) { item ->
                            FeedbackCard(
                                item = item,
                                repository = repository,
                                onClick = { navController.navigate(Screen.FeedbackDetail(item.no)) },
                            )
                        }
                        if (ui.loadingMore) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                        if (ui.endReached) {
                            item {
                                Text(
                                    text = stringResource(R.string.feedback_end_reached),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterRow(ui: FeedbackCenterUi, vm: FeedbackCenterVM) {
    var typeMenu by remember { mutableStateOf(false) }
    var statusMenu by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.layout.Box {
            FilledTonalButton(onClick = { typeMenu = true }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                Text(
                    ui.type?.let { typeLabel(it) } ?: stringResource(R.string.feedback_filter_type),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            DropdownMenu(expanded = typeMenu, onDismissRequest = { typeMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.feedback_filter_all)) },
                    onClick = { typeMenu = false; vm.setType(null) },
                )
                FeedbackType.entries.forEach { type ->
                    DropdownMenuItem(
                        text = { Text(typeLabel(type)) },
                        onClick = { typeMenu = false; vm.setType(type) },
                    )
                }
            }
        }

        androidx.compose.foundation.layout.Box {
            FilledTonalButton(onClick = { statusMenu = true }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                Text(
                    ui.status?.let { statusLabel(it) } ?: stringResource(R.string.feedback_filter_status),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            DropdownMenu(expanded = statusMenu, onDismissRequest = { statusMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.feedback_filter_all)) },
                    onClick = { statusMenu = false; vm.setStatus(null) },
                )
                FeedbackStatus.entries.forEach { status ->
                    DropdownMenuItem(
                        text = { Text(statusLabel(status)) },
                        onClick = { statusMenu = false; vm.setStatus(status) },
                    )
                }
            }
        }

        if (ui.tab == FeedbackTab.ALL) {
            val sorts = listOf(
                "latest" to stringResource(R.string.feedback_sort_latest),
                "hot" to stringResource(R.string.feedback_sort_hot),
                "resolved" to stringResource(R.string.feedback_sort_resolved),
            )
            sorts.forEach { (key, label) ->
                TextButton(onClick = { vm.setSort(key) }, enabled = ui.sort != key) {
                    Text(label, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Spacer(Modifier.width(4.dp))
    }
}

@Composable
private fun CenterMessage(string: String) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = string,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(32.dp),
        )
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = onRetry) { Text(stringResource(R.string.feedback_retry)) }
    }
}
