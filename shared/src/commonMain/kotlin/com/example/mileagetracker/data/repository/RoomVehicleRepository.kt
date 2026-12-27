package com.example.mileagetracker.data.repository

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.example.mileagetracker.data.dao.FuelEntryAttachmentDao
import com.example.mileagetracker.data.dao.FuelEntryDao
import com.example.mileagetracker.data.dao.PendingFileDeletionDao
import com.example.mileagetracker.data.dao.VehicleDao
import com.example.mileagetracker.data.database.FuelGarageDatabase
import com.example.mileagetracker.data.entity.PendingFileDeletion
import com.example.mileagetracker.domain.attachment.AttachmentStore
import com.example.mileagetracker.domain.repository.VehicleCurrencyLockedException
import com.example.mileagetracker.domain.model.Vehicle
import com.example.mileagetracker.domain.repository.VehicleRepository
import com.example.mileagetracker.utils.currentTimeMillis
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomVehicleRepository(
    private val vehicleDao: VehicleDao,
    private val fuelEntryDao: FuelEntryDao? = null,
    private val database: FuelGarageDatabase? = null,
    private val attachmentDao: FuelEntryAttachmentDao? = null,
    private val pendingDeletionDao: PendingFileDeletionDao? = null,
    private val attachmentStore: AttachmentStore? = null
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
        val db = database
        val attDao = attachmentDao
        val delDao = pendingDeletionDao
        if (db != null && attDao != null && delDao != null) {
            db.useWriterConnection { writer ->
                writer.immediateTransaction {
                    val files = attDao.getFileNamesForVehicle(vehicleId)
                    if (files.isNotEmpty()) {
                        val now = currentTimeMillis()
                        delDao.insertAll(files.map { PendingFileDeletion(it, now) })
                    }
                    vehicleDao.deleteVehicle(vehicleId)
                }
            }
            flushPendingDeletions()
        } else {
            vehicleDao.deleteVehicle(vehicleId)
        }
    }

    override suspend fun deleteAllVehicles() {
        val db = database
        val attDao = attachmentDao
        val delDao = pendingDeletionDao
        if (db != null && attDao != null && delDao != null) {
            db.useWriterConnection { writer ->
                writer.immediateTransaction {
                    val files = attDao.getAll().map { it.fileName }
                    if (files.isNotEmpty()) {
                        val now = currentTimeMillis()
                        delDao.insertAll(files.map { PendingFileDeletion(it, now) })
                    }
                    vehicleDao.deleteAllVehicles()
                }
            }
            flushPendingDeletions()
        } else {
            vehicleDao.deleteAllVehicles()
        }
    }

    private suspend fun flushPendingDeletions() {
        val store = attachmentStore ?: return
        val delDao = pendingDeletionDao ?: return
        val pending = delDao.getAll()
        val deleted = pending.filter { store.deleteStored(it.fileName) }.map { it.fileName }
        if (deleted.isNotEmpty()) delDao.deleteAll(deleted)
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
