package com.example.mileagetracker.domain.fuel

import com.example.mileagetracker.utils.ISO_LOCAL_DATE_PATTERN
import com.example.mileagetracker.utils.formatLocalDate
import com.example.mileagetracker.utils.localDateToPickerMillis
import com.example.mileagetracker.utils.parseLocalDate
import com.example.mileagetracker.utils.pickerDateToLocalMillis
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RefuelDateTest {

    @Test
    fun onlyTimestampsAfterTheCurrentTimeAreInTheFuture() {
        val nowMillis = 1_800_000_000_000L

        assertFalse(isFutureRefuelDate(nowMillis - 1, nowMillis))
        assertFalse(isFutureRefuelDate(nowMillis, nowMillis))
        assertTrue(isFutureRefuelDate(nowMillis + 1, nowMillis))
    }

    private val today = assertNotNull(parseLocalDate("2026-12-19", ISO_LOCAL_DATE_PATTERN))

    @Test
    fun manualAndFormattedInputGiveTheSameDateOnDirectSave() {
        val day = assertNotNull(parseLocalDate("2024-02-29", ISO_LOCAL_DATE_PATTERN))
        for (text in listOf("290224", "29022024", " 290224 ", formatLocalDate(day))) {
            val result = readRefuelDate(text, nowMillis = today)
            assertEquals(day, result.millis)
            assertEquals(formatLocalDate(day), result.text)
            assertNull(result.error)
        }
    }

    @Test
    fun onlyGapsAllowBlankAndBothFormsRejectInvalidOrFutureDates() {
        val trailingJunk = formatLocalDate(today) + "junk"
        for (optional in listOf(false, true)) {
            val blank = readRefuelDate(" ", optional, today)
            assertEquals(optional, blank.error == null)
            assertNull(blank.millis)
            assertEquals(today, readRefuelDate("19122026", optional, today).millis)
            for (bad in listOf("31022024", "290223", "000000", "123", "20122026", trailingJunk)) {
                val result = readRefuelDate(bad, optional, today)
                assertNotNull(result.error, bad)
                assertNull(result.millis, bad)
            }
        }
    }

    @Test
    fun oldDatesStayInTheirOriginalCenturyAfterFormatting() {
        val date = readRefuelDate("12061920", nowMillis = today)
        assertNotNull(date.millis)
        assertEquals("1920-06-12", formatLocalDate(date.millis, ISO_LOCAL_DATE_PATTERN))
        assertEquals(date.millis, readRefuelDate(date.text, nowMillis = today).millis)
    }

    @Test
    fun pickerUsesUtcMidnightForTheLocalDayIncludingDstAndBeforeEpoch() {
        for (day in listOf("1969-12-31", "2024-02-29", "2024-03-10", "2024-11-03")) {
            val local = assertNotNull(parseLocalDate(day, ISO_LOCAL_DATE_PATTERN))
            val utc = localDateToPickerMillis(local + 12 * 3_600_000L)
            assertEquals(local, pickerDateToLocalMillis(utc))
        }
        assertEquals(1_709_164_800_000L, localDateToPickerMillis(assertNotNull(parseLocalDate("29022024", "ddMMyyyy"))))
    }
}
