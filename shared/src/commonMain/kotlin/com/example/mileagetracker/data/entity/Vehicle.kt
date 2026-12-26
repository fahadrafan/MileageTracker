package com.example.mileagetracker.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.mileagetracker.domain.model.FuelType
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.data.preferences.model.Currency

@Entity(tableName = "vehicles")
data class Vehicle(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val registrationNumber: String = "",
    val fuelType: FuelType = FuelType.PETROL,
    val type: VehicleType,
    val lastAmountPaid: Double = 0.0,
    val lastFuelPrice: Double = 0.0,
    val currency: Currency = Currency.INR
)
