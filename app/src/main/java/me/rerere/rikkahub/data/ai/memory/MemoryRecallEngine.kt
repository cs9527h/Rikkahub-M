package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.MemoryFile
import java.text.Normalizer
import java.util.Locale

/**
 * 多阶段召回：
 * 1. 精确短语 / 别名命中；
 * 2. 中文关键词（二元组）命中；
 * 3. 语义近似与主题扩展（不依赖任何 Embedding API）；
 * 4. 按重要程度、更新时间重排，交给上层按 Token 预算截取。
 *
 * 纯本地、可离线、结果可解释；每条命中都会给出原因，供使用记录展示。
 */
internal data class RecallQuery(
    val raw: String,
    /** 中文二元组 / 英文单词 */
    val terms: Set<String>,
    /** 整句或分句短语，用于第一阶段精确命中 */
    val phrases: List<String>,
    /** 宽泛问题：没有具体主题词，改为按重要程度和最近更新组织 */
    val broad: Boolean,
    /** 中文二元组，用于语义近似 */
    val bigrams: Set<String>,
    /** 同义词/概念扩展出来的词：只在原词之外以较低权重参与打分 */
    val expanded: Set<String> = emptySet(),
    /** 查询命中的通用概念（同义、上下位、中英对照）；一条记忆命中同一概念即可跨说法召回 */
    val concepts: Set<String> = emptySet(),
    /** 有主题意义的查询词（去掉「多少/一般/温度」等套话），用来判断记忆是否真的回答了问题 */
    val topicTerms: Set<String> = emptySet(),
    /** 查询在问哪几类可验证的答案（数字/时间/价格/利率/时长/联系方式/地点） */
    val answerTypes: Set<MemoryAnswerType> = emptySet(),
    /** 查询问到的属性类别（价格、品牌、版权…），用于「问了属性但记忆没提」的精度约束 */
    val properties: Set<MemoryProperty> = emptySet(),
    /** 查询点名的具体格式或渠道（PDF、Markdown、微信…），记忆必须真的提到它 */
    val targets: Set<String> = emptySet(),
) {
    /** 参与打分的全部查询词（原词 + 同义扩展），用于统计文档频率 */
    val allTerms: Set<String> get() = if (expanded.isEmpty()) terms else terms + expanded
}

internal data class RecallCandidate(
    val file: MemoryFile,
    val score: Int,
    val stage: Int,
    val reasons: List<String>,
)

/** 一次打分的完整结果：候选为空时 [rejection] 说明为什么被弃权，供召回诊断展示。 */
internal data class ScoreEvaluation(
    val candidate: RecallCandidate?,
    val rejection: String? = null,
)

/** 一条记忆在本次召回里的去向，用来回答「它为什么没出现」。 */
internal enum class RecallOutcome {
    RETURNED,
    FILTERED_DELETED,
    FILTERED_OUTDATED,
    FILTERED_LOW_RELEVANCE,
    WEAK_FALLBACK,
    BROAD_FALLBACK,
    DEDUPED_BY_TITLE,
    /** 查询问了具体属性（价格/品牌…），记忆里没有任何该类词且标题也没命中 */
    FILTERED_UNANSWERABLE_PROPERTY,
    /** 查询点名了格式或渠道（PDF/微信…），记忆里根本没提到这个对象 */
    FILTERED_UNANSWERABLE_TARGET,
    /** 查询问了属性/答案形状，记忆没有对应证据，按精度规则主动弃权 */
    FILTERED_ABSTAINED,
}

internal data class RecallDecision(
    val path: String,
    val outcome: RecallOutcome,
    val score: Int = 0,
    val stage: Int = 0,
    val reason: String = "",
)

internal data class RecallResult(
    val files: List<MemoryFile>,
    val considered: Int,
    val filtered: Int,
    val query: String,
    val broad: Boolean,
    /** 过滤原因计数，例如「低相关 120 条」 */
    val filterReasons: Map<String, Int>,
    /** 有界样本：最多 [DECISION_LIMIT] 条，足够解释一次召回而不随记忆库增长 */
    val decisions: List<RecallDecision> = emptyList(),
    val pagesRead: Int = 0,
    val scannedChars: Int = 0,
    val peakCandidates: Int = 0,
    /** 向量通道是否发生回退（超时/异常/未配置/库太大），关键词结果仍然可用 */
    val vectorFallback: Boolean = false,
    val vectorFallbackReason: String? = null,
    /** 向量通道是否真的参与并产生了候选 */
    val vectorUsed: Boolean = false,
) {
    companion object {
        const val DECISION_LIMIT = 64
    }
}

/**
 * 查询词的区分度权重（IDF 变体）。
 *
 * 旧实现每个命中词固定加分，于是「的」「是」这类到处都有的二元组和「迁移」「指纹」这种只出现在一两份记忆里的词
 * 一样值钱，长文档天然占优，短问法又因为命中数不够被门槛整条丢掉。
 * 权重按「出现在多少份记忆里」算：出现得越少越值钱，一次都没出现的查询词权重为 0（不参与覆盖率分母），
 * 这样「依赖注入是怎么做的」不会被「入是」「是怎」这类跨词边界的噪音拉低覆盖率。
 */
internal class RecallWeights private constructor(val weights: Map<String, Double>) {
    val total: Double = weights.values.sum()

    companion object {
        val NONE = RecallWeights(emptyMap())

        /** 分页扫描时只累计文档频率，不保留整库正文。 */
        fun ofCounts(total: Int, documentFrequency: Map<String, Int>): RecallWeights {
            if (total <= 0 || documentFrequency.isEmpty()) return NONE
            return RecallWeights(
                documentFrequency.mapValues { (_, hits) ->
                    if (hits <= 0) 0.0 else ln(1.0 + total.toDouble() / hits)
                },
            )
        }

        fun of(files: Iterable<MemoryFile>, query: RecallQuery): RecallWeights {
            if (query.allTerms.isEmpty()) return NONE
            var count = 0
            val df = HashMap<String, Int>(query.allTerms.size)
            for (file in files) {
                count++
                val text = file.headingText + " " + file.recallBody.lowercase(Locale.ROOT)
                for (term in query.allTerms) {
                    if (text.containsRecallLexeme(term)) df[term] = (df[term] ?: 0) + 1
                }
            }
            return ofCounts(count, df)
        }
    }
}

private fun ln(value: Double): Double = kotlin.math.ln(value)

internal object MemoryRecallEngine {
    private const val MIN_SCORE = 8
    /** 短问法可用的最低分：正文两处命中 = 6 分 */
    private const val SPARSE_MIN_SCORE = 6
    /** 弱命中兜底的最低覆盖率 */
    private const val WEAK_MIN_COVERAGE = 0.20
    /** 弱命中兜底最多给几条 */
    private const val WEAK_FALLBACK_LIMIT = 2
    /** 同义扩展词只按原词六成权重计分，避免扩展词反客为主 */
    private const val EXPANDED_WEIGHT = 0.6
    /**
     * 问了属性、记忆却没提时，标题必须命中多少个查询词才认为「它讲的就是这个主题」。
     * 只命中一个实体词（「油墨」→《油墨干燥》）不算：那只能证明实体相同，不能证明能回答属性；
     * 同时命中主题和动作（「更新」「检查」→《应用内更新检查与下载源》）才算。
     */
    private const val PROPERTY_HEADING_PROOF = 2

    /**
     * 功能字：由它们组成的二元组多半是跨词边界的噪音（「布前」「查什」「前问」），
     * 不能用来证明一个问题有具体主题。
     */
    private val functionChars: Set<Char> =
        "的了是我你他她它在有和与就都也还又很把被让给对从到为以于之而其这那个么什怎哪谁吗呢吧啊哦嗯要会能可需前后先再才只更最不没记得问过聊说忘回忆曾提起啥".toSet()

    private val phraseSplit = Regex("""[，。！？；,!?;\n]+""")
    private val memoryIntentHints = listOf("记得", "聊过", "问过", "说过", "忘了", "回忆")
    private val broadHints = memoryIntentHints + listOf(
        "记不记得", "还记得", "以前", "之前", "曾经", "什么", "哪些", "有没有",
    )
    private val latinMemoryIntentHints = setOf("remember", "recall")
    private val latinStop = latinMemoryIntentHints + setOf(
        "the", "and", "for", "what", "how", "can", "you", "that", "with", "about", "this",
        "before", "do", "did", "does", "have", "your", "was", "were", "are",
    )

    /** 疑问套话自身的二元组，不能当作「具体主题」。 */
    private val broadHintBigrams: Set<String> = buildSet {
        for (hint in broadHints) {
            if (hint.length < 2) continue
            for (i in 0..hint.length - 2) add(hint.substring(i, i + 2))
        }
        add("有没")
        add("没有")
    }

    /**
     * 本地同义词表：中文召回按二元组做字面匹配，换一种说法就完全命中不到。
     * 只收「同义且不易误伤」的词组；扩展词以 0.6 权重参与，原词仍然优先。
     * 不收「升级→迁移」这类跨领域歧义词对：应用更新和数据库迁移都叫「升级」。
     */
    private val synonymGroups: List<Set<String>> = listOf(
        setOf("颜色", "配色", "色板", "主题色", "强调色"),
        setOf("字体", "字号", "放大", "缩小", "太小"),
        setOf("关闭", "收起", "隐藏", "关掉"),
        setOf("上传", "上报", "采集", "收集"),
        setOf("隐私", "匿名", "遥测", "统计"),
        setOf("浮层", "浮窗", "悬浮", "小球", "浮球"),
        setOf("中断", "断了", "断开", "断线"),
        setOf("长按", "按住", "长摁"),
        setOf("手势", "侧滑", "滑动"),
        setOf("桌面", "主屏", "主页", "launcher"),
        setOf("校验", "验证", "核对"),
        setOf("表结", "结构", "改表", "迁移", "schema"),
        setOf("架构", "abi", "arm64", "x86_64"),
        setOf("技术栈", "语言", "框架", "kotlin", "compose"),
        setOf("聊天", "对话", "消息"),
        setOf("重启", "生效", "重新启动"),
        setOf("清库", "丢数据", "数据丢", "丢失"),
        setOf("更换", "换新", "迁移到", "搬过"),
        setOf("发布", "发版"),
    )

    private val synonymIndex: Map<String, Set<String>> = buildMap {
        for (group in synonymGroups) {
            for (term in group) put(term, get(term).orEmpty() + (group - term))
        }
    }

    private fun expandSynonyms(terms: Set<String>): Set<String> {
        if (terms.isEmpty()) return emptySet()
        val out = LinkedHashSet<String>()
        for (term in terms) synonymIndex[term]?.let { out += it }
        out -= terms
        return out.take(16).toSet()
    }

    fun analyze(text: String): RecallQuery {
        val raw = text.take(2_000).trim()
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        val phrases = phraseSplit.split(normalized)
            .map { it.trim() }
            .filter { it.length in 3..80 }
            .distinct()
            .take(4)
        val terms = recallTerms(raw)
        val bigrams = cjkBigrams(normalized)
        val concepts = MemoryLexicon.conceptsOf(normalized, bigrams)
        // 同义扩展 = 手工高置信组 + 通用概念组里的具体说法；扩展词只做加法，不参与「主题命中」判定。
        val expanded = (expandSynonyms(terms) + MemoryLexicon.expansionTermsFor(concepts))
            .minus(terms)
            .take(24)
            .toSet()
        // 只有明确询问历史记忆、又没有具体主题时，才按重要度或最近更新兜底。
        // 词少不等于宽泛，空输入和未命中的短问也不应该带出无关记忆。
        val memoryIntent = memoryIntentHints.any { it in normalized } || terms.any { it in latinMemoryIntentHints }
        val broad = memoryIntent && terms.none(::isConcreteTerm)
        return RecallQuery(
            raw = raw,
            terms = terms,
            phrases = phrases,
            broad = broad,
            bigrams = bigrams,
            expanded = expanded,
            concepts = concepts,
            topicTerms = terms.filterNot { MemoryLexicon.isGeneric(it) }.toSet(),
            answerTypes = MemoryLexicon.answerTypes(normalized),
            properties = MemoryQueryProperties.of(normalized),
            targets = MemoryQueryTargets.of(normalized),
        )
    }

    private fun isConcreteTerm(term: String): Boolean =
        term !in broadHintBigrams && term !in latinStop && term.any { it !in functionChars }

    /**
     * 排序并返回召回结果。
     *
     * [vectors] 与 [queryVector] 都为 null 时就是纯关键词召回，行为和加向量之前完全一致
     * （离线场景、还没接 embedding 的调用方都走这条路径）。两者都给出时，向量只做两件事：
     * 给关键词已经命中的记忆加分、把「关键词零命中但语义很近」的记忆补进结果，见 [fuseVectors]。
     */
    fun rank(
        files: List<MemoryFile>,
        query: RecallQuery,
        limit: Int = 10,
        vectors: MemoryVectorIndex? = null,
        queryVector: FloatArray? = null,
    ): List<RecallCandidate> {
        // limit <= 0 表示「不要结果」，绝不能因为走了弱命中兜底又吐出两条
        if (limit <= 0) return emptyList()
        val weights = RecallWeights.of(files, query)
        val keyword = files.asSequence()
            .mapNotNull { score(it, query, weights) }
            .toList()
        val candidates = if (vectors != null && queryVector != null) {
            fuseVectors(keyword, files, vectors, queryVector)
        } else {
            keyword
        }
        val strong = candidates
            .sortedWith(
                compareByDescending<RecallCandidate> { it.score }
                    .thenByDescending { it.file.importance * 3 + recencyBonus(it.file.updatedAt) }
                    .thenBy { it.file.path },
            )
            .distinctBy { it.file.title.lowercase(Locale.ROOT) }
            .take(limit)
            .toList()
        if (strong.isNotEmpty()) return strong
        // 一条都没命中时才用弱命中兜底，最多两条；宁可给模型两条「可能相关」的笔记，也不要整段记忆为空
        return files.asSequence()
            .mapNotNull { scoreWeak(it, query, weights) }
            .sortedWith(compareByDescending<RecallCandidate> { it.score }.thenBy { it.file.path })
            .take(minOf(WEAK_FALLBACK_LIMIT, limit))
            .toList()
    }

    /**
     * 把向量结果并进关键词结果。
     *
     * 两条规则，都只做加法不做替换：
     * 1. 关键词已经命中的记忆，按相似度加 [MemoryVectorIndex.KEYWORD_VECTOR_BOOST] 分，排序仍然以
     *    关键词为主——不能让向量把一条只是「语义相近」的记忆顶到明确命中的前面；
     * 2. 关键词零命中、但相似度达到 [MemoryVectorIndex.MIN_COSINE] 的记忆，以
     *    `相似度 × VECTOR_ONLY_SCALE` 作为基础分补进结果，stage 记 6，reason 记向量分值。
     *    这就是「换一种说法也能召回」；阈值保证泛相关的记忆进不来。
     *
     * 已删除、已标记过时、正文改过导致向量过期的记忆由 [MemoryVectorIndex.similarities] 过滤，
     * 这里不再重复判断，避免两处规则漂移。
     */
    private fun fuseVectors(
        keyword: List<RecallCandidate>,
        files: List<MemoryFile>,
        vectors: MemoryVectorIndex,
        queryVector: FloatArray,
    ): List<RecallCandidate> {
        val similarities = vectors.similarities(files, queryVector)
        if (similarities.isEmpty()) return keyword
        val filesByPath = files.associateBy { it.path }
        val merged = LinkedHashMap<String, RecallCandidate>()
        for (candidate in keyword) {
            val similarity = similarities[candidate.file.path]
            merged[candidate.file.path] = if (similarity == null) {
                candidate
            } else {
                candidate.copy(
                    score = candidate.score + (similarity * MemoryVectorIndex.KEYWORD_VECTOR_BOOST).toInt(),
                    reasons = candidate.reasons + MemoryVectorIndex.reasonOf(similarity),
                )
            }
        }
        for ((path, similarity) in similarities) {
            if (merged.containsKey(path)) continue
            val file = filesByPath[path] ?: continue
            merged[path] = RecallCandidate(
                file = file,
                score = (similarity * MemoryVectorIndex.VECTOR_ONLY_SCALE).toInt(),
                stage = MemoryVectorIndex.VECTOR_STAGE,
                reasons = listOf(MemoryVectorIndex.reasonOf(similarity)),
            )
        }
        return merged.values.toList()
    }

    /**
     * 查询点名了某个格式/渠道，而这条记忆完全没提到它。
     *
     * 与属性缺口不同，这里不给「标题命中」的豁免：标题只能证明主题相近，不能证明它会导出 PDF
     * 或能同步到微信。返回 null 表示没有缺口。
     */
    internal fun targetGapReason(file: MemoryFile, query: RecallQuery): String? {
        val missing = MemoryQueryTargets.missing(file, query)
        if (missing.isEmpty()) return null
        return "记忆没提到所问的具体对象：" + missing.joinToString("、")
    }

    /**
     * 向量补召回也需要过精度闸门：至少命中一个主题词或同义概念，且查询问了属性/答案形状时
     * 记忆里要有对应证据。否则「Art?」会被 cart 的词面向量拉进来，等于把关键词闸门绕开。
     */
    internal fun vectorCandidateAllowed(file: MemoryFile, query: RecallQuery): Boolean {
        if (file.isOutdated || file.isDeleted) return false
        if (targetGapReason(file, query) != null) return false
        val heading = file.headingText
        val body = file.recallBody.lowercase(Locale.ROOT)
        val features = featuresOf(file)
        val topicHeadingHits = query.topicTerms.count { heading.containsRecallLexeme(it) }
        val topicBodyHits = query.topicTerms.count { body.containsRecallLexeme(it) }
        val conceptHit = conceptsMatched(file, query).isNotEmpty()
        if (query.topicTerms.isNotEmpty() &&
            topicHeadingHits + topicBodyHits == 0 && !conceptHit
        ) return false
        val headingProof = topicHeadingHits + conceptsMatched(file, query, headingOnly = true).size
        val missingProperties = MemoryQueryProperties.missing(file, query)
        if (missingProperties.isNotEmpty()) return false
        if (query.answerTypes.isNotEmpty() && headingProof == 0 && topicBodyHits < 2) {
            val fullText = heading + " " + body
            // 只要有一种问到的形状有证据就不弃权：一条记忆答上了价格、只是没写尺寸，
            // 仍然是这次查询的正确答案，不能因为「另一个形状没证据」被整条丢掉。
            if (query.answerTypes.all { !MemoryLexicon.hasAnswerEvidence(fullText, it) }) return false
        }
        return true
    }

    fun score(file: MemoryFile, query: RecallQuery, weights: RecallWeights = RecallWeights.NONE): RecallCandidate? =
        evaluate(file, query, weights).candidate

    /** 打分 + 弃权原因：仓库诊断用，测试仍可只调用 [score]。 */
    internal fun evaluate(
        file: MemoryFile,
        query: RecallQuery,
        weights: RecallWeights = RecallWeights.NONE,
    ): ScoreEvaluation {
        if (file.isOutdated || file.isDeleted) return ScoreEvaluation(null, "已删除或已过时")
        // 查询点名了格式/渠道（PDF、微信…）而这条记忆完全没提到它：标题再像也不算答上，
        // 向量补召回也必须同样被挡住（见 [vectorCandidateAllowed]）。
        targetGapReason(file, query)?.let { return ScoreEvaluation(null, it) }
        val heading = file.headingText
        val body = file.recallBody.lowercase(Locale.ROOT)
        val features = featuresOf(file)
        val reasons = mutableListOf<String>()
        var score = 0
        var stage = 3
        var headingPhraseHit = false

        // 第一阶段：整句短语、别名
        for (phrase in query.phrases) {
            when {
                heading.containsRecallLexeme(phrase) -> {
                    score += 36 + phrase.length
                    stage = 1
                    headingPhraseHit = true
                    reasons += "标题命中「$phrase」"
                }
                body.containsRecallLexeme(phrase) -> {
                    score += 20 + phrase.length
                    stage = 1
                    reasons += "正文命中原句"
                }
            }
        }
        for (alias in file.aliases) {
            val normalizedAlias = alias.trim().lowercase(Locale.ROOT)
            if (normalizedAlias.length >= 2 && query.raw.lowercase(Locale.ROOT).containsRecallLexeme(normalizedAlias)) {
                score += 18
                stage = 1
                reasons += "别名「$alias」"
            }
        }

        // 第二阶段：关键词。命中越稀有的词加分越多，覆盖率也按权重算。
        var headingHits = 0
        var bodyHits = 0
        var topicHeadingHits = 0
        var topicBodyHits = 0
        var covered = 0.0
        for (term in query.allTerms) {
            val expanded = term in query.expanded
            val weight = (weights.weights[term] ?: 0.0) * if (expanded) EXPANDED_WEIGHT else 1.0
            val inHeading = heading.containsRecallLexeme(term)
            val inBody = !inHeading && body.containsRecallLexeme(term)
            if (inHeading || inBody) {
                if (inHeading) {
                    headingHits++
                    score += 8 + (weight * 8).toInt()
                } else {
                    bodyHits++
                    score += 3 + (weight * 3).toInt()
                }
                // 覆盖率只按原查询词计算：同义扩展是额外线索，不能因为它没出现在目标记忆里就稀释覆盖率。
                if (!expanded) covered += weight
                // 只有原查询词里「非套话」的词才算主题命中。扩展词可以加分，但不能证明回答了问题。
            }
        }
        // 主题词分别按标题/正文独立统计：同一个词在标题和正文都出现时，正文证据不能被漏掉。
        topicHeadingHits = query.topicTerms.count { heading.containsRecallLexeme(it) }
        topicBodyHits = query.topicTerms.count { body.containsRecallLexeme(it) }
        val baseTotal = query.terms.sumOf { weights.weights[it] ?: 0.0 }
        val coverage = when {
            baseTotal > 0 -> covered / baseTotal
            query.terms.isNotEmpty() -> (headingHits + bodyHits).toDouble() / query.terms.size
            else -> 0.0
        }
        if (headingHits > 0 && stage > 2) stage = 2
        if (headingHits + bodyHits > 0) {
            reasons += "标题命中 $headingHits 个 · 正文命中 $bodyHits 个关键词"
        }

        // 属性约束：问题问的是价格/品牌/版权…，而这条记忆完全没提该类信息时，
        // 只有标题命中（标题本身讲的就是这个主题）才保留；仅正文顺带提到实体的一律丢弃。
        // 这是精度约束，不是猜答案：留下的记忆仍可让模型回答「记得这件事，但没记过价格」。
        if (!query.broad && headingHits < PROPERTY_HEADING_PROOF && !headingPhraseHit &&
            query.properties.isNotEmpty() && MemoryQueryProperties.missing(file, query).isNotEmpty()
        ) {
            val missingLabels = MemoryQueryProperties.missing(file, query).joinToString("、") { it.label }
            return ScoreEvaluation(null, "记忆没有提到$missingLabels，标题未整句命中")
        }

        // 第三阶段：概念通道与语义近似（中文二元组包含度），都不依赖任何 Embedding API
        // 概念通道：同义词、上下位（乐器→吉他）、中英对照（price→价格）。
        // 它只给已经有一条主题线索的记忆加分，不能单独把一条记忆拉进结果。
        val conceptOverlap = conceptsMatched(file, query)
        val headingConceptOverlap = conceptsMatched(file, query, headingOnly = true)
        if (conceptOverlap.isNotEmpty()) {
            score += minOf(conceptOverlap.size, 3) * 8
            if (headingConceptOverlap.isNotEmpty()) score += 6
            if (stage > 2) stage = 2
            reasons += "同义/跨语言概念 ${conceptOverlap.take(3).joinToString("/")}"
        }

        // 语义近似（中文二元组包含度）
        var fuzzy = 0.0
        if (query.bigrams.isNotEmpty() && features.bigrams.isNotEmpty()) {
            fuzzy = query.bigrams.count { it in features.bigrams }.toDouble() / query.bigrams.size
        }
        if (fuzzy >= 0.25) {
            score += (fuzzy * 26).toInt()
            if (stage > 2) stage = 2
            reasons += "语义近似 ${(fuzzy * 100).toInt()}%"
        }

        val headingCore = (file.title + " " + file.description + " " + file.aliases.joinToString(" "))
            .lowercase(Locale.ROOT)
        val headingCoreHits = query.topicTerms.count { headingCore.containsRecallLexeme(it) }
        val titleHits = query.topicTerms.count {
            file.title.lowercase(Locale.ROOT).containsRecallLexeme(it)
        }
        val summaryHits = query.topicTerms.count {
            (file.description + " " + file.aliases.joinToString(" ")).lowercase(Locale.ROOT)
                .containsRecallLexeme(it)
        }
        val topicCoverage = if (query.topicTerms.isEmpty()) 1.0
        else (topicHeadingHits + topicBodyHits).toDouble() / query.topicTerms.size
        val specific = score > 0
        // 宽泛问题：没有具体命中时，用重要程度与近期更新兜底，而不是机械要求两个关键词
        if (!specific && query.broad) {
            val bonus = recencyBonus(file.updatedAt)
            if (file.importance >= 3 || bonus >= 2) {
                return ScoreEvaluation(
                    RecallCandidate(
                        file = file,
                        score = 10 + file.importance * 2 + bonus,
                        stage = 4,
                        reasons = listOfNotNull(
                            "广泛问题：按重要程度与最近更新召回",
                            "重要程度 ${file.importance}".takeIf { file.importance > 0 },
                        ),
                    ),
                )
            }
            return ScoreEvaluation(null, "泛问兜底未达到重要度/新鲜度门槛")
        }

        // 相关性门槛：短语/别名命中，或加权覆盖率 45% 以上，或标题命中加正文佐证，
        // 或正文两处命中，或语义近似够高，或命中了同义/跨语言概念。
        val sparse = query.terms.size <= 6
        val relevant = stage == 1 ||
            coverage >= 0.45 ||
            headingHits >= 1 && headingHits + bodyHits >= 2 ||
            bodyHits >= 2 ||
            fuzzy >= 0.30 ||
            conceptOverlap.isNotEmpty()
        if (!relevant || score < if (sparse) SPARSE_MIN_SCORE else MIN_SCORE) {
            return ScoreEvaluation(null, "未过相关性门槛")
        }

        // 弃权规则 1：查询有主题词，却只命中了「多少/一般/温度」这类套话，没有任何主题证据。
        // 典型误召回：「烤箱预热多少分钟」被「通勤四十分钟」召回。标题整句命中不受此限。
        val topicExactHits = topicHeadingHits + topicBodyHits
        if (query.topicTerms.isNotEmpty() && topicExactHits == 0 &&
            conceptOverlap.isEmpty() && !headingPhraseHit
        ) {
            return ScoreEvaluation(null, "只命中套话/属性词，没有命中主题词")
        }
        // 只有标题命中、正文完全没提，且问题有多个主题词：「阅读软件的要求」不能靠
        // 标题里的「阅读」召回「阅读速度」。
        if (query.topicTerms.size >= 2 && titleHits >= 1 && summaryHits == 0 &&
            topicBodyHits == 0 && topicCoverage < 0.5 && !headingPhraseHit
        ) {
            return ScoreEvaluation(null, "仅标题命中一个主题词，正文无证据（${(topicCoverage * 100).toInt()}%）")
        }

        val headingProof = topicHeadingHits + headingConceptOverlap.size
        // 弃权规则 2：查询问了具体属性（价格/品牌/容量…），记忆完全没提，标题也没有主题证据。
        val missingProperties = MemoryQueryProperties.missing(file, query)
        if (!query.broad && missingProperties.isNotEmpty() && !headingPhraseHit) {
            return ScoreEvaluation(null, "记忆没有提到${missingProperties.first().label}，标题未整句命中")
        }

        // 弃权规则 3：查询问了可验证的答案形状（数字/时间/价格/利率/时长/联系方式/地点），
        // 记忆里连对应形状都没有，标题又只是泛泛相关。宁可空着，也不给模型一条无法回答的证据。
        if (!query.broad && query.answerTypes.isNotEmpty() && headingProof == 0 &&
            topicBodyHits < 2 && !headingPhraseHit
        ) {
            val fullText = heading + " " + body
            val missingType = query.answerTypes.firstOrNull { !MemoryLexicon.hasAnswerEvidence(fullText, it) }
            if (missingType != null) {
                return ScoreEvaluation(null, "记忆没有${missingType.label}证据，标题也未命中主题")
            }
        }

        score += file.importance * 3
        if (file.importance > 0) reasons += "重要程度 ${file.importance}"
        val recency = recencyBonus(file.updatedAt)
        score += recency
        if (recency > 0) reasons += "最近更新"

        return ScoreEvaluation(RecallCandidate(file, score, stage, reasons))
    }

    /**
     * 弱命中：够不上相关性门槛，但查询词确实被覆盖了一部分。
     * 只在一份都没命中时兜底，最多给两条，避免「记忆库里明明有相关笔记却一条都召回不到」。
     */
    fun scoreWeak(file: MemoryFile, query: RecallQuery, weights: RecallWeights = RecallWeights.NONE): RecallCandidate? {
        if (file.isOutdated || file.isDeleted) return null
        if (targetGapReason(file, query) != null) return null
        val heading = file.headingText
        val body = file.recallBody.lowercase(Locale.ROOT)
        val features = featuresOf(file)
        var covered = 0.0
        var hits = 0
        var headingHits = 0
        var headingHit = false
        var topicHeadingHits = 0
        var topicBodyHits = 0
        for (term in query.allTerms) {
            val expanded = term in query.expanded
            val weight = (weights.weights[term] ?: 0.0) * if (expanded) EXPANDED_WEIGHT else 1.0
            val inHeading = heading.containsRecallLexeme(term)
            val inBody = !inHeading && body.containsRecallLexeme(term)
            if (inHeading || inBody) {
                if (!expanded) covered += weight
                hits++
                if (inHeading) {
                    headingHit = true
                    headingHits++
                }
            }
        }
        // 主题词分别按标题/正文独立统计：同一个词在标题和正文都出现时，正文证据不能被漏掉。
        topicHeadingHits = query.topicTerms.count { heading.containsRecallLexeme(it) }
        topicBodyHits = query.topicTerms.count { body.containsRecallLexeme(it) }
        val headingCore = (file.title + " " + file.description + " " + file.aliases.joinToString(" "))
            .lowercase(Locale.ROOT)
        val headingCoreHits = query.topicTerms.count { headingCore.containsRecallLexeme(it) }
        val titleHits = query.topicTerms.count {
            file.title.lowercase(Locale.ROOT).containsRecallLexeme(it)
        }
        val summaryHits = query.topicTerms.count {
            (file.description + " " + file.aliases.joinToString(" ")).lowercase(Locale.ROOT)
                .containsRecallLexeme(it)
        }
        val baseTotal = query.terms.sumOf { weights.weights[it] ?: 0.0 }
        val coverage = if (baseTotal > 0) covered / baseTotal else 0.0
        // 与强命中同一条属性约束：问了价格/品牌…而记忆没提，且标题也没有佐证时，不在兜底里复活。
        if (!query.broad && headingHits < PROPERTY_HEADING_PROOF && query.properties.isNotEmpty() &&
            MemoryQueryProperties.missing(file, query).isNotEmpty()
        ) return null
        // 弱命中兜底不能凭单个宽泛词就把一条记忆顶出来：要么标题直接佐证，要么至少两个不同词被覆盖。
        if (hits == 0 || coverage < WEAK_MIN_COVERAGE || (!headingHit && hits < 2)) return null
        val conceptOverlap = conceptsMatched(file, query)
        val topicExactHits = topicHeadingHits + topicBodyHits
        if (query.topicTerms.isNotEmpty() && topicExactHits == 0 && conceptOverlap.isEmpty()) return null
        val headingTopicCoverage = if (query.topicTerms.isEmpty()) 1.0
        else (topicHeadingHits + topicBodyHits).toDouble() / query.topicTerms.size
        if (query.topicTerms.size >= 2 && titleHits >= 1 && summaryHits == 0 &&
            topicBodyHits == 0 && headingTopicCoverage < 0.5
        ) return null
        val missingProperties = MemoryQueryProperties.missing(file, query)
        if (!query.broad && missingProperties.isNotEmpty()) return null
        if (!query.broad && query.answerTypes.isNotEmpty()) {
            val fullText = heading + " " + body
            if (query.answerTypes.all { !MemoryLexicon.hasAnswerEvidence(fullText, it) }) return null
        }
        val score = 6 + (coverage * 10).toInt() + file.importance * 3
        return RecallCandidate(
            file = file,
            score = score,
            stage = 5,
            reasons = listOf("弱命中：查询词覆盖 ${(coverage * 100).toInt()}%"),
        )
    }

    fun recencyBonus(updatedAt: Long): Int {
        val age = System.currentTimeMillis() - updatedAt
        return when {
            age < 24L * 60 * 60 * 1000 -> 4
            age < 7L * 24 * 60 * 60 * 1000 -> 2
            age < 30L * 24 * 60 * 60 * 1000 -> 1
            else -> 0
        }
    }

    private fun cjkBigrams(text: String): Set<String> {
        val result = LinkedHashSet<String>()
        val run = StringBuilder()
        fun flush() {
            if (run.length == 1) result += run.toString()
            for (i in 0 until run.length - 1) result += run.substring(i, i + 2)
            run.setLength(0)
        }
        for (ch in text) {
            if (Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.HAN) {
                run.append(ch)
            } else {
                flush()
            }
        }
        flush()
        return result
    }

    /** 只匹配查询关心的概念，避免为每条记忆遍历整个概念表。 */
    private fun conceptsMatched(file: MemoryFile, query: RecallQuery, headingOnly: Boolean = false): Set<String> {
        if (query.concepts.isEmpty()) return emptySet()
        val text = if (headingOnly) file.headingText else
            (file.title + " " + file.description + " " + file.aliases.joinToString(" ") + " " + file.recallBody)
                .lowercase(Locale.ROOT)
        val bigrams = if (headingOnly) cjkBigrams(text) else featuresOf(file).bigrams
        return MemoryLexicon.conceptsOf(text, bigrams, query.concepts)
    }

    private fun featuresOf(file: MemoryFile): MemoryTextFeatures {
        val key = "${file.path}:${file.updatedAt}:${file.version}"
        FeatureCache.get(key)?.let { return it }
        val heading = file.headingText
        val text = (file.title + " " + file.description + " " + file.aliases.joinToString(" ") + " " + file.recallBody)
            .lowercase(Locale.ROOT)
        val bigrams = cjkBigrams(text)
        val value = MemoryTextFeatures(bigrams = bigrams)
        FeatureCache.put(key, value)
        return value
    }

    internal data class MemoryTextFeatures(
        val bigrams: Set<String>,
    )

    /** 小容量 LRU：同一批记忆在连续多轮聊天中不必重复切词/匹配概念。 */
    private object FeatureCache {
        private const val MAX = 2_048
        private val map = object : LinkedHashMap<String, MemoryTextFeatures>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MemoryTextFeatures>?): Boolean =
                size > MAX
        }

        @Synchronized
        fun get(key: String): MemoryTextFeatures? = map[key]

        @Synchronized
        fun put(key: String, value: MemoryTextFeatures) {
            map[key] = value
        }
    }
}

/** 过滤原因统计，用于“为什么这轮只有 3 条”。 */
internal fun MemoryFile.filteringReason(query: RecallQuery): String? = when {
    isDeleted -> "已删除"
    isOutdated -> "已过时"
    else -> null
}

/** 候选的可见标题、描述和别名；存储路径不是语义证据，显式读取仍使用路径。 */
internal val MemoryFile.headingText: String
    get() = listOf(title, description, aliases.joinToString(" "))
        .joinToString(" ").lowercase(Locale.ROOT)

/**
 * ASCII 词界匹配（沿用开放 PR #340 的规则）：`art` 不再命中 `cart`，`42` 不会命中 `142`；
 * 连字符等标点是分隔符，字母、组合标记、数字和下划线属于词的一部分。中文文本仍按子串匹配，
 * 中英文紧挨时也保持子串语义。
 */
internal fun String.containsRecallLexeme(needle: String): Boolean {
    if (needle.isEmpty()) return false
    val checkLeft = needle.first().isAsciiWordEdge()
    val checkRight = needle.last().isAsciiWordEdge()
    var from = 0
    while (from <= length - needle.length) {
        val index = indexOf(needle, startIndex = from)
        if (index < 0) return false
        val end = index + needle.length
        if ((!checkLeft || index == 0 || !codePointBefore(index).continuesRecallWord()) &&
            (!checkRight || end == length || !codePointAt(end).continuesRecallWord())
        ) return true
        from = index + 1
    }
    return false
}

private fun Char.isAsciiWordEdge(): Boolean = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9' || this == '_'

private fun Int.continuesRecallWord(): Boolean =
    Character.UnicodeScript.of(this) != Character.UnicodeScript.HAN &&
        (Character.isLetterOrDigit(this) || this == '_'.code || Character.getType(this) in recallMarkTypes)

private val recallMarkTypes = setOf(
    Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt(),
)
