package com.example.mileagetracker.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "fuel_entry_attachments",
    foreignKeys = [
        ForeignKey(
            entity = FuelEntry::class,
            parentColumns = ["id"],
            childColumns = ["fuelEntryId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("fuelEntryId"),
        Index(value = ["fileName"], unique = true)
    ]
)
data class FuelEntryAttachment(
    @PrimaryKey
    val id: String,
    val fuelEntryId: Long,
    val fileName: String,
    val mediaType: String,
    val byteLength: Long,
    val sha256: String,
    val createdAtMillis: Long,
    val sortOrder: Int
)
