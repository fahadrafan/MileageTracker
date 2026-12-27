package com.example.mileagetracker.data.repository

import com.example.mileagetracker.data.entity.FuelEntry as FuelEntryEntity
import com.example.mileagetracker.data.entity.FuelEntryAttachment as FuelEntryAttachmentEntity
import com.example.mileagetracker.data.entity.Vehicle as VehicleEntity
import com.example.mileagetracker.data.entity.RefuellingGap as RefuellingGapEntity
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.FuelEntryAttachment
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.domain.model.RefuellingGapReason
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
    lastFuelPrice = lastFuelPrice,
    currency = currency
)

internal fun Vehicle.toEntity() = VehicleEntity(
    id = id,
    name = name,
    registrationNumber = registrationNumber,
    fuelType = fuelType,
    type = type,
    lastAmountPaid = lastAmountPaid,
    lastFuelPrice = lastFuelPrice,
    currency = currency
)

internal fun RefuellingGapEntity.toDomain() = RefuellingGap(
    id = id,
    vehicleId = vehicleId,
    leftFuelEntryId = leftFuelEntryId,
    rightFuelEntryId = rightFuelEntryId,
    associatedFuelEntryId = associatedFuelEntryId,
    dateMillis = dateMillis,
    startOdometerKm = startOdometerKm,
    endOdometerKm = endOdometerKm,
    reason = reasonCode?.let { code -> RefuellingGapReason.entries.firstOrNull { it.name == code } },
    notes = notes
)

internal fun RefuellingGap.toEntity() = RefuellingGapEntity(
    id = id,
    vehicleId = vehicleId,
    leftFuelEntryId = leftFuelEntryId,
    rightFuelEntryId = rightFuelEntryId,
    associatedFuelEntryId = associatedFuelEntryId,
    dateMillis = dateMillis,
    startOdometerKm = startOdometerKm,
    endOdometerKm = endOdometerKm,
    reasonCode = reason?.name,
    notes = notes
)

internal fun FuelEntryAttachmentEntity.toDomain() = FuelEntryAttachment(
    id = id,
    fuelEntryId = fuelEntryId,
    fileName = fileName,
    mediaType = mediaType,
    byteLength = byteLength,
    sha256 = sha256,
    createdAtMillis = createdAtMillis,
    sortOrder = sortOrder
)

internal fun FuelEntryAttachment.toEntity() = FuelEntryAttachmentEntity(
    id = id,
    fuelEntryId = fuelEntryId,
    fileName = fileName,
    mediaType = mediaType,
    byteLength = byteLength,
    sha256 = sha256,
    createdAtMillis = createdAtMillis,
    sortOrder = sortOrder
)
