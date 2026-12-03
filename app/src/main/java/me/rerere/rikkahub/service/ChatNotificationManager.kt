package me.rerere.rikkahub.service

import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID
import me.rerere.rikkahub.CHAT_LIVE_UPDATE_NOTIFICATION_CHANNEL_ID
import me.rerere.rikkahub.R
import me.rerere.rikkahub.conversationIntent
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.event.AppEvent
import me.rerere.rikkahub.data.event.AppEventBus
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.data.model.GenerationPhase
import me.rerere.rikkahub.data.model.generationPhase
import me.rerere.rikkahub.utils.NotificationAvatar
import me.rerere.rikkahub.utils.cancelNotification
import me.rerere.rikkahub.utils.sendNotification
import kotlin.uuid.Uuid

// Live Update 通知节流间隔：流式输出每个chunk都会触发一次更新，
// notify() 是 binder IPC 且系统本身会对高频更新限流，必须在应用侧节流
private const val LIVE_UPDATE_NOTIFICATION_THROTTLE_MS = 1000L
private const val DONE_NOTIFICATION_DEDUPE_MS = 5_000L

// RM-006/RM-064：完成通知去重状态的硬上限；超出按 LRU 淘汰，避免长时间运行后只增不减。
private const val MAX_DONE_NOTIFICATION_ENTRIES = 256

// RM-006：实时更新节流的会话条目上限。旧实现是只增不删的 map，
// 聊过的会话越多常驻内存越大；条目封顶后最坏情况与使用时长无关。
private const val MAX_LIVE_UPDATE_THROTTLE_ENTRIES = 128

/**
 * 订阅 [AppEventBus] 上的聊天生成事件，负责后台生成相关的系统通知
 * （Live Update 进度通知和生成完成通知）。
 */
class ChatNotificationManager(
    private val context: Application,
    appScope: AppScope,
    eventBus: AppEventBus,
    private val settingsStore: SettingsStore,
) {
    private val isForeground = MutableStateFlow(false)

    // 会话 -> 上次发送时间：有界（[MAX_LIVE_UPDATE_THROTTLE_ENTRIES]），不会随会话数量增长
    private val liveUpdateThrottle = LiveUpdateNotificationThrottle(
        windowMillis = LIVE_UPDATE_NOTIFICATION_THROTTLE_MS,
        maxEntries = MAX_LIVE_UPDATE_THROTTLE_ENTRIES,
        clock = SystemClock::elapsedRealtime,
    )

    // 同一会话只有一条完成通知；重复事件按预览内容与时间去重，避免刷屏。
    private val doneNotificationDedupe = DoneNotificationDedupe(
        windowMillis = DONE_NOTIFICATION_DEDUPE_MS,
        maxEntries = MAX_DONE_NOTIFICATION_ENTRIES,
        clock = SystemClock::elapsedRealtime,
    )

    init {
        // ProcessLifecycleOwner 要求在主线程注册观察者
        appScope.launch {
            ProcessLifecycleOwner.get().lifecycle.addObserver(
                LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_START -> isForeground.value = true
                        Lifecycle.Event.ON_STOP -> isForeground.value = false
                        else -> {}
                    }
                }
            )
        }
        appScope.launch(Dispatchers.Default) {
            eventBus.events.collect { event ->
                when (event) {
                    is AppEvent.ChatGenerationUpdate -> handleGenerationUpdate(event)
                    is AppEvent.ChatGenerationEnded -> handleGenerationEnded(event)
                    else -> {}
                }
            }
        }
    }

    private fun handleGenerationUpdate(event: AppEvent.ChatGenerationUpdate) {
        if (isForeground.value) return
        val displaySetting = settingsStore.settingsFlow.value.displaySetting
        if (!displaySetting.enableNotificationOnMessageGeneration) return
        if (!displaySetting.enableLiveUpdateNotification) return

        if (!liveUpdateThrottle.tryAcquire(event.conversationId)) return

        sendLiveUpdateNotification(
            event.conversationId,
            event.lastMessage,
            resolveSenderName(event.senderName),
            event.senderAvatar
        )
    }

    private fun handleGenerationEnded(event: AppEvent.ChatGenerationEnded) {
        cancelLiveUpdateNotification(event.conversationId)

        val contentPreview = event.contentPreview?.takeIf { it.isNotBlank() } ?: return
        if (isForeground.value) return
        if (!settingsStore.settingsFlow.value.displaySetting.enableNotificationOnMessageGeneration) return
        if (doneNotificationDedupe.shouldSuppress(event.conversationId, contentPreview)) {
            return
        }
        doneNotificationDedupe.record(event.conversationId, contentPreview)
        sendGenerationDoneNotification(
            event.conversationId,
            resolveSenderName(event.senderName),
            contentPreview,
            event.senderAvatar
        )
    }

    private fun sendGenerationDoneNotification(
        conversationId: Uuid,
        senderName: String,
        contentPreview: String,
        senderAvatar: Avatar?
    ) {
        context.sendNotification(
            channelId = CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID,
            // 每个会话一条，避免不同会话互相顶掉或重复堆积
            notificationId = conversationId.hashCode()
        ) {
            title = senderName
            content = contentPreview
            largeIcon = NotificationAvatar.render(context, senderAvatar)
            autoCancel = true
            useDefaults = true
            category = NotificationCompat.CATEGORY_MESSAGE
            contentIntent = getPendingIntent(context, conversationId)
        }
    }

    private fun sendLiveUpdateNotification(
        conversationId: Uuid,
        lastMessage: UIMessage,
        senderName: String,
        senderAvatar: Avatar?
    ) {
        // 确定当前状态
        val (chipText, statusText, contentText) = determineNotificationContent(lastMessage)

        context.sendNotification(
            channelId = CHAT_LIVE_UPDATE_NOTIFICATION_CHANNEL_ID,
            // 更新前台服务正在使用的同一条通知，避免重复显示生成进度。
            notificationId = ChatGenerationForegroundService.NOTIFICATION_ID
        ) {
            title = senderName
            content = contentText.ifBlank { statusText }
            subText = statusText.takeIf { it.isNotBlank() }
            largeIcon = NotificationAvatar.render(context, senderAvatar)
            ongoing = true
            onlyAlertOnce = true
            category = NotificationCompat.CATEGORY_PROGRESS
            useBigTextStyle = true
            contentIntent = getPendingIntent(context, conversationId)
            requestPromotedOngoing = true
            shortCriticalText = chipText
        }
    }

    private fun determineNotificationContent(message: UIMessage): Triple<String, String, String> =
        when (val phase = message.generationPhase()) {
            is GenerationPhase.RunningTool -> Triple(
                context.getString(R.string.notification_live_update_chip_tool),
                context.getString(R.string.notification_live_update_tool, phase.toolName),
                phase.input.take(100)
            )

            is GenerationPhase.Thinking -> Triple(
                context.getString(R.string.notification_live_update_chip_thinking),
                context.getString(R.string.notification_live_update_thinking),
                phase.reasoning.takeLast(200)
            )

            is GenerationPhase.Writing -> Triple(
                context.getString(R.string.notification_live_update_chip_writing),
                context.getString(R.string.notification_live_update_writing),
                phase.text.takeLast(200)
            )

            GenerationPhase.Waiting -> Triple(
                context.getString(R.string.notification_live_update_chip_writing),
                context.getString(R.string.notification_live_update_title),
                ""
            )
        }

    /** Missing sender identity must not silently impersonate the first assistant. */
    private fun resolveSenderName(raw: String): String =
        raw.takeIf { it.isNotBlank() } ?: context.getString(R.string.app_name)

    private fun cancelLiveUpdateNotification(conversationId: Uuid) {
        liveUpdateThrottle.forget(conversationId)
        // 前台服务持有通知时系统会保留它；启动失败时则清理普通 ongoing 通知。
        context.cancelNotification(ChatGenerationForegroundService.NOTIFICATION_ID)
    }

    private fun getPendingIntent(context: Context, conversationId: Uuid): PendingIntent {
        return PendingIntent.getActivity(
            context,
            conversationId.hashCode(),
            conversationIntent(context, conversationId.toString()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
