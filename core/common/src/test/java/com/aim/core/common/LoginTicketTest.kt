package com.aim.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LoginTicketTest {

    @Test
    fun parsesPlainTicket() {
        assertEquals("abc123XYZ", LoginTicket.parse("aim://login?ticket=abc123XYZ"))
    }

    @Test
    fun parsesTicketWithOtherParameters() {
        assertEquals("tk_01-2", LoginTicket.parse("aim://login?from=web&ticket=tk_01-2&v=2"))
    }

    @Test
    fun decodesPercentEscapes() {
        assertEquals("a-b_c", LoginTicket.parse("aim://login?ticket=a%2Db%5Fc"))
    }

    @Test
    fun tolerantOfSurroundingSpaces() {
        assertEquals("tk1", LoginTicket.parse("  aim://login?ticket=tk1 \n"))
    }

    @Test
    fun ignoresFragment() {
        assertEquals("tk2", LoginTicket.parse("aim://login?ticket=tk2#frag"))
    }

    @Test
    fun rejectsFriendOrGroupQr() {
        assertNull(LoginTicket.parse("aim-qr://user?userID=u1"))
        assertNull(LoginTicket.parse("aim://user?userID=u1"))
        assertNull(LoginTicket.parse("aim://group?groupID=g1"))
    }

    @Test
    fun rejectsPrefixLookalike() {
        assertNull(LoginTicket.parse("aim://loginfoo?ticket=abc"))
        assertNull(LoginTicket.parse("aim://loginx/ticket=abc"))
    }

    @Test
    fun rejectsMissingOrEmptyTicket() {
        assertNull(LoginTicket.parse("aim://login"))
        assertNull(LoginTicket.parse("aim://login?"))
        assertNull(LoginTicket.parse("aim://login?ticket="))
        assertNull(LoginTicket.parse("aim://login?from=web"))
    }

    @Test
    fun rejectsIllegalCharacters() {
        assertNull(LoginTicket.parse("aim://login?ticket=abc%20def"))
        assertNull(LoginTicket.parse("aim://login?ticket=<script>"))
        assertNull(LoginTicket.parse("aim://login?ticket=abc/def"))
    }

    @Test
    fun rejectsOverlongTicket() {
        assertNull(LoginTicket.parse("aim://login?ticket=" + "a".repeat(257)))
    }

    @Test
    fun rejectsOrdinaryUrls() {
        assertNull(LoginTicket.parse("https://example.com/?ticket=abc"))
        assertNull(LoginTicket.parse("javascript:alert(1)"))
    }
}
