package com.example.mileagetracker.utils

import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit

fun formatDistance(value: Double, unit: DistanceUnit): String = distanceLabel(value, unit, 1)

internal fun formatWholeDistance(value: Double, unit: DistanceUnit): String =
    distanceLabel(value, unit, 0)

internal fun formatGapReading(value: Double, unit: DistanceUnit): String {
    // Keep genuine fractions visible when they constrain a later fuel edit.
    val digits = when {
        value % 1.0 == 0.0 -> 0
        (value * 10) % 1.0 == 0.0 -> 1
        else -> 2
    }
    return distanceLabel(value, unit, digits)
}

private fun distanceLabel(value: Double, unit: DistanceUnit, digits: Int): String {
    val suffix = if (unit == DistanceUnit.MILES) "mi" else "km"
    return "${formatDecimal(value, digits)} $suffix"
}

fun formatFuel(
    value: Double,
    unit: FuelUnit
): String {

    return if (unit == FuelUnit.GALLONS) {
        "${formatDecimal(value, 2)} gal"
    } else {
        "${formatDecimal(value, 2)} L"
    }
}

fun formatCurrency(
    value: Double,
    currency: Currency
): String {

    return "${currency.symbol}${formatDecimal(value, 2)}"
}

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