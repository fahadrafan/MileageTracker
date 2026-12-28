package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.domain.model.GapPlacementReview
import com.example.mileagetracker.domain.model.RefuellingGapReason
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.domain.payment.UpiPaymentEligibility
import com.example.mileagetracker.domain.payment.UpiApp
import com.example.mileagetracker.domain.payment.UpiHandoffStatus
import com.example.mileagetracker.utils.MileageAnomalyCandidate

enum class FuelEntryMode {
    ADD, VIEW, EDIT;

    internal fun canOfferUpi(currency: Currency?, hasLauncher: Boolean, featureEnabled: Boolean) =
        this == ADD && UpiPaymentEligibility.isEligible(currency, hasLauncher, featureEnabled)

    internal fun canWrite(loadState: FuelEntryLoadState) =
        this != VIEW && loadState == FuelEntryLoadState.READY
}

enum class FuelEntryLoadState { LOADING, READY, UNAVAILABLE }

enum class FuelEntrySaveMode {
    SAVE_ONLY,
    SAVE_AND_PAY_UPI
}

data class UpiAppPickerState(
    val operationId: String,
    val apps: List<UpiApp>
)

data class UpiHandoffOutcome(
    val operationId: String,
    val status: UpiHandoffStatus,
    val title: String,
    val message: String
)

enum class FuelEntryWarningKind {
    REMOVE_GAP,
    REMOVE_IMAGES,
    UNUSUAL_VALUES,
    RETROSPECTIVE_INSERT,
    MILEAGE_ANOMALY
}

data class FuelEntryWarning(
    val kind: FuelEntryWarningKind,
    val title: String,
    val message: String
)

data class MileageAnomalyReview(
    val candidates: List<MileageAnomalyCandidate>
)

data class FuelEntryUiState(
    val loadState: FuelEntryLoadState = FuelEntryLoadState.READY,
    val refillDateText: String = "",
    val odometer: String = "",
    val lastOdometer: String = "",
    val amountPaid: String = "",
    val fuelPrice: String = "",
    val fuelQuantity: String = "",
    val fullTank: Boolean = false,
    val isAdditionalInputsExpanded: Boolean = false,
    val hasRefuellingGap: Boolean = false,
    val gapReason: RefuellingGapReason? = null,
    val gapNotes: String = "",
    val attachments: List<AttachmentItemUi> = emptyList(),
    val restoringPickerDraft: Boolean = false,
    val pickerPending: Boolean = false,
    val pendingAttachmentCount: Int = 0,
    val attachmentError: String? = null,
    val saveSuccessful: Boolean = false,
    val isSaving: Boolean = false,
    val showUpiConfirmation: Boolean = false,
    val upiAppPicker: UpiAppPickerState? = null,
    val upiHandoffOutcome: UpiHandoffOutcome? = null,
    val vehicleType: VehicleType = VehicleType.CAR,
    val currency: Currency? = null,
    val dateError: String? = null,
    val odometerError: String? = null,
    val fuelQuantityError: String? = null,
    val amountPaidError: String? = null,
    val fuelPriceError: String? = null,
    val chronologyError: String? = null,
    val odometerWarning: String? = null,
    val amountPaidWarning: String? = null,
    val fuelPriceWarning: String? = null,
    val fuelQuantityWarning: String? = null,
    val saveWarning: FuelEntryWarning? = null,
    val anomalyReview: MileageAnomalyReview? = null,
    val gapPlacementReview: GapPlacementReview? = null
) {
    val isProcessingAttachments: Boolean get() = pendingAttachmentCount > 0
}
