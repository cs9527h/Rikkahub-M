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
    /** 去掉功能字后的中文二元组：跨词边界的噪音比整句二元组少，用于加权近似覆盖 */
    val contentBigrams: Set<String> = emptySet(),
    /** 查询里的英文/数字词元：中文覆盖度算不到它们，单独计一档 */
    val latinTerms: Set<String> = emptySet(),
    /** 查询要的是哪一类取值（时间/数量/人物/地点），用于「问了却没记」的精度过滤 */
    val answerShapes: Set<AnswerShape> = emptySet(),
    /** 查询问到的通用主题（乐器、棋类、外语…）；记忆必须给出该主题下的具体说法才命中 */
    val concepts: Set<String> = emptySet(),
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
    /** 查询内容二元组（去功能字）的区分度权重。 */
    val bigramWeights: Map<String, Double> = emptyMap(),
    /** 每个内容二元组命中了多少份记忆。 */
    val bigramDocumentFrequency: Map<String, Int> = emptyMap(),
    /** 本次扫描的记忆份数：给「整库都没出现过的查询词」一个满分权重。 */
    val documentCount: Int = 0,
) {
    val total: Double = weights.values.sum()
    val charTotal: Double = charWeights.values.sum()
    /** 最高的实词字权重，用来判断某次命中是不是「稀有实词」 */
    val maxCharWeight: Double = charWeights.values.maxOrNull() ?: 0.0

    /** 整库都没出现过的词按满分权重计：它最有区分度，命中不了说明这条记忆没有主体。 */
    val unseenWeight: Double = if (documentCount > 0) ln(1.0 + documentCount) else 0.0

    fun charWeight(ch: Char): Double = charWeights[ch] ?: unseenWeight

    fun bigramWeight(bigram: String): Double = bigramWeights[bigram] ?: unseenWeight

    fun termWeight(term: String): Double = weights[term] ?: unseenWeight

    /** 只出现在少数记忆里的内容二元组：命中了才算「确实讲到同一个词」。 */
    fun isRareBigram(bigram: String): Boolean {
        val hits = bigramDocumentFrequency[bigram] ?: return false
        return hits <= maxOf(1, documentCount / 4)
    }

    companion object {
        val NONE = RecallWeights(emptyMap())

        /** 分页扫描时只累计文档频率，不保留整库正文。 */
        fun ofCounts(
            total: Int,
            documentFrequency: Map<String, Int>,
            charDocumentFrequency: Map<Char, Int> = emptyMap(),
            queryCharacterCount: Int = charDocumentFrequency.size,
            bigramDocumentFrequency: Map<String, Int> = emptyMap(),
        ): RecallWeights {
            if (total <= 0) return NONE
            // 整库都没出现过的字不可能是证据，权重记 0：既不能给候选加分，也不能把分母灌大。
            val charWeights = charDocumentFrequency.mapValues { (_, hits) ->
                if (hits <= 0) 0.0 else ln(1.0 + total.toDouble() / hits)
            }.filterValues { it > 0.0 }
            val bigramWeights = bigramDocumentFrequency.mapValues { (_, hits) ->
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
                bigramWeights,
                bigramDocumentFrequency,
                total,
            )
        }

        fun of(files: Iterable<MemoryFile>, query: RecallQuery): RecallWeights {
            if (query.allTerms.isEmpty() && query.contentChars.isEmpty() && query.contentBigrams.isEmpty()) return NONE
            var count = 0
            val df = HashMap<String, Int>(query.allTerms.size)
            val charDf = HashMap<Char, Int>(query.contentChars.size)
            val bigramDf = HashMap<String, Int>(query.contentBigrams.size)
            for (file in files) {
                count++
                val text = file.headingText + " " + file.recallBody.normalizedRecallText()
                for (term in query.allTerms) {
                    if (text.containsRecallLexeme(term)) df[term] = (df[term] ?: 0) + 1
                }
                for (ch in query.contentChars) {
                    if (text.indexOf(ch) >= 0) charDf[ch] = (charDf[ch] ?: 0) + 1
                }
                for (bigram in query.contentBigrams) {
                    if (text.indexOf(bigram) >= 0) bigramDf[bigram] = (bigramDf[bigram] ?: 0) + 1
                }
            }
            return ofCounts(count, df, charDf, query.contentChars.size, bigramDf)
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

    /** 覆盖度里内容二元组的权重：二元组比单字更能证明「是同一个词」，但换说法时命中率低，不能压过单字。 */
    private const val CONTENT_BIGRAM_WEIGHT = 1.4
    /** 命中写在标题/描述里时，证据强度更高（标题就是这条记忆的主题）。 */
    private const val HEADING_COVERAGE_BOOST = 1.25
    /** 覆盖度对排序的放大：只调名次，不单独决定准入，避免把无关记忆顶过门槛。 */
    private const val COVERAGE_SCORE_SCALE = 16.0
    /**
     * 额外准入的加权覆盖度下限。
     *
     * 只给「词面条件差一点、但覆盖度确实高」的换说法问句开一条缝；门槛刻意高于原有
     * 45% 词覆盖率，并且必须同时命中库里少见的查询二元组，防止只撞几个通用字的记忆混进来。
     */
    private const val COVERAGE_RESCUE_FLOOR = 0.55
    /** 弱命中兜底的最低加权覆盖度：低于它只是撞了几个通用字，宁可这轮空结果。 */
    private const val WEAK_SEM_FLOOR = 0.30
    /** 弱命中不要求稀有二元组证据所需的更高覆盖度 */
    private const val STRONG_WEAK_SEM = 0.50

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
            contentBigrams = contentBigramsOf(normalized),
            latinTerms = terms.filterTo(LinkedHashSet()) { term ->
                term.all { ch -> ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' }
            },
            answerShapes = MemoryQueryShapes.of(normalized),
            concepts = concepts,
        )
    }

    /**
     * 只保留两侧都是实词汉字的二元组。
     *
     * 整句 [cjkBigrams] 会把「的时」「候大」「多少」这类跨词、跨分句的组合也算成证据，
     * 它们在任何记忆里都可能命中，反而把真正稀有的内容词稀释掉。覆盖度打分用这一份更干净的集合。
     */
    private fun contentBigramsOf(normalized: String): Set<String> {
        val out = LinkedHashSet<String>()
        val run = StringBuilder()
        fun flush() {
            if (run.length >= 2) {
                for (i in 0 until run.length - 1) {
                    val left = run[i]
                    val right = run[i + 1]
                    if (left in functionChars || right in functionChars) continue
                    out += run.substring(i, i + 2)
                    if (out.size >= 24) break
                }
            }
            run.setLength(0)
        }
        for (ch in normalized) {
            if (Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.HAN && ch !in functionChars) {
                run.append(ch)
            } else {
                flush()
            }
        }
        flush()
        return out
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
        // 关键词一条都没命中：先用「实词字面近似」补一次。中文换说法常常只共享部分汉字
        // （「换机油」↔「该换油了」、「暑期班」↔「暑假班」），二元组切分对不上，但字面覆盖仍然成立。
        // 只有覆盖足够高、且至少两个实词对得上才补，避免把泛相关笔记顶进来。
        val semantic = semanticCandidates(files, query, weights)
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

    fun score(file: MemoryFile, query: RecallQuery, weights: RecallWeights = RecallWeights.NONE): RecallCandidate? {
        if (file.isOutdated || file.isDeleted) return null
        if (targetGapReason(file, query) != null) return null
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
            return null
        }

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
        val sem = semanticCoverage(file, query, weights)
        // 覆盖度救援只开一条很窄的缝：既有词面条件都够不上、但查询的实词确实大部分落在
        // 这条记忆里，并且命中了库里少见的查询二元组（显著词），才算相关。
        val rareBigramEvidence = query.contentBigrams.any { bigram ->
            weights.isRareBigram(bigram) && (heading.contains(bigram) || body.contains(bigram))
        }
        val rescued = sem >= COVERAGE_RESCUE_FLOOR && rareBigramEvidence
        val relevant = stage == 1 ||
            coverage >= 0.45 ||
            headingHits >= 1 && headingHits + bodyHits >= 2 ||
            bodyHits >= 2 ||
            fuzzy >= 0.35 ||
            conceptHits.isNotEmpty() ||
            rescued
        if (!relevant || score < if (sparse) SPARSE_MIN_SCORE else MIN_SCORE) return null
        // 关键词强命中也要看实词覆盖：二元组会跨词边界误命中（「狗几个月大」→「下个月房租」）。
        // 只拦「分数本来就低」的命中：标题/正文多处命中（score 高）不受影响，避免短问法被整条丢掉。
        if (query.contentChars.size >= 3 && weights.charTotal > 0.0 && stage != 1 && fuzzy < 0.35 &&
            conceptHits.isEmpty() && !rescued
        ) {
            val charCoverage = query.contentChars
                .filter { heading.contains(it) || body.contains(it) }
                .sumOf { weights.charWeights[it] ?: 0.0 } / weights.charTotal
            if (charCoverage < CONTENT_CHAR_MIN_COVERAGE && score < STRONG_CHAR_GATE_MIN_SCORE) return null
        }
        // 加权覆盖只影响排序名次：换说法但确实同一件事的记忆排得更靠前，不改变谁能进结果。
        if (sem > 0.0) {
            score += (sem * COVERAGE_SCORE_SCALE).toInt()
            reasons += "加权覆盖 ${(sem * 100).toInt()}%"
        }
        if (rescued) reasons += "显著二元组佐证"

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
    fun scoreWeak(file: MemoryFile, query: RecallQuery, weights: RecallWeights = RecallWeights.NONE): RecallCandidate? {
        if (file.isOutdated || file.isDeleted) return null
        if (targetGapReason(file, query) != null) return null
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
        if (!query.broad && headingHits < PROPERTY_HEADING_PROOF && query.properties.isNotEmpty() &&
            MemoryQueryProperties.missing(file, query).isNotEmpty()
        ) return null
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
        // 弱命中再加一道加权覆盖：低于兜底下限说明只是撞了几个通用字（「吉他调音」↔ 孩子课表），
        // 塞进上下文只会把预算花在另一个主题上；宁可这轮空结果。
        // 覆盖度够高（换说法但确实在讲同一件事）时不必强求稀有二元组；只是「撞了一个词」不行。
        val sem = semanticCoverage(file, query, weights)
        if (sem < WEAK_SEM_FLOOR) return null
        val rareBigramEvidence = query.contentBigrams.any { bigram ->
            weights.isRareBigram(bigram) && (heading.contains(bigram) || body.contains(bigram))
        }
        if (!rareBigramEvidence && sem < STRONG_WEAK_SEM) return null
        val score = 6 + (coverage * 10).toInt() + (sem * 8).toInt() + file.importance * 3
        return RecallCandidate(
            file = file,
            score = score,
            stage = 5,
            reasons = listOf(
                "弱命中：查询词覆盖 ${(coverage * 100).toInt()}%",
                "加权覆盖 ${(sem * 100).toInt()}%",
            ),
        )
    }

    /**
     * 加权覆盖度：查询里的实词（单字 + 内容二元组 + 英文词元）有多大比例落在这一条记忆里。
     *
     * 为什么不用「命中了几个二元组」：中文换说法时二元组几乎必然对不上（「助眠」对「睡前」、
     * 「辛辣」对「辣」），而实词汉字往往还保留一部分。于是：
     * - 单字负责「换说法也能沾到边」；内容二元组负责「确实是同一个词」，权重按 [CONTENT_BIGRAM_WEIGHT] 放大；
     * - 每个词的权重按 IDF 算，整库都没出现过的词按满分计入分母——问的东西不存在时必须扣分，
     *   否则只剩「的、是、多少」这类套话重叠的记忆也会拿到高覆盖度；
     * - 命中标题/描述的按 [HEADING_COVERAGE_BOOST] 加权：标题就是这条记忆的主题。
     *
     * 返回值是 0~1 的连续分。它只用于排序与弱命中兜底的门槛，不单独决定强命中准入。
     */
    internal fun semanticCoverage(file: MemoryFile, query: RecallQuery, weights: RecallWeights): Double {
        val hasTokens = query.contentChars.isNotEmpty() || query.contentBigrams.isNotEmpty() ||
            query.latinTerms.isNotEmpty()
        if (!hasTokens || weights.documentCount <= 0) return 0.0
        val heading = file.headingText
        val body = file.recallBody.normalizedRecallText()
        var numerator = 0.0
        var denominator = 0.0
        for (ch in query.contentChars) {
            val weight = weights.charWeight(ch)
            if (weight <= 0.0) continue
            denominator += weight
            when {
                heading.indexOf(ch) >= 0 -> numerator += weight * HEADING_COVERAGE_BOOST
                body.indexOf(ch) >= 0 -> numerator += weight
            }
        }
        for (bigram in query.contentBigrams) {
            val weight = weights.bigramWeight(bigram) * CONTENT_BIGRAM_WEIGHT
            if (weight <= 0.0) continue
            denominator += weight
            when {
                heading.contains(bigram) -> numerator += weight * HEADING_COVERAGE_BOOST
                body.contains(bigram) -> numerator += weight
            }
        }
        for (term in query.latinTerms) {
            val weight = weights.termWeight(term)
            if (weight <= 0.0) continue
            denominator += weight
            when {
                heading.containsRecallLexeme(term) -> numerator += weight * HEADING_COVERAGE_BOOST
                body.containsRecallLexeme(term) -> numerator += weight
            }
        }
        if (denominator <= 0.0) return 0.0
        return (numerator / denominator).coerceIn(0.0, 1.0)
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
