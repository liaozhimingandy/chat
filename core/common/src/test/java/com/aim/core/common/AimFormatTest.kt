package com.aim.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class AimFormatTest {
    @Test fun durationFormatsMinutesAndSeconds() {
        assertEquals("00:00", AimFormat.duration(0))
        assertEquals("01:01", AimFormat.duration(61))
        assertEquals("1:01:01", AimFormat.duration(3661))
        assertEquals("00:00", AimFormat.duration(-5))
    }

    @Test fun sizeFormatsBytes() {
        assertEquals("0 B", AimFormat.size(-1))
        assertEquals("512 B", AimFormat.size(512))
        assertEquals("2.0 KB", AimFormat.size(2048))
        assertEquals("1.5 MB", AimFormat.size(1572864))
    }

    @Test fun fullTimeAcceptsSecondsAndMilliseconds() {
        assertEquals("", AimFormat.fullTime(0))
        assertEquals(AimFormat.fullTime(1_700_000_000_000), AimFormat.fullTime(1_700_000_000))
    }
}