package me.rerere.rikkahub.service

import me.rerere.mediagen.model.MediaGenerationStatus
import me.rerere.mediagen.provider.providers.MediaGenerationApiException
import me.rerere.rikkahub.data.model.MediaFailureKind
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * 生成失败时带出分类的异常：分类决定界面还给不给出「重试」，
 * 消息保持原来的英文/本地化文案，直接显示给用户。
 */
class MediaFailureException(
    val kind: MediaFailureKind,
    override val message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** 一次失败的结论：分类、是否值得重试、给用户看的原因 */
data class MediaFailure(
    val kind: MediaFailureKind,
    val message: String,
) {
    val retryable: Boolean
        get() = kind.retryable
}

/**
 * 把异常 / 服务端终态映射成 [MediaFailureKind]。
 *
 * 纯函数，不碰 Android API 与网络，JVM 单测直接覆盖；调用方（MediaCreationService）负责把结论写进记录。
 */
object MediaFailurePolicy {
    /** 接口返回的状态码决定能不能重试：4xx 是接口明确拒绝，限流与超时除外 */
    fun classifyStatus(statusCode: Int): MediaFailureKind = when {
        statusCode == 401 || statusCode == 403 -> MediaFailureKind.AUTHENTICATION
        statusCode == 402 -> MediaFailureKind.QUOTA_EXCEEDED
        statusCode == 408 || statusCode == 504 -> MediaFailureKind.TIMEOUT
        statusCode == 425 || statusCode == 429 -> MediaFailureKind.RATE_LIMITED
        statusCode in 400..499 -> MediaFailureKind.INVALID_REQUEST
        statusCode in 500..599 -> MediaFailureKind.SERVER_ERROR
        else -> MediaFailureKind.UNKNOWN
    }

    /** 异常 → 失败分类；[message] 是给用户看的文案，原样保留 */
    fun fromThrowable(error: Throwable, message: String): MediaFailure {
        val kind = when (error) {
            is MediaFailureException -> error.kind
            is MediaGenerationApiException -> classifyStatus(error.statusCode)
            is SocketTimeoutException -> MediaFailureKind.TIMEOUT
            is IOException -> MediaFailureKind.TRANSIENT
            else -> MediaFailureKind.UNKNOWN
        }
        return MediaFailure(kind, message)
    }

    /**
     * 本地保存失败 → 分类。磁盘满、没有权限和其他 I/O 错误要分别告诉用户，因为处理方式不同；
     * [message] 与 [emptyMessage] 相等表示「结果是空的」，这是厂商问题不是本地问题。
     *
     * [error] 的因果链会逐层看 message：Android 的 `ENOSPC` 等 errno 会被包成 `IOException` 甚至
     * `IllegalStateException`，只看最外层类型分不出来。
     */
    fun classifySaveFailure(error: Throwable?, message: String, emptyMessage: String): MediaFailureKind {
        if (message == emptyMessage) return MediaFailureKind.EMPTY_RESULT
        var cause: Throwable? = error
        var depth = 0
        while (cause != null && depth < MAX_CAUSE_DEPTH) {
            when (cause.message?.lowercase().orEmpty().detectStorageFailure()) {
                StorageFailure.STORAGE_FULL -> return MediaFailureKind.STORAGE_FULL
                StorageFailure.PERMISSION -> return MediaFailureKind.PERMISSION_DENIED
                StorageFailure.NONE -> Unit
            }
            cause = cause.cause
            depth++
        }
        return if (error is IOException) MediaFailureKind.IO_ERROR else MediaFailureKind.SAVE_FAILED
    }

    /** 服务端任务的终态 → 失败分类 */
    fun fromTaskStatus(
        status: MediaGenerationStatus,
        error: MediaGenerationApiException? = null,
        message: String,
    ): MediaFailure {
        if (error != null) return fromThrowable(error, message)
        val kind = when (status) {
            MediaGenerationStatus.CANCELLED -> MediaFailureKind.REMOTE_CANCELLED
            MediaGenerationStatus.EXPIRED -> MediaFailureKind.EXPIRED
            MediaGenerationStatus.FAILED -> MediaFailureKind.UNKNOWN
            else -> MediaFailureKind.UNKNOWN
        }
        return MediaFailure(kind, message)
    }
}

private const val MAX_CAUSE_DEPTH = 8

private enum class StorageFailure { NONE, STORAGE_FULL, PERMISSION }

private val STORAGE_FULL_MARKERS = listOf(
    "no space left",
    "enospc",
    "disk full",
    "not enough space",
    "storage full",
)

private val PERMISSION_MARKERS = listOf(
    "permission denied",
    "eacces",
    "eperm",
    "operation not permitted",
    "read-only file system",
    "access denied",
)

private fun String.detectStorageFailure(): StorageFailure = when {
    STORAGE_FULL_MARKERS.any(::contains) -> StorageFailure.STORAGE_FULL
    PERMISSION_MARKERS.any(::contains) -> StorageFailure.PERMISSION
    else -> StorageFailure.NONE
}
