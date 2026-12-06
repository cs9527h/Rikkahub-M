package me.rerere.rikkahub.data.dailyquote

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import me.rerere.common.util.formatExceptionForLog
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.service.ChatService
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * 每日一句的后台刷新：只负责在下一个时段边界（12:00 / 00:00）触发一次，
 * 做完后立刻预约再下一个边界。
 *
 * 不用 PeriodicWork：周期任务的最小粒度是 15 分钟，且会被系统按 Doze 批处理，
 * 12 小时的周期会越漂越远；一次性任务 + 自续约能把目标时刻固定住。
 * 系统仍可能延迟执行，所以前台恢复时还有一次补偿检查，不承诺进程被杀后精确准点。
 */
class DailyQuoteWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params), KoinComponent {
    private val settingsStore: SettingsStore by inject()
    private val chatService: ChatService by inject()

    override suspend fun doWork(): Result {
        val enabled = settingsStore.awaitLoaded().dailyQuoteEnabled
        if (enabled) {
            try {
                chatService.refreshDailyQuote(force = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                // 失败已由服务层落成脱敏错误码；这里不重试，避免离线时反复请求。
                Log.w(TAG, formatExceptionForLog("daily.quote.worker", error))
            }
        }
        // 无论成功失败都续约下一个边界；关掉开关时不再续约。
        if (settingsStore.awaitLoaded().dailyQuoteEnabled) {
            schedule(applicationContext)
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "DailyQuoteWorker"
        private const val UNIQUE_WORK = "rikkahub_mate_daily_quote"

        fun schedule(context: Context) {
            val delay = DailyQuoteSlots.millisUntilNextSlot(Instant.now())
            val work = OneTimeWorkRequestBuilder<DailyQuoteWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_WORK,
                ExistingWorkPolicy.REPLACE,
                work,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK)
        }
    }
}
