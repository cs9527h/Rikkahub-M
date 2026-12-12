package me.rerere.rikkahub.ui.pages.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrowserUrlPolicyTest {
    @Test
    fun addsHttpsAndKeepsHttp() {
        assertEquals("https://example.com", BrowserUrlPolicy.normalize("example.com"))
        assertEquals("https://example.com/a?b=1", BrowserUrlPolicy.normalize(" https://example.com/a?b=1 "))
        assertEquals("http://10.0.0.2:8080", BrowserUrlPolicy.normalize("http://10.0.0.2:8080"))
        assertEquals("about:blank", BrowserUrlPolicy.normalize("about:blank"))
    }

    @Test
    fun rejectsLocalAndScriptSchemes() {
        assertNull(BrowserUrlPolicy.normalize("file:///sdcard/secret"))
        assertNull(BrowserUrlPolicy.normalize("content://com.example/data"))
        assertNull(BrowserUrlPolicy.normalize("javascript:alert(1)"))
        assertNull(BrowserUrlPolicy.normalize("intent://scan"))
        assertNull(BrowserUrlPolicy.normalize("https:///no-host"))
    }

    @Test
    fun extractsHostForTabLabels() {
        assertEquals("example.com", BrowserUrlPolicy.hostOf("https://example.com/x"))
        assertEquals("", BrowserUrlPolicy.hostOf("bad"))
    }

    @Test
    fun extractsCookieNamesForSiteCleanup() {
        assertEquals(listOf("a", "b"), BrowserSessionPolicy.cookieNames("a=1; b=2; a=3"))
        assertEquals(emptyList<String>(), BrowserSessionPolicy.cookieNames(""))
        assertEquals(listOf("sid"), BrowserSessionPolicy.cookieNames("sid=abc=def; broken; =x; bad name=1"))
    }
}
