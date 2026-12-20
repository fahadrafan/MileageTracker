package com.example.mileagetracker.domain.fuel

import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.utils.ISO_LOCAL_DATE_PATTERN
import com.example.mileagetracker.utils.parseLocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GapBoundsTest {
    private fun day(text: String) = assertNotNull(parseLocalDate(text, ISO_LOCAL_DATE_PATTERN))

    private val left = FuelEntry(1, 1, day("2026-10-19") + 3_600_000, 2718.0, 200.0, 107.90, 1.85, false)
    private val right = left.copy(id = 2, dateMillis = day("2026-10-30"), odometerKm = 2772.0)
    private val between = GapBounds(left, right)
    private val now = day("2026-12-19")
    private val historical = day("1998-06-12")

    @Test
    fun rejectsBothContradictionsFromHistoryAndChecksEachFieldIndependently() {
        val errors = between.validate(historical, 5046.0, null, now = now)
        assertNotNull(errors.date)
        assertNotNull(errors.start)
        assertNull(errors.end)
        assertNotNull(between.validate(day("2026-10-31"), null, 2717.9, now = now).end)
        assertNotNull(between.validate(day("2026-10-31"), null, null, now = now).date)
    }

    @Test
    fun inclusiveByLocalDayAndByReadingWithOptionalEndpoints() {
        assertNull(between.validate(day("2026-10-19"), 2718.0, 2772.0, now = now).first)
        assertNull(between.validate(right.dateMillis + 3_600_000, null, 2772.0, now = now).first)
        assertNull(between.validate(null, 2718.25, null, now = now).first)
        assertNull(between.validate(null, null, null, now = now).first)
        val sameDay = GapBounds(left, right.copy(dateMillis = left.dateMillis))
        assertNull(sameDay.validate(day("2026-10-19"), 2720.0, 2720.0, now = now).first)
        assertNotNull(sameDay.validate(day("2026-10-20"), null, null, now = now).date)
    }

    @Test
    fun openEndedAndEmptyHistoryUseOnlyKnownBounds() {
        val before = GapBounds(null, left)
        assertNull(before.validate(historical, 0.0, 2718.0, now = now).first)
        assertNotNull(before.validate(right.dateMillis, null, null, now = now).date)
        assertNotNull(before.validate(null, null, 2718.1, now = now).end)
        val after = GapBounds(right, null)
        assertNull(after.validate(now, 2772.0, 5046.0, now = now).first)
        assertNotNull(after.validate(left.dateMillis, null, null, now = now).date)
        assertNotNull(after.validate(null, 2771.9, null, now = now).start)
        val empty = GapBounds(null, null)
        assertNull(empty.validate(historical, 5046.0, null, now = now).first)
        assertNotNull(empty.validate(day("2026-12-20"), null, null, now = now).date)
    }

    @Test
    fun rejectsInvalidNumbersAndReversedRanges() {
        for (value in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertNotNull(GapBounds(null, null).validate(null, value, null).start)
            assertNotNull(GapBounds(null, null).validate(null, null, value).end)
        }
        assertNotNull(between.validate(null, 2760.0, 2720.0).end)
    }

    @Test
    fun unchangedLegacyValuesSurviveButChangesAndMovesAreChecked() {
        val old = RefuellingGap(vehicleId = 1, dateMillis = historical, startOdometerKm = 5046.5)
        assertNull(between.validate(historical, 5046.5, null, old, now = now).first)
        assertNull(between.validate(left.dateMillis, 5046.5, null, old, now = now).first)
        assertNotNull(between.validate(historical, 5047.0, null, old, now = now).start)
        assertNotNull(between.validate(day("1998-06-13"), 5046.5, null, old, now = now).date)
        assertNotNull(between.validate(historical, 5046.5, null, now = now).first)
    }

    @Test
    fun optionalDraftPreservesPrecisionAndRejectsMalformedInput() {
        val bounds = GapBounds(null, null)
        val importedDate = historical + 3_600_000
        val saved = RefuellingGap(vehicleId = 1, dateMillis = importedDate, startOdometerKm = 5046.25)
        val draft = bounds.readInput(formatRefuelDateInput(importedDate), "5046.25", "", saved, DistanceUnit.KM)
        assertEquals(importedDate, draft.date.millis)
        assertEquals(5046.25, draft.start)
        assertNull(draft.errors.first)
        val invalid = bounds.readInput("31022024", "-5", "12.3.4", null, DistanceUnit.KM)
        assertNotNull(invalid.errors.date)
        assertNotNull(invalid.errors.start)
        assertNotNull(invalid.errors.end)
        val cleared = bounds.readInput("", "", "", saved, DistanceUnit.KM)
        assertNull(cleared.date.millis)
        assertNull(cleared.start)
        assertNull(cleared.errors.first)
    }
}
