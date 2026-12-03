package com.example.mileagetracker.domain.fuel

import com.example.mileagetracker.domain.model.FuelEntry

object ChronologyValidator {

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
