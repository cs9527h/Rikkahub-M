package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.ai.tools.findForbiddenMemoryContent
import java.text.Normalizer
import java.util.Locale

/**
 * RM-032：一条「值得长期记住的信息」到底长什么样。
 *
 * 自动提取有两个入口，一个是后台整理 agent（[me.rerere.rikkahub.data.ai.MemoryConsolidator]），
 * 一个是历史提取任务（[HistoryMemoryManager] 的候选）。两个入口都会拿到模型给的一句话，但模型
 * 经常把「帮我查一下天气」「这个怎么写？」「谢谢」这类东西当成事实交上来，写进记忆库以后每轮
 * 召回都会带上，用户还得手动删。
 *
 * 这里把「值不值得记」做成纯函数，不联网、不看数据库、不依赖 Android，所以能直接被 JVM 用例覆盖：
 * 同样的输入永远同一判定，判定失败时给出稳定的原因码，方便统计「为什么这条没写进去」。
 *
 * 判定**只**看这一条文本本身和调用方给的已有事实键，不做语义猜测：
 * - 拒绝：空、太短、没有来源证据、问句、寒暄、临时任务、虚构/引用、凭据、重复；
 * - 保留：其余。是否和已有记忆冲突/合并交给 [MemoryTriageEngine]，那条规则本来就更敏感。
 */
enum class MemoryDropReason(val label: String) {
    EMPTY("空内容"),
    TOO_SHORT("太短，没有可复用的信息"),
    NO_EVIDENCE("缺少来源证据"),
    CONTRADICTS_EVIDENCE("和原文的数值、时间或否定关系冲突"),
    QUESTION_ONLY("是问题，不是事实"),
    FILLER_ONLY("只有寒暄或填充词"),
    TRANSIENT_TASK("临时任务，不是长期信息"),
    FICTIONAL("虚构、设定或引用内容"),
    SECRET("包含凭据或证件类内容"),
    META_COMMENTARY("只是对话过程描述，不是长期事实"),
    DUPLICATE("和已有的记忆重复"),
}

/** 待判定的一条事实。[evidence] 为空表示调用方没有原文可比对（例如整理 agent 自己写的行）。 */
data class MemoryFactInput(
    val fact: String,
    val evidence: String = "",
    val category: String = "",
    val subject: String = "",
)

data class MemoryFactVerdict(
    /** 归一化后的事实键，和记忆库里的 `- [stated] ...` 行可以直接比对 */
    val key: String,
    val keep: Boolean,
    val reason: MemoryDropReason? = null,
    /** 归一化后的正文，写库时用这一份，避免多余空白 */
    val text: String = "",
) {
    val dropped: Boolean get() = !keep
}

data class MemoryGateResult(
    val kept: List<MemoryFactVerdict>,
    val dropped: List<MemoryFactVerdict>,
    val filteredBody: String? = null,
) {
    val droppedByReason: Map<MemoryDropReason, Int>
        get() = dropped.mapNotNull { it.reason }.groupingBy { it }.eachCount()
}

object MemoryValueGate {
    const val MIN_FACT_CHARS = 8
    const val MAX_FACT_CHARS = 600
    const val MIN_EVIDENCE_CHARS = 4

    /** 只有寒暄、确认、应答的句子；整句落在里面就不值得记。 */
    private val fillerOnly = setOf(
        "谢谢", "好的", "好", "嗯", "嗯嗯", "收到", "明白了", "知道了", "可以", "行", "ok", "okay",
        "thanks", "thank you", "got it", "sure", "yes", "no", "你好", "在吗", "早上好", "晚安",
        "没问题", "辛苦了", "辛苦你了", "谢谢你", "麻烦你了", "太棒了", "不错", "哈哈哈", "笑死",
    )

    /** 以这些开头的是让助手去做事的指令，做完就没有价值；不是用户的长期状态。 */
    private val transientPrefix = Regex(
        "^(帮我|帮忙|请你?帮|请给我|替我|你帮我|麻烦帮|麻烦你帮|能不能帮|可以帮|给我想|" +
            // 「给我总结一下」是任务，但「给我留下的印象」是陈述，所以「给我」只接动词时才判成任务
            "给我(?=查|看|找|写|改|翻译|总结|生成|整理|列|算|做|说|讲))",
    )

    /** 虚构、设定、引用：这类内容写进记忆会在以后的对话里被当成真实偏好。 */
    private val fictionMarkers = listOf(
        "角色扮演", "扮演", "小说里", "剧本", "设定里", "故事里", "假如我是", "如果我是一个",
        "写一段", "续写", "编一个", "假设场景", "roleplay", "in character",
    )

    /** 句子出现在引用里（整句被引号包住）时不算用户陈述。 */
    private val wrappedInQuotes = Regex("^[\"“'‘「『].*[\"”'’」』]$", RegexOption.DOT_MATCHES_ALL)

    /**
     * 对话过程描述：记「用户问过什么」没有长期价值，真正要记的是问题背后的事实。
     * 只匹配句首的言语行为，避免把「我问过房东，他说下周修」这类仍然包含事实的句子误杀。
     */
    private val metaCommentary = Regex(
        "^(用户|助手|助理|模型)(当时)?(问|询问|说|表示|提到|感谢|回复|回答|发送|发来|要求|解释|说明|介绍|总结)|" +
            "^(本轮|这次对话|本次对话|这一轮)[^，。；,;]{0,6}(问|询问|说|表示|提到|感谢|回复|回答)",
    )

    private fun isMetaCommentary(text: String): Boolean =
        metaCommentary.containsMatchIn(text)

    /**
     * 问句判定：句末问号、句末「吗/呢」，或句子里带疑问词。
     *
     * 长期记忆里不该出现「数据库版本是多少」这种句子：它没有陈述任何事实，写进去以后每轮召回
     * 都会带上一条没人能用的问句。疑问词表只收明确的提问用法，避免把「不管什么时候」这类
     * 陈述句误判成问句。
     */
    private val questionMarkers = listOf(
        "是多少", "是什么", "是什么鬼", "怎么办", "怎么样", "怎么用", "怎么改", "怎么写", "怎么做",
        "为什么", "如何", "是否", "多少", "哪个", "哪些", "哪位", "哪里", "哪儿", "谁", "能不能",
        "可不可以", "有没有", "要不要", "会不会", "是不是", "什么",
    )

    private fun looksLikeQuestion(text: String): Boolean {
        if (text.endsWith("?") || text.endsWith("？")) return true
        val body = text.removeSuffix("。")
        if (body.endsWith("吗") || body.endsWith("呢")) return true
        // 以疑问词开头，无论长短都是问句。
        val startsQuestion = listOf(
            "有没有", "是否", "能不能", "可不可以", "要不要", "会不会", "是不是",
            "多少", "几个", "几号", "几点", "几天", "几年", "怎么", "为什么", "如何", "哪个", "哪些", "哪位", "哪里", "哪儿", "谁", "什么",
        )
        if (startsQuestion.any { body.startsWith(it) }) return true
        // 疑问词出现在句子中间时，只有短句才按问句处理：
        // 「点菜前必须确认有没有花生成分」是陈述，不是问句。
        return body.length <= 18 && questionMarkers.any { it in body }
    }

    fun judge(input: MemoryFactInput, storedKeys: Set<String> = emptySet()): MemoryFactVerdict {
        val text = input.fact.cleanFact()
        val key = factKey(text)
        if (text.isEmpty()) return MemoryFactVerdict(key, keep = false, reason = MemoryDropReason.EMPTY)
        // 寒暄和问句比长度更能说明「这不是事实」：「谢谢，辛苦你了」只有 6 个字，
        // 但把它记成「太短」会让用户以为系统差点记下了什么。
        if (isFillerOnly(text)) {
            return MemoryFactVerdict(key, keep = false, reason = MemoryDropReason.FILLER_ONLY, text = text)
        }
        // 「用户问我明天天气怎么样」既像问句又像元叙述；先按对话过程描述丢弃，原因码更准确。
        if (isMetaCommentary(text)) {
            return MemoryFactVerdict(key, keep = false, reason = MemoryDropReason.META_COMMENTARY, text = text)
        }
        if (looksLikeQuestion(text)) {
            return MemoryFactVerdict(key, keep = false, reason = MemoryDropReason.QUESTION_ONLY, text = text)
        }
        // 事实正文不保留句末标点：同一句话加不加句号在记忆库里的写法要一致，否则读回来像两条。
        val fact = text.trimEnd { it in "。.!！?？" }
        if (fact.length !in MIN_FACT_CHARS..MAX_FACT_CHARS) {
            return MemoryFactVerdict(key, keep = false, reason = MemoryDropReason.TOO_SHORT, text = fact)
        }
        if (input.evidence.isNotBlank() && input.evidence.trim().length < MIN_EVIDENCE_CHARS) {
            return MemoryFactVerdict(key, keep = false, reason = MemoryDropReason.NO_EVIDENCE, text = fact)
        }
        val forbidden = findForbiddenMemoryContent(fact) ?: findForbiddenMemoryContent(input.evidence)
        if (forbidden != null) {
            return MemoryFactVerdict(key, keep = false, reason = MemoryDropReason.SECRET, text = fact)
        }
        if (fact.count { it.isLetterOrDigit() } < 6) {
            return MemoryFactVerdict(key, keep = false, reason = MemoryDropReason.TOO_SHORT, text = fact)
        }
        if (transientPrefix.containsMatchIn(text)) {
            return MemoryFactVerdict(key, keep = false, reason = MemoryDropReason.TRANSIENT_TASK, text = fact)
        }
        if (isFictional(text)) {
            return MemoryFactVerdict(key, keep = false, reason = MemoryDropReason.FICTIONAL, text = fact)
        }
        if (input.evidence.isNotBlank() && MemoryConflictDetector.hasContradiction(fact, input.evidence)) {
            return MemoryFactVerdict(key, keep = false, reason = MemoryDropReason.CONTRADICTS_EVIDENCE, text = fact)
        }
        if (key in storedKeys) {
            return MemoryFactVerdict(key, keep = false, reason = MemoryDropReason.DUPLICATE, text = fact)
        }
        return MemoryFactVerdict(key, keep = true, text = fact)
    }

    /** 批量判定：批内重复（大小写/标点/全半角不同，或只差几个虚词）只保留第一条。 */
    fun judgeAll(inputs: List<MemoryFactInput>, storedKeys: Set<String> = emptySet()): MemoryGateResult {
        val seen = storedKeys.toMutableSet()
        val seenFacts = mutableListOf<String>()
        val kept = mutableListOf<MemoryFactVerdict>()
        val dropped = mutableListOf<MemoryFactVerdict>()
        for (input in inputs) {
            val verdict = judge(input, seen)
            if (verdict.keep) {
                if (seenFacts.any { nearDuplicate(it, verdict.text) }) {
                    dropped += verdict.copy(keep = false, reason = MemoryDropReason.DUPLICATE)
                    continue
                }
                seen += verdict.key
                seenFacts += verdict.text
                kept += verdict
            } else {
                dropped += verdict
            }
        }
        return MemoryGateResult(kept, dropped)
    }

    /**
     * 近似重复：归一化后字符二元组重合度 ≥ 0.9，且数字/否定极性一致。
     *
     * 只处理「同一句话换了几个虚词」的情况；数字不同或一正一反交给冲突检测，
     * 不能在这里静默判成重复。
     */
    private fun nearDuplicate(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length < 6 || b.length < 6) return false
        val na = MemoryConflictDetector.normalize(a)
        val nb = MemoryConflictDetector.normalize(b)
        if (na == nb) return true
        val similarity = maxOf(
            MemoryConflictDetector.similarity(na, nb),
            MemoryConflictDetector.containment(na, nb),
        )
        if (similarity < 0.85) return false
        val numbersA = MemoryConflictDetector.numbers(a).sorted()
        val numbersB = MemoryConflictDetector.numbers(b).sorted()
        if (numbersA != numbersB) return false
        return MemoryConflictDetector.hasNegation(a) == MemoryConflictDetector.hasNegation(b)
    }

    /**
     * 判定一行准备写进记忆文件的文本。
     *
     * 记忆文件的正文是 `- [stated] 一句话`，后面可能跟着一条 `<!-- history-source ... -->`
     * 来源注释；注释本身不参与判定，判定的是那句话。
     */
    fun judgeMemoryLine(line: String, storedKeys: Set<String> = emptySet()): MemoryFactVerdict {
        val fact = line.trim()
            .removePrefix("- [stated] ")
            .removePrefix("- ")
            .substringBefore("<!--")
            .trim()
        return judge(MemoryFactInput(fact = fact, evidence = ""), storedKeys)
    }

    /**
     * 判定一段准备新建的正文：去掉 frontmatter、来源注释、空行和标题标记后，
     * 剩下的每一行事实都按 [judgeMemoryLine] 判一次。
     *
     * 保留原有 Markdown 结构，移除丢弃的行。后续行也与本次已保留的事实去重。
     */
    fun judgeBody(body: String, storedKeys: Set<String> = emptySet()): MemoryGateResult {
        val lines = body.lines()
        val first = lines.indexOfFirst { it.isNotBlank() }
        val frontmatterEnd = if (lines.getOrNull(first)?.trim() == "---") {
            lines.indices.firstOrNull { it > first && lines[it].trim() == "---" } ?: -1
        } else -1
        val seen = storedKeys.toMutableSet()
        val kept = mutableListOf<MemoryFactVerdict>()
        val dropped = mutableListOf<MemoryFactVerdict>()
        val keptFacts = mutableListOf<String>()
        val filtered = lines.filterIndexed { index, line ->
            val text = line.trim()
            if (index <= frontmatterEnd || text.isEmpty() || text.startsWith('#') || text.startsWith("<!--")) {
                true
            } else {
                val verdict = judgeMemoryLine(text, seen)
                when {
                    !verdict.keep -> {
                        dropped += verdict
                        false
                    }
                    // 批内近似重复（只差虚词/标点）只保留第一条，与 judgeAll 同一口径。
                    keptFacts.any { nearDuplicate(it, verdict.text) } -> {
                        dropped += verdict.copy(keep = false, reason = MemoryDropReason.DUPLICATE)
                        false
                    }
                    else -> {
                        seen += verdict.key
                        keptFacts += verdict.text
                        kept += verdict
                        true
                    }
                }
            }
        }
        return MemoryGateResult(kept, dropped, if (dropped.isEmpty()) body else filtered.joinToString("\n"))
    }

    private fun isFillerOnly(text: String): Boolean {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .trim { it.isWhitespace() || it in "。.!！?？~～,，、;；:：" }
        if (normalized in fillerOnly) return true
        // 「好的谢谢」「收到，谢谢」：去掉标点后整句都在寒暄词表里
        val stripped = normalized.replace(Regex("""[\s。.!！?？~～,，、;；:：]+"""), " ")
        val tokens = stripped.split(' ').filter { it.isNotBlank() }
        return tokens.isNotEmpty() && tokens.all { it in fillerOnly }
    }

    private fun isFictional(text: String): Boolean {
        if (wrappedInQuotes.matches(text)) return true
        val lowered = text.lowercase(Locale.ROOT)
        return fictionMarkers.any { it in lowered }
    }
}

/**
 * 一个记忆文件正文里已经记过的事实键。
 *
 * 自动写入前用它挡重复：同一句话换个大小写、全半角或句末标点，[factKey] 会归一成同一个键。
 */
fun statedFactKeys(body: String): Set<String> = body.lineSequence()
    .filter { it.startsWith("- [stated] ") }
    .map { factKey(it.removePrefix("- [stated] ")) }
    .toSet()
