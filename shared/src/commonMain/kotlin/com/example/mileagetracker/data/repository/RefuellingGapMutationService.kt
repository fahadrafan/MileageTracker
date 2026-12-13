package com.example.mileagetracker.data.repository

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.example.mileagetracker.data.dao.FuelEntryDao
import com.example.mileagetracker.data.dao.RefuellingGapDao
import com.example.mileagetracker.data.dao.VehicleDao
import com.example.mileagetracker.data.database.FuelGarageDatabase
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.RefuellingGap

enum class FuelEntryGapDeletionChoice {
    KEEP_GAPS,
    DELETE_GAPS,
    CANCEL
}

sealed interface FuelEntryDeletionResult {
    data object Deleted : FuelEntryDeletionResult
    data object Cancelled : FuelEntryDeletionResult
    data class NeedsGapDecision(val affectedGaps: List<RefuellingGap>) : FuelEntryDeletionResult
}

/** Validates placement and wraps gap mutations in a single Room write transaction. */
class RefuellingGapMutationService(
    private val database: FuelGarageDatabase,
    private val gapDao: RefuellingGapDao,
    private val fuelDao: FuelEntryDao,
    private val vehicleDao: VehicleDao
) {
    /** Saves a fuel entry and any gap attached immediately before it as one write. */
    suspend fun saveFuelEntry(entry: FuelEntry, gapBeforeEntry: RefuellingGap? = null): Long =
        database.useWriterConnection { writer ->
            writer.immediateTransaction {
                val entryId = if (entry.id == 0L) {
                    fuelDao.insert(entry.toEntity())
                } else {
                    val existing = requireNotNull(fuelDao.getEntryById(entry.id)) { "Fuel entry not found." }
                    require(existing.vehicleId == entry.vehicleId) { "A fuel entry cannot change vehicles." }
                    fuelDao.updateEntry(entry.toEntity())
                    entry.id
                }

                val currentEntries = fuelDao.getEntriesForVehicleChronology(entry.vehicleId)
                val entryIndex = currentEntries.indexOfFirst { it.id == entryId }
                require(entryIndex >= 0) { "Saved fuel entry could not be found." }
                val previousEntryId = currentEntries.getOrNull(entryIndex - 1)?.id

                // Editing or moving an associated fuel row preserves its marker and moves
                // the marker with the explicit before-entry association.
                val existingAssociated = gapDao.getForVehicle(entry.vehicleId)
                    .filter { it.associatedFuelEntryId == entryId }
                    .map { it.toDomain() }
                if (gapBeforeEntry != null && gapBeforeEntry.id != 0L) {
                    require(existingAssociated.any { it.id == gapBeforeEntry.id }) {
                        "Only a gap already attached to this fuel entry can be updated here."
                    }
                }
                val gapsToSave = existingAssociated.associateBy { it.id }.toMutableMap().apply {
                    gapBeforeEntry?.let { put(it.id, it) }
                }.values

                gapsToSave.forEach { gap ->
                    require(gap.vehicleId == entry.vehicleId) { "Gap and fuel entry must belong to the same vehicle." }
                    val placed = gap.copy(
                        rightFuelEntryId = entryId,
                        associatedFuelEntryId = entryId,
                        leftFuelEntryId = previousEntryId
                    )
                    validate(placed, placementChanged = true)
                    if (placed.id == 0L) gapDao.insert(placed.toEntity())
                    else gapDao.update(placed.toEntity())
                }

                entryId
            }
        }

    suspend fun add(gap: RefuellingGap): Long = database.useWriterConnection { writer ->
        writer.immediateTransaction {
            validate(gap, placementChanged = true)
            gapDao.insert(gap.toEntity())
        }
    }

    suspend fun update(gap: RefuellingGap) = database.useWriterConnection { writer ->
        writer.immediateTransaction {
            val existing = requireNotNull(gapDao.getById(gap.id)) { "Refuelling gap not found." }
            require(existing.vehicleId == gap.vehicleId) { "A refuelling gap cannot change vehicles." }
            validate(
                gap,
                placementChanged = existing.leftFuelEntryId != gap.leftFuelEntryId ||
                    existing.rightFuelEntryId != gap.rightFuelEntryId
            )
            gapDao.update(gap.toEntity())
        }
    }

    suspend fun delete(gapId: Long) = database.useWriterConnection { writer ->
        writer.immediateTransaction {
            gapDao.delete(gapId)
        }
    }

    /**
     * Preview and delete are separate calls so the UI can show every affected marker
     * before the owner chooses to keep them, remove them, or cancel.
     */
    suspend fun deleteFuelEntry(
        entryId: Long,
        choice: FuelEntryGapDeletionChoice? = null,
        confirmedGaps: List<RefuellingGap>? = null
    ): FuelEntryDeletionResult = database.useWriterConnection { writer ->
        writer.immediateTransaction {
            if (choice == FuelEntryGapDeletionChoice.CANCEL) {
                return@immediateTransaction FuelEntryDeletionResult.Cancelled
            }
            val entry = fuelDao.getEntryById(entryId)
                ?: return@immediateTransaction FuelEntryDeletionResult.Deleted
            val gaps = gapDao.getForVehicle(entry.vehicleId)
                .filter {
                    it.leftFuelEntryId == entryId ||
                        it.rightFuelEntryId == entryId ||
                        it.associatedFuelEntryId == entryId
                }
                .map { it.toDomain() }

            if (gaps.isNotEmpty() && (choice == null || gaps != confirmedGaps)) {
                return@immediateTransaction FuelEntryDeletionResult.NeedsGapDecision(gaps)
            }

            if (choice == FuelEntryGapDeletionChoice.DELETE_GAPS) {
                gaps.forEach { gapDao.delete(it.id) }
            } else if (choice == FuelEntryGapDeletionChoice.KEEP_GAPS) {
                val entriesAfterDelete = fuelDao.getEntriesForVehicleChronology(entry.vehicleId)
                    .filterNot { it.id == entryId }
                val previousId = entriesAfterDelete.lastOrNull {
                    it.odometerKm < entry.odometerKm ||
                        it.odometerKm == entry.odometerKm && it.id < entry.id
                }?.id
                val nextId = entriesAfterDelete.firstOrNull {
                    it.odometerKm > entry.odometerKm ||
                        it.odometerKm == entry.odometerKm && it.id > entry.id
                }?.id
                gaps.forEach { gap ->
                    gapDao.update(
                        gap.copy(
                            leftFuelEntryId = if (gap.leftFuelEntryId == entryId) previousId else gap.leftFuelEntryId,
                            rightFuelEntryId = if (gap.rightFuelEntryId == entryId) nextId else gap.rightFuelEntryId,
                            associatedFuelEntryId = gap.associatedFuelEntryId?.takeUnless { it == entryId }
                        ).toEntity()
                    )
                }
            }

            fuelDao.deleteEntry(entryId)
            FuelEntryDeletionResult.Deleted
        }
    }

    private suspend fun validate(gap: RefuellingGap, placementChanged: Boolean) {
        require(gap.id >= 0) { "Gap ID must be nonnegative." }
        require(vehicleDao.getVehicleById(gap.vehicleId) != null) { "Vehicle not found." }
        require(gap.startOdometerKm == null || gap.startOdometerKm.isFinite() && gap.startOdometerKm >= 0.0) {
            "Start odometer must be finite and nonnegative."
        }
        require(gap.endOdometerKm == null || gap.endOdometerKm.isFinite() && gap.endOdometerKm >= 0.0) {
            "End odometer must be finite and nonnegative."
        }
        require(
            gap.startOdometerKm == null || gap.endOdometerKm == null ||
                gap.startOdometerKm <= gap.endOdometerKm
        ) { "Start odometer cannot be greater than end odometer." }
        require(
            gap.associatedFuelEntryId == null || gap.associatedFuelEntryId == gap.rightFuelEntryId
        ) { "An associated gap must be placed immediately before its fuel entry." }

        val entries = fuelDao.getEntriesForVehicleChronology(gap.vehicleId)
        if (entries.isEmpty()) {
            require(gap.leftFuelEntryId == null && gap.rightFuelEntryId == null) {
                "A gap on an empty history cannot reference fuel entries."
            }
            return
        }

        val indexById = entries.mapIndexed { index, entry -> entry.id to index }.toMap()
        val leftIndex = gap.leftFuelEntryId?.let { indexById[it] }
        val rightIndex = gap.rightFuelEntryId?.let { indexById[it] }
        require(gap.leftFuelEntryId == null || leftIndex != null) { "Left placement anchor is missing or belongs to another vehicle." }
        require(gap.rightFuelEntryId == null || rightIndex != null) { "Right placement anchor is missing or belongs to another vehicle." }
        require(gap.leftFuelEntryId != null || gap.rightFuelEntryId != null) {
            "Choose a placement in the existing history."
        }

        if (leftIndex != null && rightIndex != null) {
            require(leftIndex < rightIndex) { "Gap anchors are out of chronological order." }
            if (placementChanged) {
                require(rightIndex == leftIndex + 1) { "Choose an adjacent placement boundary." }
            }
        } else if (placementChanged && leftIndex == null) {
            require(rightIndex == 0) { "A before-history gap must anchor to the first entry." }
        } else if (placementChanged && rightIndex == null) {
            require(leftIndex == entries.lastIndex) { "An after-history gap must anchor to the latest entry." }
        }
    }
}
