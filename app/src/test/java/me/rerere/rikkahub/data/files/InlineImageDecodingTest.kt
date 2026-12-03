package me.rerere.rikkahub.data.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

/**
 * RM-062：Provider 返回的内联图片不可解码时不能再崩。
 *
 * 这里只测不依赖 `BitmapFactory` 的字节层；位图解码失败的兜底在
 * `decodeInlineImage` 里，由聊天渲染与相册保存的真实路径覆盖。
 */
class InlineImageDecodingTest {

    private val pngBytes = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
    )

    @Test
    fun `裸 base64 可以解码`() {
        val encoded = Base64.getEncoder().encodeToString(pngBytes)

        val decoded = FileUtils.decodeInlineImageBytes(encoded)

        assertNotNull(decoded)
        assertEquals(pngBytes.size, decoded!!.size)
    }

    @Test
    fun `data url 前缀会被剥离`() {
        val encoded = Base64.getEncoder().encodeToString(pngBytes)

        val decoded = FileUtils.decodeInlineImageBytes("data:image/png;base64,$encoded")

        assertNotNull(decoded)
        assertEquals(pngBytes.size, decoded!!.size)
    }

    @Test
    fun `非法 base64 返回 null 而不是抛异常`() {
        assertNull(FileUtils.decodeInlineImageBytes("data:image/png;base64,not base64 at all"))
        assertNull(FileUtils.decodeInlineImageBytes("!!!!"))
    }

    @Test
    fun `损坏或截断的 base64 返回 null`() {
        // Provider 流式输出被中断时，常见的就是尾部被截掉、混入控制字符的串。
        assertNull(FileUtils.decodeInlineImageBytes("data:image/png;base64,iVBORw0KGgo-"))
    }

    @Test
    fun `空载荷返回 null`() {
        assertNull(FileUtils.decodeInlineImageBytes(""))
        assertNull(FileUtils.decodeInlineImageBytes("data:image/png;base64,"))
        assertNull(FileUtils.decodeInlineImageBytes("   "))
    }

    @Test
    fun `解码结果为空字节时返回 null`() {
        assertNull(FileUtils.decodeInlineImageBytes(Base64.getEncoder().encodeToString(ByteArray(0))))
    }
}
