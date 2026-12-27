package com.example.mileagetracker.domain.model

data class FuelEntryAttachment(
    val id: String,
    val fuelEntryId: Long,
    val fileName: String,
    val mediaType: String,
    val byteLength: Long,
    val sha256: String,
    val createdAtMillis: Long,
    val sortOrder: Int
)
