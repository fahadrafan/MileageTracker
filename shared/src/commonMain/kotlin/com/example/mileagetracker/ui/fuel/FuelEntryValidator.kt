package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.MileageUnit
import com.example.mileagetracker.domain.fuel.readRefuelDate
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.utils.UnitConverter
import com.example.mileagetracker.utils.formatDecimal
import com.example.mileagetracker.utils.fuelUnitLabel

internal data class ValidatedFuelInputs(
    val dateMillis: Long,
    val odometer: Double,
    val amountPaid: Double,
    val fuelPrice: Double,
    val fuelQuantity: Double
)

// Retain the original precision when rounded display values are left untouched in Edit.
internal data class OriginalFuelValues(
    val entry: FuelEntry,
    val odometer: String,
    val fuelPrice: String,
    val fuelQuantity: String
)

internal data class FuelValidationResult(val state: FuelEntryUiState, val inputs: ValidatedFuelInputs?)

internal class FuelEntryValidator(
    private val state: FuelEntryUiState,
    private val distanceUnit: DistanceUnit,
    private val fuelUnit: FuelUnit,
    private val mileageUnit: MileageUnit,
    private val activeCurrency: Currency
) {
    private fun validateOdometer(): String? {
        val value = state.odometer.toDoubleOrNull() ?: return null
        val valueKm = UnitConverter.odometerToInternal(value, distanceUnit)
        if (valueKm < 0) return "Odometer cannot be negative"
        return null
    }

    private fun checkOdometerWarning(): String? {
        val value = state.odometer.toDoubleOrNull() ?: return null
        val lastOdo = state.lastOdometer.toDoubleOrNull() ?: return null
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
        val amount = state.amountPaid.toDoubleOrNull() ?: return null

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
        val displayedPrice = state.fuelPrice.toDoubleOrNull() ?: return null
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
        val displayedQuantity = state.fuelQuantity.toDoubleOrNull() ?: return null
        val quantity = UnitConverter.quantityToInternal(displayedQuantity, fuelUnit)
        val vehicleType = state.vehicleType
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

    fun withWarnings() = state.copy(
        amountPaidWarning = checkAmountWarning(),
        fuelPriceWarning = checkPriceWarning(),
        fuelQuantityWarning = checkQuantityWarning()
    )

    fun onOdometerFocusLost(): FuelEntryUiState {
        val error = validateOdometer()
        return state.copy(
            odometerError = error,
            odometerWarning = if (error == null) checkOdometerWarning() else null
        )
    }

    fun validate(original: OriginalFuelValues?): FuelValidationResult {
        val date = readRefuelDate(state.refillDateText)
        val dateMillis = date.millis
        val dateError = date.error
        val displayedOdometer = state.odometer.toDoubleOrNull()
        val amountPaid = state.amountPaid.toDoubleOrNull()
        val displayedFuelPrice = state.fuelPrice.toDoubleOrNull()
        val displayedFuelQuantity = state.fuelQuantity.toDoubleOrNull()
        var odometerError: String? = null
        var amountPaidError: String? = null
        var fuelPriceError: String? = null
        var fuelQuantityError: String? = null

        if (displayedOdometer == null) {
            odometerError = "Please enter a valid odometer reading"
        }

        if (amountPaid == null) {
            amountPaidError = "Please enter a valid amount"
        }

        if (displayedFuelPrice == null) {
            fuelPriceError = "Please enter a valid fuel price"
        }

        if (displayedFuelQuantity == null) {
            fuelQuantityError = "Please enter a valid fuel quantity"
        }

        val odometer = if (original != null && state.odometer == original.odometer) {
            original.entry.odometerKm
        } else displayedOdometer?.let { UnitConverter.odometerToInternal(it, distanceUnit) }
        val fuelPrice = if (original != null && state.fuelPrice == original.fuelPrice) {
            original.entry.fuelPrice
        } else displayedFuelPrice?.let { UnitConverter.priceToInternal(it, fuelUnit) }
        val fuelQuantity = if (original != null && state.fuelQuantity == original.fuelQuantity) {
            original.entry.fuelQuantity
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

        val checked = state.copy(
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
            return FuelValidationResult(checked, null)
        }
        val inputs = ValidatedFuelInputs(
            dateMillis = dateMillis,
            odometer = odometer,
            amountPaid = amountPaid,
            fuelPrice = fuelPrice,
            fuelQuantity = fuelQuantity
        )
        return FuelValidationResult(checked, inputs)
    }

    fun warningsForSave(inputs: ValidatedFuelInputs): List<String> {
        val odometer = inputs.odometer
        val fuelQuantity = inputs.fuelQuantity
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

        return listOfNotNull(odometerWarn, amountWarn, priceWarn, quantityWarn, mileageWarn)
    }
}
