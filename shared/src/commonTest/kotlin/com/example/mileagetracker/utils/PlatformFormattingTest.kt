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

    @Test
    fun yearBoundaryAndCompactDatesRoundTripConsistently() {
        val newYearsEve = assertNotNull(parseLocalDate("2025-12-31", ISO_LOCAL_DATE_PATTERN))
        val newYearsDay = assertNotNull(parseLocalDate("2026-01-01", ISO_LOCAL_DATE_PATTERN))
        assertEquals("2025-12-31", formatLocalDate(newYearsEve, ISO_LOCAL_DATE_PATTERN))
        assertEquals("2026-01-01", formatLocalDate(newYearsDay, ISO_LOCAL_DATE_PATTERN))
        assertEquals(newYearsEve, parseLocalDate("31122025", "ddMMyyyy"))
        assertEquals(newYearsDay, parseLocalDate("010126", "ddMMyy"))
    }
}
