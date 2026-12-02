package com.example.mileagetracker.data.entity

data class FuelEntry(
    val id: Long = 0,
    val vehicleId: Long,
    val dateMillis: Long,
    val odometerKm: Double,
    val amountPaid: Double,
    val fuelPrice: Double,
    val fuelQuantity: Double,
    val fullTank: Boolean
)
