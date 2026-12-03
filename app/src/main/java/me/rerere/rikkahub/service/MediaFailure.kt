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
