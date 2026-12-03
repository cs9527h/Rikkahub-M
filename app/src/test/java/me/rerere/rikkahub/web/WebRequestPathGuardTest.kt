package me.rerere.rikkahub.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-067：请求目标的穿越形态判定。
 *
 * 这是 `/api/files/path/{...}` 与静态前端共同的入参闸：Ktor 只对路径做一轮百分号解码，
 * `%252e%252e` 到了处理器里还是字面量 `%2e%2e`，因此判定必须在纯函数里反复解码，
 * 而不是依赖框架的解析结果。
 */
class WebRequestPathGuardTest {

    @Test
    fun `plain paths and lookalike names are not traversal`() {
        listOf(
            "/",
            "/index.html",
            "/assets/index-abc.js",
            "/api/files/path/upload/photo.png",
            "/api/files/path/images/2026/11/a.png",
            // 只有整段等于 `..` 才算穿越；名字里带点号是合法的
            "/api/files/path/upload/a..b.png",
            "/api/files/path/upload/v1.2.3/notes.txt",
        ).forEach { path ->
            assertFalse("$path 不该被判定为穿越", WebRequestPathGuard.isTraversalBearing(path))
        }
    }

    @Test
    fun `literal dot dot segments are traversal`() {
        listOf(
            "..",
            "../",
            "../datastore/settings.json",
            "/upload/../datastore/settings.json",
            "/upload/../../database/app.db",
            "/a/..",
        ).forEach { path ->
            assertTrue("$path 应判定为穿越", WebRequestPathGuard.isTraversalBearing(path))
        }
    }

    @Test
    fun `single percent encoded traversal is traversal`() {
        listOf(
            "%2e%2e/datastore/settings.json",
            "/upload/%2e%2e/%2e%2e/datastore/settings.json",
            // 大写与混合大小写都要认
            "/upload/%2E%2E/datastore/settings.json",
            "/upload/%2E%2e/datastore/settings.json",
            // 编码后的分隔符
            "/upload%2f%2e%2e%2fdatastore%2fsettings.json",
        ).forEach { path ->
            assertTrue("$path 应判定为穿越", WebRequestPathGuard.isTraversalBearing(path))
        }
    }

    @Test
    fun `double and triple encoded traversal is traversal`() {
        listOf(
            "%252e%252e/datastore/settings.json",
            "/upload/%252e%252e/%252e%252e/datastore/settings.json",
            "/upload%252f%252e%252e%252fdatastore%252fsettings.json",
            "/%25252e%25252e/datastore/settings.json",
        ).forEach { path ->
            assertTrue("$path 应判定为穿越", WebRequestPathGuard.isTraversalBearing(path))
        }
    }

    @Test
    fun `backslashes nul and control characters are rejected`() {
        listOf(
            "\\..\\datastore\\settings.json",
            "upload\\..\\..\\datastore\\settings.json",
            "/a%5c..%5cb",
            "upload/a\u0000b.png",
            "upload/a\u0001b.png",
            "upload/a\u007fb.png",
        ).forEach { path ->
            assertTrue("$path 应被拒绝", WebRequestPathGuard.isTraversalBearing(path))
        }
    }

    @Test
    fun `invalid escapes are kept literally instead of being dropped`() {
        // 非法转义不能被静默吞掉：`%zz` 原样保留，不能被解成空串后绕过判定
        assertEquals("/a%zz/b", WebRequestPathGuard.decodePercentEncoding("/a%zz/b"))
        assertEquals("/a%2/b", WebRequestPathGuard.decodePercentEncoding("/a%2/b"))
        assertEquals("/a b", WebRequestPathGuard.decodePercentEncoding("/a%20b"))
        // `+` 在路径里是普通字符，不能按表单规则解成空格
        assertEquals("/a+b", WebRequestPathGuard.decodePercentEncoding("/a+b"))
        assertFalse(WebRequestPathGuard.isTraversalBearing("/a%zz/b"))
    }

    @Test
    fun `empty target is not traversal`() {
        assertFalse(WebRequestPathGuard.isTraversalBearing(""))
    }
}
