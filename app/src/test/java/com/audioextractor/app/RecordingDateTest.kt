package com.audioextractor.app

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecordingDateTest {
    private val tehran = ZoneId.of("Asia/Tehran")

    @Test
    fun convertsUtcToLocalTime() {
        assertEquals(LocalDateTime.of(2026, 1, 2, 1, 0, 5), parseRecordingDate("20260101T213005.000Z", tehran))
    }

    @Test
    fun ignoresMissingDates() {
        assertNull(parseRecordingDate(null))
        assertNull(parseRecordingDate("19040101T000000.000Z"))
        assertNull(parseRecordingDate("not a date"))
    }
}
