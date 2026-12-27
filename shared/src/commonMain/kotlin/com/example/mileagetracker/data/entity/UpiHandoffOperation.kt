package com.example.mileagetracker.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "upi_handoff_operations",
    foreignKeys = [
        ForeignKey(
            entity = Vehicle::class,
            parentColumns = ["id"],
            childColumns = ["vehicleId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = FuelEntry::class,
            parentColumns = ["id"],
            childColumns = ["fuelEntryId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("vehicleId"),
        Index("fuelEntryId")
    ]
)
data class UpiHandoffOperation(
    @PrimaryKey
    val operationId: String,
    val vehicleId: Long,
    val fuelEntryId: Long,
    val status: String,
    val createdAtMillis: Long,
    val errorMessage: String? = null
)
