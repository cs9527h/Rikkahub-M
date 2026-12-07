package me.rerere.rikkahub.data.dailyquote

import java.util.Locale

/**
 * 每日一句的「两行」长度契约。
 *
 * 抽屉里这句用的排版是 `labelMedium`（12sp），在 320dp 窄屏上文本区宽度约 180dp：
 * 一个汉字约 12dp（相当于 2 个显示宽度单位），一个拉丁字母约 6dp（1 个单位）。
 * 因此「正常字号两行」等价于 **显示宽度 ≤ 56 个单位**，中文约 24 字、拉丁约 56 字符。
 *
 * 这里只做度量与兜底收敛；正常路径是提示词直接要求模型写这么短（见 [DailyQuotePrompt.direction]）。
 * 截断永远停在整句 / 分句 / 词边界，不会切半个字、半个词，也不会切坏代理对。
 */
internal object DailyQuoteLength {
    /** 两行文本的显示宽度预算（单位见 [displayUnits]）。 */
    const val MAX_UNITS = 56

    /** 内容过短通常意味着模型只吐了半句，值得重试一次。 */
    const val MIN_CONTENT_CHARS = 6

    private const val ZH_MAX_CHARS = 24
    private const val JA_KO_MAX_CHARS = 26
    private const val OTHER_MAX_CHARS = 56

    private val SENTENCE_ENDINGS = charArrayOf('。', '！', '？', '!', '?', '.', '…', '；', ';')
    private val CLAUSE_ENDINGS = charArrayOf('，', ',', '、', '：', ':', '—', '-', '·')

    private val CN_NAME = "Chinese"
    private val JA_NAME = "Japanese"
    private val KO_NAME = "Korean"

    fun isCjkLanguage(language: String): Boolean {
        val lang = language.lowercase(Locale.ROOT)
        return lang.startsWith("zh") || lang.startsWith("ja") || lang.startsWith("ko")
    }

    /** 提示词里给出的字数上限：中文 24、日韩 26、其他按显示宽度约 56 字符。 */
    fun maxCharsFor(language: String): Int {
        val lang = language.lowercase(Locale.ROOT)
        return when {
            lang.startsWith("zh") -> ZH_MAX_CHARS
            lang.startsWith("ja") || lang.startsWith("ko") -> JA_KO_MAX_CHARS
            else -> OTHER_MAX_CHARS
        }
    }

    /** 提示词里出现的语言名，用于「用某语言写」这一行。 */
    fun languageName(language: String): String {
        val lang = language.lowercase(Locale.ROOT)
        return when {
            lang.startsWith("zh") -> CN_NAME
            lang.startsWith("ja") -> JA_NAME
            lang.startsWith("ko") -> KO_NAME
            lang.startsWith("ru") -> "Russian"
            lang.startsWith("de") -> "German"
            lang.startsWith("ar") -> "Arabic"
            lang.startsWith("th") -> "Thai"
            else -> "English"
        }
    }

    /** 去掉标点与空白后的「有意义字数」：中文的 12～24 字按这个口径计数。 */
    fun contentCharCount(text: String): Int {
        var count = 0
        var index = 0
        while (index < text.length) {
            val codePoint = Character.codePointAt(text, index)
            if (isCounted(codePoint)) count += 1
            index += Character.charCount(codePoint)
        }
        return count
    }

    /** 只有字母、数字（含汉字）才计入字数；标点、空白、emoji 都不算。 */
    private fun isCounted(codePoint: Int): Boolean = Character.isLetterOrDigit(codePoint)

    /**
     * 估算显示宽度：CJK / 假名 / 谚文 / 全角符号按 2 个单位，其余按 1。
     * 代理对（emoji 等）按 2 个单位计，且按一个码点处理，避免被拆成两半。
     */
    fun displayUnits(text: String): Int {
        var units = 0
        var index = 0
        while (index < text.length) {
            val codePoint = Character.codePointAt(text, index)
            units += if (isWide(codePoint)) 2 else 1
            index += Character.charCount(codePoint)
        }
        return units
    }

    /** 正常字号下是否已经能放进两行。 */
    fun fitsTwoLines(text: String): Boolean = displayUnits(text) <= MAX_UNITS

    /**
     * 是否已经符合契约：显示宽度 ≤ [MAX_UNITS]，且 CJK 语言的字数 ≤ [maxCharsFor]。
     * 两个上限同时成立才算合格，中文的「12～24 字」与「两行」因此不会互相打架。
     */
    fun isWithinContract(text: String, language: String): Boolean =
        fitsTwoLines(text) && contentCharCount(text) <= maxCharsFor(language)

    /** 收敛到契约内；已经合格就原样返回。 */
    fun enforce(text: String, language: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return trimmed
        if (isWithinContract(trimmed, language)) return trimmed

        // 1) 尽量停在整句：取预算内最后一个句末标点；万一停在逗号处，把逗号也去掉。
        val sentenceCut = cutAfterLast(trimmed, SENTENCE_ENDINGS, language)
            ?.trimEnd(*CLAUSE_ENDINGS, ' ')
        if (!sentenceCut.isNullOrBlank()) return sentenceCut

        // 2) 退回分句：逗号、顿号这类停顿处，至少语义是完整的一段。
        val clauseCut = cutAfterLast(trimmed, CLAUSE_ENDINGS, language)?.trimEnd(*CLAUSE_ENDINGS, ' ')
        if (!clauseCut.isNullOrBlank()) return clauseCut

        // 3) 最后按词（拉丁）或字（CJK）边界；CJK 不再切标点尾巴。
        return if (isCjkLanguage(language)) {
            takeWithinBudget(trimmed, language).trimEnd(*SENTENCE_ENDINGS, *CLAUSE_ENDINGS, ' ')
        } else {
            val byWord = takeWithinBudget(trimmed, language)
            val lastSpace = byWord.lastIndexOf(' ')
            if (lastSpace > 0) byWord.substring(0, lastSpace).trimEnd(*CLAUSE_ENDINGS, ' ')
            else byWord.trimEnd(*CLAUSE_ENDINGS, ' ')
        }
    }

    /** 预算内最后一个句末/分句标点之后的前缀；没有则返回 null。 */
    private fun cutAfterLast(text: String, endings: CharArray, language: String): String? {
        val limit = walkWithinBudget(text, language)
        var lastEnd = -1
        for (index in 1..limit) {
            if (text[index - 1] in endings) lastEnd = index
        }
        if (lastEnd <= 0) return null
        return text.substring(0, lastEnd).trim()
    }

    /** 按显示宽度与字数双预算截取前缀，绝不切开代理对。 */
    private fun takeWithinBudget(text: String, language: String): String =
        text.substring(0, walkWithinBudget(text, language))

    /** 返回在双预算内、且按码点对齐的前缀长度。 */
    private fun walkWithinBudget(text: String, language: String): Int {
        val maxChars = maxCharsFor(language)
        var units = 0
        var chars = 0
        var index = 0
        while (index < text.length) {
            val codePoint = Character.codePointAt(text, index)
            val width = if (isWide(codePoint)) 2 else 1
            if (units + width > MAX_UNITS) break
            val counted = isCounted(codePoint)
            if (counted && chars + 1 > maxChars) break
            index += Character.charCount(codePoint)
            units += width
            if (counted) chars += 1
        }
        return index
    }

    private fun isWide(codePoint: Int): Boolean = when {
        // CJK 统一表意文字、兼容表意文字、CJK 标点
        codePoint in 0x2E80..0x4DBF -> true
        codePoint in 0x4E00..0x9FFF -> true
        codePoint in 0xF900..0xFAFF -> true
        codePoint in 0xFF00..0xFF60 -> true
        codePoint in 0xFFE0..0xFFE6 -> true
        // 平假名、片假名、谚文
        codePoint in 0x3040..0x30FF -> true
        codePoint in 0xAC00..0xD7A3 -> true
        // emoji：屏幕上占一个大字宽，按 2 个单位计，避免「30 个表情算 30 单位」的误判
        codePoint in 0x1F300..0x1FAFF -> true
        else -> false
    }
}
