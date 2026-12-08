package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.MemoryFile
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
    /** 查询里的实词汉字（去掉「的了是」这类功能字），用于判断答案笔记是否真的覆盖了问题主体 */
    val contentChars: Set<Char> = emptySet(),
    /** 同义词扩展出来的词：只在原词之外以较低权重参与打分 */
    val expanded: Set<String> = emptySet(),
    /** 查询问到的属性类别（价格、品牌、版权…），用于「问了属性但记忆没提」的精度约束 */
    val properties: Set<MemoryProperty> = emptySet(),
    /** 查询点名的具体格式或渠道（PDF、Markdown、微信…），记忆必须真的提到它 */
    val targets: Set<String> = emptySet(),
    /** 查询问到的通用主题（乐器、棋类、外语…）；记忆必须给出该主题下的具体说法才命中 */
    val concepts: Set<String> = emptySet(),
    /** 查询点名的主体词（空调/猫粮/车险…），去掉「牌子/型号/多少钱」这类属性词；属性问题必须落到主体上 */
    val anchorTerms: Set<String> = emptySet(),
) {
    val normalized = raw.normalizedRecallText()
    /** 参与打分的全部查询词（原词 + 同义扩展），用于统计文档频率 */
    val allTerms: Set<String> = if (expanded.isEmpty()) terms else terms + expanded
}

internal data class RecallCandidate(
    val file: MemoryFile,
    val score: Int,
    val stage: Int,
    val reasons: List<String>,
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
internal class RecallWeights private constructor(
    val weights: Map<String, Double>,
    /** 每个查询词命中了多少份记忆；用于区分「稀有实词」和「到处都有的套话」。 */
    val documentFrequency: Map<String, Int> = emptyMap(),
    /** 查询实词汉字的区分度权重：某个字出现在越少的记忆里越值钱。 */
    val charWeights: Map<Char, Double> = emptyMap(),
    val charDocumentFrequency: Map<Char, Int> = emptyMap(),
    val characterOverlapTotal: Double = 0.0,
    val rareCharacterLimit: Int = 0,
) {
    val total: Double = weights.values.sum()
    val charTotal: Double = charWeights.values.sum()
    /** 最高的实词字权重，用来判断某次命中是不是「稀有实词」 */
    val maxCharWeight: Double = charWeights.values.maxOrNull() ?: 0.0

    companion object {
        val NONE = RecallWeights(emptyMap())

        /** 分页扫描时只累计文档频率，不保留整库正文。 */
        fun ofCounts(
            total: Int,
            documentFrequency: Map<String, Int>,
            charDocumentFrequency: Map<Char, Int> = emptyMap(),
            queryCharacterCount: Int = charDocumentFrequency.size,
        ): RecallWeights {
            if (total <= 0) return NONE
            // 整库都没出现过的字不可能是证据，权重记 0：既不能给候选加分，也不能把分母灌大。
            val charWeights = charDocumentFrequency.mapValues { (_, hits) ->
                if (hits <= 0) 0.0 else ln(1.0 + total.toDouble() / hits)
            }.filterValues { it > 0.0 }
            return RecallWeights(
                documentFrequency.mapValues { (_, hits) ->
                    if (hits <= 0) 0.0 else ln(1.0 + total.toDouble() / hits)
                },
                documentFrequency,
                charWeights,
                charDocumentFrequency,
                charWeights.values.sum() + (queryCharacterCount - charWeights.size) * ln(1.0 + total),
                maxOf(1, total / 8),
            )
        }

        fun of(files: Iterable<MemoryFile>, query: RecallQuery): RecallWeights {
            if (query.allTerms.isEmpty() && query.contentChars.isEmpty()) return NONE
            var count = 0
            val df = HashMap<String, Int>(query.allTerms.size)
            val charDf = HashMap<Char, Int>(query.contentChars.size)
            for (file in files) {
                count++
                val text = file.headingText + " " + file.recallBody.normalizedRecallText()
                for (term in query.allTerms) {
                    if (text.containsRecallLexeme(term)) df[term] = (df[term] ?: 0) + 1
                }
                for (ch in query.contentChars) {
                    if (text.indexOf(ch) >= 0) charDf[ch] = (charDf[ch] ?: 0) + 1
                }
            }
            return ofCounts(count, df, charDf, query.contentChars.size)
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
    /** 强命中里实词覆盖率不足时，只有分数够高（标题+正文多处佐证）才保留 */
    private const val STRONG_CHAR_GATE_MIN_SCORE = 16
    /** 强命中的实词汉字加权覆盖率下限 */
    private const val CONTENT_CHAR_MIN_COVERAGE = 0.45
    /** 弱命中兜底的最低实词汉字覆盖率：低于它的「可能相关」其实是另一个主题 */
    private const val WEAK_MIN_CHAR_COVERAGE = 0.35
    /** 弱命中兜底最多给几条 */
    private const val WEAK_FALLBACK_LIMIT = 2
    /** 同义扩展词只按原词六成权重计分，避免扩展词反客为主 */
    private const val EXPANDED_WEIGHT = 0.6

    /** 一次主题命中的基础分：只够证明「谈的是同一件事」，盖不过明确的关键词命中。 */
    private const val CONCEPT_HIT_SCORE = 12
    /**
     * 问了属性、记忆却没提时，标题必须命中多少个查询词才认为「它讲的就是这个主题」。
     * 只命中一个实体词（「油墨」→《油墨干燥》）不算：那只能证明实体相同，不能证明能回答属性；
     * 同时命中主题和动作（「更新」「检查」→《应用内更新检查与下载源》）才算。
     */
    private const val PROPERTY_HEADING_PROOF = 2
    /** 实词字面近似的最低加权覆盖率 */
    private const val SEMANTIC_MIN_COVERAGE = 0.55
    /** 实词字面近似最多补几条 */
    const val SEMANTIC_LIMIT = 3
    /** 实词字面近似的 stage 编号：1 短语/别名、2 标题、3 正文、4 宽泛、5 弱命中、6 向量 */
    private const val SEMANTIC_STAGE = 7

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

    private fun expandQuerySynonyms(terms: Set<String>): Set<String> {
        if (terms.isEmpty()) return emptySet()
        val out = LinkedHashSet<String>()
        for (term in terms) synonymIndex[term]?.let { out += it }
        out -= terms
        return out.take(16).toSet()
    }

    /**
     * [expandSynonyms] 只为消融与评估保留：关掉后完全按原词打分，用来区分「同义表带来的收益」和
     * 「通用词面/统计信号带来的收益」。生产调用方始终使用默认值。
     */
    fun analyze(text: String, expandSynonyms: Boolean = true): RecallQuery {
        val raw = text.take(2_000).trim()
        val normalized = raw.normalizedRecallText()
        val phrases = phraseSplit.split(normalized)
            .map { it.trim() }
            .filter { it.length in 3..80 }
            .distinct()
            .take(4)
        val terms = recallTerms(raw)
        // 主题识别用整句词面：「乐器」「棋类」这类上位词切出来的二元组常常跨词边界，
        // 只有按原句匹配才认得出来。它只提供主题证据，不往查询词里塞扩展词，避免污染 IDF 统计。
        val concepts = MemoryLexicon.conceptsInQuery(normalized)
        // 主题扩展词只做加分（按 0.6 权重），不改变相关性判定；关掉同义扩展时一并关掉，
        // 让「无同义扩展」这条消融基线仍然只考察原始词面。
        val conceptTerms = MemoryLexicon.evidenceTermsOf(concepts).minus(terms).take(24).toSet()
        val expanded = if (expandSynonyms) expandQuerySynonyms(terms) + conceptTerms else emptySet()
        // 只有明确询问历史记忆、又没有具体主题时，才按重要度或最近更新兜底。
        // 词少不等于宽泛，空输入和未命中的短问也不应该带出无关记忆。
        val memoryIntent = memoryIntentHints.any { it in normalized } || terms.any { it in latinMemoryIntentHints }
        val broad = memoryIntent && terms.none(::isConcreteTerm)
        val contentChars = normalized
            .filter { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN && it !in functionChars }
            .toSet()
        return RecallQuery(
            raw = raw,
            terms = terms,
            phrases = phrases,
            broad = broad,
            bigrams = cjkBigrams(normalized),
            contentChars = contentChars,
            expanded = expanded,
            properties = MemoryQueryProperties.of(normalized),
            targets = MemoryQueryTargets.of(normalized),
            concepts = concepts,
            anchorTerms = terms.filter { term ->
                term.length >= 2 && !MemoryQueryProperties.isPropertyTerm(term) && term.any { it !in functionChars }
            }.toSet(),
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
            fuseVectors(keyword, files, vectors, queryVector, query)
        } else {
            keyword
        }
        val strong = candidates
            .filterNot { propertyTopicGap(it.file, query) }
            .sortedWith(
                compareByDescending<RecallCandidate> { it.score }
                    .thenByDescending { it.file.importance * 3 + recencyBonus(it.file.updatedAt) }
                    .thenBy { it.file.path },
            )
            .distinctBy { it.file.title.lowercase(Locale.ROOT) }
            .take(limit)
            .toList()
        if (strong.isNotEmpty()) return strong
        // 关键词一条都没命中：先用「实词字面近似」补一次。中文换说法常常只共享部分汉字
        // （「换机油」↔「该换油了」、「暑期班」↔「暑假班」），二元组切分对不上，但字面覆盖仍然成立。
        // 只有覆盖足够高、且至少两个实词对得上才补，避免把泛相关笔记顶进来。
        val semantic = semanticCandidates(files, query, weights)
            .filterNot { propertyTopicGap(it.file, query) }
        if (semantic.isNotEmpty()) return semantic.take(limit).toList()
        // 最后才是弱命中兜底，最多两条；宁可给模型两条「可能相关」的笔记，也不要整段记忆为空
        return files.asSequence()
            .mapNotNull { scoreWeak(it, query, weights) }
            .sortedWith(compareByDescending<RecallCandidate> { it.score }.thenBy { it.file.path })
            .take(minOf(WEAK_FALLBACK_LIMIT, limit))
            .toList()
    }

    /**
     * 实词字面近似：查询里去掉功能字之后的汉字，有多少按「文档频率」加权后落在同一条记忆里。
     *
     * 这是给「关键词二元组没命中、但换了一种说法」准备的第二路召回，不依赖同义词表，也不依赖
     * embedding：生产环境没有向量时也能用。门槛是加权覆盖 ≥ 50% 且至少命中两个实词；
     * 不到门槛宁可返回空，交给弱命中兜底，而不是硬塞一条泛相关记忆。至少命中三个实词字，
     * 是为了避免「怎么修改登录密码」这类无答案问题只凭「密/码」两个字就召回隐私笔记。
     */
    private fun semanticCandidates(
        files: List<MemoryFile>,
        query: RecallQuery,
        weights: RecallWeights,
    ): List<RecallCandidate> = files.asSequence()
        .mapNotNull { scoreCharacterOverlap(it, query, weights) }
        .sortedWith(compareByDescending<RecallCandidate> { it.score }.thenBy { it.file.path })
        .take(SEMANTIC_LIMIT)
        .toList()

    /** A bounded lexical fallback for Han queries whose words were split differently. */
    internal fun scoreCharacterOverlap(file: MemoryFile, query: RecallQuery, weights: RecallWeights): RecallCandidate? {
        if (query.contentChars.size < 3 || weights.characterOverlapTotal <= 0.0 || file.isDeleted || file.isOutdated) {
            return null
        }
        val heading = file.headingText
        val body = file.recallBody
        var hits = 0
        var rareHit = false
        var covered = 0.0
        for (ch in query.contentChars) {
            if (ch !in heading && ch !in body) continue
            hits++
            covered += weights.charWeights[ch] ?: 0.0
            val frequency = weights.charDocumentFrequency[ch] ?: continue
            if (frequency <= weights.rareCharacterLimit) rareHit = true
        }
        val coverage = covered / weights.characterOverlapTotal
        if (hits < 3 || !rareHit || coverage < SEMANTIC_MIN_COVERAGE ||
            targetGapReason(file, query) != null || MemoryQueryProperties.missing(file, query).isNotEmpty()
        ) return null
        return RecallCandidate(
            file = file,
            score = 10 + (coverage * 12).toInt(),
            stage = SEMANTIC_STAGE,
            reasons = listOf("实词字面重合 ${(coverage * 100).toInt()}%"),
        )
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
        query: RecallQuery,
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
            // 向量通道也必须守同一套弃答规则：只按「语义相近」补进来的记忆，如果正文根本没有
            // 所问的属性/对象，或属于互斥类别里的另一类，就仍然是答非所问。
            // 以前这里只看相似度，于是「咖啡豆一公斤多少钱」会命中只写了冲煮参数的笔记，
            // 「健身卡还剩多少次」会命中只写了年卡价格的笔记——关键词通道躲开了，向量通道又把它们捞回来。
            if (targetGapReason(file, query) != null) continue
            if (MemoryCategoryConflict.conflictReason(query.normalized, file.categoryText()) != null) continue
            if (MemoryEntityScope.conflictReason(query, file) != null) continue
            if (missingStrictProperty(file, query)) continue
            merged[path] = RecallCandidate(
                file = file,
                score = (similarity * MemoryVectorIndex.VECTOR_ONLY_SCALE).toInt(),
                stage = MemoryVectorIndex.VECTOR_STAGE,
                reasons = listOf(MemoryVectorIndex.reasonOf(similarity)),
            )
        }
        return merged.values.toList()
    }

    /** 严格属性（价格/数量/型号/收益/保额/品牌…）在正文里完全没有证据。 */
    private fun missingStrictProperty(file: MemoryFile, query: RecallQuery): Boolean {
        if (query.properties.isEmpty()) return false
        if (query.broad) return false
        return MemoryQueryProperties.missing(file, query)
            .any { it in MemoryQueryProperties.STRICT_PROOF_PROPERTIES }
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

    fun score(file: MemoryFile, query: RecallQuery, weights: RecallWeights = RecallWeights.NONE): RecallCandidate? {
        if (file.isOutdated || file.isDeleted) return null
        if (targetGapReason(file, query) != null) return null
        MemoryCategoryConflict.conflictReason(query.normalized, file.categoryText())?.let { return null }
        MemoryEntityScope.conflictReason(query, file)?.let { return null }
        val heading = file.headingText
        val body = file.recallBody.normalizedRecallText()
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
            val normalizedAlias = alias.trim().normalizedRecallText()
            if (normalizedAlias.length >= 2 && query.normalized.containsRecallLexeme(normalizedAlias)) {
                score += 18
                stage = 1
                reasons += "别名「$alias」"
            }
        }

        // 第二阶段：关键词。命中越稀有的词加分越多，覆盖率也按权重算。
        var headingHits = 0
        var bodyHits = 0
        var covered = 0.0
        for (term in query.allTerms) {
            val weight = (weights.weights[term] ?: 0.0) * if (term in query.expanded) EXPANDED_WEIGHT else 1.0
            val inHeading = heading.containsRecallLexeme(term)
            val inBody = !inHeading && body.containsRecallLexeme(term)
            if (inHeading) {
                headingHits++
                score += 8 + (weight * 8).toInt()
                covered += weight
            } else if (inBody) {
                bodyHits++
                score += 3 + (weight * 3).toInt()
                covered += weight
            }
        }
        // 覆盖率的分母只算用户原话里的词：同义扩展是「额外线索」，用来加分，
        // 不能反过来稀释原话被覆盖的比例，否则打开同义表反而让本来命中的记忆掉出门槛。
        val coverageBase = if (query.expanded.isEmpty()) {
            weights.total
        } else {
            weights.weights.filterKeys { it !in query.expanded }.values.sum()
        }
        val coverage = when {
            coverageBase > 0 -> (covered / coverageBase).coerceAtMost(1.0)
            query.terms.isNotEmpty() -> (headingHits + bodyHits).toDouble() / query.terms.size
            else -> 0.0
        }
        // 标题命中的词有没有在正文里再出现一次。正文命中数 headingHits 已经吃掉同名词，
        // 不能直接拿 bodyHits 当「主题在正文里」的证据；这里直接看同一个词是否两处都有。
        val headingEchoedInBody = query.allTerms.any { term ->
            heading.containsRecallLexeme(term) && body.containsRecallLexeme(term)
        }
        if (headingHits > 0 && stage > 2) stage = 2
        if (headingHits + bodyHits > 0) {
            reasons += "标题命中 $headingHits 个 · 正文命中 $bodyHits 个关键词"
        }

        // 属性约束：问题问的是价格/品牌/版权…，而这条记忆完全没提该类信息时，
        // 只有标题命中（标题本身讲的就是这个主题）才保留；仅正文顺带提到实体的一律丢弃。
        // 这是精度约束，不是猜答案：留下的记忆仍可让模型回答「记得这件事，但没记过价格」。
        val missingProperties = if (query.properties.isEmpty()) {
            emptyList()
        } else {
            MemoryQueryProperties.missing(file, query)
        }
        if (!query.broad && !headingPhraseHit && query.properties.isNotEmpty()) {
            // 严格属性（价格/数量/型号/收益…与品牌）没有「标题命中即保留」的豁免：
            // 记忆里既没有那个数、也没有那个专名，标题再像也答不了。
            if (missingProperties.isNotEmpty() &&
                (headingHits < PROPERTY_HEADING_PROOF ||
                    missingProperties.any { it in MemoryQueryProperties.STRICT_PROOF_PROPERTIES })
            ) {
                return null
            }
        }

        // 主体约束：问的是属性，但整条记忆连问题的主体词都没出现（问「空调是什么牌子」却命中
        // 一篇讲猫粮牌子的笔记），属性证据再齐也是另一件事。主体词来自查询实词，排除属性词本身；
        // 查询没有主体词（如只说「什么牌子」）时不做这条约束。
        if (propertyTopicGap(file, query)) return null

        // 第三阶段：语义近似（中文二元组包含度）与主题扩展
        val fuzzy = if (query.bigrams.isEmpty()) 0.0 else {
            val hits = if (query.bigrams.size <= 64) {
                query.bigrams.count { heading.containsHanGram(it) || body.containsHanGram(it) }
            } else {
                val grams = cjkBigrams(heading + " " + body)
                query.bigrams.count { it in grams }
            }
            hits.toDouble() / query.bigrams.size
        }
        if (fuzzy >= 0.25) {
            score += (fuzzy * 26).toInt()
            if (stage > 2) stage = 2
            reasons += "中文二元组重合 ${(fuzzy * 100).toInt()}%"
        }

        // 主题通道：查询用的是上位词（乐器/棋类/外语/干果），记忆写的是具体说法（木吉他/
        // 国际象棋/日语/扁桃仁）时，二元组没有交集、字面近似也够不上，任何阈值都救不回来。
        // 双向判定：查询要有该主题的说法，记忆要有该主题的具体证据，缺一边都不算命中——
        // 所以「问了但记忆里没写」仍然召回不到，泛相关记忆不会因此被塞进上下文。
        val conceptHits = MemoryLexicon.conceptsInMemory(heading + " " + body, query.concepts)
        if (conceptHits.isNotEmpty()) {
            score += minOf(conceptHits.size, 2) * CONCEPT_HIT_SCORE
            if (stage > 2) stage = 2
            reasons += "主题匹配 " + conceptHits.take(3).joinToString("/") { MemoryLexicon.labelOf(it) }
        }

        val specific = score > 0
        // 宽泛问题：没有具体命中时，用重要程度与近期更新兜底，而不是机械要求两个关键词
        if (!specific && query.broad) {
            val bonus = recencyBonus(file.updatedAt)
            if (file.importance >= 3 || bonus >= 2) {
                return RecallCandidate(
                    file = file,
                    score = 10 + file.importance * 2 + bonus,
                    stage = 4,
                    reasons = listOfNotNull(
                        "广泛问题：按重要程度与最近更新召回",
                        "重要程度 ${file.importance}".takeIf { file.importance > 0 },
                    ),
                )
            }
            return null
        }

        // 相关性门槛：短语/别名命中，或查询里「有区分度的词」被覆盖到 45% 以上，
        // 或标题命中加一个正文佐证，或正文两处命中，或语义近似够高。
        // 用加权覆盖率替代「数命中个数」，短问法不再因为切出来的词少而被整条丢掉；
        // 实词汉字覆盖不到 40% 的，即使二元组命中也不当作相关（短语/别名直命中、语义近似高可豁免）。
        val sparse = query.terms.size <= 6
        // stage == 1 就是「整句短语或别名命中」，与显式重算短语命中等价
        val relevant = stage == 1 ||
            coverage >= 0.45 ||
            headingHits >= 1 && headingHits + bodyHits >= 2 ||
            bodyHits >= 2 ||
            fuzzy >= 0.35 ||
            conceptHits.isNotEmpty() ||
            // 问的是属性、这条记忆又确实写了该属性（如「调休三个月内用掉」答的就是期限），
            // 标题也点名了同一个主题时，不该因为正文没再重复属性词就整条丢掉。
            // 只在「属性证据齐全 + 标题命中」同时成立时放行，正文顺带提到实体的记忆仍按原门槛处理。
            (query.properties.isNotEmpty() && missingProperties.isEmpty() &&
                headingHits >= 1 && headingEchoedInBody) ||
            // 属性就是答案本身：问「深蹲从多少重量开始」，记忆只写「从空杆练起」，
            // 没有数字、也没有「重量」二字，但重量问题已经被回答。这里要求查询的实词
            // 真的落在记忆里（bodyHits ≥ 1）且该属性证据齐全，覆盖率不参与，
            // 避免把只有主题词的泛相关笔记放进来。
            (query.properties.isNotEmpty() && missingProperties.isEmpty() && bodyHits >= 1)
        if (!relevant || score < if (sparse) SPARSE_MIN_SCORE else MIN_SCORE) return null
        // 关键词强命中也要看实词覆盖：二元组会跨词边界误命中（「狗几个月大」→「下个月房租」）。
        // 只拦「分数本来就低」的命中：标题/正文多处命中（score 高）不受影响，避免短问法被整条丢掉。
        if (query.contentChars.size >= 3 && weights.charTotal > 0.0 && stage != 1 && fuzzy < 0.35 &&
            conceptHits.isEmpty()
        ) {
            val charCoverage = query.contentChars
                .filter { heading.contains(it) || body.contains(it) }
                .sumOf { weights.charWeights[it] ?: 0.0 } / weights.charTotal
            if (charCoverage < CONTENT_CHAR_MIN_COVERAGE && score < STRONG_CHAR_GATE_MIN_SCORE) return null
        }

        score += file.importance * 3
        if (file.importance > 0) reasons += "重要程度 ${file.importance}"
        val recency = recencyBonus(file.updatedAt)
        score += recency
        if (recency > 0) reasons += "最近更新"

        return RecallCandidate(file, score, stage, reasons)
    }

    /**
     * 弱命中：够不上相关性门槛，但查询词确实被覆盖了一部分。
     * 只在一份都没命中时兜底，最多给两条，避免「记忆库里明明有相关笔记却一条都召回不到」。
     */
    /**
     * 品牌/价格这类「答在另一个东西上」最容易误召回：查询的主体词（空调、猫粮）必须真的出现在
     * 记忆里。只对 BRAND/PRICE 启用，且查询本身没有主体词时直接放行；「牙是不是该去洗了，哪家来着」
     * 这种口语问法问的是 ENTITY，不在此列。
     */
    private fun propertyTopicGap(file: MemoryFile, query: RecallQuery): Boolean {
        if (query.anchorTerms.isEmpty()) return false
        if (query.properties.none { it == MemoryProperty.BRAND || it == MemoryProperty.PRICE }) return false
        val heading = file.headingText
        val body = file.recallBody.normalizedRecallText()
        return query.anchorTerms.none { heading.containsRecallLexeme(it) || body.containsRecallLexeme(it) }
    }

    fun scoreWeak(file: MemoryFile, query: RecallQuery, weights: RecallWeights = RecallWeights.NONE): RecallCandidate? {
        if (file.isOutdated || file.isDeleted) return null
        if (targetGapReason(file, query) != null) return null
        if (propertyTopicGap(file, query)) return null
        MemoryCategoryConflict.conflictReason(query.normalized, file.categoryText())?.let { return null }
        MemoryEntityScope.conflictReason(query, file)?.let { return null }
        val heading = file.headingText
        val body = file.recallBody.normalizedRecallText()
        var covered = 0.0
        var hits = 0
        var headingHits = 0
        var headingHit = false
        for (term in query.allTerms) {
            val weight = (weights.weights[term] ?: 0.0) * if (term in query.expanded) EXPANDED_WEIGHT else 1.0
            val inHeading = heading.containsRecallLexeme(term)
            val inBody = !inHeading && body.containsRecallLexeme(term)
            if (inHeading || inBody) {
                covered += weight
                hits++
                if (inHeading) {
                    headingHit = true
                    headingHits++
                }
            }
        }
        // 覆盖率的分母只算用户原话里的词：同义扩展是「额外线索」，用来加分，
        // 不能反过来稀释原话被覆盖的比例，否则打开同义表反而让本来命中的记忆掉出门槛。
        val coverageBase = if (query.expanded.isEmpty()) {
            weights.total
        } else {
            weights.weights.filterKeys { it !in query.expanded }.values.sum()
        }
        val coverage = if (coverageBase > 0) (covered / coverageBase).coerceAtMost(1.0) else 0.0
        // 与强命中同一条属性约束：问了价格/品牌…而记忆没提，且标题也没有佐证时，不在兜底里复活。
        if (!query.broad && query.properties.isNotEmpty()) {
            val missing = MemoryQueryProperties.missing(file, query)
            if (missing.isNotEmpty() &&
                (headingHits < PROPERTY_HEADING_PROOF ||
                    missing.any { it in MemoryQueryProperties.STRICT_PROOF_PROPERTIES })
            ) {
                return null
            }
        }
        // 弱命中兜底不能凭单个宽泛词就把一条记忆顶出来：要么标题直接佐证，要么至少两个不同词被覆盖。
        if (hits == 0 || coverage < WEAK_MIN_COVERAGE || (!headingHit && hits < 2)) return null
        // 中文再兜一层实词汉字覆盖：问「医疗险报销比例」时，「医疗险」笔记只覆盖三成实词，
        // 把整条笔记当「可能相关」塞进请求只会污染上下文；覆盖不到的交给空结果。
        if (query.contentChars.size >= 3 && weights.charTotal > 0.0) {
            val matchedChars = query.contentChars.filter { heading.contains(it) || body.contains(it) }
            val charCoverage = matchedChars.sumOf { weights.charWeights[it] ?: 0.0 } / weights.charTotal
            // 命中了一个「稀有实词字」（只在少数记忆里出现过）时豁免覆盖率门槛：
            // 「加字段会不会清库」只有 db 台账带「库」这个稀有字，覆盖率高不起来但确实是它。
            val rareHit = matchedChars.any { (weights.charWeights[it] ?: 0.0) >= weights.maxCharWeight * 0.5 }
            if (charCoverage < WEAK_MIN_CHAR_COVERAGE && !rareHit) return null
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
            if (ch.isHan()) {
                run.append(ch)
            } else {
                flush()
            }
        }
        flush()
        return result
    }

    private fun String.containsHanGram(gram: String): Boolean {
        if (gram.length > 1) return gram in this
        var index = indexOf(gram)
        while (index >= 0) {
            if (getOrNull(index - 1)?.isHan() != true && getOrNull(index + 1)?.isHan() != true) return true
            index = indexOf(gram, index + 1)
        }
        return false
    }

    private fun Char.isHan(): Boolean = Character.UnicodeScript.of(code) == Character.UnicodeScript.HAN
}

/** 过滤原因统计，用于“为什么这轮只有 3 条”。 */
/**
 * 类别冲突判定用的整条文本：标题、别名、正文放在一起看。
 * 别名很重要——用户常把「车险」写成别名挂在重疾险文件上，冲突判定必须看得到它。
 */
internal fun MemoryFile.categoryText(): String =
    listOf(headingText, aliases.joinToString(" "), recallBody).joinToString(" ")

internal fun MemoryFile.filteringReason(query: RecallQuery): String? = when {
    isDeleted -> "已删除"
    isOutdated -> "已过时"
    else -> null
}

/** 候选的可见标题、描述和别名；存储路径不是语义证据，显式读取仍使用路径。 */
internal val MemoryFile.headingText: String
    get() = listOf(title, description, aliases.joinToString(" "))
        .joinToString(" ").normalizedRecallText()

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
