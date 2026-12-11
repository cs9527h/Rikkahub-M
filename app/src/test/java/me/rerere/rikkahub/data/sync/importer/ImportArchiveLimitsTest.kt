package me.rerere.rikkahub.data.sync.importer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** 有界读取/复制闸门：未超限正常返回，超限立即失败，不物化整段内容。 */
class ImportArchiveLimitsTest {

    @Test fun `text under limit is decoded unchanged`() {
        val body = "{\"hello\":\"世界\"}".toByteArray(Charsets.UTF_8)
        val text = ImportArchiveLimits.readBoundedText(
            ByteArrayInputStream(body),
            Charsets.UTF_8,
            maxBytes = body.size.toLong(),
        )
        assertEquals("{\"hello\":\"世界\"}", text)
    }

    @Test fun `text over limit fails before materializing the whole payload`() {
        val body = ByteArray(10_000) { 'a'.code.toByte() }
        val error = assertThrows(IllegalArgumentException::class.java) {
            ImportArchiveLimits.readBoundedText(
                ByteArrayInputStream(body),
                Charsets.UTF_8,
                maxBytes = 4_096,
            )
        }
        assertTrue(error.message?.contains("大小上限") == true)
    }

    @Test fun `copy under limit writes every byte`() {
        val body = ByteArray(2_000) { (it % 256).toByte() }
        val out = ByteArrayOutputStream()
        val copied = ImportArchiveLimits.copyBounded(
            ByteArrayInputStream(body),
            out,
            maxBytes = body.size.toLong(),
        )
        assertEquals(body.size.toLong(), copied)
        assertArrayEquals(body, out.toByteArray())
    }

    @Test fun `copy over limit fails and does not keep the oversized stream`() {
        val body = ByteArray(10_000) { 'b'.code.toByte() }
        val out = ByteArrayOutputStream()
        assertThrows(IllegalArgumentException::class.java) {
            ImportArchiveLimits.copyBounded(ByteArrayInputStream(body), out, maxBytes = 4_096)
        }
    }
}
