package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.domain.fuel.FuelInput
import com.example.mileagetracker.utils.formatDecimal
import com.example.mileagetracker.utils.currentTimeMillis
import com.example.mileagetracker.domain.fuel.readRefuelDate
import com.example.mileagetracker.utils.formatLocalDate
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mileagetracker.data.preferences.model.Currency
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class FuelEntryViewModel(
    private val fuelRepository: FuelRepository,
    private val vehicleRepository: VehicleRepository,
    private val gapMutationService: RefuellingGapMutationService,
    private val refuellingGapRepository: RefuellingGapRepository? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(FuelEntryUiState())
    private var editingEntryId: Long? = null
    private var existingAssociatedGapId: Long? = null
    private var originalEditEntry: FuelEntry? = null
    private var originalEditOdometerText: String? = null
    private var originalEditFuelPriceText: String? = null
    private var originalEditFuelQuantityText: String? = null
    private var isEditMode = false
    private var hasUserToggledAdditionalInputs = false
    private var confirmedWarnings = emptySet<FuelEntryWarningKind>()
    private var saveJob: Job? = null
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
        val lastOdo = _uiState.value.lastOdometer.toDoubleOrNull()
        val lastOdoKm = lastOdo?.let { UnitConverter.odometerToInternal(it, distanceUnit) }
        if (lastOdoKm != null && valueKm < lastOdoKm && !isEditMode) {
            val unitLabel = if (distanceUnit == DistanceUnit.MILES) "mi" else "km"
            return "Odometer cannot be less than last reading (${formatDecimal(lastOdo, 2)} $unitLabel)"
        }
        return null
    }

    internal var distanceUnit = DistanceUnit.KM
    internal var fuelUnit = FuelUnit.LITRES
    internal var mileageUnit = MileageUnit.AUTOMATIC
    private var activeCurrency: Currency = Currency.INR

    fun setCurrency(currency: Currency) {
        if (activeCurrency != currency) {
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

    fun saveFuel(vehicleId: Long) {
        val state = _uiState.value
        if (saveJob?.isActive == true ||
            state.saveWarning != null ||
            state.anomalyReview != null ||
            state.gapPlacementReview != null
        ) return
        confirmedWarnings = emptySet()
        saveFuel(vehicleId, selection = null)
    }

    fun confirmGapPlacement(vehicleId: Long, selection: GapPlacementSelection) {
        if (_uiState.value.gapPlacementReview != selection.review) return
        _uiState.value = _uiState.value.copy(gapPlacementReview = null)
        saveFuel(vehicleId, selection)
    }

    fun cancelGapPlacement() {
        confirmedWarnings = emptySet()
        _uiState.value = _uiState.value.copy(gapPlacementReview = null)
    }

    private fun saveFuel(vehicleId: Long, selection: GapPlacementSelection?) {
        val state = _uiState.value
        if (saveJob?.isActive == true || state.saveSuccessful) return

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

        if (amountPaid != null && amountPaid > 9_999_999) {
            amountPaidError = "Amount is too large"
        }

        if (fuelPrice != null && fuelPrice > 999_999) {
            fuelPriceError = "Fuel price is too large"
        }

        if (fuelQuantity != null && fuelQuantity > 9_999) {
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
            odometerError != null ||
            amountPaidError != null ||
            fuelPriceError != null ||
            fuelQuantityError != null
        )
            return

        val odometerWarn = checkOdometerWarning()
        val amountWarn = checkAmountWarning()
        val priceWarn = checkPriceWarning()
        val quantityWarn = checkQuantityWarning()

        var mileageWarn: String? = null
        val lastOdo = state.lastOdometer.toDoubleOrNull()
            ?.let { UnitConverter.odometerToInternal(it, distanceUnit) }
        if (state.fullTank && odometer != null && lastOdo != null && fuelQuantity != null && fuelQuantity > 0) {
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


        saveJob = viewModelScope.launch {

            _uiState.value = _uiState.value.copy(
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
                odometerKm = odometer!!,
                amountPaid = state.amountPaid.toDouble(),
                fuelPrice = fuelPrice!!,
                fuelQuantity = fuelQuantity!!,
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
            try {
                gapMutationService.saveFuelEntry(
                    fuelEntry,
                    gapBeforeEntry = gapBeforeEntry,
                    selection = selection,
                    allowRetrospectiveInsert = FuelEntryWarningKind.RETROSPECTIVE_INSERT in confirmedWarnings,
                    removeAssociatedGap = removingGap,
                    expectedCurrency = state.currency
                )
            } catch (changed: VehicleCurrencyChangedException) {
                activeCurrency = changed.actualCurrency
                _uiState.value = _uiState.value.copy(
                    currency = changed.actualCurrency,
                    chronologyError = "This vehicle's currency changed to ${changed.actualCurrency.name}. Review the amounts and try saving again."
                )
                reevaluateWarnings()
                return@launch
            } catch (required: FuelChronologyReviewRequired) {
                val chronology = required.result
                if (chronology.type == ValidationType.HARD_BLOCK) {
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
                _uiState.value = _uiState.value.copy(chronologyError = conflict.guidance(distanceUnit))
                return@launch
            } catch (required: GapPlacementRequired) {
                _uiState.value = _uiState.value.copy(gapPlacementReview = required.review)
                return@launch
            }

            vehicleRepository.updateFuelDefaults(
                vehicleId,
                amountPaid!!,
                fuelPrice!!
            )
            confirmedWarnings = emptySet()
            _uiState.value = _uiState.value.copy(saveSuccessful = true)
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
        }
    }

    fun loadEntryForEdit(entryId: Long) {
        viewModelScope.launch {

            val entry = fuelRepository.getEntryById(entryId) ?: return@launch
            val vehicle = vehicleRepository.getVehicleById(entry.vehicleId)
            val attachedGap = refuellingGapRepository?.getForVehicle(entry.vehicleId)
                ?.firstOrNull { it.associatedFuelEntryId == entry.id }
            isEditMode = true
            editingEntryId = entry.id
            existingAssociatedGapId = attachedGap?.id
            originalEditEntry = entry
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
                    isAdditionalInputsExpanded = if (hasUserToggledAdditionalInputs) {
                        _uiState.value.isAdditionalInputsExpanded
                    } else {
                        attachedGap != null
                    }
                )
            reevaluateWarnings()
        }
    }

    private fun calculateQuantity() {
        val state = _uiState.value
        val quantity = fuelCalculator.calculateQuantity(
            state.amountPaid.toDoubleOrNull(),
            state.fuelPrice.toDoubleOrNull()
        ) ?: return
        _uiState.value = state.copy(fuelQuantity = formatDecimal(quantity, 2, forInput = true))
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
            FuelField.AMOUNT -> state.copy(amountPaid = value)
            FuelField.PRICE -> state.copy(fuelPrice = value)
            FuelField.QUANTITY -> state.copy(fuelQuantity = value)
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
        _uiState.value = _uiState.value.copy(saveWarning = null)
    }

    fun confirmSoftWarningSave(vehicleId: Long, warning: FuelEntryWarning) {
        if (_uiState.value.saveWarning !== warning) return
        confirmedWarnings = confirmedWarnings + warning.kind
        _uiState.value = _uiState.value.copy(saveWarning = null)
        saveFuel(vehicleId, selection = null)
    }

    fun dismissAnomalyReview() {
        confirmedWarnings = emptySet()
        _uiState.value = _uiState.value.copy(anomalyReview = null)
    }

    fun markRefuellingGapFromAnomaly() {
        confirmedWarnings = emptySet()
        hasUserToggledAdditionalInputs = true
        _uiState.value = _uiState.value.copy(
            anomalyReview = null,
            hasRefuellingGap = true,
            isAdditionalInputsExpanded = true
        )
    }

    fun continueSaveAfterAnomaly(vehicleId: Long) {
        if (_uiState.value.anomalyReview == null) return
        confirmedWarnings = confirmedWarnings + FuelEntryWarningKind.MILEAGE_ANOMALY
        _uiState.value = _uiState.value.copy(anomalyReview = null)
        saveFuel(vehicleId, selection = null)
    }
}
