package com.example.mileagetracker.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.mileagetracker.data.entity.FuelEntry
import kotlinx.coroutines.flow.Flow

data class EntryAttachmentCount(val fuelEntryId: Long, val imageCount: Int)

@Dao
interface FuelEntryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: FuelEntry): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<FuelEntry>)

    @Update
    suspend fun updateEntry(
        entry: FuelEntry
    )

    @Query("""
    SELECT * FROM fuel_entries
    WHERE id = :entryId
    LIMIT 1
    """)
    suspend fun getEntryById(
        entryId: Long
    ): FuelEntry?
    @Query("""
    SELECT * FROM fuel_entries
    WHERE vehicleId = :vehicleId
    ORDER BY odometerKm DESC, id DESC
    """)
    fun getEntriesForVehicle(
        vehicleId: Long
    ): Flow<List<FuelEntry>>

    @Query("""
    SELECT * FROM fuel_entries
    WHERE vehicleId = :vehicleId
    ORDER BY odometerKm ASC, id ASC
    """)
    suspend fun getEntriesForVehicleChronology(
        vehicleId: Long
    ): List<FuelEntry>

    @Query("""
    SELECT * FROM fuel_entries
    WHERE vehicleId = :vehicleId
    ORDER BY odometerKm DESC
    """)
    suspend fun getEntriesForVehicleList(
        vehicleId: Long
    ): List<FuelEntry>

    @Query("""
        SELECT a.fuelEntryId, COUNT(*) AS imageCount
        FROM fuel_entry_attachments AS a
        INNER JOIN fuel_entries AS e ON e.id = a.fuelEntryId
        WHERE e.vehicleId = :vehicleId
        GROUP BY a.fuelEntryId
    """)
    fun observeAttachmentCounts(vehicleId: Long): Flow<List<EntryAttachmentCount>>

    @Query("DELETE FROM fuel_entries WHERE id = :id")
    suspend fun deleteEntry(id: Long)

    @Query("DELETE FROM fuel_entries")
    suspend fun deleteAllEntries()

    @Query("SELECT COUNT(*) FROM fuel_entries WHERE vehicleId = :vehicleId")
    suspend fun getEntryCountForVehicle(vehicleId: Long): Int

    @Query("SELECT COUNT(*) FROM fuel_entries")
    suspend fun getTotalEntryCount(): Int

    @Query("SELECT * FROM fuel_entries ORDER BY vehicleId, odometerKm, id")
    suspend fun getAllEntriesList(): List<FuelEntry>

    @Query("""
    SELECT * FROM fuel_entries
    WHERE vehicleId = :vehicleId
    ORDER BY odometerKm DESC
    LIMIT 1
    """)
    suspend fun getLatestEntry(
        vehicleId: Long
    ): FuelEntry?
}
