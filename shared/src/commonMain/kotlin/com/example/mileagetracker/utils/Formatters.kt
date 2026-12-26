package com.example.mileagetracker.utils

import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.MileageUnit

fun formatDistance(value: Double, unit: DistanceUnit): String =
    distanceLabel(UnitConverter.odometerToDisplay(value, unit), unit, 1)

internal fun formatWholeDistance(value: Double, unit: DistanceUnit): String =
    distanceLabel(UnitConverter.odometerToDisplay(value, unit), unit, 0)

internal fun formatGapReading(value: Double, unit: DistanceUnit): String {
    val displayed = UnitConverter.odometerToDisplay(value, unit)
    // Keep genuine fractions visible when they constrain a later fuel edit.
    val digits = when {
        displayed % 1.0 == 0.0 -> 0
        (displayed * 10) % 1.0 == 0.0 -> 1
        else -> 2
    }
    return distanceLabel(displayed, unit, digits)
}

private fun distanceLabel(value: Double, unit: DistanceUnit, digits: Int): String {
    val suffix = if (unit == DistanceUnit.MILES) "mi" else "km"
    return "${formatDecimal(value, digits)} $suffix"
}

fun formatFuel(
    value: Double,
    unit: FuelUnit
): String {
    return "${formatDecimal(UnitConverter.quantityToDisplay(value, unit), 2)} ${fuelUnitLabel(unit)}"
}

fun fuelUnitLabel(unit: FuelUnit): String = when (unit) {
    FuelUnit.LITRES -> "L"
    FuelUnit.GALLONS, FuelUnit.US_GALLONS -> "gal"
    FuelUnit.IMPERIAL_GALLONS -> "Imp gal"
}

fun formatFuelPrice(valuePerLitre: Double, unit: FuelUnit, currency: Currency?): String =
    currency?.let {
        formatCurrency(UnitConverter.priceToDisplay(valuePerLitre, unit), it)
    } ?: "—"

fun formatCurrency(value: Double, currency: Currency?): String =
    currency?.let { it.symbol + formatDecimal(value, 2) } ?: "—"

fun formatMileage(
    value: Double,
    distanceUnit: DistanceUnit
): String {
    if (value <= 0.0) {
        return "—"
    }

    return if (distanceUnit == DistanceUnit.MILES) {
        "${formatDecimal(value, 1)} mpg"
    } else {
        "${formatDecimal(value, 1)} km/l"
    }
}

fun formatMileage(
    value: Double,
    distanceUnit: DistanceUnit,
    fuelUnit: FuelUnit,
    mileageUnit: MileageUnit
): String {
    if (value <= 0.0 || !value.isFinite()) return "—"
    val display = UnitConverter.mileageToDisplay(value, distanceUnit, fuelUnit, mileageUnit)
    return formatDecimal(display.value, 2) + " " + display.label
}
