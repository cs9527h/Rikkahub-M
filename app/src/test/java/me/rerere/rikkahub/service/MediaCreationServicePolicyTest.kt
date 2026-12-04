package me.rerere.rikkahub.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.rerere.mediagen.model.MediaGenerationOutput
import me.rerere.mediagen.model.MediaGenerationStatus
import me.rerere.mediagen.provider.providers.MediaGenerationApiException
import me.rerere.rikkahub.data.model.MediaCreationStatus
import me.rerere.rikkahub.data.model.MediaFailureKind
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

/**
 * RM-059 轮询进度、取消链路、落盘失败分类与扩展名归整的纯决策接缝测试。
 *
 * 完整生成链路（提交 → 轮询写库 → UI 观察 → 下载 → 入库）依赖 Room 与 Application Context，
 * 属于仪器化/真机验收范围；这里锁定服务层里可在 JVM 单测覆盖的决策与取消契约。
 */
class MediaCreationServicePolicyTest {

    @Test
    fun `pollDelay grows with failures and caps at the max interval`() {
        assertEquals(5.seconds, MediaCreationService.pollDelay(0))
        assertEquals(10.seconds, MediaCreationService.pollDelay(1))
        assertEquals(20.seconds, MediaCreationService.pollDelay(2))
        assertEquals(40.seconds, MediaCreationService.pollDelay(3))
        assertEquals(60.seconds, MediaCreationService.pollDelay(4))
        // 退避最多翻到 60 秒，继续失败不再放大
        assertEquals(60.seconds, MediaCreationService.pollDelay(10))
    }

    @Test
    fun `server status maps to creation status and keeps queued on unknown`() {
        assertEquals(
            MediaCreationStatus.QUEUED,
            MediaGenerationStatus.QUEUED.toCreationStatus(MediaCreationStatus.RUNNING),
        )
        assertEquals(
            MediaCreationStatus.RUNNING,
            MediaGenerationStatus.RUNNING.toCreationStatus(MediaCreationStatus.QUEUED),
        )
        // 终态 / 认不出的状态：当前是 QUEUED 保持 QUEUED，其余按 RUNNING 显示
        assertEquals(
            MediaCreationStatus.QUEUED,
            MediaGenerationStatus.FAILED.toCreationStatus(MediaCreationStatus.QUEUED),
        )
        assertEquals(
            MediaCreationStatus.RUNNING,
            MediaGenerationStatus.FAILED.toCreationStatus(MediaCreationStatus.RUNNING),
        )
        assertEquals(
            MediaCreationStatus.RUNNING,
            MediaGenerationStatus.UNKNOWN.toCreationStatus(MediaCreationStatus.DOWNLOADING),
        )
    }

    private fun api(statusCode: Int) =
        MediaGenerationApiException("fixture", statusCode, null, "message")

    @Test
    fun `4xx except timeout and rate limit are not retryable`() {
        listOf(400, 401, 403, 404, 409, 422).forEach { code ->
            assertFalse("$code should be permanent", api(code).isRetryable())
        }
        assertTrue(api(408).isRetryable())
        assertTrue(api(429).isRetryable())
    }

    @Test
    fun `5xx and non api errors are retryable`() {
        assertTrue(api(500).isRetryable())
        assertTrue(api(503).isRetryable())
        assertTrue(IOException("connection reset").isRetryable())
        assertTrue(RuntimeException("boom").isRetryable())
    }

    @Test
    fun `save failure splits empty result from local write failure`() {
        assertEquals(
            MediaFailureKind.EMPTY_RESULT,
            MediaFailurePolicy.classifySaveFailure(
                error = IllegalStateException("The API returned no results"),
                emptyMessage = "The API returned no results",
                message = "The API returned no results",
            ),
        )
        assertEquals(
            MediaFailureKind.SAVE_FAILED,
            MediaFailurePolicy.classifySaveFailure(
                error = IllegalStateException("Cannot publish result"),
                emptyMessage = "The API returned no results",
                message = "Cannot publish result",
            ),
        )
    }

    @Test
    fun `save failure tells disk full permission and io apart including wrapped causes`() {
        val empty = "The API returned no results"
        // Android 会把 errno 包进 IOException，再把 IOException 包进业务异常，只看最外层分不出来
        val diskFull = IOException("write failed", IOException("write failed: ENOSPC (No space left on device)"))
        assertEquals(
            MediaFailureKind.STORAGE_FULL,
            MediaFailurePolicy.classifySaveFailure(diskFull, "Cannot publish result", empty),
        )
        assertEquals(
            MediaFailureKind.STORAGE_FULL,
            MediaFailurePolicy.classifySaveFailure(IOException("No space left on device"), "save failed", empty),
        )
        val denied = IllegalStateException("rename failed", SecurityException("Permission denied"))
        assertEquals(
            MediaFailureKind.PERMISSION_DENIED,
            MediaFailurePolicy.classifySaveFailure(denied, "save failed", empty),
        )
        assertEquals(
            MediaFailureKind.IO_ERROR,
            MediaFailurePolicy.classifySaveFailure(IOException("broken pipe"), "save failed", empty),
        )
        assertEquals(
            MediaFailureKind.SAVE_FAILED,
            MediaFailurePolicy.classifySaveFailure(IllegalStateException("rename failed"), "save failed", empty),
        )
        // 空结果优先于任何本地原因，不能被当成写失败
        assertEquals(
            MediaFailureKind.EMPTY_RESULT,
            MediaFailurePolicy.classifySaveFailure(IOException("No space left on device"), empty, empty),
        )
    }

    @Test
    fun `file extension comes from mime type then url fallback`() {
        assertEquals("png", MediaGenerationOutput(mimeType = "image/png").fileExtension())
        assertEquals("jpg", MediaGenerationOutput(mimeType = "image/jpeg").fileExtension())
        assertEquals("webp", MediaGenerationOutput(mimeType = "image/webp").fileExtension())
        assertEquals("mp4", MediaGenerationOutput(mimeType = "video/mp4").fileExtension())
        assertEquals("webm", MediaGenerationOutput(mimeType = "video/webm").fileExtension())
        // 未知 MIME：视频兜底 mp4，图片兜底 png
        assertEquals("mp4", MediaGenerationOutput(mimeType = "video/x-mpeg").fileExtension())
        assertEquals("png", MediaGenerationOutput(mimeType = "image/heic").fileExtension())
        // 兜底看 URL 扩展名
        assertEquals(
            "mov",
            MediaGenerationOutput(
                mimeType = "application/octet-stream",
                url = "https://cdn.example.com/a.mov?sig=2",
            ).fileExtension(),
        )
    }

    @Test
    fun `urlExtension strips query and validates charset and length`() {
        assertEquals("png", "https://cdn.example.com/a/b.png?sig=xyz".urlExtension())
        assertEquals("mov", "https://x/a.MOV".urlExtension())
        assertNull("https://x/a".urlExtension())
        assertNull("https://x/a.bigext".urlExtension())
        assertNull("https://x/a.p".urlExtension())
        assertNull("https://x/a.p_1".urlExtension())
    }

    @Test
    fun `cancelling the coroutine cancels the okhttp call without returning a result`(): Unit = runBlocking {
        val client = OkHttpClient.Builder().build()
        val call = client.newCall(Request.Builder().url("https://example.com/a.png").build())
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var completed = false
        val job = launch(Dispatchers.Default) {
            call.cancelOnCancellation {
                entered.complete(Unit)
                release.await()
                completed = true
            }
        }
        entered.await()
        job.cancelAndJoin()
        assertTrue(call.isCanceled())
        assertFalse(completed)
        release.complete(Unit)
        client.dispatcher.executorService.shutdownNow()
        client.connectionPool.evictAll()
    }
}
