package com.example.mileagetracker.domain.fuel

import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.utils.ISO_LOCAL_DATE_PATTERN
import com.example.mileagetracker.utils.parseLocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GapBoundsTest {
    private fun day(text: String) = assertNotNull(parseLocalDate(text, ISO_LOCAL_DATE_PATTERN))

    private val left = FuelEntry(1, 1, day("2026-10-19") + 3_600_000, 2718.0, 200.0, 107.90, 1.85, false)
    private val right = left.copy(id = 2, dateMillis = day("2026-10-30"), odometerKm = 2772.0)

    @Test
    fun replacementNeighboursCheckLocalDaysAndBothReadingsIndependently() {
        val middle = left.copy(id = 0, odometerKm = 2750.0, dateMillis = day("2026-10-25"))
        val before = GapNeighbours(listOf(left, right))
        val proposed = GapNeighbours(listOf(left, middle, right))
        val afterLeft = RefuellingGap(vehicleId = 1, leftFuelEntryId = left.id)
        val beforeRight = RefuellingGap(vehicleId = 1, rightFuelEntryId = right.id)
        for (gap in listOf(afterLeft, beforeRight)) {
            assertFalse(proposed.newlyExcludes(gap, before))
            val exact = gap.copy(dateMillis = middle.dateMillis + 3600000, startOdometerKm = 2750.0, endOdometerKm = 2750.0)
            assertFalse(proposed.newlyExcludes(exact, before))
            val excluded = if (gap == afterLeft) right else left
            assertTrue(proposed.newlyExcludes(gap.copy(dateMillis = excluded.dateMillis), before))
            assertTrue(proposed.newlyExcludes(gap.copy(startOdometerKm = excluded.odometerKm), before))
            assertTrue(proposed.newlyExcludes(gap.copy(endOdometerKm = excluded.odometerKm), before))
            assertFalse(before.newlyExcludes(gap.copy(dateMillis = excluded.dateMillis), proposed))
        }
        val spanning = afterLeft.copy(rightFuelEntryId = right.id, startOdometerKm = 2760.0)
        assertFalse(proposed.newlyExcludes(spanning, before))
        val legacy = afterLeft.copy(endOdometerKm = 3000.0)
        assertFalse(proposed.newlyExcludes(legacy, before))
        assertTrue(proposed.newlyExcludes(legacy.copy(startOdometerKm = 2760.0), before))
    }

    @Test
    fun oneSidedGapsGainTheNeighbourAndProtectItAgainstLaterEdits() {
        val after = RefuellingGap(vehicleId = 1, leftFuelEntryId = left.id)
        val before = after.copy(leftFuelEntryId = null, rightFuelEntryId = right.id)
        val neighbours = GapNeighbours(listOf(left, right))
        assertEquals(after, GapNeighbours(listOf(left)).resolve(after))
        assertEquals(before, GapNeighbours(listOf(right)).resolve(before))
        val both = after.copy(rightFuelEntryId = right.id)
        assertEquals(both, neighbours.resolve(after))
        assertEquals(both, neighbours.resolve(before))
        val middle = left.copy(id = 3, odometerKm = 2750.0)
        val inserted = GapNeighbours(listOf(left, middle, right))
        assertEquals(both, inserted.resolve(both))
        assertEquals(middle.id, inserted.resolve(after).rightFuelEntryId)
        assertEquals(middle.id, inserted.resolve(before).leftFuelEntryId)
        assertFailsWith<GapAnchorConflict.Date> {
            checkGapAnchorEdit(right, right.copy(dateMillis = left.dateMillis),
                listOf(neighbours.resolve(after.copy(dateMillis = day("2026-10-25")))))
        }
        assertFailsWith<GapAnchorConflict.Odometer> {
            checkGapAnchorEdit(left, left.copy(odometerKm = 2751.0),
                listOf(neighbours.resolve(before.copy(startOdometerKm = 2750.0))))
        }
    }

    private val between = GapBounds(left, right)
    private val now = day("2026-12-19")
    private val historical = day("1998-06-12")

    @Test
    fun anchorEditUsesTheStrictestNewLimitAndAcceptsEqualityByLocalDay() {
        val earlier = day("2026-10-21")
        val later = day("2026-10-25")
        val first = RefuellingGap(vehicleId = 1, leftFuelEntryId = left.id, rightFuelEntryId = right.id,
            dateMillis = earlier, startOdometerKm = 2720.0)
        val second = first.copy(dateMillis = later + 3_600_000, startOdometerKm = null, endOdometerKm = 2760.0)
        val gaps = listOf(first, second)
        val minDate = assertFailsWith<GapAnchorConflict.Date> {
            checkGapAnchorEdit(right, right.copy(dateMillis = left.dateMillis), gaps)
        }
        assertEquals(second.dateMillis, minDate.millis)
        assertTrue(minDate.minimum)
        val maxDate = assertFailsWith<GapAnchorConflict.Date> {
            checkGapAnchorEdit(left, left.copy(dateMillis = right.dateMillis), gaps.reversed())
        }
        assertEquals(earlier, maxDate.millis)
        assertFalse(maxDate.minimum)
        checkGapAnchorEdit(left, left.copy(dateMillis = earlier + 3_600_000, odometerKm = 2720.0), gaps)
        checkGapAnchorEdit(right, right.copy(dateMillis = later, odometerKm = 2760.0), gaps)
        val minReading = assertFailsWith<GapAnchorConflict.Odometer> {
            checkGapAnchorEdit(right, right.copy(odometerKm = 2719.0), gaps)
        }
        assertEquals(2760.0, minReading.reading)
        assertTrue(minReading.guidance(DistanceUnit.MILES).contains("mi or more"))
        val maxReading = assertFailsWith<GapAnchorConflict.Odometer> {
            checkGapAnchorEdit(left, left.copy(odometerKm = 2770.0), gaps.reversed())
        }
        assertEquals(2720.0, maxReading.reading)
        assertFalse(maxReading.minimum)
    }

    @Test
    fun fractionalLimitsSuggestTheNearestAllowedWholeFuelReading() {
        val minimum = GapAnchorConflict.Odometer(1950.25, minimum = true)
        val maximum = GapAnchorConflict.Odometer(1100.75, minimum = false)
        assertTrue(minimum.guidance(DistanceUnit.KM).contains("1951 km or more"))
        assertTrue(maximum.guidance(DistanceUnit.MILES).contains("683 mi or less"))
    }

    @Test
    fun unrelatedAndLegacyDetailsDoNotHideNewConflictsOrBlockValidEdits() {
        val legacy = RefuellingGap(vehicleId = 1, rightFuelEntryId = right.id, associatedFuelEntryId = right.id,
            dateMillis = now, startOdometerKm = 2750.0, endOdometerKm = 3000.0)
        val unrelated = legacy.copy(rightFuelEntryId = 3, associatedFuelEntryId = null, startOdometerKm = 2771.0)
        val gaps = listOf(legacy, unrelated)
        checkGapAnchorEdit(right, right.copy(amountPaid = 500.0), gaps)
        checkGapAnchorEdit(right, right.copy(dateMillis = now, odometerKm = 2760.0), gaps)
        val conflict = assertFailsWith<GapAnchorConflict.Odometer> {
            checkGapAnchorEdit(right, right.copy(odometerKm = 2740.0), gaps)
        }
        assertEquals(2750.0, conflict.reading)
    }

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

    @Test
    fun optionalDraftConvertsDisplayedMilesToCanonicalKilometres() {
        val bounds = GapBounds(null, null)
        val draft = bounds.readInput("", "100.0", "", null, DistanceUnit.MILES)
        assertEquals(160.9344, draft.start!!, 0.000001)
        assertNull(draft.errors.first)
    }

    @Test
    fun unchangedDisplayedGapReadingPreservesOriginalCanonicalPrecision() {
        val bounds = GapBounds(null, null)
        val previous = RefuellingGap(vehicleId = 1, startOdometerKm = 4023.36)
        val draft = bounds.readInput("", "2500", "", previous, DistanceUnit.MILES)
        assertEquals(4023.36, draft.start!!, 0.000001)
    }
}
