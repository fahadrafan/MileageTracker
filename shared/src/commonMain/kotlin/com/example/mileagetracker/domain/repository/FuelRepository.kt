package com.example.mileagetracker.domain.repository

import com.example.mileagetracker.domain.model.FuelEntry
import kotlinx.coroutines.flow.Flow

interface FuelRepository {

    suspend fun getEntriesForVehicleList(
        vehicleId: Long
    ): List<FuelEntry>

    suspend fun addFuelEntry(fuelEntry: FuelEntry)

    suspend fun addFuelEntries(entries: List<FuelEntry>)

    suspend fun getAllEntriesList(): List<FuelEntry>

    suspend fun updateEntry(entry: FuelEntry)

    suspend fun getEntryById(entryId: Long): FuelEntry?

    /** Observes the vehicle history in descending odometer and ID order. */
    fun getFuelEntriesForVehicle(vehicleId: Long): Flow<List<FuelEntry>>

    /** Only entries with saved images appear in this map, keyed by entry ID. */
    fun observeAttachmentCounts(vehicleId: Long): Flow<Map<Long, Int>>

    suspend fun getLatestEntry(vehicleId: Long): FuelEntry?

    suspend fun deleteEntry(entryId: Long)

    suspend fun deleteAllEntries()

    /** Returns the vehicle history in ascending odometer and ID order. */
    suspend fun getEntriesForVehicleChronology(vehicleId: Long): List<FuelEntry>
}
