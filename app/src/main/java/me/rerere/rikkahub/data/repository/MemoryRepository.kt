package me.rerere.rikkahub.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.rerere.rikkahub.data.ai.memory.EmbeddingProvider
import me.rerere.rikkahub.data.ai.memory.LocalDeterministicEmbeddingProvider
import me.rerere.rikkahub.data.ai.memory.MemoryEmbeddingRuntime
import me.rerere.rikkahub.data.ai.memory.MemoryQueryProperties
import me.rerere.rikkahub.data.ai.memory.MemoryRecallEngine
import me.rerere.rikkahub.data.ai.memory.MemoryVector
import me.rerere.rikkahub.data.ai.memory.MemoryVectorIndex
import me.rerere.rikkahub.data.ai.memory.MemoryScopes
import me.rerere.rikkahub.data.ai.memory.MemoryVectorCache
import me.rerere.rikkahub.data.ai.memory.RecallCandidate
import me.rerere.rikkahub.data.ai.memory.RecallDecision
import me.rerere.rikkahub.data.ai.memory.RecallOutcome
import me.rerere.rikkahub.data.ai.memory.RecallWeights
import me.rerere.rikkahub.data.ai.memory.RecallResult
import me.rerere.rikkahub.data.ai.memory.containsRecallLexeme
import me.rerere.rikkahub.data.ai.memory.cosineSimilarity
import me.rerere.rikkahub.data.ai.memory.filteringReason
import me.rerere.rikkahub.data.ai.memory.headingText
import me.rerere.rikkahub.data.ai.memory.recallTerms
import me.rerere.rikkahub.data.db.dao.MemoryDAO
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.MemoryFile
import java.util.Locale

sealed interface MemoryWriteResult {
    /** [file] 为 null 表示文件已被删除 */
    data class Success(val file: MemoryFile?) : MemoryWriteResult

    /** 版本对不上；[current] 是最新内容，为 null 表示文件不存在 */
    data class Conflict(val current: MemoryFile?) : MemoryWriteResult

    data class Rejected(val reason: String) : MemoryWriteResult
}

/**
 * 记忆库：每个助手（或全局）一组 Markdown 文件。
 *
 * 写操作都带 ifVersion 做乐观锁：传 [NEW_FILE_VERSION] 表示新建，传版本号表示基于该版本修改，
 * 传 null 则不校验（用户在界面里直接编辑）。
 */
class MemoryRepository(
    private val memoryDAO: MemoryDAO,
    /**
     * RM-038：向量来源。默认启用本地确定性词面向量；它只补「关键词一条都没命中」的缺口，
     * 关键词已经命中时完全不参与，避免改变既有排序、也避免每轮都对整库做向量。
     * 传入 null 可以彻底关闭向量通道（离线极简模式）。
     */
    embeddingProvider: EmbeddingProvider? = LocalDeterministicEmbeddingProvider(),
) {
    companion object {
        const val GLOBAL_MEMORY_ID = "__global__"
        const val NEW_FILE_VERSION = "new"
        /** 与 MemoryRecallEngine.rank 的默认上限保持一致 */
        const val DEFAULT_RECALL_LIMIT = 10
        /** MemoryDAO.recallPage 的 LIMIT，用于判断是否还有下一页 */
        const val RECALL_PAGE_SIZE = 16
        private const val WEAK_KEEP = 2
        private const val FALLBACK_LIMIT = 4
        /** 关键词强命中达到这个数就不再走向量通道：常见问题保持在毫秒级。 */
        private const val VECTOR_TRIGGER_BELOW = 3
        /** 单次向量补召回最多扫描的记忆数；超过就直接回退关键词，宁可少召回也不卡聊天。 */
        private const val VECTOR_SCAN_LIMIT = 2_000
        private const val VECTOR_TOP = 4
        /** 兜底阈值：只在拿不到 provider 自己的准入阈值时使用。 */
        private const val DEFAULT_VECTOR_MIN_COSINE = 0.42f
        /** 向量候选分数上限 7，低于关键词最低门槛 8，永远排在明确命中之后。 */
        private const val VECTOR_SCORE_SCALE = 7f
    }

    private val embeddingRuntime: MemoryEmbeddingRuntime? =
        embeddingProvider?.let { MemoryEmbeddingRuntime(primary = it) }
    private val vectorCache = MemoryVectorCache(2_048)

    // 读取、校验版本、写入必须一起完成，否则两个写入方会互相覆盖
    private val writeLock = Mutex()

    fun getFilesFlow(assistantId: String): Flow<List<MemoryFile>> =
        memoryDAO.getFilesOfAssistantFlow(assistantId).map { entities -> entities.map { it.toMemoryFile() } }

    fun observeFile(scope: String, path: String): Flow<MemoryFile?> =
        memoryDAO.observeFile(scope, path).map { it?.toMemoryFile() }

    /** 最近删除的文件；只在界面里展示，不参与检索、提示词或整理。 */
    fun getDeletedFilesFlow(assistantId: String): Flow<List<MemoryFile>> =
        memoryDAO.getDeletedFilesOfAssistantFlow(assistantId).map { entities -> entities.map { it.toMemoryFile() } }

    suspend fun getFiles(assistantId: String): List<MemoryFile> =
        memoryDAO.getFilesOfAssistant(assistantId).map { it.toMemoryFile() }

    internal suspend fun listForChat(scope: String, prefix: String, limit: Int): List<MemoryFile> =
        memoryDAO.listByPrefix(scope, prefix, limit).map { it.toMemoryFile() }

    internal suspend fun findImportedFact(scope: String, key: String): MemoryFile? =
        memoryDAO.findImportedFact(scope, key)?.toMemoryFile()

    internal suspend fun exactTextCandidates(scope: String, fact: String): List<MemoryFile> =
        memoryDAO.exactTextCandidates(scope, fact).map { it.toMemoryFile() }

    /** 兼容旧调用：只要命中的文件。 */
    suspend fun searchForRecall(assistantId: String, query: String): List<MemoryFile> =
        searchRecallWithDiagnostics(assistantId, query).files

    /**
     * 多阶段召回 + 诊断：每轮聊天既要知道“命中了什么”，也要知道“为什么只命中这些”。
     *
     * 内存有界：分两趟扫描，第一趟只累计查询词的文档频率与少量高重要度兜底，第二趟边扫边维护
     * 有界候选堆。任何时刻驻留的候选数都是常数（limit + 弱命中 2 + 宽泛 4 + 决策样本 64），
     * 不会因为记忆库有 1 万份而把整库正文留在内存里。
     */
    /**
     * RM-038：向量来源。默认走内置离线确定性实现（不联网、不需要 Key），
     * 置空即完全回到纯关键词召回，行为与加向量之前逐字节一致。
     */
    var embeddingProvider: EmbeddingProvider? = LocalDeterministicEmbeddingProvider()

    internal suspend fun searchRecallWithDiagnostics(
        assistantId: String,
        query: String,
        limit: Int = DEFAULT_RECALL_LIMIT,
    ): RecallResult = withContext(Dispatchers.Default) {
        val recallQuery = MemoryRecallEngine.analyze(query)
        val maxResults = limit.coerceIn(0, DEFAULT_RECALL_LIMIT)
        if (recallQuery.terms.isEmpty() && recallQuery.phrases.isEmpty() && !recallQuery.broad) {
            return@withContext RecallResult(emptyList(), 0, 0, query, false, emptyMap())
        }
        if (maxResults == 0) {
            return@withContext RecallResult(emptyList(), 0, 0, query, recallQuery.broad, emptyMap())
        }

        val reasons = mutableMapOf<String, Int>()
        val decisions = ArrayDeque<RecallDecision>()
        fun countReason(reason: String) {
            reasons[reason] = (reasons[reason] ?: 0) + 1
        }
        fun record(decision: RecallDecision) {
            if (decisions.size < RecallResult.DECISION_LIMIT) decisions += decision
        }

        var considered = 0
        var filtered = 0
        var pagesRead = 0
        var scannedChars = 0
        var total = 0
        val documentFrequency = HashMap<String, Int>(recallQuery.allTerms.size * 2)
        val fallback = mutableListOf<MemoryFile>()

        // 第一趟：只统计文档频率，不保留正文；顺带留下最多 4 条「重要且较新」的兜底。
        var after = ""
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = memoryDAO.recallPage(assistantId, after)
            pagesRead++
            if (page.isEmpty()) break
            for (entity in page) {
                val file = entity.toMemoryFile()
                considered++
                total++
                scannedChars += file.content.length
                val reason = file.filteringReason(recallQuery)
                if (reason != null) {
                    countReason(reason)
                    filtered++
                    record(
                        RecallDecision(
                            path = file.path,
                            outcome = if (file.isDeleted) RecallOutcome.FILTERED_DELETED else RecallOutcome.FILTERED_OUTDATED,
                            reason = reason,
                        )
                    )
                    continue
                }
                val text = file.headingText + " " + file.recallBody.lowercase(Locale.ROOT)
                for (term in recallQuery.allTerms) {
                    if (text.containsRecallLexeme(term)) documentFrequency[term] = (documentFrequency[term] ?: 0) + 1
                }
                if (file.importance >= 2) offerBounded(fallback, file, FALLBACK_LIMIT) { a, b -> compareFallback(a, b) < 0 }
            }
            if (page.size < RECALL_PAGE_SIZE) break
            after = page.last().path
        }

        val weights = RecallWeights.ofCounts(total, documentFrequency)
        val strong = mutableListOf<RecallCandidate>()
        val weak = mutableListOf<RecallCandidate>()
        var peakCandidates = 0

        // 第二趟：重新分页打分，候选按分数保留有界数量。
        after = ""
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = memoryDAO.recallPage(assistantId, after)
            pagesRead++
            if (page.isEmpty()) break
            for (entity in page) {
                val file = entity.toMemoryFile()
                scannedChars += file.content.length
                if (file.isOutdated || file.isDeleted) continue
                val evaluation = MemoryRecallEngine.evaluate(file, recallQuery, weights)
                val candidate = evaluation.candidate
                if (candidate == null) {
                    val targetGap = MemoryRecallEngine.targetGapReason(file, recallQuery)
                    val missingProperties = MemoryQueryProperties.missing(file, recallQuery)
                    val reason = evaluation.rejection ?: "未过相关性门槛"
                    when {
                        // 点名要的格式/渠道根本没记，标题再像也不算答上
                        targetGap != null -> {
                            countReason("缺少所问对象")
                            filtered++
                            record(
                                RecallDecision(
                                    path = file.path,
                                    outcome = RecallOutcome.FILTERED_UNANSWERABLE_TARGET,
                                    reason = targetGap,
                                )
                            )
                        }
                        missingProperties.isNotEmpty() -> {
                            val label = missingProperties.joinToString("、") { it.label }
                            countReason("缺少属性：$label")
                            filtered++
                            record(
                                RecallDecision(
                                    path = file.path,
                                    outcome = RecallOutcome.FILTERED_UNANSWERABLE_PROPERTY,
                                    reason = "记忆没有提到$label，标题也未命中",
                                )
                            )
                        }
                        reason == "未过相关性门槛" -> {
                            countReason(reason)
                            filtered++
                            record(
                                RecallDecision(
                                    path = file.path,
                                    outcome = RecallOutcome.FILTERED_LOW_RELEVANCE,
                                    reason = reason,
                                )
                            )
                        }
                        else -> {
                            countReason(reason)
                            filtered++
                            record(
                                RecallDecision(
                                    path = file.path,
                                    outcome = RecallOutcome.FILTERED_ABSTAINED,
                                    reason = reason,
                                )
                            )
                        }
                    }
                    MemoryRecallEngine.scoreWeak(file, recallQuery, weights)?.let { weak += it }
                } else {
                    strong += candidate
                }
                if (strong.size > maxResults) retainBest(strong, maxResults, Comparator { a, b -> compareCandidates(a, b) })
                if (weak.size > WEAK_KEEP) retainBest(weak, WEAK_KEEP, Comparator { a, b -> compareCandidates(a, b) })
                peakCandidates = maxOf(peakCandidates, strong.size + weak.size + fallback.size)
            }
            if (page.size < RECALL_PAGE_SIZE) break
            after = page.last().path
        }

        // 一条都没命中时，用弱命中兜底（最多两条），而不是让模型完全看不到相关笔记
        if (strong.isEmpty() && weak.isNotEmpty()) {
            weak.sortedWith(Comparator { a, b -> compareCandidates(a, b) }).take(minOf(WEAK_KEEP, maxResults)).forEach { candidate ->
                strong += candidate.copy(stage = 5)
                countReason("弱命中兜底")
                record(
                    RecallDecision(
                        path = candidate.file.path,
                        outcome = RecallOutcome.WEAK_FALLBACK,
                        score = candidate.score,
                        stage = 5,
                        reason = candidate.reasons.joinToString("；"),
                    )
                )
            }
        }
        // RM-038：只有关键词明显不够（少于 3 条）时才走向量补召回。
        // 常见问题不付向量成本；向量服务超时/异常/熔断时直接跳过，聊天不受影响。
        var vectorUsed = false
        var vectorFallback = false
        var vectorFallbackReason: String? = null
        if (!recallQuery.broad && strong.size < VECTOR_TRIGGER_BELOW && embeddingRuntime != null && maxResults > 0) {
            val queryVector = embeddingRuntime.embed(recallQuery.raw)
            if (queryVector == null) {
                vectorFallback = true
                vectorFallbackReason = embeddingRuntime.fallbackReason() ?: "向量不可用"
            } else {
                val scanFiles = mutableListOf<MemoryFile>()
                var capped = false
                after = ""
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val page = memoryDAO.recallPage(assistantId, after)
                    pagesRead++
                    if (page.isEmpty()) break
                    for (entity in page) {
                        val file = entity.toMemoryFile()
                        if (file.isOutdated || file.isDeleted) continue
                        if (scanFiles.size >= VECTOR_SCAN_LIMIT) {
                            capped = true
                            break
                        }
                        scanFiles += file
                    }
                    if (capped || page.size < RECALL_PAGE_SIZE) break
                    after = page.last().path
                }
                if (capped) {
                    vectorFallback = true
                    vectorFallbackReason = "记忆库超过 $VECTOR_SCAN_LIMIT 条，向量补召回跳过"
                } else if (scanFiles.isNotEmpty()) {
                    val missingTexts = mutableListOf<String>()
                    val missingFiles = mutableListOf<MemoryFile>()
                    for (file in scanFiles) {
                        if (vectorCache.get(file) == null) {
                            missingFiles += file
                            missingTexts += file.recallContent
                        }
                    }
                    if (missingTexts.isNotEmpty()) {
                        val computed = embeddingRuntime.embedAll(missingTexts)
                        computed.forEachIndexed { index, vector ->
                            if (vector != null && vector.size == queryVector.size) {
                                vectorCache.put(missingFiles[index], vector)
                            }
                        }
                    }
                    val rankedVectors = scanFiles.mapNotNull { file ->
                        // 向量只负责「把候选捞出来」，精度判定仍走与关键词同一条闸门：
                        // 点名对象、属性、答案形状、主题词任何一条不过，就不能因为「语义相近」进结果。
                        if (MemoryRecallEngine.score(file, recallQuery) == null) return@mapNotNull null
                        val vector = vectorCache.get(file) ?: return@mapNotNull null
                        val cosine = cosineSimilarity(vector, queryVector) ?: return@mapNotNull null
                        // 准入阈值以 provider 为准：本地词面向量与真 embedding 的分值分布不同，
                        // 写死一个常量会让其中一条路径永远不触发（或永远放行）。
                        if (cosine < (embeddingProvider?.minCosine ?: DEFAULT_VECTOR_MIN_COSINE)) return@mapNotNull null
                        file to cosine
                    }.sortedByDescending { it.second }
                        .take(VECTOR_TOP)
                        .filter { pair -> strong.none { it.file.path == pair.first.path } }
                    for ((file, cosine) in rankedVectors) {
                        val candidate = RecallCandidate(
                            file = file,
                            score = (cosine * VECTOR_SCORE_SCALE).toInt(),
                            stage = 6,
                            reasons = listOf("向量补召回 ${(cosine * 100).toInt()}%"),
                        )
                        strong += candidate
                        vectorUsed = true
                        countReason("向量补召回")
                        record(
                            RecallDecision(
                                path = file.path,
                                outcome = RecallOutcome.WEAK_FALLBACK,
                                score = candidate.score,
                                stage = 6,
                                reason = "关键词不足，向量相似度 ${(cosine * 100).toInt()}%",
                            )
                        )
                    }
                }
                embeddingRuntime.fallbackReason()?.let { reason ->
                    vectorFallback = true
                    vectorFallbackReason = reason
                }
            }
        }

        // 宽泛问题（“你记得我以前问过什么吗”）命中太少时，用重要且较新的记忆兜底
        if (recallQuery.broad && strong.size < 4) {
            fallback.asSequence()
                .sortedWith(Comparator { a, b -> compareFallback(a, b) })
                .take(4 - strong.size)
                .forEach { file ->
                    if (strong.none { it.file.path == file.path }) {
                        val candidate = RecallCandidate(
                            file = file,
                            score = 6,
                            stage = 4,
                            reasons = listOf("宽泛问题：补充重要记忆"),
                        )
                        strong += candidate
                        countReason("宽泛兜底命中")
                        record(
                            RecallDecision(
                                path = file.path,
                                outcome = RecallOutcome.BROAD_FALLBACK,
                                score = candidate.score,
                                stage = 4,
                                reason = "宽泛问题补充",
                            )
                        )
                    }
                }
        }

        // RM-038：向量只做加法融合——关键词候选按余弦加分，兜底池里词面达标但关键词零命中的记忆补一条低分候选。
        // 不替换关键词两趟分页的选择结果，因此 maxResults、弱命中兜底、取消语义与去重规则都不变。
        val ranked = run {
            val provider = embeddingProvider
            val queryVector = provider?.embed(query) ?: FloatArray(0)
            if (provider == null || queryVector.isEmpty() || strong.isEmpty()) {
                strong.sortedWith(Comparator { a, b -> compareCandidates(a, b) })
            } else {
                val pool = strong.map { it.file } + fallback.filter { file -> strong.none { it.file.path == file.path } }
                val entries = pool.mapNotNull { file ->
                    provider.embed(file.recallContent)?.takeIf { it.size == queryVector.size }?.let { vector ->
                        file.path to MemoryVector(file.version, vector)
                    }
                }.toMap()
                if (entries.isEmpty()) {
                    strong.sortedWith(Comparator { a, b -> compareCandidates(a, b) })
                } else {
                    val similarities = MemoryVectorIndex(entries, provider.minCosine)
                        .similarities(pool, queryVector)
                    val boosted = strong.map { candidate ->
                        val similarity = similarities[candidate.file.path]
                        if (similarity == null) candidate
                        else candidate.copy(
                            score = candidate.score + (similarity * MemoryVectorIndex.KEYWORD_VECTOR_BOOST).toInt(),
                            reasons = candidate.reasons + MemoryVectorIndex.reasonOf(similarity),
                        )
                    }
                    val covered = boosted.map { it.file.path }.toHashSet()
                    val extra = similarities.filterKeys { it !in covered }.mapNotNull { (path, similarity) ->
                        val file = pool.firstOrNull { it.path == path } ?: return@mapNotNull null
                        countReason("向量补充命中")
                        RecallCandidate(
                            file = file,
                            score = (similarity * MemoryVectorIndex.VECTOR_ONLY_SCALE).toInt(),
                            stage = MemoryVectorIndex.VECTOR_STAGE,
                            reasons = listOf(MemoryVectorIndex.reasonOf(similarity)),
                        )
                    }
                    (boosted + extra).sortedWith(Comparator { a, b -> compareCandidates(a, b) })
                }
            }
        }

        val seenTitles = HashSet<String>()
        val picked = mutableListOf<RecallCandidate>()
        for (candidate in ranked) {
            val title = candidate.file.title.lowercase(Locale.ROOT)
            if (!seenTitles.add(title)) {
                countReason("标题重复")
                record(
                    RecallDecision(
                        path = candidate.file.path,
                        outcome = RecallOutcome.DEDUPED_BY_TITLE,
                        score = candidate.score,
                        stage = candidate.stage,
                        reason = "与更靠前的同名记忆重复",
                    )
                )
                continue
            }
            if (picked.size == maxResults) break
            picked += candidate
            record(
                RecallDecision(
                    path = candidate.file.path,
                    outcome = RecallOutcome.RETURNED,
                    score = candidate.score,
                    stage = candidate.stage,
                    reason = candidate.reasons.joinToString("；"),
                )
            )
        }

        RecallResult(
            files = picked.map { it.file },
            considered = considered,
            filtered = filtered,
            query = query,
            broad = recallQuery.broad,
            filterReasons = reasons,
            decisions = decisions.toList(),
            pagesRead = pagesRead,
            scannedChars = scannedChars,
            peakCandidates = peakCandidates,
            vectorFallback = vectorFallback,
            vectorFallbackReason = vectorFallbackReason,
            vectorUsed = vectorUsed,
        )
    }

    private fun compareCandidates(a: RecallCandidate, b: RecallCandidate): Int =
        compareValuesBy(
            a, b,
            { -it.score },
            { -(it.file.importance * 3 + MemoryRecallEngine.recencyBonus(it.file.updatedAt)) },
            { it.file.path },
        )

    private fun compareFallback(a: MemoryFile, b: MemoryFile): Int =
        compareValuesBy(a, b, { -it.importance }, { -it.updatedAt }, { it.path })

    /** 只保留前 [cap] 个：先追加再淘汰，避免每次插入都排序。 */
    private fun <T> retainBest(list: MutableList<T>, cap: Int, comparator: Comparator<T>) {
        if (list.size <= cap) return
        val worst = list.maxWithOrNull(comparator) ?: return
        list.remove(worst)
    }

    private fun <T> offerBounded(list: MutableList<T>, item: T, cap: Int, isWorse: (T, T) -> Boolean) {
        list += item
        if (list.size > cap) {
            val worst = list.reduce { acc, next -> if (isWorse(acc, next)) acc else next }
            list.remove(worst)
        }
    }

    suspend fun getFile(assistantId: String, path: String): MemoryFile? {
        val normalized = MemoryFile.normalizePath(path) ?: return null
        return memoryDAO.getFile(assistantId, normalized)?.toMemoryFile()
    }

    /** 新建或整体覆盖 */
    suspend fun writeFile(
        assistantId: String,
        path: String,
        content: String,
        ifVersion: String? = null,
        requireActive: Boolean = false,
    ): MemoryWriteResult = update(assistantId, path, ifVersion, allowCreate = true, requireActive = requireActive) {
        Edit.Content(content)
    }

    /** 把唯一匹配的 [oldStr] 换成 [newStr]，[newStr] 为空即删除 */
    suspend fun replaceInFile(
        assistantId: String,
        path: String,
        oldStr: String,
        newStr: String,
        ifVersion: String?,
        requireActive: Boolean = false,
    ): MemoryWriteResult = update(assistantId, path, ifVersion, requireActive = requireActive) { current ->
        if (oldStr.isEmpty()) return@update Edit.Reject("old_str must not be empty.")
        val index = current.indexOf(oldStr)
        when {
            index < 0 -> Edit.Reject("old_str was not found in $path.")
            current.indexOf(oldStr, index + 1) >= 0 ->
                Edit.Reject(
                    "old_str matches more than one place in $path; include more surrounding text to make it unique."
                )

            else -> Edit.Content(current.replaceAt(index, oldStr.length, newStr))
        }
    }

    /** 在文件末尾追加一行 */
    suspend fun appendToFile(
        assistantId: String,
        path: String,
        line: String,
        ifVersion: String?,
        requireActive: Boolean = false,
    ): MemoryWriteResult = update(assistantId, path, ifVersion, requireActive = requireActive) { current ->
        val separator = if (current.isEmpty() || current.endsWith("\n")) "" else "\n"
        Edit.Content(current + separator + line.trimEnd('\n', '\r') + "\n")
    }

    /** 移入“最近删除”，检索立刻看不到；用户可在记忆页恢复或永久删除。 */
    suspend fun deleteFile(
        assistantId: String,
        path: String,
        ifVersion: String? = null,
        requireActive: Boolean = false,
    ): MemoryWriteResult = writeLock.withLock {
        val normalized = MemoryFile.normalizePath(path) ?: return invalidPath(path)
        val current = memoryDAO.getFile(assistantId, normalized)?.toMemoryFile()
        if (requireActive && current?.isOutdated == true) return rejectOutdatedToolChange()
        if (current == null || (ifVersion != null && ifVersion != current.version)) {
            return MemoryWriteResult.Conflict(current)
        }
        memoryDAO.markDeleted(assistantId, normalized, System.currentTimeMillis())
        MemoryWriteResult.Success(null)
    }

    /** 永久删除；只允许删除已经在“最近删除”里的文件，避免误删正在使用的记忆。 */
    suspend fun purgeFile(assistantId: String, path: String): Boolean = writeLock.withLock {
        val normalized = MemoryFile.normalizePath(path) ?: return@withLock false
        val current = memoryDAO.getFileIncludingDeleted(assistantId, normalized)
        if (current == null || current.deletedAt == 0L) return@withLock false
        memoryDAO.deleteFile(assistantId, normalized)
        true
    }

    suspend fun restoreFile(assistantId: String, path: String): MemoryWriteResult = writeLock.withLock {
        val normalized = MemoryFile.normalizePath(path) ?: return invalidPath(path)
        val current = memoryDAO.getFileIncludingDeleted(assistantId, normalized)?.toMemoryFile()
            ?: return MemoryWriteResult.Conflict(null)
        if (current.deletedAt == 0L) return MemoryWriteResult.Success(current)
        // 只恢复删除标记；不裁剪旧正文，也不改变原更新时间。
        memoryDAO.markRestored(assistantId, normalized)
        MemoryWriteResult.Success(current.copy(deletedAt = 0))
    }

    /** 撤销批量操作时需要连“最近删除”里的旧内容一起看。 */
    suspend fun getFileIncludingDeleted(assistantId: String, path: String): MemoryFile? {
        val normalized = MemoryFile.normalizePath(path) ?: return null
        return memoryDAO.getFileIncludingDeleted(assistantId, normalized)?.toMemoryFile()
    }

    /** 原样写回一份历史内容（撤销用），不经过用户编辑校验。 */
    suspend fun restoreSnapshot(assistantId: String, path: String, content: String, updatedAt: Long): Boolean {
        val normalized = MemoryFile.normalizePath(path) ?: return false
        if (content.toByteArray().size > MemoryFile.MAX_BYTES) return false
        return writeLock.withLock {
            memoryDAO.upsertFile(
                MemoryFileEntity(
                    assistantId = assistantId,
                    path = normalized,
                    content = content,
                    updatedAt = updatedAt,
                    deletedAt = 0,
                )
            )
            true
        }
    }

    /** 撤销“新建”时删除文件，但如果用户已经改过内容就保持不动。 */
    suspend fun purgeIfContentMatches(assistantId: String, path: String, content: String): Boolean = writeLock.withLock {
        val normalized = MemoryFile.normalizePath(path) ?: return@withLock false
        val current = memoryDAO.getFileIncludingDeleted(assistantId, normalized) ?: return@withLock true
        if (current.content != content) return@withLock false
        memoryDAO.deleteFile(assistantId, normalized)
        true
    }

    suspend fun purgeDeletedFiles(assistantId: String) {
        memoryDAO.purgeDeletedFilesOfAssistant(assistantId)
    }

    suspend fun deleteFilesOfAssistant(assistantId: String) {
        memoryDAO.deleteFilesOfAssistant(assistantId)
    }

    suspend fun copyFiles(fromAssistantId: String, toAssistantId: String) {
        val files = memoryDAO.getFilesOfAssistant(fromAssistantId)
        if (files.isEmpty()) return
        memoryDAO.upsertFiles(files.map { it.copy(assistantId = toAssistantId) })
    }

    private sealed interface Edit {
        data class Content(val content: String) : Edit
        data class Reject(val reason: String) : Edit
    }

    private suspend fun update(
        assistantId: String,
        path: String,
        ifVersion: String?,
        allowCreate: Boolean = false,
        requireActive: Boolean = false,
        edit: (current: String) -> Edit,
    ): MemoryWriteResult = writeLock.withLock {
        val normalized = MemoryFile.normalizePath(path) ?: return invalidPath(path)
        val existing = memoryDAO.getFileIncludingDeleted(assistantId, normalized)
        if (existing != null && existing.deletedAt != 0L) {
            return MemoryWriteResult.Rejected("该路径的记忆仍在最近删除中，请先恢复或永久删除；未覆盖原内容。")
        }
        val current = existing?.toMemoryFile()
        // Model tools cannot read an outdated note. Check before returning a version
        // conflict (which includes the current note) and in the same lock as the write.
        if (requireActive && current?.isOutdated == true) return rejectOutdatedToolChange()
        val versionMatches = when (ifVersion) {
            null -> current != null || allowCreate
            NEW_FILE_VERSION -> current == null && allowCreate
            else -> current?.version == ifVersion
        }
        if (!versionMatches) return MemoryWriteResult.Conflict(current)

        val content = when (val result = edit(current?.content.orEmpty())) {
            is Edit.Reject -> return MemoryWriteResult.Rejected(result.reason)
            is Edit.Content -> result.content
        }
        // 只拦会让文件变大的超限写入：迁移来的旧记忆可能本来就超限，得允许一点点删小
        val size = content.toByteArray().size
        if (size > MemoryFile.MAX_BYTES && size > current?.content?.toByteArray()?.size ?: 0) {
            return MemoryWriteResult.Rejected(
                "$normalized would exceed the ${MemoryFile.MAX_BYTES / 1024}KB limit. " +
                    "Merge duplicates and drop outdated details instead of adding more."
            )
        }
        val entity = MemoryFileEntity(
            assistantId = assistantId,
            path = normalized,
            content = content,
            updatedAt = System.currentTimeMillis(),
        )
        memoryDAO.upsertFile(entity)
        MemoryWriteResult.Success(entity.toMemoryFile())
    }

    private fun rejectOutdatedToolChange() = MemoryWriteResult.Rejected(
        "This path is unavailable to memory tools. Review the file in the Memory page; no changes were made."
    )

    private fun invalidPath(path: String) = MemoryWriteResult.Rejected(
        "Invalid path \"$path\". Use an absolute path ending in .md, e.g. /topics/food.md."
    )
}

/**
 * 助手读写的记忆库。
 *
 * - 开启全局记忆：所有助手共用 [MemoryRepository.GLOBAL_MEMORY_ID]；
 * - 开启项目记忆且绑定了工作区：读写 `project:<workspaceId>`，同工作区的助手共享一条库；
 * - 其余情况：助手私有库 `assistant.id`（默认，保持既有隔离）。
 */
val Assistant.memoryId: String
    get() = when {
        useGlobalMemory -> MemoryRepository.GLOBAL_MEMORY_ID
        writeToProjectMemory && workspaceId != null -> MemoryScopes.projectScope(workspaceId)
        else -> id.toString()
    }

private fun MemoryFileEntity.toMemoryFile() =
    MemoryFile(path = path, content = content, updatedAt = updatedAt, deletedAt = deletedAt)

// 删掉的是完整一行时连换行一起去掉，不留空行
private fun String.replaceAt(index: Int, length: Int, replacement: String): String {
    var start = index
    var end = index + length
    if (replacement.isEmpty()) {
        val atLineStart = start == 0 || this[start - 1] == '\n'
        val atLineEnd = end == this.length || this[end] == '\n'
        if (atLineStart && atLineEnd) {
            if (end < this.length) {
                end++
            } else if (start > 0) {
                start--
            }
        }
    }
    return substring(0, start) + replacement + substring(end)
}
