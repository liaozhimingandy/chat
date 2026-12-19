package com.aim.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrProtocolTest {
    private val now = 2_000_000L
    private val validUser = "aim-qr://v1/user?token=AbCdEf0123456789XyZ&sig=0123456789abcdef0123456789abcdef"
    private val validGroup = "aim-qr://v1/group?token=GroupToken9876543210&sig=abcdef0123456789abcdef0123456789&exp=5000000"

    @Test fun parsesValidUserEnvelope() {
        val r = QrProtocol.parse(validUser, now)
        assertTrue(r is QrParseResult.Valid)
        r as QrParseResult.Valid
        assertEquals(QrType.USER, r.type)
        assertEquals(1, r.version)
        assertEquals(0L, r.expiresAt)
    }

    @Test fun parsesValidGroupEnvelopeWithExpiry() {
        val r = QrProtocol.parse(validGroup, now) as QrParseResult.Valid
        assertEquals(QrType.GROUP, r.type)
        assertEquals(5_000_000L, r.expiresAt)
    }

    @Test fun rejectsLegacyUnsafePayload() {
        val r = QrProtocol.parse("aim://user/u_12345", now)
        assertTrue(r is QrParseResult.Invalid)
        assertTrue((r as QrParseResult.Invalid).reason.contains("旧版"))
    }

    @Test fun rejectsMissingSignature() {
        val r = QrProtocol.parse("aim-qr://v1/user?token=AbCdEf0123456789XyZ", now)
        assertTrue(r is QrParseResult.Invalid)
    }

    @Test fun rejectsMd5Token() {
        val md5 = "0123456789abcdef0123456789abcdef"
        val r = QrProtocol.parse("aim-qr://v1/user?token=$md5&sig=0123456789abcdef0123456789abcdef", now)
        assertTrue(r is QrParseResult.Invalid)
        assertTrue((r as QrParseResult.Invalid).reason.contains("MD5"))
    }

    @Test fun rejectsExpiredEnvelope() {
        val r = QrProtocol.parse("aim-qr://v1/user?token=AbCdEf0123456789XyZ&sig=0123456789abcdef0123456789abcdef&exp=1000000", now)
        assertTrue(r is QrParseResult.Invalid)
        assertTrue((r as QrParseResult.Invalid).reason.contains("过期"))
    }

    @Test fun rejectsSensitivePlainField() {
        val r = QrProtocol.parse("aim-qr://v1/user?userID=123&token=AbCdEf0123456789XyZ&sig=0123456789abcdef0123456789abcdef", now)
        assertTrue(r is QrParseResult.Invalid)
    }

    @Test fun rejectsRandomQr() {
        val r = QrProtocol.parse("https://example.com/hello", now)
        assertTrue(r is QrParseResult.Invalid)
    }
}