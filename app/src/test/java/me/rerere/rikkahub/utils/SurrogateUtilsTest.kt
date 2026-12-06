package me.rerere.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 移植上游 71628886 的写入侧清理用例。读取侧的损坏修复/跳过节点不在本轮范围。
 */
class SurrogateUtilsTest {

    /** 模拟 SQLite 的 UTF-16 → UTF-8 转换：遇到代理字符就把下一个码元当低位代理拼起来，不做校验 */
    private fun simulateSqliteRoundTrip(text: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i].code
            if (c in 0xD800..0xDFFF && i + 1 < text.length) {
                val c2 = text[i + 1].code
                val cp = (c2 and 0x3FF) + ((c and 0x3F) shl 10) + (((c and 0x3C0) + 0x40) shl 10)
                out.appendCodePoint(cp)
                i += 2
            } else {
                out.append(text[i])
                i++
            }
        }
        return out.toString()
    }

    private fun encode(text: String) = JsonInstant.encodeToString(listOf(text))

    @Test
    fun `replaceLoneSurrogates keeps json intact through sqlite`() {
        val text = "a\uD83D\" b\uDC5C\\ c😀 d\uD83D"
        val stored = simulateSqliteRoundTrip(encode(text).replaceLoneSurrogates())
        assertEquals(
            listOf("a�\" b�\\ c😀 d�"),
            JsonInstant.decodeFromString<List<String>>(stored)
        )
    }

    @Test
    fun `replaceLoneSurrogates returns same instance when clean`() {
        val text = "hello 👜🐢 世界"
        assertSame(text, text.replaceLoneSurrogates())
    }

    @Test
    fun `replaceLoneSurrogates replaces only unpaired surrogates`() {
        assertEquals("a�b😀c", "a\uD83Db😀c".replaceLoneSurrogates())
        assertEquals("�", "\uDC5C".replaceLoneSurrogates())
    }
}
