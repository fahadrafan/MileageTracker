package com.example.mileagetracker.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "refuelling_gaps",
    foreignKeys = [
        ForeignKey(
            entity = Vehicle::class,
            parentColumns = ["id"],
            childColumns = ["vehicleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("vehicleId")]
)
data class RefuellingGap(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val vehicleId: Long,
    // Anchor IDs intentionally are not foreign keys: deletion/edit flows must explicitly
    // resolve placement rather than letting SQLite silently discard a gap marker.
    val leftFuelEntryId: Long? = null,
    val rightFuelEntryId: Long? = null,
    val associatedFuelEntryId: Long? = null,
    val dateMillis: Long? = null,
    val startOdometerKm: Double? = null,
    val endOdometerKm: Double? = null,
    val reasonCode: String? = null,
    val notes: String? = null
)
