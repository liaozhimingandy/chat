package com.aim.core.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkOpenStrategyTest {

    private fun target(url: String, forceExternal: Boolean = false): LinkTarget =
        LinkOpenStrategy.resolve(url, forceExternal)

    @Test
    fun `http and https go to in-app browser`() {
        assertTrue(target("https://example.com/a?b=1#c") is LinkTarget.Browser)
        assertTrue(target("http://example.com") is LinkTarget.Browser)
        assertEquals("https://example.com/a?b=1#c", (target("https://example.com/a?b=1#c") as LinkTarget.Browser).url)
    }

    @Test
    fun `third party domain still opens in app browser`() {
        val t = target("https://some-random-vendor.net/docs")
        assertTrue(t is LinkTarget.Browser)
    }

    @Test
    fun `www prefix is upgraded to https`() {
        assertEquals("https://www.example.com", (target("www.example.com") as LinkTarget.Browser).url)
    }

    @Test
    fun `force external keeps url but switches to system`() {
        val t = target("https://example.com/x", forceExternal = true)
        assertTrue(t is LinkTarget.External)
        assertEquals("https", (t as LinkTarget.External).scheme)
    }

    @Test
    fun `tel mailto geo go to system apps`() {
        assertEquals("tel", (target("tel:+8613800000000") as LinkTarget.External).scheme)
        assertEquals("mailto", (target("mailto:a@b.com?subject=hi") as LinkTarget.External).scheme)
        assertEquals("geo", (target("geo:22.54,114.05?q=22.54,114.05(Tower)") as LinkTarget.External).scheme)
    }

    @Test
    fun `script and local file schemes are blocked`() {
        listOf(
            "javascript:alert(1)",
            "file:///data/data/com.alsoapp.aim/databases/aim.db",
            "content://com.android.providers.media.documents/document/1",
            "data:text/html;base64,PHNjcmlwdD4=",
            "about:blank",
        ).forEach { url ->
            val t = target(url)
            assertTrue("$url 应被拒绝", t is LinkTarget.Blocked)
        }
    }

    @Test
    fun `empty and oversized urls are blocked`() {
        assertTrue(target("   ") is LinkTarget.Blocked)
        assertTrue(target("https://a.com/" + "x".repeat(5000)) is LinkTarget.Blocked)
        assertTrue(target("not a url") is LinkTarget.Blocked)
        assertTrue(target("https://") is LinkTarget.Blocked)
    }

    @Test
    fun `control characters are stripped before scheme check`() {
        val t = target("java\nscript:alert(1)")
        assertTrue("换行拼接应被识别并拒绝", t is LinkTarget.Blocked)
    }

    @Test
    fun `intent without package or with non http target is blocked`() {
        val noPackage = "intent://example.com#Intent;scheme=https;end"
        assertTrue(target(noPackage) is LinkTarget.Blocked)

        val nonHttp = "intent://x#Intent;scheme=file;package=com.example;end"
        assertTrue(target(nonHttp) is LinkTarget.Blocked)

        val ok = "intent://example.com/path#Intent;scheme=https;package=com.example.app;end"
        assertTrue(target(ok) is LinkTarget.External)
    }
}
