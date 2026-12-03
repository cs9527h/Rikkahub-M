package me.rerere.rikkahub.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * RM-067：Web 文件响应的内联/下载策略与文件名净化。
 *
 * 这些用例不启动 Ktor，只打纯函数；路由层再套一层 `X-Content-Type-Options: nosniff`。
 */
class UserFileResponseTest {
    @Test
    fun `scriptable types are downgraded to downloads`() {
        listOf(
            "text/html",
            "text/html; charset=utf-8",
            "application/xhtml+xml",
            "image/svg+xml",
            "text/XML",
            "application/xml",
            "text/javascript",
            "application/javascript",
            "text/html;charset=UTF-8",
        ).forEach { mime ->
            val response = userFileResponse(mime, "page.bin")
            assertEquals("$mime 应降级为二进制", "application/octet-stream", response.contentType)
            assertEquals("$mime 应改为下载", "attachment", response.disposition)
        }
    }

    @Test
    fun `passive types keep their content type and stay inline`() {
        listOf(
            "image/png",
            "image/jpeg",
            "video/mp4",
            "audio/mpeg",
            "application/pdf",
            "application/json",
            "text/plain",
            "text/markdown",
            "application/zip",
            "application/octet-stream",
        ).forEach { mime ->
            val response = userFileResponse(mime, "file.bin")
            assertEquals(mime, response.contentType)
            assertEquals("inline", response.disposition)
        }
        // charset 之类的参数必须原样保留，否则浏览器会按默认编码解析
        assertEquals("text/plain; charset=utf-8", userFileResponse("text/plain; charset=utf-8", "a.txt").contentType)
    }

    @Test
    fun `blank content type is treated as binary instead of an empty header`() {
        val response = userFileResponse("", "a.bin")
        assertEquals("application/octet-stream", response.contentType)
        assertEquals("attachment", response.disposition)
    }

    @Test
    fun `file names cannot break the disposition header`() {
        val response = userFileResponse("image/png", "evil\"\r\nSet-Cookie: token=1.png")
        assertEquals("inline", response.disposition)
        assertFalse(response.fileName.contains('\r'))
        assertFalse(response.fileName.contains('\n'))
        assertFalse(response.fileName.contains('"'))
        assertEquals("evilSet-Cookie: token=1.png", response.fileName)

        assertEquals("file", userFileResponse("image/png", " \r\n ").fileName)
        assertEquals("聊天记录.zip", userFileResponse("application/zip", "聊天记录.zip").fileName)
        assertEquals("passwd", userFileResponse("image/png", "../../etc/passwd").fileName)
        assertEquals("system32", userFileResponse("image/png", "C:\\windows\\system32").fileName)
    }
}
