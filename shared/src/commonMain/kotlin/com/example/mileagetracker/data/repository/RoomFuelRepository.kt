package com.example.mileagetracker.data.repository

import com.example.mileagetracker.data.dao.FuelEntryDao
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.repository.FuelRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomFuelRepository(
    private val fuelEntryDao: FuelEntryDao
) : FuelRepository {

    override suspend fun getEntriesForVehicleList(
        vehicleId: Long
    ): List<FuelEntry> {
        return fuelEntryDao.getEntriesForVehicleList(vehicleId).map { it.toDomain() }
    }

    override suspend fun addFuelEntry(fuelEntry: FuelEntry) {
        fuelEntryDao.insert(fuelEntry.toEntity())
    }

    override suspend fun addFuelEntries(entries: List<FuelEntry>) {
        fuelEntryDao.insertAll(entries.map { it.toEntity() })
    }

    override suspend fun getAllEntriesList(): List<FuelEntry> {
        return fuelEntryDao.getAllEntriesList().map { it.toDomain() }
    }

    override suspend fun updateEntry(entry: FuelEntry) {
        fuelEntryDao.updateEntry(entry.toEntity())
    }

    override suspend fun getEntryById(entryId: Long): FuelEntry? {
        return fuelEntryDao.getEntryById(entryId)?.toDomain()
    }

    override fun getFuelEntriesForVehicle(vehicleId: Long): Flow<List<FuelEntry>> {
        return fuelEntryDao.getEntriesForVehicle(vehicleId)
            .map { rows -> rows.map { it.toDomain() } }
    }

    override fun observeAttachmentCounts(vehicleId: Long): Flow<Map<Long, Int>> =
        fuelEntryDao.observeAttachmentCounts(vehicleId)
            .map { rows -> rows.associate { it.fuelEntryId to it.imageCount } }

    override suspend fun getLatestEntry(vehicleId: Long): FuelEntry? {
        return fuelEntryDao.getLatestEntry(vehicleId)?.toDomain()
    }

    override suspend fun deleteEntry(entryId: Long) {
        fuelEntryDao.deleteEntry(entryId)
    }

    override suspend fun deleteAllEntries() {
        fuelEntryDao.deleteAllEntries()
    }

    override suspend fun getEntriesForVehicleChronology(vehicleId: Long): List<FuelEntry> {
        return fuelEntryDao.getEntriesForVehicleChronology(vehicleId).map { it.toDomain() }
    }
}
