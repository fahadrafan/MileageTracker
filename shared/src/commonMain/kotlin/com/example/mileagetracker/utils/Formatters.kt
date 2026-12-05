package com.example.mileagetracker.utils

import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit

fun formatDistance(
    value: Double,
    unit: DistanceUnit
): String {

    return if (unit == DistanceUnit.MILES) {
        "${formatDecimal(value, 1)} mi"
    } else {
        "${formatDecimal(value, 1)} km"
    }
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