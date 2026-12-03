package me.rerere.rikkahub.web

import io.ktor.http.HttpStatusCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * RM-067：`/api/files/path/{...}` 的路径安全（越权 = 不存在）。
 *
 * 这些用例直接打 [resolveWebFile] / [orThrow] / [webContentTypeFor]：路由只负责「调解析 → 写响应」，
 * 所有判定都在纯函数里，因此 CI 的 JVM 单测（`:app:testGithubDebugUnitTest`）可以真跑，
 * 不需要模拟器、不需要 Ktor、不需要 Android Context。
 *
 * 覆盖面：`..` 字面量、URL 编码 `%2e%2e`、双重/三重编码、绝对路径、反斜杠、NUL/控制字符、
 * 符号链接逃逸（出 filesDir 与进入私有目录两种）、目录请求（不能变成目录列表）、
 * 正常文件仍可下载、以及并发下结果稳定。
 */
class WebFilePolicyTest {
    @get:Rule
    val temp = TemporaryFolder()

    /** 造一棵最小的私有目录树：用户内容目录 + 私有目录（datastore / database）。 */
    private fun seedFilesDir(name: String = "files"): File {
        val filesDir = temp.newFolder(name)
        File(filesDir, "upload").mkdirs()
        File(filesDir, "upload/photo.png").writeText("PNG-BYTES")
        File(filesDir, "images/2026/11").mkdirs()
        File(filesDir, "images/2026/11/a.png").writeText("A")
        File(filesDir, "avatars").mkdirs()
        File(filesDir, "avatars/user.png").writeText("AVATAR")
        File(filesDir, "datastore").mkdirs()
        File(filesDir, "datastore/settings.json").writeText("""{"webServerAccessPassword":"secret"}""")
        File(filesDir, "database").mkdirs()
        File(filesDir, "database/app.db").writeText("SQLITE")
        File(filesDir, "outside.txt").writeText("NOT-SERVED")
        return filesDir
    }

    private fun rejected(filesDir: File, path: String?) =
        assertTrue("$path 应被拒绝", resolveWebFile(filesDir, path) is WebFileResolution.Rejected)

    private fun served(filesDir: File, path: String): File {
        val resolution = resolveWebFile(filesDir, path)
        assertTrue("$path 应可读，实际 $resolution", resolution is WebFileResolution.Serveable)
        return (resolution as WebFileResolution.Serveable).file
    }

    @Test
    fun `normal files inside allowed folders are served`() {
        val filesDir = seedFilesDir()
        assertEquals("PNG-BYTES", served(filesDir, "upload/photo.png").readText())
        assertEquals("A", served(filesDir, "images/2026/11/a.png").readText())
        assertEquals("AVATAR", served(filesDir, "avatars/user.png").readText())
    }

    @Test
    fun `dot dot segments cannot escape the data dir`() {
        val filesDir = seedFilesDir()
        listOf(
            "..",
            "../",
            "../outside.txt",
            "../datastore/settings.json",
            "upload/../../datastore/settings.json",
            "upload/..",
            "upload/../datastore/settings.json",
            "./upload/photo.png",
        ).forEach { rejected(filesDir, it) }
    }

    @Test
    fun `percent encoded traversal is rejected`() {
        val filesDir = seedFilesDir()
        listOf(
            "%2e%2e/datastore/settings.json",
            "%2E%2E/datastore/settings.json",
            "upload/%2e%2e/%2e%2e/datastore/settings.json",
            "upload%2f%2e%2e%2f%2e%2e%2fdatastore%2fsettings.json",
        ).forEach { rejected(filesDir, it) }
    }

    @Test
    fun `double and triple encoded traversal is rejected`() {
        val filesDir = seedFilesDir()
        // Ktor 对 `{path...}` 只解一轮：`%252e%252e` 到这里是字面量 `%2e%2e`，
        // 只做字符串 contains("..") 的旧校验会放行。三层解码必须把它还原成 `..` 再拒绝。
        listOf(
            "%252e%252e%252fdatastore%252fsettings.json",
            "upload/%252e%252e/%252e%252e/datastore/settings.json",
            "%25252e%25252e/datastore/settings.json",
        ).forEach { rejected(filesDir, it) }
    }

    @Test
    fun `absolute paths and backslashes are rejected`() {
        val filesDir = seedFilesDir()
        listOf(
            "/etc/passwd",
            "/data/data/me.rerere.rikkahub/files/datastore/settings.json",
            "//upload/photo.png",
            "/upload/photo.png",
            "upload\\photo.png",
            "upload\\..\\..\\datastore\\settings.json",
        ).forEach { rejected(filesDir, it) }
    }

    @Test
    fun `private folders outside the whitelist are rejected`() {
        val filesDir = seedFilesDir()
        listOf(
            "datastore/settings.json",
            "database/app.db",
            "outside.txt",
            "a.bin",
        ).forEach { rejected(filesDir, it) }
    }

    @Test
    fun `nul and control characters in the path are rejected`() {
        val filesDir = seedFilesDir()
        listOf(
            "upload/a\u0000b.png",
            "upload/\u0001photo.png",
            "images/\u007fa.png",
        ).forEach { rejected(filesDir, it) }
    }

    @Test
    fun `symlinks pointing outside the data dir are rejected`() {
        val filesDir = seedFilesDir()
        val outside = temp.newFolder("outside-root")
        File(outside, "secret.txt").writeText("secret")
        val link = File(filesDir, "images/escape")
        assumeTrue(
            "当前文件系统不支持符号链接",
            runCatching {
                java.nio.file.Files.createSymbolicLink(link.toPath(), outside.toPath())
                true
            }.getOrDefault(false),
        )

        rejected(filesDir, "images/escape/secret.txt")
        // 同一个白名单目录里的真实文件不受影响
        assertEquals("A", served(filesDir, "images/2026/11/a.png").readText())
    }

    @Test
    fun `symlinks into another private folder are rejected`() {
        val filesDir = seedFilesDir()
        val link = File(filesDir, "images/private")
        assumeTrue(
            "当前文件系统不支持符号链接",
            runCatching {
                java.nio.file.Files.createSymbolicLink(link.toPath(), File(filesDir, "datastore").toPath())
                true
            }.getOrDefault(false),
        )

        // 规范化后仍落在 filesDir 内，单看前缀会放行；首段白名单必须再挡一次。
        rejected(filesDir, "images/private/settings.json")
        // 指向普通文件本身的符号链接：只要规范化后仍在白名单目录内就还能读
        val fileLink = File(filesDir, "images/alias.png")
        assumeTrue(
            "当前文件系统不支持符号链接",
            runCatching {
                java.nio.file.Files.createSymbolicLink(fileLink.toPath(), File(filesDir, "upload/photo.png").toPath())
                true
            }.getOrDefault(false),
        )
        assertEquals("PNG-BYTES", served(filesDir, "images/alias.png").readText())
    }

    @Test
    fun `directory requests are rejected instead of listed`() {
        val filesDir = seedFilesDir()
        listOf(
            "upload",
            "upload/",
            "images",
            "images/2026",
            "images/2026/11/",
            "datastore",
        ).forEach { rejected(filesDir, it) }
    }

    @Test
    fun `blank and missing path parameters are rejected`() {
        val filesDir = seedFilesDir()
        rejected(filesDir, null)
        rejected(filesDir, "")
    }

    @Test
    fun `every rejection is the same not found response`() {
        val filesDir = seedFilesDir()
        val hostile = listOf(
            "../datastore/settings.json",
            "%252e%252e/datastore/settings.json",
            "/etc/passwd",
            "datastore/settings.json",
            "upload/does-not-exist.png",
            "images",
        )
        val messages = hostile.map { path ->
            val error = runCatching { resolveWebFile(filesDir, path).orThrow() }.exceptionOrNull()
            val notFound = error as? NotFoundException
            assertNotNull("$path 必须是 NotFoundException，实际 $error", notFound)
            assertEquals("$path 必须是 404", HttpStatusCode.NotFound, notFound!!.status)
            notFound.message
        }
        // 越权与不存在必须给出同一句话，否则状态码/正文就成了目录枚举的旁路信号。
        assertEquals(1, messages.toSet().size)
        assertEquals("File not found", messages.first())
    }

    @Test
    fun `serveable file passes through orThrow`() {
        val filesDir = seedFilesDir()
        assertEquals("PNG-BYTES", resolveWebFile(filesDir, "upload/photo.png").orThrow().readText())
    }

    @Test
    fun `concurrent resolution is stable and never crosses the allow list`() {
        val filesDir = seedFilesDir()
        val allowed = "upload/photo.png"
        val hostile = listOf(
            "../datastore/settings.json",
            "%252e%252e/datastore/settings.json",
            "datastore/settings.json",
            "images",
            "upload/does-not-exist.png",
        )
        // 8 个线程、每个跑 200 轮：并发的越权请求不能互相污染，也不能出现「偶尔放行」。
        val pool = Executors.newFixedThreadPool(8)
        try {
            val tasks = (1..8).map {
                Callable {
                    repeat(200) {
                        val resolution = resolveWebFile(filesDir, allowed)
                        check(resolution is WebFileResolution.Serveable) { "允许的路径在并发下被拒绝：$resolution" }
                        check(resolution.file.readText() == "PNG-BYTES") { "并发下读到了别的内容" }
                        hostile.forEach { path ->
                            check(resolveWebFile(filesDir, path) is WebFileResolution.Rejected) {
                                "并发下 $path 被放行"
                            }
                        }
                    }
                    true
                }
            }
            pool.invokeAll(tasks).forEach { future -> assertTrue(future.get(60, TimeUnit.SECONDS)) }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `content type prefers the registered mime and falls back to the extension`() {
        // 磁盘名是 UUID，登记过的类型优先
        assertEquals("image/png", webContentTypeFor("5f2a-不相关", "image/png"))
        // 没登记时按扩展名推断，大小写不敏感
        assertEquals("image/jpeg", webContentTypeFor("photo.JPG", null))
        assertEquals("text/plain", webContentTypeFor("notes.txt", null))
        assertEquals("video/mp4", webContentTypeFor("clip.mp4", null))
        assertEquals("application/octet-stream", webContentTypeFor("blob", null))
        assertEquals("application/octet-stream", webContentTypeFor("weird.qqq", null))
        // 空字符串也算「没登记」，不能把空串直接当 Content-Type 写出去
        assertEquals("image/png", webContentTypeFor("photo.png", "  "))
    }

    @Test
    fun `scriptable types resolved from the extension are downgraded to downloads`() {
        // 扩展名推断出的 HTML/SVG/JS 必须和内联策略连通：声明类型正确，但只能下载。
        listOf("page.html", "page.htm", "icon.svg", "app.js", "doc.xml").forEach { name ->
            val contentType = webContentTypeFor(name, null)
            val response = userFileResponse(contentType, name)
            assertEquals("$name 应降级为二进制", "application/octet-stream", response.contentType)
            assertEquals("$name 应改为下载", "attachment", response.disposition)
        }
        val image = userFileResponse(webContentTypeFor("photo.png", null), "photo.png")
        assertEquals("image/png", image.contentType)
        assertEquals("inline", image.disposition)
    }

    @Test
    fun `script extension wins over a non scriptable declared type`() {
        // `.js` 在 webContentTypeFor 里被报成 text/plain（源码要能直接看），
        // 只按 MIME 判定会把它当安全类型内联；扩展名必须兜住这一层。
        assertEquals("text/plain", webContentTypeFor("app.js", null).substringBefore(';').trim())
        assertEquals("application/octet-stream", userFileResponse("text/plain", "app.js").contentType)
        assertEquals("attachment", userFileResponse("text/plain", "app.js").disposition)
        assertEquals("attachment", userFileResponse("text/plain", "bundle.mjs").disposition)
        assertEquals("attachment", userFileResponse("image/png", "trap.svg").disposition)
        // 大小写不敏感，且普通源码扩展名（.ts/.kt）仍可内联查看
        assertEquals("attachment", userFileResponse("text/plain", "PAGE.HTML").disposition)
        assertEquals("inline", userFileResponse("text/plain", "Main.kt").disposition)
        assertEquals("inline", userFileResponse("text/plain", "notes.txt").disposition)
    }
}
