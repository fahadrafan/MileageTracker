package com.example.mileagetracker.utils

import com.example.mileagetracker.data.preferences.model.DistanceUnit

internal data class DriveEstimate(
    val lastOdometerDisplay: Double,
    val distanceDrivenKm: Double,
    val distanceDrivenDisplay: Double,
    val estimatedRangeRemainingKm: Double,
    val estimatedRangeRemainingDisplay: Double,
    val estimatedFuelRemainingLitres: Double,
    val isValidInput: Boolean,
    val isBelowLastReading: Boolean,
    val canLogFill: Boolean,
    val isRefuelRecommended: Boolean
)

/**
 * Computes distance driven, remaining range, and remaining fuel in canonical units (km, L, km/L),
 * converting inputs and outputs once at the display boundary.
 */
internal fun calculateDriveEstimate(
    lastOdometerKm: Double,
    lastRefuelLitres: Double,
    effectiveMileageKmPerLitre: Double,
    currentOdometerDisplay: Double?,
    distanceUnit: DistanceUnit
): DriveEstimate {
    val lastOdometerDisplay = UnitConverter.odometerToDisplay(lastOdometerKm, distanceUnit)
    val currentOdometerKm = currentOdometerDisplay?.let { UnitConverter.odometerToInternal(it, distanceUnit) }
    val isValidInput = currentOdometerKm != null && lastOdometerKm > 0.0 && currentOdometerKm >= lastOdometerKm
    val isBelowLastReading = currentOdometerKm != null && lastOdometerKm > 0.0 && currentOdometerKm < lastOdometerKm
    val canLogFill = currentOdometerKm != null && currentOdometerKm > lastOdometerKm

    val distanceDrivenKm = if (isValidInput) currentOdometerKm!! - lastOdometerKm else 0.0
    val distanceDrivenDisplay = UnitConverter.odometerToDisplay(distanceDrivenKm, distanceUnit)

    val estMaxDistKm = if (effectiveMileageKmPerLitre > 0.0 && lastRefuelLitres > 0.0) {
        lastRefuelLitres * effectiveMileageKmPerLitre
    } else {
        0.0
    }
    val estRangeRemainingKm = maxOf(0.0, estMaxDistKm - distanceDrivenKm)
    val estRangeRemainingDisplay = UnitConverter.odometerToDisplay(estRangeRemainingKm, distanceUnit)
    val estFuelConsumedLitres = if (effectiveMileageKmPerLitre > 0.0) {
        distanceDrivenKm / effectiveMileageKmPerLitre
    } else {
        0.0
    }
    val estFuelRemainingLitres = maxOf(0.0, lastRefuelLitres - estFuelConsumedLitres)
    val isRefuelRecommended = estFuelRemainingLitres <= (0.25 * lastRefuelLitres) || estRangeRemainingKm < 50.0

    return DriveEstimate(
        lastOdometerDisplay = lastOdometerDisplay,
        distanceDrivenKm = distanceDrivenKm,
        distanceDrivenDisplay = distanceDrivenDisplay,
        estimatedRangeRemainingKm = estRangeRemainingKm,
        estimatedRangeRemainingDisplay = estRangeRemainingDisplay,
        estimatedFuelRemainingLitres = estFuelRemainingLitres,
        isValidInput = isValidInput,
        isBelowLastReading = isBelowLastReading,
        canLogFill = canLogFill,
        isRefuelRecommended = isRefuelRecommended
    )
}
