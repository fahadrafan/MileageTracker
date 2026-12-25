package com.example.mileagetracker.data.repository

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.example.mileagetracker.data.dao.FuelEntryDao
import com.example.mileagetracker.data.dao.VehicleDao
import com.example.mileagetracker.data.database.FuelGarageDatabase
import com.example.mileagetracker.domain.repository.VehicleCurrencyLockedException
import com.example.mileagetracker.domain.model.Vehicle
import com.example.mileagetracker.domain.repository.VehicleRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomVehicleRepository(
    private val vehicleDao: VehicleDao,
    private val fuelEntryDao: FuelEntryDao? = null,
    private val database: FuelGarageDatabase? = null
) : VehicleRepository {

    override fun getVehicles(): Flow<List<Vehicle>> {
        return vehicleDao.getAllVehicles()
            .map { rows -> rows.map { it.toDomain() } }
    }

    override suspend fun addVehicle(
        vehicle: Vehicle
    ): Long {
        return vehicleDao.insert(vehicle.toEntity())
    }

    override suspend fun addVehicles(vehicles: List<Vehicle>) {
        vehicleDao.insertAll(vehicles.map { it.toEntity() })
    }

    override suspend fun getAllVehiclesList(): List<Vehicle> {
        return vehicleDao.getAllVehiclesList().map { it.toDomain() }
    }

    override suspend fun deleteVehicle(
        vehicleId: Long
    ) {
        vehicleDao.deleteVehicle(vehicleId)
    }

    override suspend fun deleteAllVehicles() {
        vehicleDao.deleteAllVehicles()
    }

    override suspend fun getVehicleById(id: Long): Vehicle? {
        return vehicleDao.getVehicleById(id)?.toDomain()
    }

    override suspend fun updateFuelDefaults(
        vehicleId: Long,
        amountPaid: Double,
        fuelPrice: Double
    ) {

        vehicleDao.updateFuelDefaults(
            vehicleId,
            amountPaid,
            fuelPrice
        )
    }

    override suspend fun updateVehicle(vehicle: Vehicle) {
        val update = suspend {
            val current = vehicleDao.getVehicleById(vehicle.id)
                ?: error("Vehicle not found: ${vehicle.id}")
            val fuelCount = fuelEntryDao?.getEntryCountForVehicle(vehicle.id) ?: 0
            if (fuelCount > 0 && current.currency != vehicle.currency) {
                throw VehicleCurrencyLockedException(current.currency.name)
            }
            vehicleDao.updateVehicle(vehicle.toEntity())
        }
        if (database == null) update() else database.useWriterConnection { writer ->
            writer.immediateTransaction { update() }
        }
    }

    override suspend fun getVehicleByName(name: String): Vehicle? {
        return vehicleDao.getVehicleByName(name)?.toDomain()
    }

    override suspend fun getVehicleByRegistration(registrationNumber: String): Vehicle? {
        return vehicleDao.getVehicleByRegistration(registrationNumber)?.toDomain()
    }
}
