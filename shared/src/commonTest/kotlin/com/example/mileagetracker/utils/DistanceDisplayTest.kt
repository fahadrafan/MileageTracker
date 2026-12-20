package com.example.mileagetracker.utils

import com.example.mileagetracker.data.preferences.model.DistanceUnit
import kotlin.test.Test
import kotlin.test.assertEquals

class DistanceDisplayTest {
    @Test
    fun wholeDistancesAndGapFractionsHaveIndependentPrecision() {
        assertEquals("3002 km", formatWholeDistance(3002.0, DistanceUnit.KM))
        assertEquals("2500 mi", formatWholeDistance(2500.0, DistanceUnit.MILES))
        assertEquals("2500 km", formatGapReading(2500.0, DistanceUnit.KM))
        assertEquals("${formatDecimal(2500.25, 2)} km", formatGapReading(2500.25, DistanceUnit.KM))
        assertEquals("${formatDecimal(2500.5, 1)} mi", formatGapReading(2500.5, DistanceUnit.MILES))
        assertEquals("${formatDecimal(3002.0, 1)} km", formatDistance(3002.0, DistanceUnit.KM))
    }
}
