package com.example.mileagetracker.domain.fuel

import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.utils.UnitConverter
import kotlin.test.Test
import kotlin.test.assertEquals

class ChronologyValidatorTest {

    private val first = entry(id = 5, odometerKm = 1000.0, dateMillis = 1000L)
    private val last = entry(id = 2, odometerKm = 2000.0, dateMillis = 2000L)
    private val history = listOf(first, last)

    @Test
    fun duplicateOdometerTakesPriorityAndUsesTheFirstExistingMatch() {
        val duplicate = last.copy(id = 3, dateMillis = 2100L)
        val result = ChronologyValidator.validate(history + duplicate, 500L, 2000.0)

        assertEquals(hardBlock(last, entryNumber = 2), result)
    }

    @Test
    fun convertedBoundaryDuplicateBlocksWithoutMergingNearbyReading() {
        val existing = entry(id = 7, odometerKm = 1609.344, dateMillis = 3000L)
        val exactMilesInput = UnitConverter.odometerToInternal(1000.0, DistanceUnit.MILES)
        val duplicate = ChronologyValidator.validate(listOf(existing), 4000L, exactMilesInput)
        assertEquals(ValidationType.HARD_BLOCK, duplicate.type)

        val nearby = ChronologyValidator.validate(listOf(existing), 4000L, 1609.345)
        assertEquals(ValidationType.VALID, nearby.type)
    }

    @Test
    fun unsortedEntriesUseOdometerAndIdOrderForConflictNumbering() {
        val middle = entry(id = 4, odometerKm = 1500.0, dateMillis = 1500L)
        val unsortedHistory = listOf(last, middle, first)

        assertEquals(
            hardBlock(middle, entryNumber = 2),
            ChronologyValidator.validate(unsortedHistory, 1400L, 1600.0)
        )
    }

    @Test
    fun datesOutsideTheNeighboringReadingsAreBlocked() {
        assertEquals(
            hardBlock(first, entryNumber = 1),
            ChronologyValidator.validate(history, 999L, 1500.0)
        )
        assertEquals(
            hardBlock(last, entryNumber = 2),
            ChronologyValidator.validate(history, 2001L, 1500.0)
        )
    }

    @Test
    fun newEntryBeforeTheHighestOdometerWarnsEvenOnTheSameDate() {
        assertEquals(ValidationType.SOFT_WARNING, ChronologyValidator.validate(history, 1000L, 1500.0).type)
        assertEquals(ValidationType.SOFT_WARNING, ChronologyValidator.validate(history, 1000L, 500.0).type)
        assertEquals(ValidationType.VALID, ChronologyValidator.validate(history, 2000L, 2500.0).type)
        assertEquals(ValidationType.VALID, ChronologyValidator.validate(emptyList(), 1000L, 500.0).type)
    }

    @Test
    fun historyRejectsDuplicateOdometersAfterSortingByOdometerAndId() {
        val duplicate = entry(id = 3, odometerKm = 2000.0, dateMillis = 3000L)

        assertEquals(
            hardBlock(last, entryNumber = 2),
            ChronologyValidator.validateHistory(listOf(first, last, duplicate))
        )
        assertEquals(
            hardBlock(first, entryNumber = 1),
            ChronologyValidator.validateHistory(listOf(first, first.copy(id = 9, dateMillis = 1500L)))
        )
    }

    @Test
    fun historyRejectsDatesThatGoBackwardsAsOdometerIncreases() {
        val late = entry(id = 6, odometerKm = 1500.0, dateMillis = 2500L)
        val backwards = entry(id = 4, odometerKm = 1800.0, dateMillis = 1500L)

        assertEquals(
            hardBlock(late, entryNumber = 2),
            ChronologyValidator.validateHistory(listOf(backwards, first, late))
        )
    }

    @Test
    fun historyAllowsEqualDatesAndUnsortedInput() {
        val equalDate = entry(id = 4, odometerKm = 2000.0, dateMillis = 1000L)

        assertEquals(
            ChronologyValidationResult(type = ValidationType.VALID),
            ChronologyValidator.validateHistory(listOf(equalDate, first))
        )
    }

    @Test
    fun editsIgnoreTheirOwnReadingAndKeepConflictNumbersFromTheFullHistory() {
        assertEquals(
            ValidationType.VALID,
            ChronologyValidator.validate(history, 1000L, 1000.0, editingEntryId = first.id).type
        )
        assertEquals(
            ValidationType.VALID,
            ChronologyValidator.validate(history, 1500L, 1500.0, editingEntryId = first.id).type
        )
        assertEquals(
            hardBlock(last, entryNumber = 2),
            ChronologyValidator.validate(history, 1500L, 2000.0, editingEntryId = first.id)
        )
    }

    private fun hardBlock(entry: FuelEntry, entryNumber: Int) = ChronologyValidationResult(
        type = ValidationType.HARD_BLOCK,
        conflictEntryId = entry.id,
        conflictEntryNumber = entryNumber,
        conflictDateMillis = entry.dateMillis,
        conflictOdometerKm = entry.odometerKm
    )

    private fun entry(id: Long, odometerKm: Double, dateMillis: Long) = FuelEntry(
        id = id,
        vehicleId = 1,
        dateMillis = dateMillis,
        odometerKm = odometerKm,
        amountPaid = 500.0,
        fuelPrice = 50.0,
        fuelQuantity = 10.0,
        fullTank = true
    )
}
