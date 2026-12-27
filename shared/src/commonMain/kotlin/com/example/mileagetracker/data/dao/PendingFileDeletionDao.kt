package com.example.mileagetracker.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.mileagetracker.data.entity.PendingFileDeletion

@Dao
interface PendingFileDeletionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<PendingFileDeletion>)

    @Query("SELECT * FROM pending_file_deletions ORDER BY createdAtMillis ASC")
    suspend fun getAll(): List<PendingFileDeletion>

    @Query("DELETE FROM pending_file_deletions WHERE fileName = :fileName")
    suspend fun delete(fileName: String)

    @Query("DELETE FROM pending_file_deletions WHERE fileName IN (:fileNames)")
    suspend fun deleteAll(fileNames: List<String>)
}
