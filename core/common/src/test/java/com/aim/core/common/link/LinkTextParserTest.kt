package com.aim.core.common.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkTextParserTest {

    @Test
    fun `detects https url and keeps query and fragment`() {
        val text = "看这个 https://example.com/a/b?x=1&y=%E4%B8%AD#frag 挺好"
        val links = LinkTextParser.findLinks(text)
        assertEquals(1, links.size)
        assertEquals("https://example.com/a/b?x=1&y=%E4%B8%AD#frag", links.first().url)
        assertEquals(text.indexOf("https"), links.first().start)
        assertEquals(text.indexOf(" 挺好"), links.first().end)
    }

    @Test
    fun `strips trailing chinese and english punctuation`() {
        val text = "地址：https://a.com/x）。"
        val links = LinkTextParser.findLinks(text)
        assertEquals(1, links.size)
        assertEquals("https://a.com/x", links.first().url)
    }

    @Test
    fun `www prefix becomes https`() {
        val links = LinkTextParser.findLinks("www.example.com/path")
        assertEquals(1, links.size)
        assertEquals("https://www.example.com/path", links.first().url)
    }

    @Test
    fun `ignores plain text and other schemes`() {
        assertTrue(LinkTextParser.findLinks("这只是一句话，没有链接").isEmpty())
        assertTrue(LinkTextParser.findLinks("tel:13800000000").isEmpty())
        assertTrue(LinkTextParser.findLinks("javascript:alert(1)").isEmpty())
        assertTrue(LinkTextParser.findLinks("file:///etc/passwd").isEmpty())
        assertTrue(LinkTextParser.findLinks("mailto:a@b.com").isEmpty())
    }

    @Test
    fun `detects multiple links in one message`() {
        val links = LinkTextParser.findLinks("https://a.com 和 http://b.cn/p 两个")
        assertEquals(2, links.size)
        assertEquals("https://a.com", links[0].url)
        assertEquals("http://b.cn/p", links[1].url)
    }

    @Test
    fun `does not swallow unbalanced closing paren into url`() {
        val links = LinkTextParser.findLinks("(见 https://wiki.example.com/Foo_(bar))")
        assertEquals(1, links.size)
        assertEquals("https://wiki.example.com/Foo_(bar)", links.first().url)
    }

    @Test
    fun `normalize rejects scheme-less host without www`() {
        assertEquals(null, LinkTextParser.normalize("example.com"))
        // www 前缀保留主机名原样，只补协议
        assertEquals("https://www.example.com", LinkTextParser.normalize("www.example.com"))
        assertEquals(null, LinkTextParser.normalize("ftp://example.com"))
    }
}
