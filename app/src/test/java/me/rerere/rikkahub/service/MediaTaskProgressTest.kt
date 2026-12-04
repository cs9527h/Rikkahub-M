package me.rerere.rikkahub.service

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.mediagen.model.MediaGenerationStatus
import me.rerere.mediagen.model.MediaGenerationTask
import me.rerere.rikkahub.data.model.MediaCreationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/** RM-059：进度只有拿到可靠来源才算（厂商任务字段 / 下载字节），拿不到就不编数字。 */
class MediaTaskProgressTest {

    @Test
    fun providerFractionAndPercentageBothNormalizeToPercent() {
        assertEquals(42, progressPercentFromMetadata(json("progress", JsonPrimitive(0.42))))
        assertEquals(38, progressPercentFromMetadata(json("progress", JsonPrimitive(37.6))))
        assertEquals(100, progressPercentFromMetadata(json("progress", JsonPrimitive(120))))
        assertEquals(0, progressPercentFromMetadata(json("progress", JsonPrimitive(-3))))
        assertEquals(55, progressPercentFromMetadata(json("percentage", JsonPrimitive(55))))
        assertEquals(70, progressPercentFromMetadata(json("progress_percent", JsonPrimitive(70))))
    }

    @Test
    fun progressIsAlsoFoundOneLevelDeepAndMissingMetadataStaysUnknown() {
        val nested = JsonObject(mapOf("data" to json("progress", JsonPrimitive(0.5))))
        assertEquals(50, progressPercentFromMetadata(nested))
        assertNull(progressPercentFromMetadata(JsonObject(emptyMap())))
        // 认不出的值不能当成 0% 显示
        assertNull(progressPercentFromMetadata(json("progress", JsonPrimitive("unknown"))))
    }

    @Test
    fun taskExposesItsOwnProgress() {
        val task = MediaGenerationTask(
            id = "task-1",
            provider = "fixture",
            status = MediaGenerationStatus.RUNNING,
            metadata = json("progress", JsonPrimitive(0.25)),
        )
        assertEquals(25, task.progressPercent())
        assertNull(task.copy(metadata = JsonObject(emptyMap())).progressPercent())
    }

    @Test
    fun downloadProgressCoversTheWholeBatchAndNeverClaimsSuccess() {
        // 3 个产出，第 0 个下到一半：整批约 17%
        assertEquals(17, downloadPercent(index = 0, count = 3, fraction = 0.5))
        assertEquals(0, downloadPercent(index = 0, count = 3, fraction = 0.0))
        assertEquals(33, downloadPercent(index = 1, count = 3, fraction = 0.0))
        // 下载完成也不显示 100%：100% 只属于记录已经成功
        assertEquals(99, downloadPercent(index = 2, count = 3, fraction = 1.0))
        // 越界与空批次不能抛异常
        assertEquals(0, downloadPercent(index = 5, count = 3, fraction = 1.0))
        assertEquals(0, downloadPercent(index = 0, count = 0, fraction = 1.0))
        assertEquals(0, downloadPercent(index = 0, count = 1, fraction = -1.0))
    }

    @Test
    fun trackerPublishesAndClearsOnlyTheTouchedRecord() {
        val tracker = MediaTaskProgressTracker()
        val first = Uuid.random()
        val second = Uuid.random()
        tracker.report(first, MediaTaskProgress(MediaCreationStatus.RUNNING, percent = 40))
        tracker.report(second, MediaTaskProgress(MediaCreationStatus.DOWNLOADING, percent = 80, detail = "2/2"))

        assertEquals(40, tracker.progress.value.getValue(first).percent)
        assertEquals("2/2", tracker.progress.value.getValue(second).detail)

        tracker.clear(first)
        assertNull(tracker.progress.value[first])
        assertTrue(tracker.progress.value.containsKey(second))

        tracker.clearAll()
        assertTrue(tracker.progress.value.isEmpty())
    }

    @Test
    fun percentOutsideZeroToOneHundredIsRejectedAtTheModel() {
        val failure = runCatching { MediaTaskProgress(MediaCreationStatus.RUNNING, percent = 101) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    private fun json(key: String, value: JsonPrimitive) = JsonObject(mapOf(key to value))
}
