package com.example.mileagetracker.data.repository

import com.example.mileagetracker.data.entity.FuelEntry as FuelEntryEntity
import com.example.mileagetracker.data.entity.Vehicle as VehicleEntity
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.FuelType
import com.example.mileagetracker.domain.model.Vehicle
import com.example.mileagetracker.domain.model.VehicleType
import org.junit.Assert.assertEquals
import org.junit.Test

class EntityMappersTest {

    @Test
    fun fuelEntryMappingPreservesEveryPersistedField() {
        val entity = FuelEntryEntity(
            id = 12,
            vehicleId = 8,
            dateMillis = 1_750_000_000_123L,
            odometerKm = 20500.5,
            amountPaid = 750.0,
            fuelPrice = 60.0,
            fuelQuantity = 12.5,
            fullTank = true
        )
        val expected = FuelEntry(
            id = 12,
            vehicleId = 8,
            dateMillis = 1_750_000_000_123L,
            odometerKm = 20500.5,
            amountPaid = 750.0,
            fuelPrice = 60.0,
            fuelQuantity = 12.5,
            fullTank = true
        )

        assertEquals(expected, entity.toDomain())
        assertEquals(entity, expected.toEntity())
    }

    @Test
    fun vehicleMappingPreservesEveryPersistedField() {
        val entity = VehicleEntity(
            id = 8,
            name = "Touring Bike",
            registrationNumber = "BIKE-8",
            fuelType = FuelType.DIESEL,
            type = VehicleType.BIKE,
            lastAmountPaid = 750.0,
            lastFuelPrice = 60.0
        )
        val expected = Vehicle(
            id = 8,
            name = "Touring Bike",
            registrationNumber = "BIKE-8",
            fuelType = FuelType.DIESEL,
            type = VehicleType.BIKE,
            lastAmountPaid = 750.0,
            lastFuelPrice = 60.0
        )

        assertEquals(expected, entity.toDomain())
        assertEquals(entity, expected.toEntity())
    }
}
