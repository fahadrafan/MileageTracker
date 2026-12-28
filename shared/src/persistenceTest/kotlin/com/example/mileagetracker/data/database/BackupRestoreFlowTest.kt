package com.example.mileagetracker.data.database

import com.example.mileagetracker.backup.BackupData
import com.example.mileagetracker.backup.InvalidBackupFileError
import com.example.mileagetracker.backup.UnsupportedBackupVersionError
import com.example.mileagetracker.backup.backupJson
import com.example.mileagetracker.data.preferences.AppSettings
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.ThemeMode
import com.example.mileagetracker.di.AppContainer
import com.example.mileagetracker.ui.settings.BackupInput
import com.example.mileagetracker.ui.settings.ImportDocument
import com.example.mileagetracker.ui.settings.SettingsViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class BackupRestoreFlowTest {

    @Test
    fun prepareRestoreValidatesBytesWithoutChangingDataUntilConfirmed() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val viewModel = SettingsViewModel(
                    container.preferencesRepository,
                    container.backupAndRestoreManager
                )
                container.backupAndRestoreManager.restore(
                    legacyV1BackupJson,
                    DistanceUnit.KM,
                    FuelUnit.LITRES
                )
                val original = viewModel.exportBackupJson()

                val preview = viewModel.prepareRestore(legacyV2BackupJson.encodeToByteArray())
                assertEquals(1, preview.vehicleCount)
                assertEquals(2, preview.entryCount)
                assertEquals(1, preview.gapCount)
                assertFalse(preview.isArchive)
                assertFalse(preview.imagesExcluded)
                assertEquals(original, viewModel.exportBackupJson())

                // A later choice or failed validation must not replace the earlier preview.
                viewModel.prepareRestore(legacyV1BackupJson.encodeToByteArray())
                assertFailsWith<InvalidBackupFileError> { viewModel.prepareRestore("{".encodeToByteArray()) }
                assertFailsWith<IllegalArgumentException> { viewModel.restorePreparedBackup(preview) }
                assertFailsWith<IllegalArgumentException> {
                    viewModel.restorePreparedBackup(preview, DistanceUnit.KM, FuelUnit.GALLONS)
                }
                viewModel.restorePreparedBackup(preview, DistanceUnit.KM, FuelUnit.LITRES)
                assertFailsWith<IllegalStateException> {
                    viewModel.restorePreparedBackup(preview, DistanceUnit.KM, FuelUnit.LITRES)
                }

                val restored = backupJson.decodeFromString(
                    BackupData.serializer(), viewModel.exportBackupJson()
                )
                val expected = backupJson.decodeFromString(
                    BackupData.serializer(), legacyV2BackupJson
                )
                assertEquals(
                    expected.vehicles.map { it.copy(currency = it.currency ?: expected.settings.currency) },
                    restored.vehicles
                )
                assertEquals(expected.fuelEntries, restored.fuelEntries)
                assertEquals(expected.refuellingGaps, restored.refuellingGaps)
                assertEquals(expected.settings.copy(fuelUnit = FuelUnit.LITRES), restored.settings)
                assertNotEquals(original, viewModel.exportBackupJson())
                assertEquals(
                    AppSettings(ThemeMode.SYSTEM, DistanceUnit.MILES, FuelUnit.LITRES, Currency.EUR),
                    container.preferencesRepository.getSettingsSnapshot()
                )
            }
        }
    }

    @Test
    fun legacyVersionOneJsonBytesRestoreAndReplaceSettings() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val viewModel = SettingsViewModel(
                    container.preferencesRepository,
                    container.backupAndRestoreManager
                )
                viewModel.restorePreparedBackup(
                    viewModel.prepareRestore(legacyV2BackupJson.encodeToByteArray()),
                    DistanceUnit.KM,
                    FuelUnit.LITRES
                )

                viewModel.restorePreparedBackup(
                    viewModel.prepareRestore(legacyV1BackupJson.encodeToByteArray()),
                    DistanceUnit.KM,
                    FuelUnit.LITRES
                )

                val restored = backupJson.decodeFromString(
                    BackupData.serializer(), viewModel.exportBackupJson()
                )
                assertEquals(listOf("Touring"), restored.vehicles.map { it.name })
                assertTrue(restored.refuellingGaps.isEmpty())
                assertEquals(
                    AppSettings(ThemeMode.DARK, DistanceUnit.MILES, FuelUnit.LITRES, Currency.EUR),
                    container.preferencesRepository.getSettingsSnapshot()
                )
            }
        }
    }

    @Test
    fun cancelledSlowPreparationCannotReplaceNewerPreview() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val vm = SettingsViewModel(container.preferencesRepository, container.backupAndRestoreManager)
                val started = CompletableDeferred<Unit>()
                val finish = CompletableDeferred<Unit>()
                val old = launch {
                    vm.prepareRestore(ImportDocument {
                        started.complete(Unit)
                        withContext(NonCancellable) { finish.await() }
                        BackupInput.Legacy(legacyV1BackupJson)
                    })
                }
                started.await()
                old.cancel()
                val preview = try {
                    vm.prepareRestore(legacyV2BackupJson.encodeToByteArray())
                } finally {
                    finish.complete(Unit)
                }
                old.join()
                assertTrue(old.isCancelled)
                vm.restorePreparedBackup(preview, DistanceUnit.KM, FuelUnit.LITRES)
                val restored = backupJson.decodeFromString(BackupData.serializer(), vm.exportBackupJson())
                assertEquals(2, restored.fuelEntries.size)
                assertEquals("Highway", restored.vehicles.single().name)
            }
        }
    }

    @Test
    fun invalidBytesAreRejectedBeforeAnyReplacement() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val viewModel = SettingsViewModel(
                    container.preferencesRepository,
                    container.backupAndRestoreManager
                )
                container.backupAndRestoreManager.restore(
                    legacyV1BackupJson,
                    DistanceUnit.KM,
                    FuelUnit.LITRES
                )
                val original = viewModel.exportBackupJson()

                assertFailsWith<InvalidBackupFileError> {
                    viewModel.prepareRestore(byteArrayOf(0xC3.toByte(), 0x28))
                }
                assertFailsWith<InvalidBackupFileError> {
                    viewModel.prepareRestore("{".encodeToByteArray())
                }
                assertFailsWith<UnsupportedBackupVersionError> {
                    viewModel.prepareRestore(
                        legacyV1BackupJson.replace("\"version\": 1", "\"version\": 99")
                            .encodeToByteArray()
                    )
                }
                assertEquals(original, viewModel.exportBackupJson())
            }
        }
    }

    @Test
    fun legacyBackupWithConfirmedSourceUnitsNormalizesMeasurementsOnce() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val viewModel = SettingsViewModel(container.preferencesRepository, container.backupAndRestoreManager)

                val preview = viewModel.prepareRestore(legacyV2BackupJson.encodeToByteArray())
                assertTrue(preview.requiresLegacyUnitConfirmation)
                assertTrue(preview.hasAmbiguousGallons)
                assertEquals(DistanceUnit.MILES, preview.defaultLegacyDistanceUnit)
                assertEquals(FuelUnit.US_GALLONS, preview.defaultLegacyFuelUnit)

                val manager = container.backupAndRestoreManager
                val target = manager.materializeTargetSnapshot(
                    manager.prepareRestore(legacyV2BackupJson), DistanceUnit.MILES, FuelUnit.IMPERIAL_GALLONS
                )
                viewModel.restorePreparedBackup(preview, DistanceUnit.MILES, FuelUnit.IMPERIAL_GALLONS)
                assertEquals(target, manager.exportSnapshotData())
                assertEquals(target, manager.exportInternalSnapshot().data)

                val vehicle = container.vehicleRepository.getVehicleById(7L)!!
                assertEquals(55.0, vehicle.lastAmountPaid, 0.0001)
                assertEquals(1.5 / 4.54609, vehicle.lastFuelPrice, 0.0001)
                assertEquals(Currency.EUR, vehicle.currency)

                val entries = container.fuelRepository.getEntriesForVehicleChronology(7L)
                assertEquals(2000.0 * 1.609344, entries[0].odometerKm, 0.0001)
                assertEquals(36.67 * 4.54609, entries[0].fuelQuantity, 0.0001)
                assertEquals(1.5 / 4.54609, entries[0].fuelPrice, 0.0001)
                assertEquals(55.0, entries[0].amountPaid, 0.0001)
                assertTrue(entries[0].fullTank)

                val gap = container.refuellingGapRepository.getForVehicle(7L).single()
                assertEquals(2000.0 * 1.609344, gap.startOdometerKm!!, 0.0001)
                assertEquals(2500.0 * 1.609344, gap.endOdometerKm!!, 0.0001)
                assertEquals(21L, gap.leftFuelEntryId)
                assertEquals(22L, gap.rightFuelEntryId)

                // Re-importing the exported v3 backup must not require legacy confirmation or re-convert.
                val v3Bytes = viewModel.exportBackupJson().encodeToByteArray()
                val v3Preview = viewModel.prepareRestore(v3Bytes)
                assertTrue(!v3Preview.requiresLegacyUnitConfirmation)
                viewModel.restorePreparedBackup(v3Preview, DistanceUnit.MILES, FuelUnit.IMPERIAL_GALLONS)
                assertEquals(
                    2000.0 * 1.609344,
                    container.fuelRepository.getEntriesForVehicleChronology(7L)[0].odometerKm,
                    0.0001
                )
            }
        }
    }
}

internal val legacyV1BackupJson = """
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

internal val legacyV2BackupJson = """
    {
        "version": 2,
        "vehicles": [
            {
                "id": 7,
                "name": "Highway",
                "registrationNumber": "CAR-07",
                "fuelType": "PETROL",
                "type": "CAR",
                "lastAmountPaid": 55.0,
                "lastFuelPrice": 1.5
            }
        ],
        "fuelEntries": [
            {
                "id": 21,
                "vehicleId": 7,
                "dateMillis": 1700000000000,
                "odometerKm": 2000.0,
                "amountPaid": 55.0,
                "fuelPrice": 1.5,
                "fuelQuantity": 36.67,
                "fullTank": true
            },
            {
                "id": 22,
                "vehicleId": 7,
                "dateMillis": 1700100000000,
                "odometerKm": 2500.0,
                "amountPaid": 60.0,
                "fuelPrice": 1.5,
                "fuelQuantity": 40.0,
                "fullTank": false
            }
        ],
        "settings": {
            "themeMode": "SYSTEM",
            "distanceUnit": "MILES",
            "fuelUnit": "GALLONS",
            "currency": "EUR"
        },
        "refuellingGaps": [
            {
                "id": 40,
                "vehicleId": 7,
                "leftFuelEntryId": 21,
                "rightFuelEntryId": 22,
                "associatedFuelEntryId": 22,
                "dateMillis": 1700050000000,
                "startOdometerKm": 2000.0,
                "endOdometerKm": 2500.0,
                "reason": "FORGOT_TO_RECORD",
                "notes": "Missed one fill"
            }
        ]
    }
""".trimIndent()
