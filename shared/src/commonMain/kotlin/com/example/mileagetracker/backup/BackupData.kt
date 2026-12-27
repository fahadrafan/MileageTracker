package com.example.mileagetracker.backup

import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.FuelEntryAttachment
import com.example.mileagetracker.domain.model.FuelType
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.domain.model.RefuellingGapReason
import com.example.mileagetracker.domain.model.Vehicle
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.data.preferences.AppSettings
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.ThemeMode
import com.example.mileagetracker.data.preferences.model.MileageUnit
import kotlinx.serialization.Serializable

@Serializable
data class BackupData(
    val version: Int,
    val vehicles: List<BackupVehicle>,
    val fuelEntries: List<BackupFuelEntry>,
    val settings: BackupSettings,
    val refuellingGaps: List<BackupRefuellingGap> = emptyList(),
    val attachments: List<BackupFuelEntryAttachment> = emptyList()
)

@Serializable
data class BackupFuelEntryAttachment(
    val id: String,
    val fuelEntryId: Long,
    val fileName: String,
    val mediaType: String,
    val byteLength: Long,
    val sha256: String,
    val createdAtMillis: Long,
    val sortOrder: Int
)

@Serializable
data class BackupVehicle(
    val id: Long,
    val name: String,
    val registrationNumber: String,
    val fuelType: FuelType,
    val type: VehicleType,
    val lastAmountPaid: Double,
    val lastFuelPrice: Double,
    val currency: Currency? = null
)

@Serializable
data class BackupFuelEntry(
    val id: Long,
    val vehicleId: Long,
    val dateMillis: Long,
    val odometerKm: Double,
    val amountPaid: Double,
    val fuelPrice: Double,
    val fuelQuantity: Double,
    val fullTank: Boolean
)

@Serializable
data class BackupRefuellingGap(
    val id: Long,
    val vehicleId: Long,
    val leftFuelEntryId: Long? = null,
    val rightFuelEntryId: Long? = null,
    val associatedFuelEntryId: Long? = null,
    val dateMillis: Long? = null,
    val startOdometerKm: Double? = null,
    val endOdometerKm: Double? = null,
    val reason: RefuellingGapReason? = null,
    val notes: String? = null
)

@Serializable
data class BackupSettings(
    val themeMode: ThemeMode,
    val distanceUnit: DistanceUnit,
    val fuelUnit: FuelUnit,
    val currency: Currency,
    val mileageUnit: MileageUnit = MileageUnit.AUTOMATIC,
    val upiAppLaunchEnabled: Boolean = false
)

fun Vehicle.toBackup() = BackupVehicle(
    id, name, registrationNumber, fuelType, type, lastAmountPaid, lastFuelPrice, currency
)

fun BackupVehicle.toEntity(defaultCurrency: Currency = Currency.INR) = Vehicle(
    id, name, registrationNumber, fuelType, type, lastAmountPaid, lastFuelPrice,
    currency ?: defaultCurrency
)

fun FuelEntry.toBackup() = BackupFuelEntry(
    id, vehicleId, dateMillis, odometerKm, amountPaid, fuelPrice, fuelQuantity, fullTank
)

fun BackupFuelEntry.toEntity() = FuelEntry(
    id, vehicleId, dateMillis, odometerKm, amountPaid, fuelPrice, fuelQuantity, fullTank
)

fun RefuellingGap.toBackup() = BackupRefuellingGap(
    id = id,
    vehicleId = vehicleId,
    leftFuelEntryId = leftFuelEntryId,
    rightFuelEntryId = rightFuelEntryId,
    associatedFuelEntryId = associatedFuelEntryId,
    dateMillis = dateMillis,
    startOdometerKm = startOdometerKm,
    endOdometerKm = endOdometerKm,
    reason = reason,
    notes = notes
)

fun BackupRefuellingGap.toEntity() = RefuellingGap(
    id = id,
    vehicleId = vehicleId,
    leftFuelEntryId = leftFuelEntryId,
    rightFuelEntryId = rightFuelEntryId,
    associatedFuelEntryId = associatedFuelEntryId,
    dateMillis = dateMillis,
    startOdometerKm = startOdometerKm,
    endOdometerKm = endOdometerKm,
    reason = reason,
    notes = notes
)

fun AppSettings.toBackup() = BackupSettings(
    themeMode, distanceUnit, fuelUnit, currency, mileageUnit, upiAppLaunchEnabled
)

fun BackupSettings.toAppSettings() = AppSettings(
    themeMode, distanceUnit, fuelUnit, currency, mileageUnit, upiAppLaunchEnabled
)

fun FuelEntryAttachment.toBackup() = BackupFuelEntryAttachment(
    id = id,
    fuelEntryId = fuelEntryId,
    fileName = fileName,
    mediaType = mediaType,
    byteLength = byteLength,
    sha256 = sha256,
    createdAtMillis = createdAtMillis,
    sortOrder = sortOrder
)

fun BackupFuelEntryAttachment.toDomain() = FuelEntryAttachment(
    id = id,
    fuelEntryId = fuelEntryId,
    fileName = fileName,
    mediaType = mediaType,
    byteLength = byteLength,
    sha256 = sha256,
    createdAtMillis = createdAtMillis,
    sortOrder = sortOrder
)
