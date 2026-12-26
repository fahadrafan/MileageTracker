package com.example.mileagetracker.backup

import com.example.mileagetracker.domain.model.FuelEntry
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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.Test

class BackupAndRestoreTest {

    @Test
    fun entityToBackupMapping_roundtripsCorrectly() {
        val vehicle = Vehicle(
            id = 10L,
            name = "Civic",
            registrationNumber = "ABC-123",
            fuelType = FuelType.PETROL,
            type = VehicleType.CAR,
            lastAmountPaid = 45.0,
            lastFuelPrice = 1.5
        )

        val backupVehicle = vehicle.toBackup()
        val restoredVehicle = backupVehicle.toEntity()

        assertEquals(vehicle, restoredVehicle)
    }

    @Test
    fun legacyVehicleWithoutCurrencyInheritsBackupDefault() {
        val legacyVehicle = BackupVehicle(
            10L, "Civic", "ABC-123", FuelType.PETROL, VehicleType.CAR, 45.0, 1.5
        )

        assertEquals(Currency.AED, legacyVehicle.toEntity(Currency.AED).currency)
    }

    @Test
    fun fuelEntryToBackupMapping_roundtripsCorrectly() {
        val entry = FuelEntry(
            id = 100L,
            vehicleId = 10L,
            dateMillis = 1700000000000L,
            odometerKm = 50000.0,
            amountPaid = 60.0,
            fuelPrice = 1.6,
            fuelQuantity = 37.5,
            fullTank = true
        )

        val backupEntry = entry.toBackup()
        val restoredEntry = backupEntry.toEntity()

        assertEquals(entry, restoredEntry)
    }

    @Test
    fun appSettingsToBackupMapping_roundtripsCorrectly() {
        val settings = AppSettings(
            themeMode = ThemeMode.DARK,
            distanceUnit = DistanceUnit.KM,
            fuelUnit = FuelUnit.LITRES,
            currency = Currency.EUR
        )

        val backupSettings = settings.toBackup()
        val restoredSettings = backupSettings.toAppSettings()

        assertEquals(settings, restoredSettings)
    }

    @Test
    fun refuellingGapToBackupMapping_roundtripsCorrectly() {
        val gap = RefuellingGap(
            id = 55L,
            vehicleId = 10L,
            leftFuelEntryId = 100L,
            rightFuelEntryId = 101L,
            associatedFuelEntryId = 101L,
            dateMillis = 1700000000000L,
            startOdometerKm = 50000.0,
            endOdometerKm = 50400.0,
            reason = RefuellingGapReason.SERVICING,
            notes = "Annual service"
        )

        val backupGap = gap.toBackup()
        val restoredGap = backupGap.toEntity()

        assertEquals(gap, restoredGap)
    }

    @Test
    fun backupData_jsonSerializationAndDeserialization_succeeds() {
        val data = BackupData(
            version = BackupVersion.CURRENT,
            vehicles = listOf(
                BackupVehicle(1L, "My Car", "REG123", FuelType.PETROL, VehicleType.CAR, 50.0, 1.5)
            ),
            fuelEntries = listOf(
                BackupFuelEntry(100L, 1L, 1700000000000L, 12000.0, 50.0, 1.5, 33.33, true)
            ),
            settings = BackupSettings(ThemeMode.SYSTEM, DistanceUnit.KM, FuelUnit.LITRES, Currency.USD),
            refuellingGaps = listOf(
                BackupRefuellingGap(
                    id = 10L,
                    vehicleId = 1L,
                    leftFuelEntryId = 100L,
                    rightFuelEntryId = null,
                    reason = RefuellingGapReason.FORGOT_TO_RECORD,
                    notes = "Missed one fill"
                )
            )
        )

        val jsonString = backupJson.encodeToString(BackupData.serializer(), data)
        val decodedData = backupJson.decodeFromString(BackupData.serializer(), jsonString)

        assertEquals(data.version, decodedData.version)
        assertEquals(data.vehicles.size, decodedData.vehicles.size)
        assertEquals(data.vehicles[0].name, decodedData.vehicles[0].name)
        assertEquals(data.fuelEntries.size, decodedData.fuelEntries.size)
        assertEquals(data.settings.currency, decodedData.settings.currency)
        assertEquals(data.refuellingGaps, decodedData.refuellingGaps)
    }

    @Test
    fun backupVersion_isSupported_validatesVersionCorrectly() {
        assertTrue(BackupVersion.isSupported(1))
        assertTrue(BackupVersion.isSupported(2))
        assertFalse(BackupVersion.isSupported(0))
        assertTrue(BackupVersion.isSupported(3))
        assertFalse(BackupVersion.isSupported(4))
    }
}
