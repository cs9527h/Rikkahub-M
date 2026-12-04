package me.rerere.rikkahub.data.ai.memory

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.repository.FakeMemoryDAO
import me.rerere.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-033 第二轮精度：密码/生物识别属性 + 点名格式与渠道 + 以「取值」判定属性。
 *
 * 上一轮（#558）挡住了价格、品牌、版权，但三类误召回仍在：
 * 「怎么修改登录密码」凭《最后修改时间》里的「修改」命中同步笔记，
 * 「怎么开启指纹解锁」命中遥测笔记，「支持导出 PDF 吗」「能同步到微信吗」只因为共享「导出 / 同步」。
 * 另外上一轮只认「价格 / 票价」这类词，正文写「5 元一次」时会把答得上的记忆误杀。
 */
class MemoryRecallTargetAndPasswordTest {
    private val stamp = 1_700_000_000_000L

    private fun note(id: String, title: String, body: String, description: String = title) = MemoryFile(
        path = "/topics/$id.md",
        content = "---\ntitle: $title\ndescription: $description\n---\n\n$body",
        updatedAt = stamp,
    )

    private fun rank(corpus: List<MemoryFile>, query: String): List<String> =
        MemoryRecallEngine.rank(corpus, MemoryRecallEngine.analyze(query), limit = 5).map { it.file.path }

    private val sync = note("sync", "多设备同步", "只同步设置和助手配置，不同步聊天记录；冲突时以最后修改时间为准。")
    private val telemetry = note("telemetry", "匿名统计", "只上报应用版本与活跃日期，开关在开发者选项里。")
    private val exportMarkdown = note("export", "会话导出", "导出为 Markdown 与 JSON，带时间戳和模型名。")
    private val exportPdf = note("export-pdf", "PDF 导出", "会话可以导出为 PDF，保留图片排版。")
    private val wechatSync = note("sync-wechat", "微信同步", "配置可以同步到微信小程序。")

    @Test
    fun passwordQuestionIsNotAnsweredByAnUnrelatedEditNote() {
        assertTrue("没有任何密码说明时，「修改登录密码」不应有结果", rank(listOf(sync), "怎么修改登录密码").isEmpty())
        val withPassword = note("account", "账号安全", "修改登录密码需要先验证旧密码，再设置新口令。")
        assertEquals(listOf("/topics/account.md"), rank(listOf(sync, withPassword), "怎么修改登录密码"))
    }

    @Test
    fun biometricQuestionNeedsAnUnlockInstruction() {
        assertTrue("遥测笔记里没有解锁说明", rank(listOf(telemetry), "怎么开启指纹解锁").isEmpty())
        val withUnlock = note("lock", "应用锁", "在设置里开启指纹解锁，也可以改用面容识别。")
        assertEquals(listOf("/topics/lock.md"), rank(listOf(telemetry, withUnlock), "怎么开启指纹解锁"))
        // 「证书指纹」是另一回事，不能因为两个字相同就把发布笔记当成解锁说明
        val release = note("release", "发布校验", "对比证书指纹与 SHA-256，确认签名一致。")
        assertTrue(rank(listOf(release), "证书指纹在哪比").isNotEmpty())
    }

    @Test
    fun namedExportFormatMustBeMentionedSomewhere() {
        assertTrue(
            "只讲 Markdown 的导出笔记不能回答「支持 PDF 吗」",
            rank(listOf(exportMarkdown, sync), "支持导出 PDF 吗").isEmpty(),
        )
        assertEquals(
            listOf("/topics/export-pdf.md"),
            rank(listOf(exportMarkdown, exportPdf), "支持导出 PDF 吗"),
        )
    }

    @Test
    fun namedSyncChannelMustBeMentionedSomewhere() {
        assertTrue("只讲设置同步的笔记不能回答「同步到微信」", rank(listOf(sync), "能同步到微信吗").isEmpty())
        assertEquals(listOf("/topics/sync-wechat.md"), rank(listOf(sync, wechatSync), "能同步到微信吗"))
    }

    @Test
    fun aPriceWrittenAsAnAmountCountsAsAnsweringThePriceQuestion() {
        // 标题不含「票价」，正文只写「5 元一次」：按取值判定才算答上，否则会被属性约束误杀
        val amountOnly = note("ferry-amount", "河渡载车", "带自行车坐渡船 5 元一次，前轮先上。")
        assertTrue(
            "正文有明确金额时不应被「缺少价格」丢掉",
            "/topics/ferry-amount.md" in rank(listOf(amountOnly), "渡船上的自行车票多少钱"),
        )
    }

    @Test
    fun targetGapIsReportedInRecallDiagnostics() = runBlocking {
        val scope = "target-gap"
        val dao = FakeMemoryDAO()
        dao.upsertFiles(listOf(exportMarkdown).map { MemoryFileEntity(scope, it.path, it.content, it.updatedAt) })
        val result = MemoryRepository(dao).searchRecallWithDiagnostics(scope, "支持导出 PDF 吗", limit = 5)
        assertTrue("没有 PDF 取值时不应有结果", result.files.isEmpty())
        assertEquals(1, result.filterReasons["缺少所问对象"])
        val decision = result.decisions.firstOrNull { it.path == "/topics/export.md" }
        assertNotNull(decision)
        assertEquals(RecallOutcome.FILTERED_UNANSWERABLE_TARGET, decision!!.outcome)
        assertTrue("拒绝理由要能给人看", decision.reason.contains("pdf"))
    }

    @Test
    fun weightUnitsMustNotBePrefixesOfStorageUnits() {
        for (body in listOf("The drive is 16 GB.", "U盘容量16gb。")) {
            assertFalse(body, MemoryQueryProperties.evidenced(note("storage", "Inventory", body), MemoryProperty.WEIGHT))
        }
        val weights = listOf(
            "It is 3kg.", "It is 3 kg.", "It is 500 G.", "It is 3 kilograms.", "It is 500 grams.",
            "记录为3kg重。", "记录为500克。",
        )
        for (body in weights) {
            assertTrue(body, MemoryQueryProperties.evidenced(note("weight", "Parcel", body), MemoryProperty.WEIGHT))
        }
    }

    @Test
    fun storageCapacityDoesNotEnterPagedRecallAsWeight() = runBlocking {
        val scope = "weight-unit-boundary"
        val storage = note("workshop-box-storage", "Workshop shipping box", "The workshop shipping box contains a 16 GB USB drive.")
        val weight = note("workshop-box-mass", "Workshop shipping box", "The workshop shipping box is 3 kg.")
        val query = "workshop shipping box weight"
        val dao = FakeMemoryDAO()
        val repository = MemoryRepository(dao)
        dao.upsertFiles(listOf(MemoryFileEntity(scope, storage.path, storage.content, storage.updatedAt)))

        val withoutWeight = repository.searchRecallWithDiagnostics(scope, query, limit = 5)
        assertTrue(withoutWeight.files.isEmpty())
        assertTrue(withoutWeight.decisions.any {
            it.path == storage.path && it.outcome == RecallOutcome.FILTERED_UNANSWERABLE_PROPERTY
        })

        dao.upsertFiles(listOf(MemoryFileEntity(scope, weight.path, weight.content, weight.updatedAt)))
        val withWeight = repository.searchRecallWithDiagnostics(scope, query, limit = 5)
        assertEquals(listOf(weight.path), withWeight.files.map { it.path })
    }

    @Test
    fun ordinaryExportQuestionStillReachesTheExportNote() {
        assertEquals(
            listOf("/topics/export.md"),
            rank(listOf(exportMarkdown), "会话怎么导出"),
        )
    }
}
