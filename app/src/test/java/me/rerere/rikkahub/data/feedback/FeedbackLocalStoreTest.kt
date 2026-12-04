package me.rerere.rikkahub.data.feedback

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 「我的反馈」本地索引的 JVM 单测（#695）。
 *
 * 用真实的 Preferences DataStore 落一个临时文件，不走 Android Context：
 * 这样凭证往返、去重、删除都是真读写，而不是 mock 出来的空壳。
 */
class FeedbackLocalStoreTest {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val directory: File = Files.createTempDirectory("feedback-store").toFile()

    private fun newStore(name: String = "feedback"): FeedbackLocalStore {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(directory, "$name.preferences_pb") },
        )
        return FeedbackLocalStore(dataStore)
    }

    private fun entry(
        publicId: String = "FB-7K3QF2",
        token: String = "qt_9f2c8b4e7a1d4c6f8b0e2a4c6d8e0f1a",
        submittedAt: String = "2026-01-02T03:04:05Z",
        retentionDays: Int = 180,
    ) = MyFeedbackEntry(
        publicId = publicId,
        queryToken = token,
        category = FeedbackCategory.BUG.wire,
        excerpt = "导出备份时进度条卡在 99%",
        submittedAt = submittedAt,
        retentionDays = retentionDays,
    )

    @After
    fun tearDown() {
        scope.cancel()
        directory.deleteRecursively()
    }

    @Test
    fun credentialRoundTripsThroughDisk() = runBlocking {
        val store = newStore()
        store.add(entry())

        val stored = store.current()
        assertEquals(1, stored.size)
        // 凭证是唯一凭据：必须原样回来，不能被截断或重新编码
        assertEquals("qt_9f2c8b4e7a1d4c6f8b0e2a4c6d8e0f1a", stored.single().queryToken)
        assertEquals("FB-7K3QF2", stored.single().publicId)
        assertEquals(FeedbackCategory.BUG.wire, stored.single().category)
        assertEquals(180, stored.single().retentionDays)
        assertEquals("2026-01-02T03:04:05Z", stored.single().submittedAt)
        assertTrue(stored.single().excerpt.isNotBlank())
    }

    @Test
    fun samePublicIdReplacesInsteadOfDuplicating() = runBlocking {
        val store = newStore()
        store.add(entry(token = "qt_first"))
        store.add(entry(token = "qt_second"))

        val stored = store.current()
        assertEquals(1, stored.size)
        assertEquals("qt_second", stored.single().queryToken)
    }

    @Test
    fun newestSubmissionComesFirst() = runBlocking {
        val store = newStore()
        store.add(entry(publicId = "FB-old", token = "qt_a", submittedAt = "2026-01-01T00:00:00Z"))
        store.add(entry(publicId = "FB-new", token = "qt_b", submittedAt = "2026-03-01T00:00:00Z"))

        val stored = store.current()
        assertEquals(listOf("FB-new", "FB-old"), stored.map { it.publicId })
    }

    @Test
    fun removeDropsOnlyTheRequestedTicket() = runBlocking {
        val store = newStore()
        store.add(entry(publicId = "FB-1", token = "qt_1"))
        store.add(entry(publicId = "FB-2", token = "qt_2"))

        store.remove("FB-1")

        assertEquals(listOf("FB-2"), store.current().map { it.publicId })
    }

    @Test
    fun corruptPayloadFallsBackToEmptyList() {
        // 盘上数据坏掉时「我的」变空可以接受，让整个页面崩掉不行
        assertTrue(FeedbackEntriesCodec.decode(null).isEmpty())
        assertTrue(FeedbackEntriesCodec.decode("").isEmpty())
        assertTrue(FeedbackEntriesCodec.decode("{not json").isEmpty())
        assertTrue(FeedbackEntriesCodec.decode("""{"unexpected":"shape"}""").isEmpty())
    }

    @Test
    fun codecRoundTripsAndKeepsCredentialExact() {
        val entries = listOf(entry(), entry(publicId = "FB-2", token = "qt_2", retentionDays = 30))
        val decoded = FeedbackEntriesCodec.decode(FeedbackEntriesCodec.encode(entries))

        assertEquals(entries, decoded)
        assertEquals(entries.map { it.queryToken }, decoded.map { it.queryToken })
    }
}
