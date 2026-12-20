package com.example.mileagetracker.ui.history

import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.RefuellingGap
import kotlin.test.Test
import kotlin.test.assertEquals

class HistoryGapPlacementTest {
    private val seven = FuelEntry(7, 1, 1_797_465_600_000, 10000.0, 1000.0, 100.0, 10.0, false)
    private val eight = seven.copy(id = 8, odometerKm = 10010.0, dateMillis = 1_797_724_800_000)
    private val afterSeven = RefuellingGap(id = 1, vehicleId = 1, leftFuelEntryId = seven.id)

    @Test
    fun missingAnchorsKeepTheGapBelowTheOldestFill() {
        val orphan = afterSeven.copy(leftFuelEntryId = 3, rightFuelEntryId = 4)
        val rows = historyGapsByRowAbove(listOf(seven, eight), listOf(orphan))
        assertEquals(mapOf<Long?, List<RefuellingGap>>(seven.id to listOf(orphan)), rows)
    }

    @Test
    fun gapAfterLatestMovesBelowTheNextFillAndStaysThere() {
        assertEquals(listOf(afterSeven), historyGapsByRowAbove(listOf(seven), listOf(afterSeven))[null])
        for (fullTank in listOf(false, true)) {
            val next = eight.copy(fullTank = fullTank)
            val later = next.copy(id = 9, odometerKm = 10100.0, dateMillis = 1_799_020_800_000)
            for (entries in listOf(listOf(seven, next), listOf(seven, next, later))) {
                val rows = historyGapsByRowAbove(entries, listOf(afterSeven))
                assertEquals(mapOf<Long?, List<RefuellingGap>>(8L to listOf(afterSeven)), rows)
            }
        }
    }

    @Test
    fun retrospectiveInsertionAndRemovalFollowOdometerOrderRatherThanEntryId() {
        val inserted = eight.copy(id = 10, odometerKm = 10005.0)
        val entries = listOf(seven, inserted, eight)
        val gaps = listOf(afterSeven)
        assertEquals(gaps, historyGapsByRowAbove(entries, gaps)[inserted.id])
        assertEquals(gaps, historyGapsByRowAbove(entries - inserted, gaps)[eight.id])
        assertEquals(gaps, historyGapsByRowAbove(listOf(seven), gaps)[null])
    }

    @Test
    fun editedAnchorsAndMultipleGapsRenderOnceInStableOrder() {
        val moved = afterSeven.copy(id = 3, leftFuelEntryId = eight.id)
        val sameBoundary = afterSeven.copy(id = 2, rightFuelEntryId = eight.id)
        val beforeFirst = afterSeven.copy(id = 4, leftFuelEntryId = null, rightFuelEntryId = seven.id)
        val rows = historyGapsByRowAbove(listOf(seven, eight), listOf(moved, sameBoundary, beforeFirst, afterSeven))
        assertEquals(listOf(moved), rows[null])
        assertEquals(listOf(afterSeven, sameBoundary), rows[eight.id])
        assertEquals(listOf(beforeFirst), rows[seven.id])
    }

    @Test
    fun existingRightAnchorTakesPriorityEvenAfterAnInsertion() {
        val inserted = eight.copy(id = 9, odometerKm = 10005.0)
        val between = afterSeven.copy(rightFuelEntryId = eight.id)
        val rows = historyGapsByRowAbove(listOf(seven, inserted, eight), listOf(between))
        assertEquals(listOf(between), rows[eight.id])
        assertEquals(listOf(between), historyGapsByRowAbove(listOf(seven, inserted), listOf(between))[inserted.id])
    }
}
