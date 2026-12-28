package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.repository.AttachmentSaveChanges
import com.example.mileagetracker.data.repository.RefuellingGapMutationService
import com.example.mileagetracker.data.repository.UpiSaveFuelResult
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.GapPlacementSelection
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.domain.repository.FuelRepository
import com.example.mileagetracker.domain.repository.RefuellingGapRepository
import com.example.mileagetracker.utils.MileageCalculator

internal sealed interface FuelSaveResult {
    data object ConfirmUpi : FuelSaveResult
    data class Committed(val upi: UpiSaveFuelResult? = null) : FuelSaveResult
}

/** Prepares save reviews and delegates the final chronology checks and writes to one transaction. */
internal class FuelEntrySaveService(
    private val fuelRepository: FuelRepository,
    private val refuellingGapRepository: RefuellingGapRepository?,
    private val gapMutationService: RefuellingGapMutationService
) {
    suspend fun checkAnomalies(entry: FuelEntry): MileageAnomalyReview? {
        val entries = fuelRepository.getEntriesForVehicleChronology(entry.vehicleId)
        val gaps = refuellingGapRepository?.getForVehicle(entry.vehicleId).orEmpty()
        val anomalies = MileageCalculator.detectMileageAnomalies(entries, entry, gaps)
        return if (anomalies.isEmpty()) null else MileageAnomalyReview(anomalies)
    }

    fun removalWarning(
        removingGap: Boolean,
        imageCount: Int,
        confirmed: Set<FuelEntryWarningKind>
    ): FuelEntryWarning? {
        if (removingGap && FuelEntryWarningKind.REMOVE_GAP !in confirmed) {
            return FuelEntryWarning(
                kind = FuelEntryWarningKind.REMOVE_GAP,
                title = "Remove refuelling gap?",
                message = "Removing this gap will recalculate your mileage."
            )
        }
        if (imageCount > 0 && FuelEntryWarningKind.REMOVE_IMAGES !in confirmed) {
            val images = if (imageCount == 1) "1 saved image" else "$imageCount saved images"
            return FuelEntryWarning(
                kind = FuelEntryWarningKind.REMOVE_IMAGES,
                title = if (imageCount == 1) "Remove attached image?" else "Remove attached images?",
                message = "Updating this entry will permanently delete $images from Fuel Garage. This cannot be undone."
            )
        }
        return null
    }

    suspend fun save(
        fuelEntry: FuelEntry,
        state: FuelEntryUiState,
        existingAssociatedGapId: Long?,
        selection: GapPlacementSelection?,
        allowRetrospective: Boolean,
        attachmentChanges: AttachmentSaveChanges,
        awaitingUpiConfirmation: Boolean,
        operationId: String?
    ): FuelSaveResult {
        val removingGap = !state.hasRefuellingGap && existingAssociatedGapId != null
        val gapBeforeEntry = if (state.hasRefuellingGap) {
            RefuellingGap(
                id = existingAssociatedGapId ?: 0L,
                vehicleId = fuelEntry.vehicleId,
                associatedFuelEntryId = fuelEntry.id.takeUnless { it == 0L },
                reason = state.gapReason,
                notes = state.gapNotes.trim().ifBlank { null }
            )
        } else {
            null
        }

        if (awaitingUpiConfirmation) {
            gapMutationService.validateFuelEntry(
                entry = fuelEntry,
                gapBeforeEntry = gapBeforeEntry,
                selection = selection,
                allowRetrospectiveInsert = allowRetrospective,
                removeAssociatedGap = removingGap,
                expectedCurrency = Currency.INR
            )
            return FuelSaveResult.ConfirmUpi
        }
        return if (operationId != null) {
            val saved = gapMutationService.saveFuelEntryForUpi(
                operationId = operationId,
                entry = fuelEntry,
                gapBeforeEntry = gapBeforeEntry,
                selection = selection,
                allowRetrospectiveInsert = allowRetrospective,
                removeAssociatedGap = removingGap,
                expectedCurrency = Currency.INR,
                attachmentChanges = attachmentChanges
            )
            FuelSaveResult.Committed(saved)
        } else {
            gapMutationService.saveFuelEntry(
                fuelEntry,
                gapBeforeEntry = gapBeforeEntry,
                selection = selection,
                allowRetrospectiveInsert = allowRetrospective,
                removeAssociatedGap = removingGap,
                expectedCurrency = state.currency,
                attachmentChanges = attachmentChanges
            )
            FuelSaveResult.Committed()
        }
    }
}
