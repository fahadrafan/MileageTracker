package com.example.mileagetracker.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.mileagetracker.data.entity.RefuellingGap
import kotlinx.coroutines.flow.Flow

@Dao
interface RefuellingGapDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(gap: RefuellingGap): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(gaps: List<RefuellingGap>)

    @Update
    suspend fun update(gap: RefuellingGap)

    @Query("DELETE FROM refuelling_gaps WHERE id = :gapId")
    suspend fun delete(gapId: Long)

    @Query("DELETE FROM refuelling_gaps")
    suspend fun deleteAll()

    @Query("SELECT * FROM refuelling_gaps WHERE vehicleId = :vehicleId ORDER BY id")
    fun observeForVehicle(vehicleId: Long): Flow<List<RefuellingGap>>

    @Query("SELECT * FROM refuelling_gaps WHERE vehicleId = :vehicleId ORDER BY id")
    suspend fun getForVehicle(vehicleId: Long): List<RefuellingGap>

    @Query("SELECT * FROM refuelling_gaps ORDER BY vehicleId, id")
    suspend fun getAll(): List<RefuellingGap>

    @Query("SELECT COUNT(*) FROM refuelling_gaps")
    suspend fun getTotalGapCount(): Int

    @Query("SELECT * FROM refuelling_gaps WHERE id = :gapId LIMIT 1")
    suspend fun getById(gapId: Long): RefuellingGap?
}
