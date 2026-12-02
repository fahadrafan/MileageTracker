package com.example.mileagetracker.data.entity

data class Vehicle(
    val id: Long = 0,
    val name: String,
    val registrationNumber: String = "",
    val fuelType: FuelType = FuelType.PETROL,
    val type: VehicleType,
    val lastAmountPaid: Double = 0.0,
    val lastFuelPrice: Double = 0.0
)

enum class VehicleType {
    BIKE,
    CAR
}
