package com.example.mileagetracker.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "pending_file_deletions")
data class PendingFileDeletion(
    @PrimaryKey
    val fileName: String,
    val createdAtMillis: Long
)
