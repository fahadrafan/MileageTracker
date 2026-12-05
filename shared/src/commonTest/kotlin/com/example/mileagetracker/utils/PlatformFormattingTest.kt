package com.example.mileagetracker.utils

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PlatformFormattingTest {
    @Test
    fun pickerPreservesCalendarDayInLocalTime() {
        val localDate = assertNotNull(pickerDateToLocalMillis(1_709_164_800_000L))
        assertEquals("2024-02-29", formatLocalDate(localDate, "yyyy-MM-dd"))
        assertEquals(localDate, parseLocalDate(formatLocalDate(localDate)))
        assertNull(parseLocalDate("31022024", "ddMMyyyy"))
    }

    @Test
    fun pickerEpochDayUsesUtcBoundariesOnBothSidesOfEpoch() {
        assertEquals(-2L, pickerUtcEpochDay(-86_400_001L))
        assertEquals(-1L, pickerUtcEpochDay(-86_400_000L))
        assertEquals(-1L, pickerUtcEpochDay(-1L))
        assertEquals(0L, pickerUtcEpochDay(0L))
        assertEquals(0L, pickerUtcEpochDay(86_399_999L))
        assertEquals(1L, pickerUtcEpochDay(86_400_000L))
        assertEquals(19_782L, pickerUtcEpochDay(1_709_164_800_000L))
    }

    @Test
    fun calculatedFieldUsesAParseableDecimal() {
        assertEquals(12.35, formatDecimal(12.346, 2, forInput = true).toDoubleOrNull())
    }
}
