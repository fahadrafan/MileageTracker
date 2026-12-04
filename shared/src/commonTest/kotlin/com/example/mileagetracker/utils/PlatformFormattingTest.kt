package com.example.mileagetracker.utils

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlatformFormattingTest {
    @Test
    fun pickerPreservesCalendarDayInLocalTime() {
        val localDate = pickerDateToLocalMillis(1_709_164_800_000L)
        assertEquals("2024-02-29", formatLocalDate(localDate, "yyyy-MM-dd"))
        assertEquals(localDate, parseLocalDate(formatLocalDate(localDate)))
        assertNull(parseLocalDate("31022024", "ddMMyyyy"))
    }

    @Test
    fun calculatedFieldUsesAParseableDecimal() {
        assertEquals(12.35, formatDecimal(12.346, 2, forInput = true).toDoubleOrNull())
    }
}
