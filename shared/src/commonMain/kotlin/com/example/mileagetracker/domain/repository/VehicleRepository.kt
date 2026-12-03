package com.example.mileagetracker.domain.repository

import com.example.mileagetracker.domain.model.Vehicle
import kotlinx.coroutines.flow.Flow

interface VehicleRepository {

    fun getVehicles(): Flow<List<Vehicle>>

    suspend fun addVehicle(
        vehicle: Vehicle
    ): Long

    suspend fun addVehicles(vehicles: List<Vehicle>)

    suspend fun getAllVehiclesList(): List<Vehicle>

    suspend fun deleteVehicle(
        vehicleId: Long
    )

    suspend fun deleteAllVehicles()

    suspend fun getVehicleById(id: Long): Vehicle?

    suspend fun updateFuelDefaults(
        vehicleId: Long,
        amountPaid: Double,
        fuelPrice: Double
    )

    suspend fun updateVehicle(vehicle: Vehicle)

    suspend fun getVehicleByName(name: String): Vehicle?

    suspend fun getVehicleByRegistration(registrationNumber: String): Vehicle?
}
