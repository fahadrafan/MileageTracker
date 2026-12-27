package com.example.mileagetracker.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.mileagetracker.data.entity.UpiHandoffOperation
import kotlinx.coroutines.flow.Flow

@Dao
interface UpiHandoffDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(operation: UpiHandoffOperation)

    @Query("SELECT * FROM upi_handoff_operations WHERE operationId = :operationId LIMIT 1")
    suspend fun getById(operationId: String): UpiHandoffOperation?

    @Query(
        "SELECT * FROM upi_handoff_operations " +
            "WHERE status = :status ORDER BY createdAtMillis DESC"
    )
    suspend fun getByStatus(status: String): List<UpiHandoffOperation>

    @Query(
        "SELECT * FROM upi_handoff_operations " +
            "WHERE status = 'SAVED_PENDING_LAUNCH' " +
            "ORDER BY createdAtMillis DESC LIMIT 1"
    )
    fun observePendingLaunch(): Flow<UpiHandoffOperation?>

    @Query(
        "UPDATE upi_handoff_operations " +
            "SET status = :status, errorMessage = :errorMessage " +
            "WHERE operationId = :operationId"
    )
    suspend fun updateStatus(operationId: String, status: String, errorMessage: String? = null)
}
