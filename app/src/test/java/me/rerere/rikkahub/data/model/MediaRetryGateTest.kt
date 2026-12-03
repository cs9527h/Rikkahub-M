package me.rerere.rikkahub.data.model

import me.rerere.mediagen.model.MediaKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.uuid.Uuid

/**
 * 失败分类对「重试」入口的约束：不可重试的失败不再提供重试，旧记录与非失败状态不受影响。
 */
class MediaRetryGateTest {
    private fun record(
        status: MediaCreationStatus,
        failureKind: MediaFailureKind? = null,
        taskId: String? = null,
    ) = MediaCreationRecord(
        sessionId = Uuid.random(),
        providerId = Uuid.random(),
        providerName = "fixture",
        modelId = "model",
        kind = MediaKind.IMAGE,
        prompt = "prompt",
        status = status,
        taskId = taskId,
        error = if (status == MediaCreationStatus.FAILED) "failed" else null,
        failureKind = failureKind,
        createAt = Instant.EPOCH,
        updateAt = Instant.EPOCH,
    )

    @Test
    fun retryableFailuresKeepTheRetryEntry() {
        listOf(
            MediaFailureKind.TRANSIENT,
            MediaFailureKind.TIMEOUT,
            MediaFailureKind.RATE_LIMITED,
            MediaFailureKind.SERVER_ERROR,
            MediaFailureKind.EMPTY_RESULT,
            MediaFailureKind.SAVE_FAILED,
            MediaFailureKind.REMOTE_CANCELLED,
            MediaFailureKind.EXPIRED,
            MediaFailureKind.INTERRUPTED,
            MediaFailureKind.UNKNOWN,
        ).forEach { kind ->
            assertTrue("$kind should keep retry", record(MediaCreationStatus.FAILED, kind).canRetry)
        }
        // 旧记录（升级前落的库）没有分类，保持原有行为
        assertTrue(record(MediaCreationStatus.FAILED).canRetry)
        // 取消的记录如果还带着服务端任务 ID，重试就是接着查询
        assertTrue(record(MediaCreationStatus.CANCELLED, taskId = "task-1").canRetry)
    }

    @Test
    fun permanentFailuresHideTheRetryEntry() {
        listOf(
            MediaFailureKind.AUTHENTICATION,
            MediaFailureKind.INVALID_REQUEST,
            MediaFailureKind.QUOTA_EXCEEDED,
            MediaFailureKind.PROVIDER_MISSING,
        ).forEach { kind ->
            assertFalse("$kind should not keep retry", record(MediaCreationStatus.FAILED, kind).canRetry)
        }
    }

    @Test
    fun successfulAndRunningRecordsAreNotRetryTargets() {
        assertFalse(record(MediaCreationStatus.SUCCEEDED).canRetry)
        assertFalse(record(MediaCreationStatus.RUNNING, MediaFailureKind.TRANSIENT).canRetry)
        assertFalse(record(MediaCreationStatus.PREPARING).canRetry)
        assertFalse(record(MediaCreationStatus.DOWNLOADING).canRetry)
    }

    @Test
    fun failureKindIsIndependentOfTheDisplayedError() {
        val record = record(MediaCreationStatus.FAILED, MediaFailureKind.AUTHENTICATION)
        assertFalse(record.canRetry)
        // 分类与展示文案分开存：文案仍然是可以直接给用户看的原因
        assertTrue(record.error == "failed")
    }
}
