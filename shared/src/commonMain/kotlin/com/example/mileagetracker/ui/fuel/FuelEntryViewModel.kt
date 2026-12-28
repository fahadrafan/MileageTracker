package com.example.mileagetracker.ui.fuel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mileagetracker.data.dao.FuelEntryAttachmentDao
import com.example.mileagetracker.data.dao.UpiHandoffDao
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.MileageUnit
import com.example.mileagetracker.data.repository.AttachmentSaveChanges
import com.example.mileagetracker.data.repository.FuelChronologyReviewRequired
import com.example.mileagetracker.data.repository.GapPlacementRequired
import com.example.mileagetracker.data.repository.RefuellingGapMutationService
import com.example.mileagetracker.data.repository.VehicleCurrencyChangedException
import com.example.mileagetracker.domain.attachment.AttachmentException
import com.example.mileagetracker.domain.attachment.AttachmentStore
import com.example.mileagetracker.domain.attachment.StagedAttachment
import com.example.mileagetracker.domain.fuel.FuelCalculator
import com.example.mileagetracker.domain.fuel.FuelField
import com.example.mileagetracker.domain.fuel.FuelInput
import com.example.mileagetracker.domain.fuel.GapAnchorConflict
import com.example.mileagetracker.domain.fuel.ValidationType
import com.example.mileagetracker.domain.fuel.formatRefuelDateInput
import com.example.mileagetracker.domain.fuel.readRefuelDate
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.GapPlacementSelection
import com.example.mileagetracker.domain.model.RefuellingGapReason
import com.example.mileagetracker.domain.payment.PaymentAppLauncher
import com.example.mileagetracker.domain.payment.UpiApp
import com.example.mileagetracker.domain.payment.UpiHandoffStatus
import com.example.mileagetracker.domain.payment.UpiPaymentEligibility
import com.example.mileagetracker.domain.repository.FuelRepository
import com.example.mileagetracker.domain.repository.RefuellingGapRepository
import com.example.mileagetracker.domain.repository.VehicleRepository
import com.example.mileagetracker.utils.UnitConverter
import com.example.mileagetracker.utils.currentTimeMillis
import com.example.mileagetracker.utils.formatDecimal
import com.example.mileagetracker.utils.formatDistance
import com.example.mileagetracker.utils.formatLocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class FuelEntryViewModel(
    private val fuelRepository: FuelRepository,
    private val vehicleRepository: VehicleRepository,
    gapMutationService: RefuellingGapMutationService,
    private val refuellingGapRepository: RefuellingGapRepository? = null,
    upiHandoffDao: UpiHandoffDao? = null,
    activeUpiOperationIds: MutableStateFlow<Set<String>>? = null,
    private val attachmentDao: FuelEntryAttachmentDao? = null,
    val attachmentStore: AttachmentStore? = null,
    pickerState: SavedStateHandle? = null,
    val mode: FuelEntryMode = FuelEntryMode.ADD
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        FuelEntryUiState(
            loadState = if (mode == FuelEntryMode.ADD) FuelEntryLoadState.READY else FuelEntryLoadState.LOADING,
            restoringPickerDraft = mode != FuelEntryMode.VIEW && pickerState?.contains(FuelPickerDraft.KEY) == true
        )
    )
    private val editingEntryId get() = originalValues?.entry?.id
    private var existingAssociatedGapId: Long? = null
    private var originalValues: OriginalFuelValues? = null
    private val writable get() = mode.canWrite(_uiState.value.loadState)
    private var hasUserToggledAdditionalInputs = false
    private val drafts = FuelAttachmentDrafts(_uiState, attachmentStore, pickerState.takeUnless { mode == FuelEntryMode.VIEW })
    var pendingCameraFileName: String? by drafts::pendingCameraFileName
    var onDiscardCameraFile: ((String) -> Unit)? by drafts::onDiscardCameraFile
    val attachmentWorkScope get() = viewModelScope
    private var confirmedWarnings = emptySet<FuelEntryWarningKind>()
    private var saveJob: Job? = null
    private val saveService = FuelEntrySaveService(fuelRepository, refuellingGapRepository, gapMutationService)
    private val upi = FuelUpiHandoff(_uiState, viewModelScope, upiHandoffDao, activeUpiOperationIds)
    private val fuelCalculator = FuelCalculator()

    val uiState: StateFlow<FuelEntryUiState> = _uiState.asStateFlow()

    init {
        _uiState.value = _uiState.value.copy(refillDateText = formatRefuelDateInput(currentTimeMillis()))
    }

    fun updateDateText(value: String) {
        if (!writable) return
        _uiState.value = _uiState.value.copy(
            refillDateText = value,
            dateError = null
        )
    }

    fun setDateMillis(dateMillis: Long) {
        if (!writable) return
        _uiState.value = _uiState.value.copy(
            refillDateText = formatRefuelDateInput(dateMillis),
            dateError = null
        )
    }

    fun onDateFocusLost() {
        if (!writable) return
        val date = readRefuelDate(_uiState.value.refillDateText)
        _uiState.value = _uiState.value.copy(refillDateText = date.text)
    }

    private fun validator() = FuelEntryValidator(_uiState.value, distanceUnit, fuelUnit, mileageUnit, activeCurrency)

    fun onOdometerFocusLost() {
        if (!writable) return
        _uiState.value = validator().onOdometerFocusLost()
    }

    internal var distanceUnit = DistanceUnit.KM
    internal var fuelUnit = FuelUnit.LITRES
    internal var mileageUnit = MileageUnit.AUTOMATIC
    internal var upiAppLaunchEnabled = false
    private var activeCurrency: Currency = Currency.INR

    fun setCurrency(currency: Currency) {
        if (!writable) return
        if (activeCurrency != currency || _uiState.value.currency != currency) {
            activeCurrency = currency
            _uiState.value = _uiState.value.copy(currency = currency)
            reevaluateWarnings()
        }
    }

    private fun reevaluateWarnings() {
        _uiState.value = validator().withWarnings()
    }

    fun updateOdometer(value: String) {
        if (!writable) return
        if (!FuelInput.odometer(value)) return
        _uiState.value = _uiState.value.copy(odometer = value, odometerError = null)
    }

    fun updateAmountPaid(value: String) {
        if (!writable) return
        if (!FuelInput.amount(value)) return
        _uiState.value = _uiState.value.copy(
            amountPaid = value,
            amountPaidError = null
        )

        recalculateFuel(FuelField.AMOUNT)
        reevaluateWarnings()
    }

    fun updateFuelPrice(value: String) {
        if (!writable) return
        if (!FuelInput.price(value)) return
        _uiState.value = _uiState.value.copy(
            fuelPrice = value,
            fuelPriceError = null
        )

        recalculateFuel(FuelField.PRICE)
        reevaluateWarnings()
    }

    fun updateLitres(value: String) {
        if (!writable) return
        if (!FuelInput.quantity(value)) return
        _uiState.value = _uiState.value.copy(
            fuelQuantity = value,
            fuelQuantityError = null
        )

        recalculateFuel(FuelField.QUANTITY)
        reevaluateWarnings()
    }

    fun updateFullTank(value: Boolean) {
        if (!writable) return
        _uiState.value = _uiState.value.copy(fullTank = value)
    }

    fun toggleAdditionalInputs() {
        hasUserToggledAdditionalInputs = true
        _uiState.value = _uiState.value.copy(
            isAdditionalInputsExpanded = !_uiState.value.isAdditionalInputsExpanded
        )
    }

    fun updateHasRefuellingGap(enabled: Boolean) {
        if (!writable) return
        _uiState.value = _uiState.value.copy(hasRefuellingGap = enabled)
    }

    fun updateGapReason(reason: RefuellingGapReason?) {
        if (!writable) return
        _uiState.value = _uiState.value.copy(gapReason = reason)
    }

    fun updateGapNotes(notes: String) {
        if (!writable) return
        _uiState.value = _uiState.value.copy(gapNotes = notes)
    }

    private fun saveBlocked(state: FuelEntryUiState) =
        !writable || saveJob?.isActive == true || upi.blocksSave || state.saveSuccessful || state.isProcessingAttachments

    private fun hasBlockingModalOrInFlightOperation(): Boolean {
        val state = _uiState.value
        return saveBlocked(state) ||
            state.saveWarning != null ||
            state.anomalyReview != null ||
            state.gapPlacementReview != null ||
            state.showUpiConfirmation ||
            state.upiAppPicker != null ||
            state.upiHandoffOutcome != null
    }

    fun saveFuel(vehicleId: Long) {
        if (hasBlockingModalOrInFlightOperation()) return
        upi.resetIntent()
        confirmedWarnings = emptySet()
        saveFuel(vehicleId, selection = null, upiLauncher = null)
    }

    fun requestSaveAndPayUsingUpi(vehicleId: Long, hasLauncher: Boolean) {
        if (mode != FuelEntryMode.ADD) return
        if (hasBlockingModalOrInFlightOperation()) return
        if (!UpiPaymentEligibility.isEligible(_uiState.value.currency, mode != FuelEntryMode.ADD, hasLauncher, upiAppLaunchEnabled)) return
        upi.request()
        confirmedWarnings = emptySet()
        saveFuel(vehicleId, selection = null, upiLauncher = null)
    }

    fun dismissUpiConfirmation() {
        confirmedWarnings = emptySet()
        upi.resetIntent()
        _uiState.value = _uiState.value.copy(showUpiConfirmation = false)
    }

    fun confirmSaveAndPayUsingUpi(vehicleId: Long, upiLauncher: PaymentAppLauncher) {
        if (mode != FuelEntryMode.ADD) return
        val state = _uiState.value
        if (!state.showUpiConfirmation || saveBlocked(state)) return
        if (!UpiPaymentEligibility.isEligible(state.currency, mode != FuelEntryMode.ADD, hasLauncher = true, upiAppLaunchEnabled)) {
            upi.resetIntent()
            _uiState.value = state.copy(showUpiConfirmation = false)
            return
        }
        saveFuel(vehicleId, selection = upi.confirm(), upiLauncher = upiLauncher)
    }

    fun acknowledgeUpiOutcome() = upi.acknowledgeUpiOutcome()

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
        upi.resetIntent()
        _uiState.value = _uiState.value.copy(gapPlacementReview = null)
    }

    private fun saveFuel(
        vehicleId: Long,
        selection: GapPlacementSelection?,
        upiLauncher: PaymentAppLauncher?
    ) {
        val state = _uiState.value
        if (saveBlocked(state) || (mode == FuelEntryMode.EDIT && originalValues?.entry?.vehicleId != vehicleId)) return

        val targetId = when (mode) {
            FuelEntryMode.ADD -> 0L
            FuelEntryMode.EDIT -> editingEntryId ?: return
            FuelEntryMode.VIEW -> return
        }
        val validator = validator()
        val validation = validator.validate(originalValues)
        _uiState.value = validation.state
        val inputs = validation.inputs ?: run {
            upi.resetIntent()
            return
        }
        val (dateMillis, odometer, amountPaid, fuelPrice, fuelQuantity) = inputs

        val isUpiSave = upi.requested
        val awaitingUpiConfirmation = upi.awaitingConfirmation
        if (isUpiSave) {
            val eligible = UpiPaymentEligibility.isEligible(state.currency, mode != FuelEntryMode.ADD, true, upiAppLaunchEnabled)
            if (!eligible || (!awaitingUpiConfirmation && upiLauncher == null)) {
                upi.resetIntent()
                return
            }
        }

        val activeWarnings = validator.warningsForSave(inputs)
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

        val operationId = upi.beginOperation()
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
                    id = targetId,
                    vehicleId = vehicleId,
                    dateMillis = dateMillis,
                    odometerKm = odometer,
                    amountPaid = amountPaid,
                    fuelPrice = fuelPrice,
                    fuelQuantity = fuelQuantity,
                    fullTank = state.fullTank
                )
                if (!state.hasRefuellingGap && FuelEntryWarningKind.MILEAGE_ANOMALY !in confirmedWarnings) {
                    saveService.checkAnomalies(fuelEntry)?.let { review ->
                        _uiState.update { it.copy(anomalyReview = review) }
                        return@launch
                    }
                }
                val changes = drafts.changes(state)
                saveService.removalWarning(
                    removingGap = !state.hasRefuellingGap && existingAssociatedGapId != null,
                    imageCount = changes.removedIds.size,
                    confirmed = confirmedWarnings
                )?.let { warning ->
                    _uiState.update { it.copy(saveWarning = warning) }
                    return@launch
                }

                val result = persistEntry(
                    fuelEntry, state, selection, changes, awaitingUpiConfirmation, operationId
                ) ?: return@launch

                val upiSaveResult = when (result) {
                    FuelSaveResult.ConfirmUpi -> {
                        upi.showConfirmation(selection)
                        return@launch
                    }
                    is FuelSaveResult.Committed -> result.upi
                }
                drafts.markCommitted()
                if (upiSaveResult != null) upi.markSaved(upiSaveResult.entryId)
                if (upiSaveResult?.isDuplicate != true) {
                    vehicleRepository.updateFuelDefaults(vehicleId, amountPaid, fuelPrice)
                }
                confirmedWarnings = emptySet()
                if (upiSaveResult == null) {
                    _uiState.update { it.copy(saveSuccessful = true) }
                    return@launch
                }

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

                keepOperationActive = upi.launchUpiForSavedEntry(
                    operationId = operationId!!,
                    upiLauncher = checkNotNull(upiLauncher)
                )
            } finally {
                if (operationId != null && !keepOperationActive) {
                    upi.finishOperation(operationId)
                }
                _uiState.value = _uiState.value.copy(isSaving = false)
            }
        }
    }

    // A review or failure leaves the draft intact. Only a committed result can finish the save.
    private suspend fun persistEntry(
        entry: FuelEntry,
        state: FuelEntryUiState,
        selection: GapPlacementSelection?,
        changes: AttachmentSaveChanges,
        awaitingUpiConfirmation: Boolean,
        operationId: String?
    ): FuelSaveResult? = try {
        saveService.save(
            fuelEntry = entry,
            state = state,
            existingAssociatedGapId = existingAssociatedGapId,
            selection = selection,
            allowRetrospective = FuelEntryWarningKind.RETROSPECTIVE_INSERT in confirmedWarnings,
            attachmentChanges = changes,
            awaitingUpiConfirmation = awaitingUpiConfirmation,
            operationId = operationId
        )
    } catch (changed: VehicleCurrencyChangedException) {
        activeCurrency = changed.actualCurrency
        upi.resetIntent()
        _uiState.value = _uiState.value.copy(
            currency = changed.actualCurrency,
            chronologyError = "This vehicle's currency changed to ${changed.actualCurrency.name}. Review the amounts and try saving again."
        )
        reevaluateWarnings()
        null
    } catch (required: FuelChronologyReviewRequired) {
        val chronology = required.result
        if (chronology.type == ValidationType.HARD_BLOCK) {
            upi.resetIntent()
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
        null
    } catch (conflict: GapAnchorConflict) {
        upi.resetIntent()
        _uiState.value = _uiState.value.copy(chronologyError = conflict.guidance(distanceUnit))
        null
    } catch (required: GapPlacementRequired) {
        _uiState.value = _uiState.value.copy(gapPlacementReview = required.review)
        null
    } catch (attachmentError: AttachmentException) {
        upi.resetIntent()
        _uiState.value = _uiState.value.copy(attachmentError = attachmentError.message)
        null
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (storageError: Exception) {
        upi.resetIntent()
        _uiState.value = _uiState.value.copy(
            attachmentError = storageError.message
                ?: "Unable to save receipt image(s). Your draft has been kept — please try again."
        )
        null
    }

    fun selectUpiApp(app: UpiApp, upiLauncher: PaymentAppLauncher) {
        if (mode == FuelEntryMode.ADD) upi.selectUpiApp(app, upiLauncher)
    }

    fun skipUpiAppPicker() = upi.skipUpiAppPicker()

    internal fun beginPicker(vehicleId: Long, cameraFileName: String?): Boolean {
        if (hasBlockingModalOrInFlightOperation()) return false
        if (mode == FuelEntryMode.EDIT && originalValues?.entry?.vehicleId != vehicleId) return false
        return drafts.beginPicker(vehicleId, cameraFileName, editingEntryId, fuelCalculator.editOrder())
    }

    internal fun finishPicker() {
        if (mode != FuelEntryMode.VIEW) drafts.finishPicker()
    }

    internal fun abandonPickerDraft() {
        if (mode != FuelEntryMode.VIEW) drafts.abandonPickerDraft()
    }

    private suspend fun restorePickerDraft(vehicleId: Long) {
        drafts.restorePickerDraft(vehicleId, editingEntryId) { editOrder ->
            fuelCalculator.restoreEditOrder(editOrder)
            reevaluateWarnings()
            onOdometerFocusLost()
        }
    }

    fun loadVehicleDefaults(vehicleId: Long, initialOdometer: String? = null) {

        if (mode != FuelEntryMode.ADD) return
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
        if (writable) drafts.onAttachmentProcessingStarted(count)
    }
    fun onAttachmentProcessingFinished(count: Int = 1) {
        if (writable) drafts.onAttachmentProcessingFinished(count)
    }
    fun onAttachmentStaged(staged: StagedAttachment) {
        if (writable) drafts.onAttachmentStaged(staged)
    }
    fun onAttachmentError(message: String) {
        if (writable) drafts.onAttachmentError(message)
    }
    fun clearAttachmentError() {
        if (mode != FuelEntryMode.VIEW) drafts.clearAttachmentError()
    }
    fun removeAttachment(item: AttachmentItemUi) {
        if (writable) drafts.removeAttachment(item)
    }
    fun discardUnsavedAttachments() {
        if (mode != FuelEntryMode.VIEW) drafts.discardUnsavedAttachments()
    }

    override fun onCleared() {
        if (mode != FuelEntryMode.VIEW) drafts.onCleared()
        super.onCleared()
    }

    private var loadJob: Job? = null

    fun loadEntry(vehicleId: Long, entryId: Long) {
        if (mode == FuelEntryMode.ADD) return
        loadJob?.cancel()
        _uiState.update { it.copy(loadState = FuelEntryLoadState.LOADING) }
        loadJob = viewModelScope.launch {
            val entry = fuelRepository.getEntryById(entryId)
            val vehicle = vehicleRepository.getVehicleById(vehicleId)
            if (entry == null || entry.vehicleId != vehicleId || vehicle == null) {
                abandonPickerDraft()
                _uiState.value = FuelEntryUiState(loadState = FuelEntryLoadState.UNAVAILABLE)
                return@launch
            }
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

            activeCurrency = vehicle.currency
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
            if (mode == FuelEntryMode.EDIT) {
                existingAssociatedGapId = attachedGap?.id
                drafts.resetRemovals()
                originalValues = OriginalFuelValues(entry, displayedOdometer, displayedFuelPrice, displayedFuelQuantity)
            }
            _uiState.value =
                _uiState.value.copy(
                    loadState = FuelEntryLoadState.READY,
                    vehicleType = vehicle.type,
                    currency = vehicle.currency,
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
            if (mode == FuelEntryMode.VIEW) return@launch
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

    fun clearChronologyError() {
        _uiState.value =
            _uiState.value.copy(
                chronologyError = null
            )
    }

    fun dismissSoftWarningDialog() {
        confirmedWarnings = emptySet()
        upi.resetIntent()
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
        upi.resetIntent()
        _uiState.value = _uiState.value.copy(anomalyReview = null)
    }

    fun markRefuellingGapFromAnomaly() {
        if (!writable) return
        confirmedWarnings = emptySet()
        upi.resetIntent()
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
