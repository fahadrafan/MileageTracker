package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.domain.fuel.FuelInput
import com.example.mileagetracker.utils.formatDecimal
import com.example.mileagetracker.utils.currentTimeMillis
import com.example.mileagetracker.domain.fuel.readRefuelDate
import com.example.mileagetracker.utils.formatLocalDate
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import kotlinx.serialization.json.Json
import androidx.lifecycle.viewModelScope
import com.example.mileagetracker.data.dao.FuelEntryAttachmentDao
import com.example.mileagetracker.data.dao.UpiHandoffDao
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.repository.AttachmentSaveChanges
import com.example.mileagetracker.domain.attachment.AttachmentException
import com.example.mileagetracker.domain.attachment.AttachmentPolicy
import com.example.mileagetracker.domain.attachment.AttachmentStore
import com.example.mileagetracker.domain.attachment.StagedAttachment
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.MileageUnit
import com.example.mileagetracker.domain.fuel.GapAnchorConflict
import com.example.mileagetracker.domain.fuel.FuelCalculator
import com.example.mileagetracker.domain.fuel.FuelField
import com.example.mileagetracker.domain.fuel.ValidationType
import com.example.mileagetracker.domain.fuel.formatRefuelDateInput
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.GapPlacementSelection
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.domain.model.RefuellingGapReason
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.domain.payment.PaymentAppLauncher
import com.example.mileagetracker.domain.payment.UpiApp
import com.example.mileagetracker.domain.payment.UpiAppLaunchRequest
import com.example.mileagetracker.domain.payment.UpiHandoffStatus
import com.example.mileagetracker.domain.payment.UpiLaunchResult
import com.example.mileagetracker.domain.payment.UpiPaymentEligibility
import com.example.mileagetracker.domain.payment.generateUpiOperationId
import com.example.mileagetracker.domain.repository.FuelRepository
import com.example.mileagetracker.domain.repository.RefuellingGapRepository
import com.example.mileagetracker.domain.repository.VehicleRepository
import com.example.mileagetracker.utils.MileageCalculator
import com.example.mileagetracker.data.repository.FuelChronologyReviewRequired
import com.example.mileagetracker.data.repository.GapPlacementRequired
import com.example.mileagetracker.data.repository.RefuellingGapMutationService
import com.example.mileagetracker.data.repository.VehicleCurrencyChangedException
import com.example.mileagetracker.utils.UnitConverter
import com.example.mileagetracker.utils.formatDistance
import com.example.mileagetracker.utils.fuelUnitLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FuelEntryViewModel(
    private val fuelRepository: FuelRepository,
    private val vehicleRepository: VehicleRepository,
    private val gapMutationService: RefuellingGapMutationService,
    private val refuellingGapRepository: RefuellingGapRepository? = null,
    private val upiHandoffDao: UpiHandoffDao? = null,
    private val activeUpiOperationIds: MutableStateFlow<Set<String>>? = null,
    private val attachmentDao: FuelEntryAttachmentDao? = null,
    val attachmentStore: AttachmentStore? = null,
    private val pickerState: SavedStateHandle? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        FuelEntryUiState(restoringPickerDraft = pickerState?.contains(FuelPickerDraft.KEY) == true)
    )
    private var editingEntryId: Long? = null
    private var existingAssociatedGapId: Long? = null
    private var originalEditEntry: FuelEntry? = null
    private var originalEditOdometerText: String? = null
    private var originalEditFuelPriceText: String? = null
    private var originalEditFuelQuantityText: String? = null
    private var isEditMode = false
    private var hasUserToggledAdditionalInputs = false
    private val removedAttachmentIds = mutableSetOf<String>()
    private var saveCommitted = false
    private var isCleared = false
    var pendingCameraFileName: String? = null
    private var abandonedCapture: String? = null
    var onDiscardCameraFile: ((String) -> Unit)? = null
        set(value) {
            field = value
            // The picker registers its cleaner only after draft restoration completes.
            if (value != null) {
                abandonedCapture?.let(value)
                abandonedCapture = null
            }
        }
    val attachmentWorkScope get() = viewModelScope
    private var confirmedWarnings = emptySet<FuelEntryWarningKind>()
    private var saveJob: Job? = null
    private var acknowledgeJob: Job? = null
    private var pendingSaveMode: FuelEntrySaveMode = FuelEntrySaveMode.SAVE_ONLY
    private var upiDisclaimerConfirmed: Boolean = false
    private var pendingUpiGapSelection: GapPlacementSelection? = null
    private var activeUpiOperationId: String? = null
    private var savedUpiEntryId: Long? = null
    private var upiLaunchInFlight: Boolean = false
    private val fuelCalculator = FuelCalculator()

    val uiState: StateFlow<FuelEntryUiState> = _uiState.asStateFlow()

    init {
        _uiState.value = _uiState.value.copy(refillDateText = formatRefuelDateInput(currentTimeMillis()))
    }

    fun updateDateText(value: String) {
        _uiState.value = _uiState.value.copy(
            refillDateText = value,
            dateError = null
        )
    }

    fun setDateMillis(dateMillis: Long) {
        _uiState.value = _uiState.value.copy(
            refillDateText = formatRefuelDateInput(dateMillis),
            dateError = null
        )
    }

    fun onDateFocusLost() {
        val date = readRefuelDate(_uiState.value.refillDateText)
        _uiState.value = _uiState.value.copy(refillDateText = date.text)
    }

    fun onOdometerFocusLost() {
        val error = validateOdometer()
        val warning = if (error == null) checkOdometerWarning() else null
        _uiState.value = _uiState.value.copy(
            odometerError = error,
            odometerWarning = warning
        )
    }

    private fun validateOdometer(): String? {
        val value = _uiState.value.odometer.toDoubleOrNull() ?: return null
        val valueKm = UnitConverter.odometerToInternal(value, distanceUnit)
        if (valueKm < 0) return "Odometer cannot be negative"
        return null
    }

    internal var distanceUnit = DistanceUnit.KM
    internal var fuelUnit = FuelUnit.LITRES
    internal var mileageUnit = MileageUnit.AUTOMATIC
    internal var upiAppLaunchEnabled = false
    private var activeCurrency: Currency = Currency.INR

    fun setCurrency(currency: Currency) {
        if (activeCurrency != currency || _uiState.value.currency != currency) {
            activeCurrency = currency
            _uiState.value = _uiState.value.copy(currency = currency)
            reevaluateWarnings()
        }
    }

    private fun checkOdometerWarning(): String? {
        val value = _uiState.value.odometer.toDoubleOrNull() ?: return null
        val lastOdo = _uiState.value.lastOdometer.toDoubleOrNull() ?: return null
        val diff = UnitConverter.odometerToInternal(value, distanceUnit) -
            UnitConverter.odometerToInternal(lastOdo, distanceUnit)
        if (diff > 3000) {
            val displayedDiff = UnitConverter.odometerToDisplay(diff, distanceUnit)
            val label = if (distanceUnit == DistanceUnit.MILES) "mi" else "km"
            return "⚠️ +" + formatDecimal(displayedDiff, 1) + " " + label +
                " since last refuel — Please double check odometer."
        }
        return null
    }

    private fun checkAmountWarning(): String? {
        val amount = _uiState.value.amountPaid.toDoubleOrNull() ?: return null

        val (minAmount, maxAmount) = when (activeCurrency) {
            Currency.INR -> Pair(50.0, 25000.0)
            Currency.USD, Currency.EUR, Currency.GBP, Currency.AUD, Currency.CAD, Currency.SGD, Currency.CHF -> Pair(2.0, 300.0)
            Currency.AED -> Pair(10.0, 1000.0)
            Currency.JPY, Currency.CNY -> Pair(100.0, 50000.0)
        }

        if (amount < minAmount) {
            return "⚠️ Amount paid (${activeCurrency.symbol}${formatDecimal(amount, 2)}) seems unusually low."
        }
        if (amount > maxAmount) {
            return "⚠️ Amount paid (${activeCurrency.symbol}${formatDecimal(amount, 2)}) seems unusually high."
        }
        return null
    }

    private fun checkPriceWarning(): String? {
        val displayedPrice = _uiState.value.fuelPrice.toDoubleOrNull() ?: return null
        val price = UnitConverter.priceToInternal(displayedPrice, fuelUnit)

        val (minPrice, maxPrice) = when (activeCurrency) {
            Currency.INR -> Pair(50.0, 300.0)
            Currency.USD, Currency.EUR, Currency.GBP, Currency.AUD, Currency.CAD, Currency.SGD, Currency.CHF -> Pair(0.50, 15.0)
            Currency.AED -> Pair(1.5, 10.0)
            Currency.JPY, Currency.CNY -> Pair(50.0, 500.0)
        }

        val unitLabel = fuelUnitLabel(fuelUnit)
        if (price < minPrice) {
            return "⚠️ Fuel price (${activeCurrency.symbol}${formatDecimal(displayedPrice, 2)}/$unitLabel) seems unusually low for ${activeCurrency.displayName}."
        }
        if (price > maxPrice) {
            return "⚠️ Fuel price (${activeCurrency.symbol}${formatDecimal(displayedPrice, 2)}/$unitLabel) seems unusually high."
        }
        return null
    }

    private fun checkQuantityWarning(): String? {
        val displayedQuantity = _uiState.value.fuelQuantity.toDoubleOrNull() ?: return null
        val quantity = UnitConverter.quantityToInternal(displayedQuantity, fuelUnit)
        val vehicleType = _uiState.value.vehicleType
        val unitLabel = fuelUnitLabel(fuelUnit)
        if (vehicleType == VehicleType.BIKE && quantity > 25) {
            val limit = formatDecimal(UnitConverter.quantityToDisplay(25.0, fuelUnit), 1)
            return "⚠️ A motorcycle tank rarely exceeds $limit $unitLabel."
        }
        if (vehicleType == VehicleType.CAR && quantity > 100) {
            val limit = formatDecimal(UnitConverter.quantityToDisplay(100.0, fuelUnit), 1)
            return "⚠️ A car tank rarely exceeds $limit $unitLabel."
        }
        if (quantity > 200) {
            return "⚠️ Fuel quantity (${formatDecimal(displayedQuantity, 2)} $unitLabel) seems unusually high."
        }
        return null
    }

    private fun reevaluateWarnings() {
        _uiState.value = _uiState.value.copy(
            amountPaidWarning = checkAmountWarning(),
            fuelPriceWarning = checkPriceWarning(),
            fuelQuantityWarning = checkQuantityWarning()
        )
    }

    fun updateOdometer(value: String) {
        if (!FuelInput.odometer(value)) return
        _uiState.value = _uiState.value.copy(odometer = value, odometerError = null)
    }

    fun updateAmountPaid(value: String) {
        if (!FuelInput.amount(value)) return
        _uiState.value = _uiState.value.copy(
            amountPaid = value,
            amountPaidError = null
        )

        recalculateFuel(FuelField.AMOUNT)
        reevaluateWarnings()
    }

    fun updateFuelPrice(value: String) {
        if (!FuelInput.price(value)) return
        _uiState.value = _uiState.value.copy(
            fuelPrice = value,
            fuelPriceError = null
        )

        recalculateFuel(FuelField.PRICE)
        reevaluateWarnings()
    }

    fun updateLitres(value: String) {
        if (!FuelInput.quantity(value)) return
        _uiState.value = _uiState.value.copy(
            fuelQuantity = value,
            fuelQuantityError = null
        )

        recalculateFuel(FuelField.QUANTITY)
        reevaluateWarnings()
    }

    fun updateFullTank(value: Boolean) {
        _uiState.value = _uiState.value.copy(fullTank = value)
    }

    fun toggleAdditionalInputs() {
        hasUserToggledAdditionalInputs = true
        _uiState.value = _uiState.value.copy(
            isAdditionalInputsExpanded = !_uiState.value.isAdditionalInputsExpanded
        )
    }

    fun updateHasRefuellingGap(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(hasRefuellingGap = enabled)
    }

    fun updateGapReason(reason: RefuellingGapReason?) {
        _uiState.value = _uiState.value.copy(gapReason = reason)
    }

    fun updateGapNotes(notes: String) {
        _uiState.value = _uiState.value.copy(gapNotes = notes)
    }

    private data class ValidatedFuelInputs(
        val dateMillis: Long,
        val odometer: Double,
        val amountPaid: Double,
        val fuelPrice: Double,
        val fuelQuantity: Double
    )

    private fun validateInputs(): ValidatedFuelInputs? {
        val state = _uiState.value
        val date = readRefuelDate(state.refillDateText)
        val dateMillis = date.millis
        val dateError = date.error
        var odometerError: String? = null
        var amountPaidError: String? = null
        var fuelPriceError: String? = null
        var fuelQuantityError: String? = null

        if (state.odometer.toDoubleOrNull() == null) {
            odometerError = "Please enter a valid odometer reading"
        }

        if (state.amountPaid.toDoubleOrNull() == null) {
            amountPaidError = "Please enter a valid amount"
        }

        if (state.fuelPrice.toDoubleOrNull() == null) {
            fuelPriceError = "Please enter a valid fuel price"
        }

        if (state.fuelQuantity.toDoubleOrNull() == null) {
            fuelQuantityError = "Please enter a valid fuel quantity"
        }

        val displayedOdometer = state.odometer.toDoubleOrNull()
        val amountPaid = state.amountPaid.toDoubleOrNull()
        val displayedFuelPrice = state.fuelPrice.toDoubleOrNull()
        val displayedFuelQuantity = state.fuelQuantity.toDoubleOrNull()
        val odometer = if (isEditMode && state.odometer == originalEditOdometerText) {
            originalEditEntry?.odometerKm
        } else displayedOdometer?.let { UnitConverter.odometerToInternal(it, distanceUnit) }
        val fuelPrice = if (isEditMode && state.fuelPrice == originalEditFuelPriceText) {
            originalEditEntry?.fuelPrice
        } else displayedFuelPrice?.let { UnitConverter.priceToInternal(it, fuelUnit) }
        val fuelQuantity = if (isEditMode && state.fuelQuantity == originalEditFuelQuantityText) {
            originalEditEntry?.fuelQuantity
        } else displayedFuelQuantity?.let { UnitConverter.quantityToInternal(it, fuelUnit) }

        if (odometer != null && odometer > 999_999) {
            odometerError = "Odometer cannot exceed 999999"
        }

        if (amountPaid != null && (!amountPaid.isFinite() || amountPaid <= 0.0)) {
            amountPaidError = "Amount must be greater than 0"
        } else if (amountPaid != null && amountPaid > 9_999_999) {
            amountPaidError = "Amount is too large"
        }

        if (fuelPrice != null && (!fuelPrice.isFinite() || fuelPrice <= 0.0)) {
            fuelPriceError = "Fuel price must be greater than 0"
        } else if (fuelPrice != null && fuelPrice > 999_999) {
            fuelPriceError = "Fuel price is too large"
        }

        if (fuelQuantity != null && (!fuelQuantity.isFinite() || fuelQuantity <= 0.0)) {
            fuelQuantityError = "Fuel quantity must be greater than 0"
        } else if (fuelQuantity != null && fuelQuantity > 9_999) {
            fuelQuantityError = "Fuel quantity is too large"
        }

        val odoErr = validateOdometer()
        if (odoErr != null) {
            odometerError = odoErr
        }

        _uiState.value = state.copy(
            refillDateText = date.text,
            dateError = dateError,
            odometerError = odometerError,
            amountPaidError = amountPaidError,
            fuelPriceError = fuelPriceError,
            fuelQuantityError = fuelQuantityError
        )

        if (
            dateMillis == null || dateError != null ||
            odometerError != null || odometer == null ||
            amountPaidError != null || amountPaid == null ||
            fuelPriceError != null || fuelPrice == null ||
            fuelQuantityError != null || fuelQuantity == null
        ) {
            return null
        }
        return ValidatedFuelInputs(
            dateMillis = dateMillis,
            odometer = odometer,
            amountPaid = amountPaid,
            fuelPrice = fuelPrice,
            fuelQuantity = fuelQuantity
        )
    }

    private fun hasBlockingModalOrInFlightOperation(): Boolean {
        val state = _uiState.value
        return saveJob?.isActive == true ||
            upiLaunchInFlight ||
            savedUpiEntryId != null ||
            state.saveSuccessful ||
            state.isProcessingAttachments ||
            state.saveWarning != null ||
            state.anomalyReview != null ||
            state.gapPlacementReview != null ||
            state.showUpiConfirmation ||
            state.upiAppPicker != null ||
            state.upiHandoffOutcome != null
    }

    private fun resetPendingUpiIntent() {
        pendingSaveMode = FuelEntrySaveMode.SAVE_ONLY
        upiDisclaimerConfirmed = false
        pendingUpiGapSelection = null
        activeUpiOperationId = null
    }

    fun saveFuel(vehicleId: Long) {
        if (hasBlockingModalOrInFlightOperation()) return
        resetPendingUpiIntent()
        confirmedWarnings = emptySet()
        saveFuel(vehicleId, selection = null, upiLauncher = null)
    }

    fun requestSaveAndPayUsingUpi(vehicleId: Long, hasLauncher: Boolean) {
        if (hasBlockingModalOrInFlightOperation()) return
        if (!UpiPaymentEligibility.isEligible(_uiState.value.currency, isEditMode, hasLauncher, upiAppLaunchEnabled)) return
        pendingSaveMode = FuelEntrySaveMode.SAVE_AND_PAY_UPI
        upiDisclaimerConfirmed = false
        pendingUpiGapSelection = null
        activeUpiOperationId = null
        confirmedWarnings = emptySet()
        saveFuel(vehicleId, selection = null, upiLauncher = null)
    }

    fun dismissUpiConfirmation() {
        confirmedWarnings = emptySet()
        resetPendingUpiIntent()
        _uiState.value = _uiState.value.copy(showUpiConfirmation = false)
    }

    fun confirmSaveAndPayUsingUpi(vehicleId: Long, upiLauncher: PaymentAppLauncher) {
        val state = _uiState.value
        if (!state.showUpiConfirmation ||
            saveJob?.isActive == true ||
            upiLaunchInFlight ||
            savedUpiEntryId != null ||
            state.saveSuccessful ||
            state.isProcessingAttachments
        ) return
        if (!UpiPaymentEligibility.isEligible(state.currency, isEditMode, hasLauncher = true, upiAppLaunchEnabled)) {
            resetPendingUpiIntent()
            _uiState.value = state.copy(showUpiConfirmation = false)
            return
        }
        pendingSaveMode = FuelEntrySaveMode.SAVE_AND_PAY_UPI
        upiDisclaimerConfirmed = true
        activeUpiOperationId = generateUpiOperationId()
        _uiState.value = state.copy(showUpiConfirmation = false)
        saveFuel(vehicleId, selection = pendingUpiGapSelection, upiLauncher = upiLauncher)
    }

    fun acknowledgeUpiOutcome() {
        val outcome = _uiState.value.upiHandoffOutcome ?: return
        if (acknowledgeJob?.isActive == true) return
        acknowledgeJob = viewModelScope.launch {
            upiHandoffDao?.updateStatus(
                operationId = outcome.operationId,
                status = UpiHandoffStatus.ACKNOWLEDGED.name,
                errorMessage = null
            )
            resetPendingUpiIntent()
            _uiState.value = _uiState.value.copy(
                upiHandoffOutcome = null,
                saveSuccessful = true
            )
        }
    }

    fun confirmGapPlacement(
        vehicleId: Long,
        selection: GapPlacementSelection,
        upiLauncher: PaymentAppLauncher? = null
    ) {
        if (_uiState.value.gapPlacementReview != selection.review) return
        _uiState.value = _uiState.value.copy(gapPlacementReview = null)
        saveFuel(vehicleId, selection, upiLauncher)
    }

    fun cancelGapPlacement() {
        confirmedWarnings = emptySet()
        resetPendingUpiIntent()
        _uiState.value = _uiState.value.copy(gapPlacementReview = null)
    }

    private fun saveFuel(
        vehicleId: Long,
        selection: GapPlacementSelection?,
        upiLauncher: PaymentAppLauncher?
    ) {
        val state = _uiState.value
        if (saveJob?.isActive == true ||
            upiLaunchInFlight ||
            savedUpiEntryId != null ||
            state.saveSuccessful ||
            state.isProcessingAttachments
        ) return

        val inputs = validateInputs() ?: run {
            resetPendingUpiIntent()
            return
        }
        val dateMillis = inputs.dateMillis
        val odometer = inputs.odometer
        val amountPaid = inputs.amountPaid
        val fuelPrice = inputs.fuelPrice
        val fuelQuantity = inputs.fuelQuantity

        val isUpiSave = pendingSaveMode == FuelEntrySaveMode.SAVE_AND_PAY_UPI
        val awaitingUpiConfirmation = isUpiSave && !upiDisclaimerConfirmed
        if (isUpiSave && (!amountPaid.isFinite() || amountPaid <= 0.0 ||
                !UpiPaymentEligibility.isEligible(state.currency, isEditMode, hasLauncher = true, upiAppLaunchEnabled))
        ) {
            if (!amountPaid.isFinite() || amountPaid <= 0.0) {
                _uiState.value = _uiState.value.copy(
                    amountPaidError = "Enter an amount greater than 0 to pay using UPI"
                )
            }
            resetPendingUpiIntent()
            return
        }
        if (isUpiSave && upiDisclaimerConfirmed && upiLauncher == null) {
            resetPendingUpiIntent()
            return
        }

        val odometerWarn = checkOdometerWarning()
        val amountWarn = checkAmountWarning()
        val priceWarn = checkPriceWarning()
        val quantityWarn = checkQuantityWarning()

        var mileageWarn: String? = null
        val lastOdo = state.lastOdometer.toDoubleOrNull()
            ?.let { UnitConverter.odometerToInternal(it, distanceUnit) }
        if (state.fullTank && lastOdo != null && fuelQuantity > 0) {
            val dist = odometer - lastOdo
            if (dist > 0) {
                val calcMileage = dist / fuelQuantity
                if (calcMileage > 100.0) {
                    val display = UnitConverter.mileageToDisplay(
                        calcMileage,
                        distanceUnit,
                        fuelUnit,
                        mileageUnit
                    )
                    mileageWarn = if (mileageUnit == MileageUnit.LITRES_PER_100_KM) {
                        "Calculated fuel consumption (${formatDecimal(display.value, 2)} ${display.label}) seems unusually low."
                    } else {
                        "Calculated trip mileage (${formatDecimal(display.value, 1)} ${display.label}) seems unusually high."
                    }
                } else if (calcMileage < 2.0) {
                    val display = UnitConverter.mileageToDisplay(
                        calcMileage,
                        distanceUnit,
                        fuelUnit,
                        mileageUnit
                    )
                    mileageWarn = if (mileageUnit == MileageUnit.LITRES_PER_100_KM) {
                        "Calculated fuel consumption (${formatDecimal(display.value, 2)} ${display.label}) seems unusually high."
                    } else {
                        "Calculated trip mileage (${formatDecimal(display.value, 1)} ${display.label}) seems unusually low."
                    }
                }
            }
        }

        val activeWarnings = listOfNotNull(odometerWarn, amountWarn, priceWarn, quantityWarn, mileageWarn)

        if (activeWarnings.isNotEmpty() && FuelEntryWarningKind.UNUSUAL_VALUES !in confirmedWarnings) {
            _uiState.value = _uiState.value.copy(
                saveWarning = FuelEntryWarning(
                    kind = FuelEntryWarningKind.UNUSUAL_VALUES,
                    title = "Unusual Fuel Entry",
                    message = "Some values seem higher than usual:\n\n• " +
                        activeWarnings.joinToString("\n• ") +
                        "\n\nDo you want to save anyway?"
                )
            )
            return
        }

        val operationId = if (isUpiSave && upiDisclaimerConfirmed) {
            activeUpiOperationId ?: generateUpiOperationId()
        } else {
            null
        }
        if (operationId != null) {
            activeUpiOperationId = operationId
            activeUpiOperationIds?.update { it + operationId }
        }

        var keepOperationActive = false
        saveJob = viewModelScope.launch {
            try {
                _uiState.value = _uiState.value.copy(
                    isSaving = true,
                    dateError = null,
                    odometerError = null,
                    amountPaidError = null,
                    fuelPriceError = null,
                    chronologyError = null
                )

                val fuelEntry = FuelEntry(
                    id = editingEntryId ?: 0,
                    vehicleId = vehicleId,
                    dateMillis = dateMillis,
                    odometerKm = odometer,
                    amountPaid = amountPaid,
                    fuelPrice = fuelPrice,
                    fuelQuantity = fuelQuantity,
                    fullTank = state.fullTank
                )
                if (!state.hasRefuellingGap && FuelEntryWarningKind.MILEAGE_ANOMALY !in confirmedWarnings) {
                    val existingEntries = fuelRepository.getEntriesForVehicleChronology(vehicleId)
                    val existingGaps = refuellingGapRepository?.getForVehicle(vehicleId).orEmpty()
                    val anomalies = MileageCalculator.detectMileageAnomalies(existingEntries, fuelEntry, existingGaps)
                    if (anomalies.isNotEmpty()) {
                        _uiState.value = _uiState.value.copy(anomalyReview = MileageAnomalyReview(anomalies))
                        return@launch
                    }
                }
                val removingGap = !state.hasRefuellingGap && existingAssociatedGapId != null
                if (removingGap && FuelEntryWarningKind.REMOVE_GAP !in confirmedWarnings) {
                    _uiState.value = _uiState.value.copy(
                        saveWarning = FuelEntryWarning(
                            kind = FuelEntryWarningKind.REMOVE_GAP,
                            title = "Remove refuelling gap?",
                            message = "Removing this gap will recalculate your mileage."
                        )
                    )
                    return@launch
                }
                if (removedAttachmentIds.isNotEmpty() && FuelEntryWarningKind.REMOVE_IMAGES !in confirmedWarnings) {
                    val count = removedAttachmentIds.size
                    val images = if (count == 1) "1 saved image" else "$count saved images"
                    _uiState.update {
                        it.copy(saveWarning = FuelEntryWarning(
                            kind = FuelEntryWarningKind.REMOVE_IMAGES,
                            title = if (count == 1) "Remove attached image?" else "Remove attached images?",
                            message = "Updating this entry will permanently delete $images from Fuel Garage. This cannot be undone."
                        ))
                    }
                    return@launch
                }
                val gapBeforeEntry = if (state.hasRefuellingGap) {
                    RefuellingGap(
                        id = existingAssociatedGapId ?: 0L,
                        vehicleId = vehicleId,
                        associatedFuelEntryId = editingEntryId,
                        reason = state.gapReason,
                        notes = state.gapNotes.trim().ifBlank { null }
                    )
                } else {
                    null
                }

                val attachmentChanges = AttachmentSaveChanges(
                    stagedAdditions = state.attachments.mapNotNull { it.staged },
                    removedIds = removedAttachmentIds.toList()
                )
                val upiSaveResult = try {
                    if (awaitingUpiConfirmation) {
                        gapMutationService.validateFuelEntry(
                            entry = fuelEntry,
                            gapBeforeEntry = gapBeforeEntry,
                            selection = selection,
                            allowRetrospectiveInsert = FuelEntryWarningKind.RETROSPECTIVE_INSERT in confirmedWarnings,
                            removeAssociatedGap = removingGap,
                            expectedCurrency = Currency.INR
                        )
                        pendingUpiGapSelection = selection
                        _uiState.value = _uiState.value.copy(showUpiConfirmation = true)
                        return@launch
                    } else if (operationId != null) {
                        gapMutationService.saveFuelEntryForUpi(
                            operationId = operationId,
                            entry = fuelEntry,
                            gapBeforeEntry = gapBeforeEntry,
                            selection = selection,
                            allowRetrospectiveInsert = FuelEntryWarningKind.RETROSPECTIVE_INSERT in confirmedWarnings,
                            removeAssociatedGap = removingGap,
                            expectedCurrency = Currency.INR,
                            attachmentChanges = attachmentChanges
                        )
                    } else {
                        gapMutationService.saveFuelEntry(
                            fuelEntry,
                            gapBeforeEntry = gapBeforeEntry,
                            selection = selection,
                            allowRetrospectiveInsert = FuelEntryWarningKind.RETROSPECTIVE_INSERT in confirmedWarnings,
                            removeAssociatedGap = removingGap,
                            expectedCurrency = state.currency,
                            attachmentChanges = attachmentChanges
                        )
                        null
                    }
                } catch (changed: VehicleCurrencyChangedException) {
                    activeCurrency = changed.actualCurrency
                    resetPendingUpiIntent()
                    _uiState.value = _uiState.value.copy(
                        currency = changed.actualCurrency,
                        chronologyError = "This vehicle's currency changed to ${changed.actualCurrency.name}. Review the amounts and try saving again."
                    )
                    reevaluateWarnings()
                    return@launch
                } catch (required: FuelChronologyReviewRequired) {
                    val chronology = required.result
                    if (chronology.type == ValidationType.HARD_BLOCK) {
                        resetPendingUpiIntent()
                        val dateText = chronology.conflictDateMillis?.let { formatLocalDate(it) }.orEmpty()
                        _uiState.value = _uiState.value.copy(
                            chronologyError =
                                """
                                This entry conflicts with:

                                Entry #${chronology.conflictEntryNumber}
                                $dateText
                                ${chronology.conflictOdometerKm?.let { formatDistance(it, distanceUnit) }.orEmpty()}

                                Please edit or delete the conflicting entry first.
                                """.trimIndent()
                        )
                    } else {
                        _uiState.value = _uiState.value.copy(
                            saveWarning = FuelEntryWarning(
                                kind = FuelEntryWarningKind.RETROSPECTIVE_INSERT,
                                title = "Earlier Fuel Entry",
                                message = "This reading falls before an existing fuel entry. Do you want to save anyway?"
                            )
                        )
                    }
                    return@launch
                } catch (conflict: GapAnchorConflict) {
                    resetPendingUpiIntent()
                    _uiState.value = _uiState.value.copy(chronologyError = conflict.guidance(distanceUnit))
                    return@launch
                } catch (required: GapPlacementRequired) {
                    _uiState.value = _uiState.value.copy(gapPlacementReview = required.review)
                    return@launch
                } catch (attachmentError: AttachmentException) {
                    resetPendingUpiIntent()
                    _uiState.value = _uiState.value.copy(attachmentError = attachmentError.message)
                    return@launch
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (storageError: Exception) {
                    resetPendingUpiIntent()
                    _uiState.value = _uiState.value.copy(
                        attachmentError = storageError.message
                            ?: "Unable to save receipt image(s). Your draft has been kept — please try again."
                    )
                    return@launch
                }

                if (upiSaveResult == null) {
                    saveCommitted = true
                    vehicleRepository.updateFuelDefaults(vehicleId, amountPaid, fuelPrice)
                    confirmedWarnings = emptySet()
                    _uiState.value = _uiState.value.copy(saveSuccessful = true)
                    return@launch
                }

                saveCommitted = true
                savedUpiEntryId = upiSaveResult.entryId
                if (!upiSaveResult.isDuplicate) {
                    vehicleRepository.updateFuelDefaults(vehicleId, amountPaid, fuelPrice)
                }
                confirmedWarnings = emptySet()

                if (upiSaveResult.isDuplicate && upiSaveResult.status != UpiHandoffStatus.SAVED_PENDING_LAUNCH) {
                    _uiState.value = _uiState.value.copy(
                        upiHandoffOutcome = UpiHandoffOutcome(
                            operationId = operationId!!,
                            status = upiSaveResult.status,
                            title = "Fuel Entry Already Saved",
                            message = "Your fuel entry was already saved. Fuel Garage cannot confirm, track, or guarantee payment."
                        )
                    )
                    return@launch
                }

                keepOperationActive = launchUpiForSavedEntry(
                    operationId = operationId!!,
                    upiLauncher = checkNotNull(upiLauncher)
                )
            } finally {
                if (operationId != null && !keepOperationActive) {
                    activeUpiOperationIds?.update { it - operationId }
                }
                _uiState.value = _uiState.value.copy(isSaving = false)
            }
        }
    }

    private suspend fun launchUpiForSavedEntry(
        operationId: String,
        upiLauncher: PaymentAppLauncher
    ): Boolean {
        val apps = try {
            withContext(Dispatchers.Default) { upiLauncher.getAvailableApps() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val reason = error.message ?: "Unable to query installed UPI apps."
            upiHandoffDao?.updateStatus(
                operationId = operationId,
                status = UpiHandoffStatus.LAUNCH_FAILED.name,
                errorMessage = reason
            )
            _uiState.value = _uiState.value.copy(
                upiHandoffOutcome = UpiHandoffOutcome(
                    operationId = operationId,
                    status = UpiHandoffStatus.LAUNCH_FAILED,
                    title = "Entry Saved — App Not Opened",
                    message = "Your fuel entry has been saved, but installed UPI apps could not be checked. Fuel Garage cannot confirm, track, or guarantee payment."
                )
            )
            return false
        }
        return when {
            apps.isEmpty() -> {
                val reason = "No compatible UPI app was found on this device."
                upiHandoffDao?.updateStatus(
                    operationId = operationId,
                    status = UpiHandoffStatus.LAUNCH_FAILED.name,
                    errorMessage = reason
                )
                _uiState.value = _uiState.value.copy(
                    upiHandoffOutcome = UpiHandoffOutcome(
                        operationId = operationId,
                        status = UpiHandoffStatus.LAUNCH_FAILED,
                        title = "Entry Saved — No UPI App Found",
                        message = "Your fuel entry has been saved, but no compatible UPI app was found on this device. Fuel Garage cannot confirm, track, or guarantee payment."
                    )
                )
                false
            }
            apps.size == 1 -> {
                openSelectedUpiApp(operationId, apps.first(), upiLauncher)
                false
            }
            else -> {
                _uiState.value = _uiState.value.copy(
                    upiAppPicker = UpiAppPickerState(
                        operationId = operationId,
                        apps = apps
                    )
                )
                true
            }
        }
    }

    fun selectUpiApp(app: UpiApp, upiLauncher: PaymentAppLauncher) {
        val picker = _uiState.value.upiAppPicker ?: return
        if (upiLaunchInFlight || acknowledgeJob?.isActive == true) return
        _uiState.value = _uiState.value.copy(upiAppPicker = null)
        viewModelScope.launch {
            try {
                openSelectedUpiApp(picker.operationId, app, upiLauncher)
            } finally {
                activeUpiOperationIds?.update { it - picker.operationId }
            }
        }
    }

    fun skipUpiAppPicker() {
        val picker = _uiState.value.upiAppPicker ?: return
        if (acknowledgeJob?.isActive == true) return
        acknowledgeJob = viewModelScope.launch {
            upiHandoffDao?.updateStatus(
                operationId = picker.operationId,
                status = UpiHandoffStatus.ACKNOWLEDGED.name,
                errorMessage = null
            )
            activeUpiOperationIds?.update { it - picker.operationId }
            resetPendingUpiIntent()
            _uiState.value = _uiState.value.copy(
                upiAppPicker = null,
                saveSuccessful = true
            )
        }
    }

    private suspend fun openSelectedUpiApp(
        operationId: String,
        app: UpiApp,
        upiLauncher: PaymentAppLauncher
    ) {
        if (upiLaunchInFlight) return
        upiLaunchInFlight = true
        try {
            val result = try {
                upiLauncher.launchApp(
                    UpiAppLaunchRequest(operationId = operationId, packageName = app.packageName)
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                UpiLaunchResult.Failed(error.message)
            }
            val outcome = when (result) {
                UpiLaunchResult.Launched -> {
                    upiHandoffDao?.updateStatus(
                        operationId = operationId,
                        status = UpiHandoffStatus.LAUNCH_ATTEMPTED.name,
                        errorMessage = null
                    )
                    UpiHandoffOutcome(
                        operationId = operationId,
                        status = UpiHandoffStatus.LAUNCH_ATTEMPTED,
                        title = "Fuel Entry Saved",
                        message = "Your fuel entry has been saved and ${app.label} was opened. Fuel Garage cannot prefill the amount, open the scanner directly, or confirm payment. Returning will not change this entry."
                    )
                }
                UpiLaunchResult.NoCompatibleApp -> {
                    val reason = "${app.label} could not be opened."
                    upiHandoffDao?.updateStatus(
                        operationId = operationId,
                        status = UpiHandoffStatus.LAUNCH_FAILED.name,
                        errorMessage = reason
                    )
                    UpiHandoffOutcome(
                        operationId = operationId,
                        status = UpiHandoffStatus.LAUNCH_FAILED,
                        title = "Entry Saved — App Not Opened",
                        message = "Your fuel entry has been saved, but ${app.label} could not be opened. Fuel Garage cannot confirm, track, or guarantee payment."
                    )
                }
                is UpiLaunchResult.Failed -> {
                    val reason = result.reason ?: "Unable to open ${app.label}."
                    upiHandoffDao?.updateStatus(
                        operationId = operationId,
                        status = UpiHandoffStatus.LAUNCH_FAILED.name,
                        errorMessage = reason
                    )
                    UpiHandoffOutcome(
                        operationId = operationId,
                        status = UpiHandoffStatus.LAUNCH_FAILED,
                        title = "Entry Saved — App Not Opened",
                        message = "Your fuel entry has been saved, but ${app.label} could not be opened. Fuel Garage cannot confirm, track, or guarantee payment."
                    )
                }
            }
            activeUpiOperationIds?.update { it - operationId }
            _uiState.value = _uiState.value.copy(upiHandoffOutcome = outcome)
        } finally {
            upiLaunchInFlight = false
        }
    }

    internal fun beginPicker(vehicleId: Long, cameraFileName: String?): Boolean {
        val state = _uiState.value
        if (state.restoringPickerDraft || pickerState?.contains(FuelPickerDraft.KEY) == true ||
            hasBlockingModalOrInFlightOperation()
        ) return false
        if (pickerState != null) {
            val draft = FuelPickerDraft.capture(
                state, vehicleId, editingEntryId, cameraFileName, fuelCalculator.editOrder(), removedAttachmentIds
            )
            val encoded = Json.encodeToString(draft)
            // Keep the saved-state bundle small even if a long note was pasted.
            if (encoded.length > 64 * 1024) {
                onAttachmentError("Please shorten the refuelling gap notes before adding a photo.")
                return false
            }
            pickerState[FuelPickerDraft.KEY] = encoded
        }
        pendingCameraFileName = cameraFileName
        _uiState.update { it.copy(pickerPending = true) }
        return true
    }

    internal fun finishPicker() {
        pendingCameraFileName = null
        pickerState?.remove<String>(FuelPickerDraft.KEY)
        _uiState.update { it.copy(pickerPending = false) }
    }

    private fun readPickerDraft() = pickerState?.get<String>(FuelPickerDraft.KEY)?.let {
        runCatching { Json.decodeFromString<FuelPickerDraft>(it) }.getOrNull()
    }

    // Only an explicit exit or a rejected draft establishes abandonment. A stopped
    // Activity's onCleared alone cannot tell us whether a picker result is coming.
    internal fun abandonPickerDraft() {
        val draft = readPickerDraft()
        val capture = pendingCameraFileName ?: draft?.cameraFileName
        finishPicker()
        draft?.staged?.forEach { attachmentStore?.discardStaged(it.fileName) }
        if (capture != null) {
            val cleaner = onDiscardCameraFile
            if (cleaner != null) cleaner(capture) else abandonedCapture = capture
        }
    }

    // Load the original entry first so edit precision, gap identity and stored images
    // come from Room. Register the result launcher only after this overlay is complete.
    private suspend fun restorePickerDraft(vehicleId: Long) {
        if (!_uiState.value.restoringPickerDraft) return
        try {
            val draft = readPickerDraft()
            if (draft == null || draft.vehicleId != vehicleId || draft.entryId != editingEntryId) {
                abandonPickerDraft()
                onAttachmentError("Could not restore this draft. Please check the entry and attach the photo again.")
                return
            }
            val recovered = withContext(Dispatchers.IO) {
                draft.staged.filter {
                    val valid = attachmentStore?.isStagedAttachmentValid(it) == true
                    if (!valid) attachmentStore?.discardStaged(it.fileName)
                    valid
                }
            }
            pendingCameraFileName = draft.cameraFileName
            val storedIds = _uiState.value.attachments.map { it.id }.toSet()
            removedAttachmentIds.addAll(draft.removedIds.intersect(storedIds))
            fuelCalculator.restoreEditOrder(draft.editOrder)
            _uiState.update { draft.applyTo(it, recovered).copy(pickerPending = true) }
            reevaluateWarnings()
            onOdometerFocusLost()
        } finally {
            _uiState.update { it.copy(restoringPickerDraft = false) }
        }
    }

    fun loadVehicleDefaults(vehicleId: Long, initialOdometer: String? = null) {

        if (isEditMode) return
        viewModelScope.launch {
            val vehicle = vehicleRepository.getVehicleById(vehicleId)
            val lastEntry = fuelRepository.getLatestEntry(vehicleId)
            vehicle?.let {

                val hasHistory = lastEntry != null
                activeCurrency = it.currency
                _uiState.value = _uiState.value.copy(
                    vehicleType = it.type,
                    currency = it.currency,
                    odometer = initialOdometer ?: _uiState.value.odometer,
                    amountPaid =
                        if (hasHistory && it.lastAmountPaid > 0)
                            formatDecimal(it.lastAmountPaid, 2, forInput = true)
                        else "",

                    fuelPrice =
                        if (hasHistory && it.lastFuelPrice > 0)
                            formatDecimal(
                                UnitConverter.priceToDisplay(it.lastFuelPrice, fuelUnit),
                                2,
                                forInput = true
                            )
                        else "",

                    lastOdometer =
                        lastEntry?.odometerKm
                            ?.let { UnitConverter.odometerToDisplay(it, distanceUnit) }
                            ?.let { formatDecimal(it, 2, forInput = true) }
                            ?: "",
                )
                calculateQuantity()
                reevaluateWarnings()
                if (_uiState.value.odometer.isNotBlank()) {
                    onOdometerFocusLost()
                }
            }
            restorePickerDraft(vehicleId)
        }
    }

    fun onAttachmentProcessingStarted(count: Int) {
        if (count <= 0) return
        _uiState.update {
            it.copy(
                pendingAttachmentCount = it.pendingAttachmentCount + count
            )
        }
    }

    fun onAttachmentProcessingFinished(count: Int = 1) {
        if (count <= 0) return
        _uiState.update {
            it.copy(
                pendingAttachmentCount = (it.pendingAttachmentCount - count).coerceAtLeast(0)
            )
        }
    }

    fun onAttachmentStaged(staged: StagedAttachment) {
        if (isCleared || saveCommitted) {
            attachmentStore?.discardStaged(staged.fileName)
            return
        }
        val current = _uiState.value.attachments
        if (current.size >= AttachmentPolicy.MAX_PER_ENTRY) {
            attachmentStore?.discardStaged(staged.fileName)
            onAttachmentError("You can attach up to ${AttachmentPolicy.MAX_PER_ENTRY} images per fuel entry.")
            return
        }
        val item = staged.toItem()
        _uiState.update {
            it.copy(
                attachments = it.attachments + item
            )
        }
    }

    fun onAttachmentError(message: String) {
        _uiState.update { state ->
            val combined = if (state.attachmentError.isNullOrBlank()) {
                message
            } else if (message in state.attachmentError) {
                state.attachmentError
            } else {
                "${state.attachmentError}\n$message"
            }
            state.copy(attachmentError = combined)
        }
    }

    fun clearAttachmentError() {
        _uiState.update { it.copy(attachmentError = null) }
    }

    fun removeAttachment(item: AttachmentItemUi) {
        val state = _uiState.value
        if (state.isSaving || state.saveSuccessful || state.saveWarning != null || item !in state.attachments) return
        if (item.isStaged) {
            attachmentStore?.discardStaged(item.fileName)
        } else {
            removedAttachmentIds.add(item.id)
        }
        _uiState.update { state ->
            state.copy(
                attachments = state.attachments.filterNot { it.id == item.id },
                attachmentError = null
            )
        }
    }

    fun discardUnsavedAttachments() {
        if (saveCommitted) return
        val stagedFiles = _uiState.value.attachments.filter { it.isStaged }.map { it.fileName }
        stagedFiles.forEach { attachmentStore?.discardStaged(it) }
    }

    override fun onCleared() {
        isCleared = true
        // A stopped Activity can be destroyed while the external picker still owns the
        // capture. The restored screen takes over cleanup, or startup expires abandoned files.
        if (pickerState?.contains(FuelPickerDraft.KEY) == true) {
            onDiscardCameraFile = null
            super.onCleared()
            return
        }
        pendingCameraFileName?.let { fileName ->
            pendingCameraFileName = null
            onDiscardCameraFile?.invoke(fileName)
        }
        onDiscardCameraFile = null
        discardUnsavedAttachments()
        super.onCleared()
    }

    fun loadEntryForEdit(entryId: Long) {
        viewModelScope.launch {

            val entry = fuelRepository.getEntryById(entryId) ?: run {
                abandonPickerDraft()
                _uiState.update { it.copy(restoringPickerDraft = false, chronologyError = "This entry no longer exists.") }
                return@launch
            }
            val vehicle = vehicleRepository.getVehicleById(entry.vehicleId)
            val attachedGap = refuellingGapRepository?.getForVehicle(entry.vehicleId)
                ?.firstOrNull { it.associatedFuelEntryId == entry.id }
            val existingAttachments = attachmentDao?.getForEntry(entry.id).orEmpty().map {
                AttachmentItemUi(
                    id = it.id,
                    fileName = it.fileName,
                    byteLength = it.byteLength,
                    originalByteLength = null,
                    isStaged = false,
                    staged = null
                )
            }
            isEditMode = true
            editingEntryId = entry.id
            existingAssociatedGapId = attachedGap?.id
            originalEditEntry = entry
            removedAttachmentIds.clear()
            activeCurrency = vehicle?.currency ?: Currency.INR
            val displayedOdometer = formatDecimal(
                UnitConverter.odometerToDisplay(entry.odometerKm, distanceUnit),
                2,
                forInput = true
            )
            val displayedFuelPrice = formatDecimal(
                UnitConverter.priceToDisplay(entry.fuelPrice, fuelUnit),
                2,
                forInput = true
            )
            val displayedFuelQuantity = formatDecimal(
                UnitConverter.quantityToDisplay(entry.fuelQuantity, fuelUnit),
                2,
                forInput = true
            )
            originalEditOdometerText = displayedOdometer
            originalEditFuelPriceText = displayedFuelPrice
            originalEditFuelQuantityText = displayedFuelQuantity
            _uiState.value =
                _uiState.value.copy(
                    vehicleType = vehicle?.type ?: VehicleType.CAR,
                    currency = vehicle?.currency ?: Currency.INR,
                    refillDateText = formatRefuelDateInput(entry.dateMillis),
                    odometer = displayedOdometer,
                    amountPaid = entry.amountPaid.toString(),
                    fuelPrice = displayedFuelPrice,
                    fuelQuantity = displayedFuelQuantity,
                    fullTank = entry.fullTank,
                    hasRefuellingGap = attachedGap != null,
                    gapReason = attachedGap?.reason,
                    gapNotes = attachedGap?.notes.orEmpty(),
                    attachments = existingAttachments,
                    isAdditionalInputsExpanded = if (hasUserToggledAdditionalInputs) {
                        _uiState.value.isAdditionalInputsExpanded
                    } else {
                        attachedGap != null || existingAttachments.isNotEmpty()
                    }
                )
            restorePickerDraft(entry.vehicleId)
            reevaluateWarnings()
        }
    }

    private fun calculateQuantity() {
        val state = _uiState.value
        val quantity = fuelCalculator.calculateQuantity(
            state.amountPaid.toDoubleOrNull(),
            state.fuelPrice.toDoubleOrNull()
        ) ?: return
        _uiState.value = state.copy(
            fuelQuantity = formatDecimal(quantity, 2, forInput = true),
            fuelQuantityError = null
        )
    }

    private fun recalculateFuel(editedField: FuelField) {
        val state = _uiState.value
        val result = fuelCalculator.onEdit(
            field = editedField,
            amount = state.amountPaid,
            price = state.fuelPrice,
            quantity = state.fuelQuantity
        ) ?: return
        val value = formatDecimal(result.value, 2, forInput = true)
        _uiState.value = when (result.field) {
            FuelField.AMOUNT -> state.copy(amountPaid = value, amountPaidError = null)
            FuelField.PRICE -> state.copy(fuelPrice = value, fuelPriceError = null)
            FuelField.QUANTITY -> state.copy(fuelQuantity = value, fuelQuantityError = null)
        }
    }

    fun isEditing(): Boolean {
        return editingEntryId != null
    }

    fun clearChronologyError() {
        _uiState.value =
            _uiState.value.copy(
                chronologyError = null
            )
    }

    fun dismissSoftWarningDialog() {
        confirmedWarnings = emptySet()
        resetPendingUpiIntent()
        _uiState.value = _uiState.value.copy(saveWarning = null)
    }

    fun confirmSoftWarningSave(
        vehicleId: Long,
        warning: FuelEntryWarning,
        upiLauncher: PaymentAppLauncher? = null
    ) {
        if (_uiState.value.saveWarning !== warning) return
        confirmedWarnings = confirmedWarnings + warning.kind
        _uiState.value = _uiState.value.copy(saveWarning = null)
        saveFuel(vehicleId, selection = null, upiLauncher = upiLauncher)
    }

    fun dismissAnomalyReview() {
        confirmedWarnings = emptySet()
        resetPendingUpiIntent()
        _uiState.value = _uiState.value.copy(anomalyReview = null)
    }

    fun markRefuellingGapFromAnomaly() {
        confirmedWarnings = emptySet()
        resetPendingUpiIntent()
        hasUserToggledAdditionalInputs = true
        _uiState.value = _uiState.value.copy(
            anomalyReview = null,
            hasRefuellingGap = true,
            isAdditionalInputsExpanded = true
        )
    }

    fun continueSaveAfterAnomaly(
        vehicleId: Long,
        upiLauncher: PaymentAppLauncher? = null
    ) {
        if (_uiState.value.anomalyReview == null) return
        confirmedWarnings = confirmedWarnings + FuelEntryWarningKind.MILEAGE_ANOMALY
        _uiState.value = _uiState.value.copy(anomalyReview = null)
        saveFuel(vehicleId, selection = null, upiLauncher = upiLauncher)
    }
}
