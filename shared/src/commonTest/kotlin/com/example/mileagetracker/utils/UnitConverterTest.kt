package com.example.mileagetracker.utils

import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.MileageUnit
import kotlin.test.Test
import kotlin.test.assertEquals

class UnitConverterTest {
    @Test
    fun convertsReferenceValuesWithoutChangingPurchaseAmount() {
        assertEquals(621.371192237334, UnitConverter.odometerToDisplay(1000.0, DistanceUnit.MILES), 0.000001)
        assertEquals(2.641720523, UnitConverter.quantityToDisplay(10.0, FuelUnit.US_GALLONS), 0.000001)
        assertEquals(378.5411784, UnitConverter.priceToDisplay(100.0, FuelUnit.US_GALLONS), 0.000001)
        assertEquals(2.5, UnitConverter.costPerDistanceToDisplay(2.5, DistanceUnit.KM), 0.000001)
    }

    @Test
    fun convertsMileageToManualUnits() {
        assertEquals(
            94.08583333333333,
            UnitConverter.mileageToDisplay(40.0, DistanceUnit.MILES, FuelUnit.US_GALLONS, MileageUnit.MPG_US).value,
            0.000001
        )
        assertEquals(
            6.25,
            UnitConverter.mileageToDisplay(16.0, DistanceUnit.KM, FuelUnit.LITRES, MileageUnit.LITRES_PER_100_KM).value,
            0.000001
        )
    }

    @Test
    fun roundTripsInputValues() {
        val odometer = 12345.67
        val quantity = 37.25
        val price = 104.75
        assertEquals(odometer, UnitConverter.odometerToInternal(UnitConverter.odometerToDisplay(odometer, DistanceUnit.MILES), DistanceUnit.MILES), 0.000001)
        assertEquals(quantity, UnitConverter.quantityToInternal(UnitConverter.quantityToDisplay(quantity, FuelUnit.IMPERIAL_GALLONS), FuelUnit.IMPERIAL_GALLONS), 0.000001)
        assertEquals(price, UnitConverter.priceToInternal(UnitConverter.priceToDisplay(price, FuelUnit.IMPERIAL_GALLONS), FuelUnit.IMPERIAL_GALLONS), 0.000001)
    }

    @Test
    fun coversAllSixAutomaticCombinationsFromReferenceTable() {
        data class Case(
            val distance: DistanceUnit,
            val fuel: FuelUnit,
            val expectedMileage: Double,
            val expectedMileageLabel: String,
            val expectedQuantity: Double,
            val expectedPrice: Double,
            val expectedCostPerDistance: Double
        )

        val cases = listOf(
            Case(DistanceUnit.KM, FuelUnit.LITRES, 40.00, "km/L", 10.00, 100.00, 2.50),
            Case(DistanceUnit.KM, FuelUnit.US_GALLONS, 151.41647136, "km/gal", 2.64172052, 378.5411784, 2.50),
            Case(DistanceUnit.KM, FuelUnit.IMPERIAL_GALLONS, 181.8436, "km/Imp gal", 2.19969248, 454.609, 2.50),
            Case(DistanceUnit.MILES, FuelUnit.LITRES, 24.85484769, "mi/L", 10.00, 100.00, 4.02336),
            Case(DistanceUnit.MILES, FuelUnit.US_GALLONS, 94.08583333, "mpg", 2.64172052, 378.5411784, 4.02336),
            Case(DistanceUnit.MILES, FuelUnit.IMPERIAL_GALLONS, 112.99238198, "mpg (UK)", 2.19969248, 454.609, 4.02336)
        )

        for (c in cases) {
            val mileage = UnitConverter.mileageToDisplay(40.0, c.distance, c.fuel, MileageUnit.AUTOMATIC)
            assertEquals(c.expectedMileage, mileage.value, 0.0001)
            assertEquals(c.expectedMileageLabel, mileage.label)
            assertEquals(c.expectedQuantity, UnitConverter.quantityToDisplay(10.0, c.fuel), 0.0001)
            assertEquals(c.expectedPrice, UnitConverter.priceToDisplay(100.0, c.fuel), 0.0001)
            assertEquals(c.expectedCostPerDistance, UnitConverter.costPerDistanceToDisplay(2.5, c.distance), 0.0001)
        }
    }

    @Test
    fun repeatedUnitSwitchesLeaveCanonicalValuesIdentical() {
        val canonicalOdoKm = 12345.67
        val canonicalLitres = 37.25
        val canonicalPricePerL = 104.75
        var odo = canonicalOdoKm
        var qty = canonicalLitres
        var price = canonicalPricePerL

        repeat(100) { i ->
            val d = if (i % 2 == 0) DistanceUnit.MILES else DistanceUnit.KM
            val f = when (i % 3) {
                0 -> FuelUnit.US_GALLONS
                1 -> FuelUnit.IMPERIAL_GALLONS
                else -> FuelUnit.LITRES
            }
            odo = UnitConverter.odometerToInternal(UnitConverter.odometerToDisplay(odo, d), d)
            qty = UnitConverter.quantityToInternal(UnitConverter.quantityToDisplay(qty, f), f)
            price = UnitConverter.priceToInternal(UnitConverter.priceToDisplay(price, f), f)
        }

        assertEquals(canonicalOdoKm, odo, 1e-9)
        assertEquals(canonicalLitres, qty, 1e-9)
        assertEquals(canonicalPricePerL, price, 1e-9)
    }

    @Test
    fun unavailableMileageFormatsAsDashAcrossUnits() {
        for (value in listOf(0.0, -5.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertEquals("—", formatMileage(value, DistanceUnit.MILES, FuelUnit.US_GALLONS, MileageUnit.AUTOMATIC))
            assertEquals("—", formatMileage(value, DistanceUnit.KM, FuelUnit.LITRES, MileageUnit.LITRES_PER_100_KM))
        }
    }
}
