package me.rerere.rikkahub.web

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * RM-067：Web 文件接口的路径安全。
 *
 * 这些用例直接打 `isTraversalSafeRelativePath` / `isWebReadableFile`，不启动 Ktor、不依赖 Android
 * Context —— 校验逻辑与路由分离后，CI 里能真正跑起来，而不是只写在文档里。
 */
class WebPathSafetyTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `plain relative paths are accepted`() {
        assertTrue(isTraversalSafeRelativePath("upload/photo.jpg"))
        assertTrue(isTraversalSafeRelativePath("images/2026/11/a.png"))
    }

    @Test
    fun `traversal and absolute paths are rejected`() {
        listOf(
            "..",
            "../",
            "../settings.json",
            "upload/../../datastore/settings.json",
            "upload/..",
            "/upload/photo.jpg",
            "//upload/photo.jpg",
            "/etc/passwd",
            "",
        ).forEach { path ->
            assertFalse("应拒绝 $path", isTraversalSafeRelativePath(path))
        }
    }

    @Test
    fun `only user content folders are web readable`() {
        val filesDir = temp.newFolder("files")
        listOf("upload", "avatars", "images", "media_creation", "tool_outputs").forEach { folder ->
            java.io.File(filesDir, "$folder/a.bin").apply {
                parentFile?.mkdirs()
                writeText("x")
            }
            assertTrue("$folder 应可读", isWebReadableFile(filesDir, "$folder/a.bin"))
        }
        // datastore 存着设置与 Web 访问口令，绝不能通过 HTTP 读到
        java.io.File(filesDir, "datastore/settings.json").apply {
            parentFile?.mkdirs()
            writeText("{}")
        }
        assertFalse(isWebReadableFile(filesDir, "datastore/settings.json"))
        assertFalse(isWebReadableFile(filesDir, "database/app.db"))
        assertFalse(isWebReadableFile(filesDir, "a.bin"))
    }

    @Test
    fun `canonical check blocks escapes that survive the segment check`() {
        val filesDir = temp.newFolder("files2")
        val outside = temp.newFolder("outside")
        java.io.File(outside, "secret.txt").writeText("secret")

        // 真实存在的符号链接：白名单目录下的链接指向私有目录之外，必须被规范化前缀挡住
        val link = java.io.File(filesDir, "images/link")
        link.parentFile?.mkdirs()
        val created = try {
            java.nio.file.Files.createSymbolicLink(link.toPath(), outside.toPath())
            true
        } catch (_: Throwable) {
            false // 某些文件系统（或权限）不支持符号链接，跳过这一条即可
        }
        assumeTrue("当前文件系统不支持符号链接", created)

        assertFalse(isWebReadableFile(filesDir, "images/link/secret.txt"))
    }
}
