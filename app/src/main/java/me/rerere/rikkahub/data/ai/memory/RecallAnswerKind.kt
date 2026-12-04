package me.rerere.rikkahub.data.ai.memory

/** Explicit requests for a value need evidence of that kind in the note. */
internal enum class RecallAnswerKind(request: String, evidence: String) {
    CLOCK(
        "几点(?:钟|半)?(?!建议|意见|原因|说明)|what time|at what hour",
        "(?<![0-9])(?:[01]?[0-9]|2[0-3])[:：][0-5][0-9](?![0-9])|" +
            "[0-9零〇一二两三四五六七八九十]+点(?:钟|半|[0-9零〇一二三四五六七八九十]+分)?|" +
            "\\b[0-9]{1,2}\\s*(?:a\\.?m\\.?|p\\.?m\\.?)\\b",
    ),
    DATE(
        "哪[天日]|(?:星期|周)几|几月几号|what (?:day|date)|which day",
        "(?:星期|周)[一二三四五六日天]|[0-9一二三四五六七八九十]+月[0-9一二三四五六七八九十]+[日号]?|" +
            "\\b[0-9]{1,4}[-/][0-9]{1,2}[-/][0-9]{1,4}\\b|" +
            "\\b(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|today|tomorrow|yesterday)\\b|今天|明天|昨天|后天|前天",
    ),
    DURATION(
        "多久|多长时间|how long|how many (?:minutes|hours|days|weeks|months|years)",
        "[0-9零〇一二两三四五六七八九十百几半]+\\s*(?:秒|分钟|小时|个?钟头|天|周|个?月|年)|" +
            "\\b(?:[0-9]+(?:\\.[0-9]+)?|one|two|three|half an?)\\s*(?:seconds?|minutes?|hours?|days?|weeks?|months?|years?)\\b",
    ),
    PRICE(
        "多少钱|什么价(?:格|位)?|how much (?:does|did|is|was|would|will)|what(?:'s| is) the (?:price|cost)",
        "(?:[$€£¥]\\s*[0-9]+|[0-9零〇一二两三四五六七八九十百千万半]+\\s*(?:元|块钱|美元|欧元|英镑|日元|yuan|dollars?|euros?|pounds?))|" +
            "免费|免票|无费用|\\b(?:free of charge|at no cost)\\b",
    );

    private val requestPattern = Regex(request)
    private val evidencePattern = Regex(evidence)

    fun isSupportedBy(text: String): Boolean = evidencePattern.containsMatchIn(text)

    companion object {
        fun requestedBy(query: String): List<RecallAnswerKind> = entries.filter { it.requestPattern.containsMatchIn(query) }
    }
}
