package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.ai.provider.ModelType
import me.rerere.hugeicons.HugeIcons
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.dailyquote.DailyQuoteWorker
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.ui.components.ai.ModelListSheet
import me.rerere.rikkahub.ui.components.ai.rememberModelListState
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupScope
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import java.text.DateFormat
import java.util.Date

/**
 * 每日一句的独立设置页。
 *
 * 模型设置页只留一行入口，避免把开关、模型、状态、隐私说明都堆在默认模型列表里。
 */
@Composable
fun SettingDailyQuotePage(
    vm: SettingVM = koinViewModel(),
    chatService: ChatService = koinInject(),
    settingsStore: SettingsStore = koinInject(),
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val modelState = rememberModelListState(
        modelId = settings.dailyQuoteModelId,
        providers = settings.providers,
        type = ModelType.CHAT,
    )
    var generating by remember { mutableStateOf(false) }

    val modelReady = settings.findModelById(settings.dailyQuoteModelId ?: settings.fastModelId) != null

    fun generateNow(afterUpdate: (suspend () -> Unit)? = null) {
        if (generating) return
        generating = true
        scope.launch {
            // 先落设置再生成：SettingsStore.update 返回时内存里已经是新值，
            // 不会出现「刚打开开关却被当成关闭」而不发请求的竞态
            afterUpdate?.invoke()
            chatService.refreshDailyQuote(force = true)
            generating = false
        }
    }

    Scaffold(
        containerColor = CustomColors.topBarColors.containerColor,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_daily_quote_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + RmSpace.Md.value,
                bottom = innerPadding.calculateBottomPadding() + RmSpace.Xxl.value,
                start = RmSpace.Lg.value,
                end = RmSpace.Lg.value,
            ),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
        ) {
            item {
                CardGroup {
                    switchItem(
                        checked = settings.dailyQuoteEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                DailyQuoteWorker.schedule(context)
                                generateNow {
                                    settingsStore.update { it.copy(dailyQuoteEnabled = true) }
                                }
                            } else {
                                // 关闭时清掉已生成文案，避免留在磁盘上继续展示
                                scope.launch {
                                    settingsStore.update {
                                        it.copy(
                                            dailyQuoteEnabled = false,
                                            dailyQuoteText = "",
                                            dailyQuoteSlot = "",
                                            dailyQuoteError = "",
                                        )
                                    }
                                }
                                DailyQuoteWorker.cancel(context)
                            }
                        },
                        headlineContent = { Text(stringResource(R.string.setting_daily_quote_switch)) },
                        supportingContent = { Text(stringResource(R.string.setting_daily_quote_switch_desc)) },
                    )
                }
            }

            if (settings.dailyQuoteEnabled) {
                item {
                    val containerColor = MaterialTheme.colorScheme.primaryContainer
                    val contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    CardGroup {
                        modelItem(
                            icon = HugeIcons.BubbleChat,
                            title = R.string.setting_daily_quote_model,
                            description = R.string.setting_daily_quote_model_desc,
                            state = modelState,
                            iconContainerColor = containerColor,
                            iconContentColor = contentColor,
                            placeholder = R.string.setting_daily_quote_follow_fast,
                            onClear = {
                                generateNow {
                                    settingsStore.update { it.copy(dailyQuoteModelId = null) }
                                }
                            },
                        )
                        if (!modelReady) {
                            item(
                                headlineContent = {
                                    Text(
                                        text = stringResource(R.string.setting_daily_quote_error_model),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                },
                            )
                        }
                    }
                }

                item {
                    CardGroup {
                        switchItem(
                            checked = settings.dailyQuoteSearchEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    // 打开后立即换一句，用户能马上看到联网素材带来的变化
                                    generateNow {
                                        settingsStore.update {
                                            it.copy(dailyQuoteSearchEnabled = true)
                                        }
                                    }
                                } else {
                                    scope.launch {
                                        settingsStore.update {
                                            it.copy(dailyQuoteSearchEnabled = false)
                                        }
                                    }
                                }
                            },
                            headlineContent = { Text(stringResource(R.string.setting_daily_quote_search)) },
                            supportingContent = { Text(stringResource(R.string.setting_daily_quote_search_desc)) },
                        )
                    }
                }

                item {
                    CardGroup {
                        formItem {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = RmSpace.Lg.value, vertical = RmSpace.Md.value),
                            verticalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
                        ) {
                            Text(
                                text = stringResource(R.string.setting_daily_quote_preview),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = settings.dailyQuoteText.ifBlank {
                                    stringResource(R.string.setting_daily_quote_empty)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = if (settings.dailyQuoteText.isBlank()) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                textAlign = TextAlign.Start,
                            )
                            if (settings.dailyQuoteUpdatedAt > 0L && settings.dailyQuoteText.isNotBlank()) {
                                Text(
                                    text = stringResource(
                                        R.string.setting_daily_quote_last_updated,
                                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                            .format(Date(settings.dailyQuoteUpdatedAt)),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            val error = settings.dailyQuoteError
                            if (error.isNotBlank()) {
                                Text(
                                    text = stringResource(dailyQuoteErrorRes(error)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        }
                        generateNowItem(
                            generating = generating,
                            enabled = modelReady,
                            onClick = { generateNow() },
                        )
                    }
                }

                item {
                    CardGroup {
                        formItem {
                        Column(
                            modifier = Modifier.padding(horizontal = RmSpace.Lg.value, vertical = RmSpace.Md.value),
                            verticalArrangement = Arrangement.spacedBy(RmSpace.Tight.value),
                        ) {
                            Text(
                                text = stringResource(R.string.setting_daily_quote_schedule_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(
                                    if (settings.dailyQuoteSearchEnabled) {
                                        R.string.setting_daily_quote_privacy_search
                                    } else {
                                        R.string.setting_daily_quote_privacy
                                    }
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        }
                    }
                }
            }
        }
    }

    ModelListSheet(state = modelState) {
        val selected = it.id
        generateNow {
            settingsStore.update { it.copy(dailyQuoteModelId = selected) }
        }
    }
}

private fun dailyQuoteErrorRes(code: String): Int = when (code) {
    "model_missing" -> R.string.setting_daily_quote_error_model
    "provider_missing" -> R.string.setting_daily_quote_error_provider
    "network", "timeout" -> R.string.setting_daily_quote_error_network
    "empty" -> R.string.setting_daily_quote_error_empty
    "duplicate" -> R.string.setting_daily_quote_error_duplicate
    else -> R.string.setting_daily_quote_error_request
}

/** 在 CardGroupScope 里放「立即生成」行，避免与外层 LazyListScope.item 重名歧义。 */
private fun CardGroupScope.generateNowItem(
    generating: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) = item(
    headlineContent = {
        Text(
            stringResource(
                if (generating) R.string.setting_daily_quote_generating
                else R.string.setting_daily_quote_generate_now
            )
        )
    },
    leadingContent = { androidx.compose.material3.Icon(HugeIcons.Refresh01, null) },
    onClick = if (enabled && !generating) onClick else null,
)
