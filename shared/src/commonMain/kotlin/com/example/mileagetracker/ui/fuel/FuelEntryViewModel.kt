package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.utils.formatDecimal
import com.example.mileagetracker.utils.currentTimeMillis
import com.example.mileagetracker.utils.parseLocalDate
import com.example.mileagetracker.utils.formatLocalDate
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.domain.fuel.FuelCalculator
import com.example.mileagetracker.domain.fuel.FuelField
import com.example.mileagetracker.domain.fuel.ValidationType
import com.example.mileagetracker.domain.fuel.isFutureRefuelDate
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
    private var isEditMode = false
    private var hasUserToggledAdditionalInputs = false
    private var confirmedWarnings = emptySet<FuelEntryWarningKind>()
    private var saveJob: Job? = null
    private val fuelCalculator = FuelCalculator()

    val uiState: StateFlow<FuelEntryUiState> = _uiState.asStateFlow()

    init {
        _uiState.value = _uiState.value.copy(refillDateText = formatLocalDate(currentTimeMillis()))
    }

    fun updateDateText(value: String) {
        _uiState.value = _uiState.value.copy(
            refillDateText = value,
            dateError = null
        )
    }

    fun setDateMillis(dateMillis: Long) {
        _uiState.value = _uiState.value.copy(
            refillDateText = formatLocalDate(dateMillis),
            dateError = null
        )
    }

    fun onDateFocusLost() {
        formatDateIfNeeded()
    }

    fun onOdometerFocusLost() {
        val error = validateOdometer()
        val warning = if (error == null) checkOdometerWarning() else null
        _uiState.value = _uiState.value.copy(
            odometerError = error,
            odometerWarning = warning
        )
    }

    private fun formatDateIfNeeded() {

        val text = _uiState.value.refillDateText.trim()
        if (text.isBlank()) return

        val formattedDate = parseLocalDate(text)
        val compactDate = if (formattedDate == null && text.all { it.isDigit() }) {
            when (text.length) {
                6 -> parseLocalDate(text, "ddMMyy")
                8 -> parseLocalDate(text, "ddMMyyyy")
                else -> null
            }
        } else null
        val date = formattedDate ?: compactDate

        _uiState.value = _uiState.value.copy(
            refillDateText = compactDate?.let { formatLocalDate(it) } ?: _uiState.value.refillDateText,
            dateError = when {
                date == null -> "Invalid date"
                isFutureRefuelDate(date, currentTimeMillis()) -> "Future dates are not allowed"
                else -> null
            }
        )
    }

    private fun validateOdometer(): String? {
        val value = _uiState.value.odometer.toDoubleOrNull() ?: return null
        if (value < 0) return "Odometer cannot be negative"
        val lastOdo = _uiState.value.lastOdometer.toDoubleOrNull()
        if (lastOdo != null && value < lastOdo && !isEditMode) {
            return "Odometer cannot be less than last reading (${lastOdo.toInt()} km)"
        }
        return null
    }

    private var activeCurrency: Currency = Currency.INR

    fun setCurrency(currency: Currency) {
        if (activeCurrency != currency) {
            activeCurrency = currency
            reevaluateWarnings()
        }
    }

    private fun checkOdometerWarning(): String? {
        val value = _uiState.value.odometer.toDoubleOrNull() ?: return null
        val lastOdo = _uiState.value.lastOdometer.toDoubleOrNull() ?: return null
        val diff = value - lastOdo
        if (diff > 3000) {
            return "⚠️ +${diff.toInt()} kms since last refuel — Please double check odometer."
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
            return "⚠️ Amount paid (${activeCurrency.symbol}${amount.toInt()}) seems unusually low."
        }
        if (amount > maxAmount) {
            return "⚠️ Amount paid (${activeCurrency.symbol}${amount.toInt()}) seems unusually high."
        }
        return null
    }

    private fun checkPriceWarning(): String? {
        val price = _uiState.value.fuelPrice.toDoubleOrNull() ?: return null

        val (minPrice, maxPrice) = when (activeCurrency) {
            Currency.INR -> Pair(50.0, 300.0)
            Currency.USD, Currency.EUR, Currency.GBP, Currency.AUD, Currency.CAD, Currency.SGD, Currency.CHF -> Pair(0.50, 15.0)
            Currency.AED -> Pair(1.5, 10.0)
            Currency.JPY, Currency.CNY -> Pair(50.0, 500.0)
        }

        if (price < minPrice) {
            return "⚠️ Fuel price (${activeCurrency.symbol}${formatDecimal(price, 2)}/L) seems unusually low for ${activeCurrency.displayName}."
        }
        if (price > maxPrice) {
            return "⚠️ Fuel price (${activeCurrency.symbol}${formatDecimal(price, 2)}/L) seems unusually high."
        }
        return null
    }

    private fun checkQuantityWarning(): String? {
        val quantity = _uiState.value.fuelQuantity.toDoubleOrNull() ?: return null
        val vehicleType = _uiState.value.vehicleType
        if (vehicleType == VehicleType.BIKE && quantity > 25) {
            return "⚠️ A motorcycle tank rarely exceeds 25 Litres."
        }
        if (vehicleType == VehicleType.CAR && quantity > 100) {
            return "⚠️ A car tank rarely exceeds 100 Litres."
        }
        if (quantity > 200) {
            return "⚠️ Fuel quantity (${quantity.toInt()} L) seems unusually high."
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
        if (!isValidOdometerInput(value)) return
        if (value.length > 6) return
        _uiState.value = _uiState.value.copy(odometer = value, odometerError = null)
    }

    fun updateAmountPaid(value: String) {
        if (!isValidDecimalInput(value)) return
        if (value.substringBefore(".").length > 7) return
        _uiState.value = _uiState.value.copy(
            amountPaid = value,
            amountPaidError = null
        )

        recalculateFuel(FuelField.AMOUNT)
        reevaluateWarnings()
    }

    fun updateFuelPrice(value: String) {
        if (!isValidDecimalInput(value)) return
        if (value.substringBefore(".").length > 6) return
        _uiState.value = _uiState.value.copy(
            fuelPrice = value,
            fuelPriceError = null
        )

        recalculateFuel(FuelField.PRICE)
        reevaluateWarnings()
    }

    fun updateLitres(value: String) {
        if (!isValidDecimalInput(value)) return
        if (value.substringBefore(".").length > 4) return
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

        val dateMillis = parseLocalDate(state.refillDateText)
        val dateError = when {
            state.refillDateText.isBlank() -> "Please enter a valid date"
            dateMillis == null -> "Invalid date"
            isFutureRefuelDate(dateMillis, currentTimeMillis()) -> "Future dates are not allowed"
            else -> null
        }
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

        val odometer = state.odometer.toDoubleOrNull()
        val amountPaid = state.amountPaid.toDoubleOrNull()
        val fuelPrice = state.fuelPrice.toDoubleOrNull()
        val fuelQuantity = state.fuelQuantity.toDoubleOrNull()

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
        if (state.fullTank && odometer != null && lastOdo != null && fuelQuantity != null && fuelQuantity > 0) {
            val dist = odometer - lastOdo
            if (dist > 0) {
                val calcMileage = dist / fuelQuantity
                if (calcMileage > 100.0) {
                    mileageWarn = "Calculated trip mileage (${formatDecimal(calcMileage, 1)} km/l) seems unusually high."
                } else if (calcMileage < 2.0) {
                    mileageWarn = "Calculated trip mileage (${formatDecimal(calcMileage, 1)} km/l) seems unusually low."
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
                odometerKm = state.odometer.toDouble(),
                amountPaid = state.amountPaid.toDouble(),
                fuelPrice = state.fuelPrice.toDouble(),
                fuelQuantity = state.fuelQuantity.toDouble(),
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
                    removeAssociatedGap = !state.hasRefuellingGap && existingAssociatedGapId != null
                )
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
                            ${chronology.conflictOdometerKm?.toInt()} km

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
            } catch (required: GapPlacementRequired) {
                _uiState.value = _uiState.value.copy(gapPlacementReview = required.review)
                return@launch
            }

            vehicleRepository.updateFuelDefaults(
                vehicleId,
                state.amountPaid.toDouble(),
                state.fuelPrice.toDouble()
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
                _uiState.value = _uiState.value.copy(
                    vehicleType = it.type,
                    odometer = initialOdometer ?: _uiState.value.odometer,
                    amountPaid =
                        if (hasHistory && it.lastAmountPaid > 0)
                            it.lastAmountPaid.toInt().toString()
                        else "",

                    fuelPrice =
                        if (hasHistory && it.lastFuelPrice > 0)
                            it.lastFuelPrice.toString()
                        else "",

                    lastOdometer =
                        lastEntry?.odometerKm
                            ?.toInt()
                            ?.toString()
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
            _uiState.value =
                _uiState.value.copy(
                    vehicleType = vehicle?.type ?: VehicleType.CAR,
                    refillDateText = formatLocalDate(entry.dateMillis),
                    odometer = entry.odometerKm.toInt().toString(),
                    amountPaid = entry.amountPaid.toString(),
                    fuelPrice = entry.fuelPrice.toString(),
                    fuelQuantity = formatDecimal(entry.fuelQuantity, 2, forInput = true),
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

    private fun isValidDecimalInput(value: String): Boolean {
        return value.matches(Regex("^\\d*\\.?\\d*$"))
    }

    private fun isValidOdometerInput(value: String): Boolean {
        return value.matches(Regex("^\\d*$"))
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
