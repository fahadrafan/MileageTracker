package com.example.mileagetracker.ui.vehicle

import com.example.mileagetracker.domain.model.FuelType
import kotlin.test.Test
import kotlin.test.assertEquals

class VehicleFuelChoicesTest {
    @Test
    fun legacyChoicesAreLimitedToTheOriginalFuelType() {
        val standard = listOf(FuelType.PETROL, FuelType.DIESEL)
        assertEquals(standard, availableFuelTypes(null))
        standard.forEach { assertEquals(standard, availableFuelTypes(it)) }
        listOf(FuelType.CNG, FuelType.EV).forEach {
            assertEquals(standard + it, availableFuelTypes(it))
        }
    }
}
