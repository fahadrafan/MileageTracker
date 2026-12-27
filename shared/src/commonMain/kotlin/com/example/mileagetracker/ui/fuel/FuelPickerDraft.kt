package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.domain.attachment.StagedAttachment
import com.example.mileagetracker.domain.fuel.FuelField
import com.example.mileagetracker.domain.model.RefuellingGapReason
import kotlinx.serialization.Serializable

// Only user inputs and private file references cross the picker boundary. Save operations,
// confirmation decisions, payment intents and computed statistics must never be replayed.
@Serializable
internal data class FuelPickerDraft(
    val vehicleId: Long,
    val entryId: Long?,
    val cameraFileName: String?,
    val date: String,
    val odometer: String,
    val amount: String,
    val price: String,
    val quantity: String,
    val editOrder: List<FuelField>,
    val fullTank: Boolean,
    val expanded: Boolean,
    val hasGap: Boolean,
    val reason: RefuellingGapReason?,
    val notes: String,
    val staged: List<StagedAttachment>,
    val removedIds: Set<String>
) {
    fun applyTo(loaded: FuelEntryUiState, recovered: List<StagedAttachment>): FuelEntryUiState {
        val kept = loaded.attachments.filterNot { it.id in removedIds }
        return loaded.copy(
            refillDateText = date,
            odometer = odometer,
            amountPaid = amount,
            fuelPrice = price,
            fuelQuantity = quantity,
            fullTank = fullTank,
            isAdditionalInputsExpanded = expanded,
            hasRefuellingGap = hasGap,
            gapReason = reason,
            gapNotes = notes,
            attachments = kept + recovered.map { it.toItem() },
            attachmentError = if (recovered.size == staged.size) null
                else "An unsaved photo could not be recovered. Please attach it again."
        )
    }

    companion object {
        const val KEY = "fuel.picker.draft"

        fun capture(
            state: FuelEntryUiState,
            vehicleId: Long,
            entryId: Long?,
            cameraFileName: String?,
            editOrder: List<FuelField>,
            removedIds: Set<String>
        ) = FuelPickerDraft(
            vehicleId, entryId, cameraFileName,
            state.refillDateText, state.odometer, state.amountPaid, state.fuelPrice, state.fuelQuantity,
            editOrder, state.fullTank, state.isAdditionalInputsExpanded, state.hasRefuellingGap,
            state.gapReason, state.gapNotes, state.attachments.mapNotNull { it.staged }, removedIds.toSet()
        )
    }
}

internal fun StagedAttachment.toItem() = AttachmentItemUi(
    id = id,
    fileName = fileName,
    byteLength = byteLength,
    originalByteLength = originalByteLength,
    isStaged = true,
    staged = this
)
