package com.aim.feature.qr.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InviteQrParserTest {
    private val token = "A".repeat(40) + "b_-"
    private val canonical = "https://im.alsoapp.com/invite/$token/"

    @Test
    fun acceptsCanonicalOfficialUrl() {
        val r = InviteQrParser.parse(canonical) as InviteParseResult.Valid
        assertEquals(token, r.token)
        assertEquals(canonical, r.canonicalUrl)
    }

    @Test
    fun acceptsAllOfficialHostsAndNormalizesToImHost() {
        listOf("im.alsoapp.com", "www.alsoapp.com", "aim.alsoapp.com", "alsoapp.com").forEach { host ->
            val r = InviteQrParser.parse("https://$host/invite/$token") as InviteParseResult.Valid
            assertEquals(token, r.token)
            assertEquals(canonical, r.canonicalUrl)
        }
    }

    @Test
    fun acceptsTrailingSlashQueryFragmentAndRelativePath() {
        assertTrue(InviteQrParser.parse("https://im.alsoapp.com/invite/$token/?from=share#x") is InviteParseResult.Valid)
        assertTrue(InviteQrParser.parse("/invite/$token") is InviteParseResult.Valid)
        assertTrue(InviteQrParser.parse("/invite/$token/") is InviteParseResult.Valid)
        assertTrue(InviteQrParser.parse(token) is InviteParseResult.Valid)
    }

    @Test
    fun acceptsUppercaseSchemeAndHost() {
        val r = InviteQrParser.parse("HTTPS://IM.ALSOAPP.COM/invite/$token/")
        assertTrue(r is InviteParseResult.Valid)
        assertEquals(token, (r as InviteParseResult.Valid).token)
    }

    @Test
    fun rejectsLegacyAndInsecureSchemes() {
        assertTrue(InviteQrParser.parse("aim-qr://invite/$token") is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("aim://login?ticket=abc") is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("http://im.alsoapp.com/invite/$token/") is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("https://im.alsoapp.com:8443/invite/$token/") is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("https://user@im.alsoapp.com/invite/$token/") is InviteParseResult.Invalid)
    }

    @Test
    fun rejectsUntrustedHostsAndExtraPaths() {
        assertTrue(InviteQrParser.parse("https://evil.example/invite/$token/") is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("https://im.alsoapp.com.evil.example/invite/$token/") is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("https://im.alsoapp.com/invite/extra/$token/") is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("https://im.alsoapp.com/invite/$token//") is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("https://im.alsoapp.com/other/$token/") is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("https://im.alsoapp.com/invite/?x=1") is InviteParseResult.Invalid)
    }

    @Test
    fun rejectsMalformedTokens() {
        assertTrue(InviteQrParser.parse("") is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("   ") is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("A".repeat(42)) is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("A".repeat(44)) is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("A".repeat(42) + "+") is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("A".repeat(42) + "/") is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("https://im.alsoapp.com/invite/${"A".repeat(42)}=/") is InviteParseResult.Invalid)
        assertTrue(InviteQrParser.parse("/invite/$token?from=x") is InviteParseResult.Invalid)
    }
}