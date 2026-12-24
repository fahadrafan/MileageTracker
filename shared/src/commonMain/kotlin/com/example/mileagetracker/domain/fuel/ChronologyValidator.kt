package com.example.mileagetracker.domain.fuel

import com.example.mileagetracker.domain.model.FuelEntry

object ChronologyValidator {

    /**
     * Validates a complete history for one vehicle in ascending odometer and ID order.
     * Duplicate odometers and dates that go backwards as the odometer increases are hard blocks.
     * Equal dates on increasing odometers remain valid, matching individual entry validation.
     */
    fun validateHistory(entries: List<FuelEntry>): ChronologyValidationResult {
        val orderedEntries = entries.sortedWith(
            compareBy<FuelEntry> { it.odometerKm }.thenBy { it.id }
        )
        for (index in 1 until orderedEntries.size) {
            val previous = orderedEntries[index - 1]
            val current = orderedEntries[index]
            val conflict = when {
                previous.odometerKm == current.odometerKm -> previous
                current.dateMillis < previous.dateMillis -> previous
                else -> null
            }
            if (conflict != null) {
                return ChronologyValidationResult(
                    type = ValidationType.HARD_BLOCK,
                    conflictEntryId = conflict.id,
                    conflictEntryNumber = index,
                    conflictDateMillis = conflict.dateMillis,
                    conflictOdometerKm = conflict.odometerKm
                )
            }
        }
        return ChronologyValidationResult(type = ValidationType.VALID)
    }

    /** Takes one vehicle's entries in ascending odometer and ID order. */
    fun validate(
        entries: List<FuelEntry>,
        dateMillis: Long,
        odometerKm: Double,
        editingEntryId: Long? = null
    ): ChronologyValidationResult {
        val orderedEntries = entries.sortedWith(
            compareBy<FuelEntry> { it.odometerKm }.thenBy { it.id }
        )
        val otherEntries = orderedEntries.filter { it.id != editingEntryId }
        val conflict = otherEntries.firstOrNull { it.odometerKm == odometerKm }
            ?: otherEntries.filter { it.odometerKm < odometerKm }
                .maxByOrNull { it.odometerKm }
                ?.takeIf { dateMillis < it.dateMillis }
            ?: otherEntries.filter { it.odometerKm > odometerKm }
                .minByOrNull { it.odometerKm }
                ?.takeIf { dateMillis > it.dateMillis }

        if (conflict != null) {
            return ChronologyValidationResult(
                type = ValidationType.HARD_BLOCK,
                conflictEntryId = conflict.id,
                conflictEntryNumber = orderedEntries.indexOfFirst { it.id == conflict.id } + 1,
                conflictDateMillis = conflict.dateMillis,
                conflictOdometerKm = conflict.odometerKm
            )
        }

        val highestOdometer = otherEntries.maxOfOrNull { it.odometerKm }
        val type = if (editingEntryId == null && highestOdometer != null && odometerKm < highestOdometer) {
            ValidationType.SOFT_WARNING
        } else {
            ValidationType.VALID
        }
        return ChronologyValidationResult(type)
    }
}
