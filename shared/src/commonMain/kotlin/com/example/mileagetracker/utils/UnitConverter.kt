package com.example.mileagetracker.utils

import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.MileageUnit

/** Converts values at the UI boundary. Stored measurements remain km, litres and price/L. */
object UnitConverter {
    private const val KILOMETRES_PER_MILE = 1.609344
    private const val LITRES_PER_US_GALLON = 3.785411784
    private const val LITRES_PER_IMPERIAL_GALLON = 4.54609

    fun distanceFactor(unit: DistanceUnit): Double = when (unit) {
        DistanceUnit.KM -> 1.0
        DistanceUnit.MILES -> KILOMETRES_PER_MILE
    }

    fun fuelFactor(unit: FuelUnit): Double = when (unit) {
        FuelUnit.LITRES -> 1.0
        FuelUnit.GALLONS, FuelUnit.US_GALLONS -> LITRES_PER_US_GALLON
        FuelUnit.IMPERIAL_GALLONS -> LITRES_PER_IMPERIAL_GALLON
    }

    fun odometerToDisplay(odometerKm: Double, unit: DistanceUnit): Double =
        odometerKm / distanceFactor(unit)

    fun odometerToInternal(reading: Double, unit: DistanceUnit): Double =
        reading * distanceFactor(unit)

    fun quantityToDisplay(quantityLitres: Double, unit: FuelUnit): Double =
        quantityLitres / fuelFactor(unit)

    fun quantityToInternal(quantity: Double, unit: FuelUnit): Double =
        quantity * fuelFactor(unit)

    fun priceToDisplay(pricePerLitre: Double, unit: FuelUnit): Double =
        pricePerLitre * fuelFactor(unit)

    fun priceToInternal(pricePerFuelUnit: Double, unit: FuelUnit): Double =
        pricePerFuelUnit / fuelFactor(unit)

    data class MileageDisplay(val value: Double, val label: String)

    fun mileageToDisplay(
        mileageKmPerLitre: Double,
        distanceUnit: DistanceUnit,
        fuelUnit: FuelUnit,
        mileageUnit: MileageUnit
    ): MileageDisplay {
        require(mileageKmPerLitre.isFinite() && mileageKmPerLitre > 0.0)
        if (mileageUnit == MileageUnit.AUTOMATIC) {
            return MileageDisplay(
                mileageKmPerLitre * fuelFactor(fuelUnit) / distanceFactor(distanceUnit),
                automaticMileageLabel(distanceUnit, fuelUnit)
            )
        }
        val value = when (mileageUnit) {
            MileageUnit.KM_PER_LITRE -> mileageKmPerLitre
            MileageUnit.MPG_US -> mileageKmPerLitre * LITRES_PER_US_GALLON / KILOMETRES_PER_MILE
            MileageUnit.MPG_UK -> mileageKmPerLitre * LITRES_PER_IMPERIAL_GALLON / KILOMETRES_PER_MILE
            MileageUnit.LITRES_PER_100_KM -> 100.0 / mileageKmPerLitre
            MileageUnit.AUTOMATIC -> error("Automatic mileage was handled above")
        }
        return MileageDisplay(value, manualMileageLabel(mileageUnit))
    }

    fun automaticMileageLabel(distanceUnit: DistanceUnit, fuelUnit: FuelUnit): String = when {
        distanceUnit == DistanceUnit.KM && fuelUnit == FuelUnit.LITRES -> "km/L"
        distanceUnit == DistanceUnit.KM && fuelUnit == FuelUnit.IMPERIAL_GALLONS -> "km/Imp gal"
        distanceUnit == DistanceUnit.KM -> "km/gal"
        distanceUnit == DistanceUnit.MILES && fuelUnit == FuelUnit.LITRES -> "mi/L"
        distanceUnit == DistanceUnit.MILES && fuelUnit == FuelUnit.IMPERIAL_GALLONS -> "mpg (UK)"
        else -> "mpg"
    }

    private fun manualMileageLabel(unit: MileageUnit): String = when (unit) {
        MileageUnit.KM_PER_LITRE -> "km/L"
        MileageUnit.MPG_US -> "mpg"
        MileageUnit.MPG_UK -> "mpg (UK)"
        MileageUnit.LITRES_PER_100_KM -> "L/100 km"
        MileageUnit.AUTOMATIC -> error("Automatic mileage has no manual label")
    }

    fun costPerDistanceToDisplay(costPerKm: Double, unit: DistanceUnit): Double =
        costPerKm * distanceFactor(unit)
}
