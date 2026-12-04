package com.example.mileagetracker.data.repository

import com.example.mileagetracker.data.entity.FuelEntry as FuelEntryEntity
import com.example.mileagetracker.data.entity.Vehicle as VehicleEntity
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.Vehicle

internal fun FuelEntryEntity.toDomain() = FuelEntry(
    id = id,
    vehicleId = vehicleId,
    dateMillis = dateMillis,
    odometerKm = odometerKm,
    amountPaid = amountPaid,
    fuelPrice = fuelPrice,
    fuelQuantity = fuelQuantity,
    fullTank = fullTank
)

internal fun FuelEntry.toEntity() = FuelEntryEntity(
    id = id,
    vehicleId = vehicleId,
    dateMillis = dateMillis,
    odometerKm = odometerKm,
    amountPaid = amountPaid,
    fuelPrice = fuelPrice,
    fuelQuantity = fuelQuantity,
    fullTank = fullTank
)

internal fun VehicleEntity.toDomain() = Vehicle(
    id = id,
    name = name,
    registrationNumber = registrationNumber,
    fuelType = fuelType,
    type = type,
    lastAmountPaid = lastAmountPaid,
    lastFuelPrice = lastFuelPrice
)

internal fun Vehicle.toEntity() = VehicleEntity(
    id = id,
    name = name,
    registrationNumber = registrationNumber,
    fuelType = fuelType,
    type = type,
    lastAmountPaid = lastAmountPaid,
    lastFuelPrice = lastFuelPrice
)
