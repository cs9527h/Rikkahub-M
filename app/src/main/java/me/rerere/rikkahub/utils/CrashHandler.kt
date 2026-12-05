package me.rerere.rikkahub.utils

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit

private const val TAG = "CrashHandler"
private const val PREFS_NAME = "crash_handler"
private const val KEY_CRASHED = "crashed"
private const val KEY_STACKTRACE = "stacktrace"
// 崩溃时刻距进程启动的毫秒数：用来区分「启动阶段崩溃」与「使用过程中崩溃」。
private const val KEY_CRASH_UPTIME = "crash_uptime_ms"
private const val MAX_STACKTRACE_LENGTH = 8000

object CrashHandler {
    fun install(context: Context) {
        val appContext = context.applicationContext
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            Log.e(TAG, "Uncaught exception on thread ${thread.name}", throwable)
            // #638：崩溃后进程马上结束，在内存聚合器里 +1 永远等不到上报。
            // 这里只把固定分类码写进 commit 的 prefs，下次启动由 Diagnostics 补报
            // crash_count 与错误码，然后清空；堆栈仍只落在本机 SafeMode。
            runCatching {
                Diagnostics.recordPendingCrash(appContext, pendingCrashCode(throwable))
            }
            markCrashed(appContext, thread, throwable)
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }

    fun hasCrashed(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CRASHED, false)
    }

    fun getStackTrace(context: Context): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_STACKTRACE, null)
    }

    /** 崩溃时进程已运行的毫秒数；旧版本留下的记录没有这个值，返回 null。 */
    fun getCrashUptimeMillis(context: Context): Long? {
        val value = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_CRASH_UPTIME, -1L)
        return value.takeIf { it >= 0L }
    }

    fun clearCrashed(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { remove(KEY_CRASHED).remove(KEY_STACKTRACE).remove(KEY_CRASH_UPTIME) }
    }

    private fun markCrashed(context: Context, thread: Thread, throwable: Throwable) {
        val stackTrace = buildString {
            appendLine("Thread: ${thread.name}")
            appendLine(throwable.stackTraceToString())
        }.take(MAX_STACKTRACE_LENGTH)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit(commit = true) {
                putBoolean(KEY_CRASHED, true)
                putString(KEY_STACKTRACE, stackTrace)
                putLong(KEY_CRASH_UPTIME, SystemClock.elapsedRealtime())
            } // commit() 同步写入，确保崩溃前写完
    }
}
