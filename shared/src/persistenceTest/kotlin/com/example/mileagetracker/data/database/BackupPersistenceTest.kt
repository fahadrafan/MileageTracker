package com.example.mileagetracker.data.database

import androidx.room.useWriterConnection
import com.example.mileagetracker.backup.InvalidBackupFileError
import com.example.mileagetracker.backup.RestoreFailedError
import com.example.mileagetracker.data.preferences.AppSettings
import com.example.mileagetracker.data.preferences.StoredSettings
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.ThemeMode
import com.example.mileagetracker.di.AppContainer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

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
