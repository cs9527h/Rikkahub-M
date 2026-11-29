package me.rerere.rikkahub.web.routes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-067：`/api/ai-icon` 是唯一未鉴权的路由，回退 SVG 由用户可控的助手名生成。
 * 名称首个字符可能是 `<`、`&`，必须转义，否则等于允许在响应里注入标记。
 */
class FallbackSvgTest {
    private val textBody = Regex("""<text[^>]*>([^<]*)</text>""")

    private fun renderedText(svg: String): String {
        val match = textBody.find(svg) ?: error("SVG 里没有 <text> 内容：$svg")
        return match.groupValues[1]
    }

    @Test
    fun `markup characters in the name are escaped`() {
        val svg = buildFallbackSvg("<script>alert(1)</script>")
        assertEquals("&lt;", renderedText(svg))
        assertTrue("响应里不得出现未转义的标签", !svg.contains("<script"))
    }

    @Test
    fun `ampersand and quotes are escaped`() {
        assertEquals("&amp;", renderedText(buildFallbackSvg("&co")))
        assertEquals("&quot;", renderedText(buildFallbackSvg("\"q")))
        assertEquals("&apos;", renderedText(buildFallbackSvg("'a")))
        assertEquals("&gt;", renderedText(buildFallbackSvg(">b")))
    }

    @Test
    fun `blank name falls back to a plain letter`() {
        assertEquals("A", renderedText(buildFallbackSvg("   ")))
    }

    @Test
    fun `ordinary names keep their first letter uppercased`() {
        assertEquals("R", renderedText(buildFallbackSvg("rikka")))
        assertEquals("李", renderedText(buildFallbackSvg("李鱼")))
    }
}
