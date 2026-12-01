package com.example.mileagetracker.ui.fuel

import android.annotation.SuppressLint
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mileagetracker.data.entity.FuelEntry
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.repository.FuelRepository
import com.example.mileagetracker.data.repository.VehicleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.mileagetracker.ui.fuel.validation.ChronologyValidationResult
import com.example.mileagetracker.ui.fuel.validation.ValidationType

class FuelEntryViewModel(
    private val fuelRepository: FuelRepository,
    private val vehicleRepository: VehicleRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(FuelEntryUiState())
    private var editingEntryId: Long? = null
    private var isEditMode = false
    private var bypassSoftWarning = false
    private var originalOdometerKm: Double? = null
    private var originalDateMillis: Long? = null

    private enum class FuelField {
        AMOUNT,
        PRICE,
        QUANTITY
    }

    private var previousUserField: FuelField? = null
    private var currentUserField: FuelField? = null

    val uiState: StateFlow<FuelEntryUiState> = _uiState.asStateFlow()

    init {
        _uiState.value = _uiState.value.copy(refillDateText = todayDateText())
    }

    private fun todayDateText(): String {
        return SimpleDateFormat("dd-MMM-yy", Locale.getDefault()).format(Date())
    }

    private fun parseDateMillis(dateText: String): Long {
        return try {
            val formatter = SimpleDateFormat("dd-MMM-yy", Locale.getDefault())
            formatter.isLenient = false
            formatter.parse(dateText)?.time ?: System.currentTimeMillis()
        } catch (_: Exception) {
            System.currentTimeMillis()
        }
    }

    private fun isFutureDate(dateText: String): Boolean {
        return try {
            val formatter = SimpleDateFormat("dd-MMM-yy", Locale.getDefault())
            formatter.isLenient = false
            val date = formatter.parse(dateText) ?: return false
            date.after(Date())
        } catch (_: Exception) {
            false
        }
    }

    fun updateDateText(value: String) {
        _uiState.value = _uiState.value.copy(
            refillDateText = value,
            dateError = null
        )
    }

    fun setDateMillis(dateMillis: Long) {
        val formatter = SimpleDateFormat("dd-MMM-yy", Locale.getDefault())

        _uiState.value = _uiState.value.copy(
            refillDateText = formatter.format(
                Date(dateMillis)
            ),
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
        if (text.isBlank()) {
            return
        }
        // Already formatted date?
        try {
            val formatter =
                SimpleDateFormat("dd-MMM-yy", Locale.getDefault())
                    .apply { isLenient = false }
            formatter.parse(text)
            if (isFutureDate(text)) {
                _uiState.value =
                    _uiState.value.copy(
                        dateError = "Future dates are not allowed"
                    )
            } else {
                _uiState.value =
                    _uiState.value.copy(
                        dateError = null
                    )
            }
            return
        } catch (_: Exception) {
        }

        if (!text.all { it.isDigit() }) {
            _uiState.value = _uiState.value.copy(dateError = "Invalid date")
            return
        }

        val inputPattern =
            when (text.length) {
                6 -> "ddMMyy"
                8 -> "ddMMyyyy"
                else -> {
                    _uiState.value = _uiState.value.copy(dateError = "Invalid date")
                    return
                }
            }

        try {
            val inputFormat = SimpleDateFormat(inputPattern, Locale.getDefault())
                .apply {
                    isLenient = false
                }
            val outputFormat = SimpleDateFormat("dd-MMM-yy", Locale.getDefault())
            val date = inputFormat.parse(text) ?: return
            if (date.after(Date())) {

                _uiState.value =
                    _uiState.value.copy(
                        refillDateText =
                            outputFormat.format(date),
                        dateError = "Future dates are not allowed"
                    )

                return
            }
            _uiState.value =
                _uiState.value.copy(refillDateText = outputFormat.format(date), dateError = null)

        } catch (_: Exception) {
            _uiState.value = _uiState.value.copy(dateError = "Invalid date")
        }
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
            return "⚠️ Fuel price (${activeCurrency.symbol}${String.format(Locale.getDefault(), "%.2f", price)}/L) seems unusually low for ${activeCurrency.displayName}."
        }
        if (price > maxPrice) {
            return "⚠️ Fuel price (${activeCurrency.symbol}${String.format(Locale.getDefault(), "%.2f", price)}/L) seems unusually high."
        }
        return null
    }

    private fun checkQuantityWarning(): String? {
        val quantity = _uiState.value.fuelQuantity.toDoubleOrNull() ?: return null
        val vehicleType = _uiState.value.vehicleType
        if (vehicleType == com.example.mileagetracker.data.entity.VehicleType.BIKE && quantity > 25) {
            return "⚠️ A motorcycle tank rarely exceeds 25 Litres."
        }
        if (vehicleType == com.example.mileagetracker.data.entity.VehicleType.CAR && quantity > 100) {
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

        updateEditedFields(FuelField.AMOUNT)

        if (previousUserField == null) {
            previousUserField =
                when {
                    _uiState.value.fuelPrice.isNotBlank() -> FuelField.PRICE
                    _uiState.value.fuelQuantity.isNotBlank() -> FuelField.QUANTITY
                    else -> null
                }
        }

        when (setOf(previousUserField, currentUserField)) {
            setOf(FuelField.AMOUNT, FuelField.PRICE) -> calculateQuantity()
            setOf(FuelField.AMOUNT, FuelField.QUANTITY) -> calculatePrice()
        }
        reevaluateWarnings()
    }

    fun updateFuelPrice(value: String) {
        if (!isValidDecimalInput(value)) return
        if (value.substringBefore(".").length > 6) return
        _uiState.value = _uiState.value.copy(
            fuelPrice = value,
            fuelPriceError = null
        )

        updateEditedFields(FuelField.PRICE)

        if (previousUserField == null) {
            previousUserField =
                when {
                    _uiState.value.amountPaid.isNotBlank() -> FuelField.AMOUNT
                    _uiState.value.fuelQuantity.isNotBlank() -> FuelField.QUANTITY
                    else -> null
                }
        }

        when (setOf(previousUserField, currentUserField)) {
            setOf(FuelField.AMOUNT, FuelField.PRICE) -> calculateQuantity()
            setOf(FuelField.PRICE, FuelField.QUANTITY) -> calculateAmount()
        }
        reevaluateWarnings()
    }

    fun updateLitres(value: String) {
        if (!isValidDecimalInput(value)) return
        if (value.substringBefore(".").length > 4) return
        _uiState.value = _uiState.value.copy(
            fuelQuantity = value,
            fuelQuantityError = null
        )

        updateEditedFields(FuelField.QUANTITY)
        if (previousUserField == null) {
            previousUserField =
                when {
                    _uiState.value.amountPaid.isNotBlank() -> FuelField.AMOUNT
                    _uiState.value.fuelPrice.isNotBlank() -> FuelField.PRICE
                    else -> null
                }
        }

        when (setOf(previousUserField, currentUserField)) {
            setOf(FuelField.AMOUNT, FuelField.QUANTITY) -> calculatePrice()
            setOf(FuelField.PRICE, FuelField.QUANTITY) -> calculateAmount()
        }
        reevaluateWarnings()
    }

    fun updateFullTank(value: Boolean) {
        _uiState.value = _uiState.value.copy(fullTank = value)
    }

    fun saveFuel(vehicleId: Long) {
        val state = _uiState.value

        var dateError: String? = null
        var odometerError: String? = null
        var amountPaidError: String? = null
        var fuelPriceError: String? = null
        var fuelQuantityError: String? = null

        val formatter =
            SimpleDateFormat("dd-MMM-yy", Locale.getDefault()).apply {
                isLenient = false
            }

        try {
            formatter.parse(state.refillDateText)
        } catch (_: Exception) {
            dateError = "Invalid date"
        }

        if (state.refillDateText.isBlank()) {
            dateError = "Please enter a valid date"
        }

        if (dateError == null && isFutureDate(state.refillDateText)) {
            dateError = "Future dates are not allowed"
        }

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
            dateError != null ||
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
                    mileageWarn = "Calculated trip mileage (${String.format(Locale.getDefault(), "%.1f", calcMileage)} km/l) seems unusually high."
                } else if (calcMileage < 2.0) {
                    mileageWarn = "Calculated trip mileage (${String.format(Locale.getDefault(), "%.1f", calcMileage)} km/l) seems unusually low."
                }
            }
        }

        val activeWarnings = listOfNotNull(odometerWarn, amountWarn, priceWarn, quantityWarn, mileageWarn)

        if (activeWarnings.isNotEmpty() && !bypassSoftWarning) {
            _uiState.value = _uiState.value.copy(
                softWarningTitle = "Unusual Fuel Entry",
                softWarningMessage = "Some values seem higher than usual:\n\n• " +
                        activeWarnings.joinToString("\n• ") +
                        "\n\nDo you want to save anyway?",
                showSoftWarningDialog = true
            )
            return
        }


        viewModelScope.launch {

            _uiState.value = _uiState.value.copy(
                dateError = null,
                odometerError = null,
                amountPaidError = null,
                fuelPriceError = null,
                chronologyError = null
            )

            val chronologyResult =
                validateChronology(
                    vehicleId = vehicleId,
                    dateMillis = parseDateMillis(state.refillDateText),
                    odometerKm = state.odometer.toDouble()
                )

            if (chronologyResult.type == ValidationType.HARD_BLOCK) {
                println("HARD BLOCK: ${chronologyResult.conflictEntryNumber}")
                val dateText =
                    chronologyResult.conflictDateMillis
                        ?.let {
                            SimpleDateFormat(
                                "dd-MMM-yy",
                                Locale.getDefault()
                            ).format(Date(it))
                        } ?: ""
                _uiState.value =
                    _uiState.value.copy(
                        chronologyError =
                            """
                            This entry conflicts with:
                            
                            Entry #${chronologyResult.conflictEntryNumber}
                            $dateText
                            ${chronologyResult.conflictOdometerKm?.toInt()} km

                            Please edit or delete the conflicting entry first.
                            """.trimIndent()
                    )
                return@launch
            }
            if (
                chronologyResult.type == ValidationType.SOFT_WARNING &&
                !bypassSoftWarning
            ) {
                _uiState.value =
                    _uiState.value.copy(
                        showSoftWarningDialog = true
                    )

                return@launch
            }

            val fuelEntry = FuelEntry(
                id = editingEntryId ?: 0,
                vehicleId = vehicleId,
                dateMillis = parseDateMillis(state.refillDateText),
                odometerKm = state.odometer.toDouble(),
                amountPaid = state.amountPaid.toDouble(),
                fuelPrice = state.fuelPrice.toDouble(),
                fuelQuantity = state.fuelQuantity.toDouble(),
                fullTank = state.fullTank
            )
            if (editingEntryId == null) {
                fuelRepository.addFuelEntry(fuelEntry)
            } else {
                fuelRepository.updateEntry(fuelEntry)
            }

            vehicleRepository.updateFuelDefaults(
                vehicleId,
                state.amountPaid.toDouble(),
                state.fuelPrice.toDouble()
            )
            bypassSoftWarning = false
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

    @SuppressLint("DefaultLocale")
    fun loadEntryForEdit(entryId: Long) {
        viewModelScope.launch {

            val entry = fuelRepository.getEntryById(entryId) ?: return@launch
            val vehicle = vehicleRepository.getVehicleById(entry.vehicleId)
            isEditMode = true
            editingEntryId = entry.id
            originalOdometerKm = entry.odometerKm
            originalDateMillis = entry.dateMillis
            _uiState.value =
                _uiState.value.copy(
                    vehicleType = vehicle?.type ?: com.example.mileagetracker.data.entity.VehicleType.CAR,
                    refillDateText = SimpleDateFormat(
                        "dd-MMM-yy", Locale.getDefault()
                    )
                        .format(
                            Date(entry.dateMillis)
                        ),
                    odometer = entry.odometerKm.toInt().toString(),
                    amountPaid = entry.amountPaid.toString(),
                    fuelPrice = entry.fuelPrice.toString(),
                    fuelQuantity = String.format("%.2f", entry.fuelQuantity),
                    fullTank = entry.fullTank
                )
            reevaluateWarnings()
        }
    }

    @SuppressLint("DefaultLocale")
    private fun calculateQuantity() {
        val amount = _uiState.value.amountPaid.toDoubleOrNull()
        val price = _uiState.value.fuelPrice.toDoubleOrNull()
        if (
            amount == null ||
            price == null ||
            price <= 0
        ) {
            return
        }
        val quantity = amount / price
        _uiState.value = _uiState.value.copy(
            fuelQuantity = String.format("%.2f", quantity)
        )
    }

    @SuppressLint("DefaultLocale")
    private fun calculatePrice() {
        val amount = _uiState.value.amountPaid.toDoubleOrNull()
        val quantity = _uiState.value.fuelQuantity.toDoubleOrNull()

        if (
            amount == null ||
            quantity == null ||
            quantity <= 0
        ) {
            return
        }

        val price = amount / quantity

        _uiState.value = _uiState.value.copy(
            fuelPrice = String.format("%.2f", price)
        )
    }

    @SuppressLint("DefaultLocale")
    private fun calculateAmount() {
        val price = _uiState.value.fuelPrice.toDoubleOrNull()
        val quantity = _uiState.value.fuelQuantity.toDoubleOrNull()

        if (
            price == null ||
            quantity == null
        ) {
            return
        }

        val amount = price * quantity

        _uiState.value = _uiState.value.copy(
            amountPaid = String.format("%.2f", amount)
        )
    }

    private fun updateEditedFields(field: FuelField) {
        if (currentUserField != field) {
            previousUserField = currentUserField
            currentUserField = field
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

    private suspend fun validateChronology(
        vehicleId: Long,
        dateMillis: Long,
        odometerKm: Double
    ): ChronologyValidationResult {
        val entries = fuelRepository.getEntriesForVehicleChronology(vehicleId)
        val filteredEntries = entries.filter { it.id != editingEntryId }

        val sameOdometerEntry =
            filteredEntries.firstOrNull {
                it.odometerKm == odometerKm
            }

        if (sameOdometerEntry != null) {
            println("DUPLICATE ODOMETER DETECTED")
            val entryNumber =
                fuelRepository.getEntryNumber(
                    vehicleId,
                    sameOdometerEntry.id
                )

            return ChronologyValidationResult(
                type = ValidationType.HARD_BLOCK,
                conflictEntryId = sameOdometerEntry.id,
                conflictEntryNumber = entryNumber,
                conflictDateMillis = sameOdometerEntry.dateMillis,
                conflictOdometerKm = sameOdometerEntry.odometerKm
            )
        }

        val previousEntry = filteredEntries
            .filter { it.odometerKm < odometerKm }
            .maxByOrNull { it.odometerKm }

        val nextEntry = filteredEntries
            .filter { it.odometerKm > odometerKm }
            .minByOrNull { it.odometerKm }
        if (
            previousEntry != null &&
            dateMillis < previousEntry.dateMillis
        ) {
            val entryNumber =
                fuelRepository.getEntryNumber(
                    vehicleId,
                    previousEntry.id
                )
            return ChronologyValidationResult(
                conflictDateMillis = previousEntry.dateMillis,
                conflictOdometerKm = previousEntry.odometerKm,
                type = ValidationType.HARD_BLOCK,
                conflictEntryId = previousEntry.id,
                conflictEntryNumber = entryNumber
            )
        }

        if (
            nextEntry != null &&
            dateMillis > nextEntry.dateMillis
        ) {
            val entryNumber =
                fuelRepository.getEntryNumber(
                    vehicleId,
                    nextEntry.id
                )
            return ChronologyValidationResult(
                conflictDateMillis = nextEntry.dateMillis,
                conflictOdometerKm = nextEntry.odometerKm,
                type = ValidationType.HARD_BLOCK,
                conflictEntryId = nextEntry.id,
                conflictEntryNumber = entryNumber
            )
        }

        if (editingEntryId == null) {

            val highestOdometer =
                filteredEntries.maxOfOrNull {
                    it.odometerKm
                }

            if (
                highestOdometer != null &&
                odometerKm < highestOdometer
            ) {
                return ChronologyValidationResult(
                    type = ValidationType.SOFT_WARNING
                )
            }
        }

        return ChronologyValidationResult(type = ValidationType.VALID)
    }

    fun clearChronologyError() {
        _uiState.value =
            _uiState.value.copy(
                chronologyError = null
            )
    }

    fun dismissSoftWarningDialog() {
        _uiState.value =
            _uiState.value.copy(
                showSoftWarningDialog = false
            )
    }

    fun confirmSoftWarningSave(
        vehicleId: Long
    ) {
        bypassSoftWarning = true
        dismissSoftWarningDialog()
        saveFuel(vehicleId)
    }
}