package me.rerere.rikkahub.utils

/**
 * 版本号按“数值大小”比较，而不是按字符串或上报人数。
 *
 * 统计接口返回的是 JSON 对象，键顺序没有语义；直接遍历会出现 1.2.8 排在 1.2.18
 * 前面的情况。这里按数字段比较，1.2.18 > 1.2.8，1.2.0 > 1.2，非数字段忽略大小写。
 * 无法解析成数字的键（例如 unknown）排在纯数字版本之后。
 */
internal fun compareVersionNames(a: String, b: String): Int {
    val left = versionTokens(a)
    val right = versionTokens(b)
    val common = minOf(left.size, right.size)
    for (index in 0 until common) {
        val x = left[index]
        val y = right[index]
        val xn = x.toLongOrNull()
        val yn = y.toLongOrNull()
        val result = when {
            xn != null && yn != null -> xn.compareTo(yn)
            xn != null -> 1
            yn != null -> -1
            else -> x.compareTo(y, ignoreCase = true)
        }
        if (result != 0) return result
    }
    if (left.size != right.size) return left.size.compareTo(right.size)
    return a.compareTo(b, ignoreCase = true)
}

/** 版本分布按版本号从新到旧；同版本再按实例数降序。 */
internal fun sortVersionsByVersion(
    values: List<Pair<String, Long>>,
): List<Pair<String, Long>> = values.sortedWith { a, b ->
    val byVersion = compareVersionNames(b.first, a.first)
    if (byVersion != 0) byVersion else b.second.compareTo(a.second)
}

private val VERSION_TOKEN = Regex("\\d+|\\D+")

private fun versionTokens(value: String): List<String> =
    VERSION_TOKEN.findAll(value.trim()).map { it.value }.toList()
