package com.example.mileagetracker.data.database

import androidx.room.useWriterConnection
import com.example.mileagetracker.backup.BackupData
import com.example.mileagetracker.backup.InvalidBackupFileError
import com.example.mileagetracker.backup.RestoreFailedError
import com.example.mileagetracker.backup.UnsupportedBackupVersionError
import com.example.mileagetracker.backup.backupJson
import com.example.mileagetracker.data.preferences.AppSettings
import com.example.mileagetracker.data.preferences.StoredSettings
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.ThemeMode
import com.example.mileagetracker.di.AppContainer
import com.example.mileagetracker.ui.settings.SettingsViewModel
import com.example.mileagetracker.utils.ISO_LOCAL_DATE_PATTERN
import com.example.mileagetracker.utils.parseLocalDate
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BackupPersistenceTest {
    @Test
    fun v1BackupRoundTripsThroughIndependentDatabases() = runBlocking {
        val exported = withTestBackup { container ->
            container.backupAndRestoreManager.restore(v1Fixture)
            assertEquals(importedSettings, container.preferencesRepository.getSettingsSnapshot())
            container.backupAndRestoreManager.exportJson()
        }
        assertEquals(Json.parseToJsonElement(v1Fixture), Json.parseToJsonElement(exported))
        withTestBackup { container ->
            container.backupAndRestoreManager.restore(exported)
            assertEquals(exported, container.backupAndRestoreManager.exportJson())
        }
    }

    @Test
    fun malformedAndUnsupportedFilesReportErrorsWithoutReplacingData() = runBlocking {
        withTestBackup { container ->
            val viewModel = SettingsViewModel(container.preferencesRepository, container.backupAndRestoreManager)
            viewModel.restoreBackupJson(v1Fixture)
            val original = viewModel.exportBackupJson()

            val malformed = assertFailsWith<InvalidBackupFileError> { viewModel.restoreBackupJson("{") }
            assertTrue(malformed.message.orEmpty().contains("valid Fuel Garage backup"))
            assertEquals(original, viewModel.exportBackupJson())

            val fixture = backupJson.decodeFromString<BackupData>(v1Fixture)
            val newer = backupJson.encodeToString(fixture.copy(version = 99))
            val unsupported = assertFailsWith<UnsupportedBackupVersionError> { viewModel.restoreBackupJson(newer) }
            assertTrue(unsupported.message.orEmpty().contains("99"))
            assertEquals(original, viewModel.exportBackupJson())
        }
    }

    @Test
    fun largeBackupRestoresThroughSettings() = runBlocking {
        val fixture = backupJson.decodeFromString<BackupData>(v1Fixture)
        val first = fixture.fuelEntries.single()
        val entries = List(6_000) { index ->
            first.copy(
                id = index + 1L,
                odometerKm = first.odometerKm + index * 100,
                dateMillis = first.dateMillis + index * 86_400_000L
            )
        }
        val largeBackup = backupJson.encodeToString(fixture.copy(fuelEntries = entries))
        assertTrue(largeBackup.encodeToByteArray().size > 1_000_000)

        withTestBackup { container ->
            val viewModel = SettingsViewModel(container.preferencesRepository, container.backupAndRestoreManager)
            viewModel.restoreBackupJson(largeBackup)
            val exported = backupJson.decodeFromString<BackupData>(viewModel.exportBackupJson())
            assertEquals(entries, exported.fuelEntries.sortedBy { it.id })
            assertEquals(fixture.vehicles, exported.vehicles)
            assertEquals(fixture.settings, exported.settings)
        }
    }

    @Test
    fun csvEscapesTextAndPreservesLocalDatesAndExistingNumericColumns() = runBlocking {
        val fixture = backupJson.decodeFromString<BackupData>(v1Fixture)
        val vehicle = fixture.vehicles.single()
        val entry = fixture.fuelEntries.single()
        val localDate = assertNotNull(parseLocalDate("2024-02-29", ISO_LOCAL_DATE_PATTERN))
        val source = fixture.copy(
            vehicles = listOf(
                vehicle.copy(name = "Touring, \"GT\"", registrationNumber = "CAR\r05"),
                vehicle.copy(id = 6, name = "Spare\nCar", registrationNumber = "BACKUP")
            ),
            fuelEntries = listOf(entry.copy(dateMillis = localDate))
        )
        withTestBackup { container ->
            val viewModel = SettingsViewModel(container.preferencesRepository, container.backupAndRestoreManager)
            viewModel.restoreBackupJson(backupJson.encodeToString(source))
            val expectedRows = setOf(
                "\"Touring, \"\"GT\"\"\",\"CAR\r05\",CAR,DIESEL,2024-02-29,1000.0,50.0,5.0,10.0,true\n",
                "\"Spare\nCar\",BACKUP,CAR,DIESEL,,,,,,\n"
            )
            val header = "vehicle_name,registration_number,vehicle_type,fuel_type,date,odometer_km," +
                "amount_paid,fuel_price,fuel_quantity,full_tank\n"
            val csv = viewModel.exportBackupCsv()
            assertTrue(csv.startsWith(header))
            val body = csv.removePrefix(header)
            assertEquals(expectedRows.sumOf { it.length }, body.length)
            expectedRows.forEach { assertTrue(it in body) }
            assertEquals(importedSettings, container.preferencesRepository.getSettingsSnapshot())

            container.preferencesRepository.setDistanceUnit(DistanceUnit.KM)
            container.preferencesRepository.setFuelUnit(FuelUnit.LITRES)
            container.preferencesRepository.setCurrency(Currency.INR)
            assertEquals(csv, viewModel.exportBackupCsv())
        }
    }

    @Test
    fun invalidReferencesAndSettingWriteFailureKeepOriginalBackup() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val manager = AppContainer(database).backupAndRestoreManager
                manager.restore(v1Fixture)
                val original = manager.exportJson()

                assertFailsWith<InvalidBackupFileError> {
                    manager.restore(v1Fixture.replace("\"vehicleId\": 5", "\"vehicleId\": 99"))
                }
                assertEquals(original, manager.exportJson())

                database.useWriterConnection<Unit> { writer ->
                    writer.usePrepared(
                        """
                        CREATE TRIGGER reject_currency
                        BEFORE UPDATE ON app_settings
                        WHEN NEW.currency = 'USD'
                        BEGIN
                          SELECT RAISE(ABORT, 'forced settings write failure');
                        END
                        """.trimIndent()
                    ) { it.step() }
                }
                assertFailsWith<RestoreFailedError> {
                    manager.restore(v1Fixture.replace("Touring", "Replacement").replace("EUR", "USD"))
                }
                assertEquals(original, manager.exportJson())
            }
        }
    }

    @Test
    fun settingsHaveDefaultsAndPersistThroughReopen() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val preferences = AppContainer(database).preferencesRepository
                assertEquals(AppSettings(), preferences.getSettingsSnapshot())
                database.settingsDao().restore(
                    StoredSettings(themeMode = "UNKNOWN", distanceUnit = "", fuelUnit = "unknown", currency = "XYZ")
                )
                assertEquals(AppSettings(), preferences.getSettingsSnapshot())

                preferences.setThemeMode(ThemeMode.DARK)
                preferences.setDistanceUnit(DistanceUnit.MILES)
                preferences.setFuelUnit(FuelUnit.GALLONS)
                preferences.setCurrency(Currency.EUR)
            }
            file.open().useDatabase { database ->
                val preferences = AppContainer(database) { error("Existing settings must win") }.preferencesRepository
                assertEquals(importedSettings, preferences.getSettingsSnapshot())
            }
        }
    }

    private inline fun <T> withTestBackup(block: (AppContainer) -> T): T {
        val file = TestDatabase()
        try {
            val database = file.open()
            try {
                return block(AppContainer(database))
            } finally {
                database.close()
            }
        } finally {
            file.delete()
        }
    }

    private val importedSettings = AppSettings(ThemeMode.DARK, DistanceUnit.MILES, FuelUnit.GALLONS, Currency.EUR)
}

private val v1Fixture = """
    {
        "version": 1,
        "vehicles": [
            {
                "id": 5,
                "name": "Touring",
                "registrationNumber": "CAR-05",
                "fuelType": "DIESEL",
                "type": "CAR",
                "lastAmountPaid": 50.0,
                "lastFuelPrice": 5.0
            }
        ],
        "fuelEntries": [
            {
                "id": 1,
                "vehicleId": 5,
                "dateMillis": 1700000000000,
                "odometerKm": 1000.0,
                "amountPaid": 50.0,
                "fuelPrice": 5.0,
                "fuelQuantity": 10.0,
                "fullTank": true
            }
        ],
        "settings": {
            "themeMode": "DARK",
            "distanceUnit": "MILES",
            "fuelUnit": "GALLONS",
            "currency": "EUR"
        }
    }
""".trimIndent()
