package com.example.mileagetracker.utils

import com.example.mileagetracker.data.preferences.model.DistanceUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DriveCalculatorTest {
    @Test
    fun calculatesDistanceRangeAndFuelWithNonMetricOdometer() {
        // Last reading: 1609.344 km (1000 mi), 10 L, 40 km/L -> max range = 400 km (248.548 mi)
        // Current reading: 1100 mi -> +100 mi driven (160.9344 km)
        val estimate = calculateDriveEstimate(
            lastOdometerKm = 1609.344,
            lastRefuelLitres = 10.0,
            effectiveMileageKmPerLitre = 40.0,
            currentOdometerDisplay = 1100.0,
            distanceUnit = DistanceUnit.MILES
        )

        assertTrue(estimate.isValidInput)
        assertFalse(estimate.isBelowLastReading)
        assertTrue(estimate.canLogFill)
        assertEquals(1000.0, estimate.lastOdometerDisplay, 0.0001)
        assertEquals(100.0, estimate.distanceDrivenDisplay, 0.0001)
        assertEquals(160.9344, estimate.distanceDrivenKm, 0.0001)
        assertEquals(239.0656, estimate.estimatedRangeRemainingKm, 0.0001)
        assertEquals(148.5484, estimate.estimatedRangeRemainingDisplay, 0.001)
        assertEquals(5.97664, estimate.estimatedFuelRemainingLitres, 0.0001)
        assertFalse(estimate.isRefuelRecommended)
    }

    @Test
    fun flagsBelowLastReadingAndLowRangeThresholdInCanonicalKm() {
        val below = calculateDriveEstimate(
            lastOdometerKm = 1609.344,
            lastRefuelLitres = 10.0,
            effectiveMileageKmPerLitre = 40.0,
            currentOdometerDisplay = 999.0,
            distanceUnit = DistanceUnit.MILES
        )
        assertFalse(below.isValidInput)
        assertTrue(below.isBelowLastReading)
        assertFalse(below.canLogFill)

        // 360 km driven -> 40 km remaining (< 50 km threshold) -> refuel recommended
        val lowRange = calculateDriveEstimate(
            lastOdometerKm = 1000.0,
            lastRefuelLitres = 10.0,
            effectiveMileageKmPerLitre = 40.0,
            currentOdometerDisplay = 1360.0,
            distanceUnit = DistanceUnit.KM
        )
        assertTrue(lowRange.isRefuelRecommended)
    }
}
