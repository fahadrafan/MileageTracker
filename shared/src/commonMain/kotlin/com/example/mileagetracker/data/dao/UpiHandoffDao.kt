package com.example.mileagetracker.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.mileagetracker.data.entity.UpiHandoffOperation

@Dao
interface UpiHandoffDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(operation: UpiHandoffOperation)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(operations: List<UpiHandoffOperation>)

    @Query("SELECT * FROM upi_handoff_operations ORDER BY createdAtMillis ASC, operationId ASC")
    suspend fun getAll(): List<UpiHandoffOperation>

    @Query("SELECT * FROM upi_handoff_operations WHERE operationId = :operationId LIMIT 1")
    suspend fun getById(operationId: String): UpiHandoffOperation?

    @Query("DELETE FROM upi_handoff_operations")
    suspend fun deleteAll()

    @Query(
        "SELECT * FROM upi_handoff_operations " +
            "WHERE status = :status ORDER BY createdAtMillis DESC"
    )
    suspend fun getByStatus(status: String): List<UpiHandoffOperation>

    @Query(
        "UPDATE upi_handoff_operations " +
            "SET status = :status, errorMessage = :errorMessage " +
            "WHERE operationId = :operationId"
    )
    suspend fun updateStatus(operationId: String, status: String, errorMessage: String? = null)
}
