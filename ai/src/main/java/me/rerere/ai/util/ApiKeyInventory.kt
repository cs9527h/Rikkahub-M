package me.rerere.ai.util

/**
 * Provider 的多密钥清单。
 *
 * 兼容旧数据：逗号、空格、换行分隔都视为多个 key；保存时统一用换行。
 * 这里只做纯字符串处理，不访问设置或 KeyRoulette，便于 UI 与单测共用。
 */
object ApiKeyInventory {
    fun parse(raw: String): List<String> =
        raw.split(Regex("[\\s,]+"))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

    fun encode(keys: List<String>): String =
        keys.map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString("\n")

    fun add(raw: String, key: String): List<String> {
        val clean = key.trim()
        require(clean.isNotEmpty()) { "API Key 不能为空" }
        require(!clean.any { it.isWhitespace() || it == ',' }) { "API Key 不能包含空白或逗号" }
        return parse(raw) + clean
    }

    fun remove(raw: String, key: String): List<String> = parse(raw).filterNot { it == key }

    /** 只露出首尾各 4 位，短 key 完全隐藏。 */
    fun mask(key: String): String = when {
        key.length <= 8 -> "****"
        else -> "${key.take(4)}…${key.takeLast(4)}"
    }
}
