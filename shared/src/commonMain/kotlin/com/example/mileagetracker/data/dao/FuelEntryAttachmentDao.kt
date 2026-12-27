package com.example.mileagetracker.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.mileagetracker.data.entity.FuelEntryAttachment
import kotlinx.coroutines.flow.Flow

@Dao
interface FuelEntryAttachmentDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(attachments: List<FuelEntryAttachment>)

    @Query("SELECT * FROM fuel_entry_attachments WHERE fuelEntryId = :fuelEntryId ORDER BY sortOrder ASC, createdAtMillis ASC")
    suspend fun getForEntry(fuelEntryId: Long): List<FuelEntryAttachment>

    @Query("SELECT * FROM fuel_entry_attachments WHERE fuelEntryId = :fuelEntryId ORDER BY sortOrder ASC, createdAtMillis ASC")
    fun observeForEntry(fuelEntryId: Long): Flow<List<FuelEntryAttachment>>

    @Query("SELECT * FROM fuel_entry_attachments ORDER BY fuelEntryId ASC, sortOrder ASC, createdAtMillis ASC")
    suspend fun getAll(): List<FuelEntryAttachment>

    @Query("SELECT COUNT(*) FROM fuel_entry_attachments")
    suspend fun countAll(): Int

    @Query("SELECT COUNT(*) FROM fuel_entry_attachments WHERE fuelEntryId = :fuelEntryId")
    suspend fun countForEntry(fuelEntryId: Long): Int

    @Query("SELECT fileName FROM fuel_entry_attachments WHERE fuelEntryId = :fuelEntryId")
    suspend fun getFileNamesForEntry(fuelEntryId: Long): List<String>

    @Query(
        "SELECT a.fileName FROM fuel_entry_attachments a " +
            "INNER JOIN fuel_entries e ON a.fuelEntryId = e.id " +
            "WHERE e.vehicleId = :vehicleId"
    )
    suspend fun getFileNamesForVehicle(vehicleId: Long): List<String>

    @Query("DELETE FROM fuel_entry_attachments WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM fuel_entry_attachments WHERE fuelEntryId = :fuelEntryId")
    suspend fun deleteForEntry(fuelEntryId: Long)

    @Query("DELETE FROM fuel_entry_attachments")
    suspend fun deleteAll()
}
