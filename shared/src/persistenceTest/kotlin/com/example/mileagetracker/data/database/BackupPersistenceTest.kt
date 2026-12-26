package com.example.mileagetracker.data.database

import androidx.room.useWriterConnection
import androidx.sqlite.execSQL
import com.example.mileagetracker.backup.BackupData
import com.example.mileagetracker.backup.BackupFuelEntry
import com.example.mileagetracker.backup.BackupRefuellingGap
import com.example.mileagetracker.backup.BackupVersion
import com.example.mileagetracker.backup.EmptyRestoreDataError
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
import com.example.mileagetracker.domain.model.FuelType
import com.example.mileagetracker.domain.model.RefuellingGapReason
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.ui.settings.SettingsViewModel
import com.example.mileagetracker.utils.ISO_LOCAL_DATE_PATTERN
import com.example.mileagetracker.utils.MileageCalculator
import com.example.mileagetracker.utils.parseLocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json

class BackupPersistenceTest {
    @Test
    fun restoredLegacyGapRetainsOutOfBoundsDetailsUntilCorrectedInHistory() = runBlocking {
        val left = BackupFuelEntry(1, 5, 1700000000000, 1000.0, 500.0, 100.0, 5.0, true)
        val right = left.copy(id = 2, dateMillis = left.dateMillis + 86400000L, odometerKm = 1200.0)
        val legacy = BackupRefuellingGap(
            id = 10, vehicleId = 5, leftFuelEntryId = 1, rightFuelEntryId = 2,
            dateMillis = 0L, endOdometerKm = 1500.0
        )
        val payload = backupJson.decodeFromString<BackupData>(v1Fixture).let { base ->
            base.copy(
                version = BackupVersion.CURRENT,
                vehicles = base.vehicles.map { it.copy(currency = it.currency ?: base.settings.currency) },
                settings = base.settings.copy(fuelUnit = FuelUnit.US_GALLONS),
                fuelEntries = listOf(left, right),
                refuellingGaps = listOf(legacy)
            )
        }
        withTestBackup { container ->
            container.backupAndRestoreManager.restore(backupJson.encodeToString(payload))
            val mutations = container.refuellingGapMutationService
            val entry = assertNotNull(container.fuelRepository.getEntryById(2))
            mutations.saveFuelEntry(entry.copy(amountPaid = 600.0))
            val restored = container.refuellingGapRepository.getForVehicle(5).single()
            assertEquals(legacy.dateMillis, restored.dateMillis)
            assertEquals(legacy.endOdometerKm, restored.endOdometerKm)
            val corrected = restored.copy(dateMillis = left.dateMillis, endOdometerKm = 1100.0)
            mutations.update(corrected)
            assertEquals(corrected, container.refuellingGapRepository.getForVehicle(5).single())
        }
    }

    @Test
    fun v1BackupRoundTripsThroughIndependentDatabases() = runBlocking {
        val exported = withTestBackup { container ->
            container.backupAndRestoreManager.restore(v1Fixture, DistanceUnit.KM, FuelUnit.LITRES)
            assertEquals(importedSettings, container.preferencesRepository.getSettingsSnapshot())
            assertTrue(container.refuellingGapRepository.getAll().isEmpty())
            container.backupAndRestoreManager.exportJson()
        }
        val expectedV2 = backupJson.decodeFromString<BackupData>(v1Fixture).let { base ->
            base.copy(
                version = BackupVersion.CURRENT,
                vehicles = base.vehicles.map { it.copy(currency = it.currency ?: base.settings.currency) },
                settings = base.settings.copy(fuelUnit = FuelUnit.LITRES),
                refuellingGaps = emptyList()
            )
        }
        assertEquals(expectedV2, backupJson.decodeFromString<BackupData>(exported))
        withTestBackup { container ->
            container.backupAndRestoreManager.restore(exported)
            assertEquals(exported, container.backupAndRestoreManager.exportJson())
        }
    }

    @Test
    fun malformedAndUnsupportedFilesReportErrorsWithoutReplacingData() = runBlocking {
        withTestBackup { container ->
            val viewModel = SettingsViewModel(container.preferencesRepository, container.backupAndRestoreManager)
            container.backupAndRestoreManager.restore(v1Fixture, DistanceUnit.KM, FuelUnit.LITRES)
            val original = viewModel.exportBackupJson()

            val malformed = assertFailsWith<InvalidBackupFileError> {
                container.backupAndRestoreManager.restore("{")
            }
            assertTrue(malformed.message.orEmpty().contains("valid Fuel Garage backup"))
            assertEquals(original, viewModel.exportBackupJson())

            val fixture = backupJson.decodeFromString<BackupData>(v1Fixture)
            val newer = backupJson.encodeToString(fixture.copy(version = 99))
            val unsupported = assertFailsWith<UnsupportedBackupVersionError> {
                container.backupAndRestoreManager.restore(newer)
            }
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
            container.backupAndRestoreManager.restore(largeBackup, DistanceUnit.KM, FuelUnit.LITRES)
            val exported = backupJson.decodeFromString<BackupData>(viewModel.exportBackupJson())
            assertEquals(entries, exported.fuelEntries.sortedBy { it.id })
            assertEquals(
                fixture.vehicles.map { it.copy(currency = it.currency ?: fixture.settings.currency) },
                exported.vehicles
            )
            assertEquals(fixture.settings.copy(fuelUnit = FuelUnit.LITRES), exported.settings)
        }
    }

    @Test
    fun restoreRejectsChronologyViolationsAndAllowsEqualDates() = runBlocking {
        withTestBackup { container ->
            container.backupAndRestoreManager.restore(v1Fixture, DistanceUnit.KM, FuelUnit.LITRES)
            val original = container.backupAndRestoreManager.exportJson()
            val fixture = backupJson.decodeFromString<BackupData>(v1Fixture)
            val first = fixture.fuelEntries.single()
            val second = first.copy(
                id = first.id + 1,
                dateMillis = first.dateMillis + 86_400_000L,
                odometerKm = first.odometerKm + 100.0
            )

            val duplicateOdometer = backupJson.encodeToString(
                fixture.copy(
                    fuelEntries = listOf(first, second.copy(odometerKm = first.odometerKm))
                )
            )
            assertFailsWith<InvalidBackupFileError> {
                container.backupAndRestoreManager.restore(duplicateOdometer)
            }
            assertEquals(original, container.backupAndRestoreManager.exportJson())

            val reversedDates = backupJson.encodeToString(
                fixture.copy(
                    fuelEntries = listOf(
                        first.copy(dateMillis = second.dateMillis),
                        second.copy(dateMillis = first.dateMillis)
                    )
                )
            )
            assertFailsWith<InvalidBackupFileError> {
                container.backupAndRestoreManager.restore(reversedDates)
            }
            assertEquals(original, container.backupAndRestoreManager.exportJson())

            val equalDates = backupJson.encodeToString(
                fixture.copy(fuelEntries = listOf(first, second.copy(dateMillis = first.dateMillis)))
            )
            container.backupAndRestoreManager.restore(equalDates, DistanceUnit.KM, FuelUnit.LITRES)
            val restored = container.fuelRepository.getAllEntriesList().sortedBy { it.id }
            assertEquals(listOf(first.id, second.id), restored.map { it.id })
            assertEquals(listOf(first.dateMillis, first.dateMillis), restored.map { it.dateMillis })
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
            container.backupAndRestoreManager.restore(
                backupJson.encodeToString(source),
                DistanceUnit.KM,
                FuelUnit.LITRES
            )
            val expectedRows = setOf(
                "\"Touring, \"\"GT\"\"\",\"CAR\r05\",CAR,DIESEL,EUR,2024-02-29,1000.0,50.0,5.0,10.0,true\n",
                "\"Spare\nCar\",BACKUP,CAR,DIESEL,EUR,,,,,,\n"
            )
            val header = "vehicle_name,registration_number,vehicle_type,fuel_type,currency,date,odometer_km," +
                "amount_paid,fuel_price_per_litre,fuel_quantity_litres,full_tank\n"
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
                manager.restore(v1Fixture, DistanceUnit.KM, FuelUnit.LITRES)
                val original = manager.exportJson()

                assertFailsWith<InvalidBackupFileError> {
                    manager.restore(v1Fixture.replace("\"vehicleId\": 5", "\"vehicleId\": 99"), DistanceUnit.KM, FuelUnit.LITRES)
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
                    manager.restore(v1Fixture.replace("Touring", "Replacement").replace("EUR", "USD"), DistanceUnit.KM, FuelUnit.LITRES)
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
                assertEquals(
                    importedSettings.copy(fuelUnit = FuelUnit.US_GALLONS),
                    preferences.getSettingsSnapshot()
                )
            }
        }
    }

    @Test
    fun multiVehicleAndManyEntriesRestorePreservesIdsAndRecalculatesStats() = runBlocking {
        val fixture = backupJson.decodeFromString<BackupData>(v1Fixture)
        val baseVehicle = fixture.vehicles.single()
        val baseEntry = fixture.fuelEntries.single()

        val vehicles = listOf(
            baseVehicle.copy(id = 10L, name = "Daily Sedan", fuelType = FuelType.PETROL, type = VehicleType.CAR),
            baseVehicle.copy(id = 20L, name = "Weekend Bike", registrationNumber = "BK-20", fuelType = FuelType.PETROL, type = VehicleType.BIKE),
            baseVehicle.copy(id = 30L, name = "Empty Van", registrationNumber = "VN-30", fuelType = FuelType.DIESEL, type = VehicleType.CAR)
        )
        val sedanEntries = List(150) { i ->
            baseEntry.copy(
                id = 100L + i,
                vehicleId = 10L,
                dateMillis = baseEntry.dateMillis + i * 86_400_000L,
                odometerKm = 10_000.0 + i * 250.0,
                amountPaid = 45.0,
                fuelPrice = 1.5,
                fuelQuantity = 30.0,
                fullTank = i % 3 != 1
            )
        }
        val bikeEntries = List(50) { i ->
            baseEntry.copy(
                id = 1_000L + i,
                vehicleId = 20L,
                dateMillis = baseEntry.dateMillis + i * 172_800_000L,
                odometerKm = 2_000.0 + i * 120.0,
                amountPaid = 12.0,
                fuelPrice = 1.5,
                fuelQuantity = 8.0,
                fullTank = true
            )
        }
        val multiBackup = backupJson.encodeToString(
            fixture.copy(vehicles = vehicles, fuelEntries = sedanEntries + bikeEntries)
        )

        withTestBackup { container ->
            val viewModel = SettingsViewModel(container.preferencesRepository, container.backupAndRestoreManager)
            container.backupAndRestoreManager.restore(multiBackup, DistanceUnit.KM, FuelUnit.LITRES)

            val restoredVehicles = container.vehicleRepository.getAllVehiclesList()
            assertEquals(setOf(10L, 20L, 30L), restoredVehicles.map { it.id }.toSet())

            val allEntries = container.fuelRepository.getAllEntriesList()
            assertEquals(200, allEntries.size)
            assertEquals(150, allEntries.count { it.vehicleId == 10L })
            assertEquals(50, allEntries.count { it.vehicleId == 20L })
            assertEquals(0, allEntries.count { it.vehicleId == 30L })

            val bikeStats = MileageCalculator.calculateStatistics(
                allEntries.filter { it.vehicleId == 20L }
            )
            assertEquals(15.0, bikeStats.lastVerifiedMileage, 0.001)
            assertEquals(49 * 120.0, bikeStats.totalDistance, 0.001)
            assertEquals(50, bikeStats.fuelEntryCount)
        }
    }

    @Test
    fun restoreIgnoresUnknownOptionalFieldsAtAllLevels() = runBlocking {
        val fixtureWithUnknownFields = """
            {
                "version": 1,
                "futureRootField": "ignored",
                "vehicles": [
                    {
                        "id": 5,
                        "name": "Touring",
                        "registrationNumber": "CAR-05",
                        "fuelType": "DIESEL",
                        "type": "CAR",
                        "lastAmountPaid": 50.0,
                        "lastFuelPrice": 5.0,
                        "futureVehicleTag": 42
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
                        "fullTank": true,
                        "futureNote": "highway"
                    }
                ],
                "settings": {
                    "themeMode": "DARK",
                    "distanceUnit": "MILES",
                    "fuelUnit": "GALLONS",
                    "currency": "EUR",
                    "futureFlag": true
                }
            }
        """.trimIndent()

        withTestBackup { container ->
            container.backupAndRestoreManager.restore(fixtureWithUnknownFields, DistanceUnit.KM, FuelUnit.LITRES)

            val restoredVehicles = container.vehicleRepository.getAllVehiclesList()
            assertEquals(1, restoredVehicles.size)
            assertEquals(5L, restoredVehicles.single().id)
            assertEquals("Touring", restoredVehicles.single().name)

            val restoredEntries = container.fuelRepository.getAllEntriesList()
            assertEquals(1, restoredEntries.size)
            assertEquals(1L, restoredEntries.single().id)
            assertEquals(5L, restoredEntries.single().vehicleId)
            assertEquals(importedSettings, container.preferencesRepository.getSettingsSnapshot())

            val exported = container.backupAndRestoreManager.exportJson()
            assertFalse("futureRootField" in exported)
            assertFalse("futureVehicleTag" in exported)
            assertFalse("futureNote" in exported)
            assertFalse("futureFlag" in exported)
            val expectedV2 = backupJson.decodeFromString<BackupData>(v1Fixture).let { base ->
                base.copy(
                    version = BackupVersion.CURRENT,
                    vehicles = base.vehicles.map { it.copy(currency = it.currency ?: base.settings.currency) },
                    settings = base.settings.copy(fuelUnit = FuelUnit.LITRES),
                refuellingGaps = emptyList()
                )
            }
            assertEquals(expectedV2, backupJson.decodeFromString<BackupData>(exported))
        }
    }

    @Test
    fun invalidIdsEmptyVehiclesAndUnknownEnumsAreRejectedWithoutMutatingData() = runBlocking {
        withTestBackup { container ->
            container.backupAndRestoreManager.restore(v1Fixture, DistanceUnit.KM, FuelUnit.LITRES)
            val original = container.backupAndRestoreManager.exportJson()
            val fixture = backupJson.decodeFromString<BackupData>(v1Fixture)
            val vehicle = fixture.vehicles.single()
            val entry = fixture.fuelEntries.single()

            val duplicateVehicleId = backupJson.encodeToString(
                fixture.copy(
                    vehicles = listOf(
                        vehicle,
                        vehicle.copy(name = "Dup", registrationNumber = "D-1", fuelType = FuelType.PETROL)
                    )
                )
            )
            assertFailsWith<InvalidBackupFileError> {
                container.backupAndRestoreManager.restore(duplicateVehicleId)
            }
            assertEquals(original, container.backupAndRestoreManager.exportJson())

            val duplicateEntryId = backupJson.encodeToString(
                fixture.copy(
                    fuelEntries = listOf(
                        entry,
                        entry.copy(odometerKm = entry.odometerKm + 100.0)
                    )
                )
            )
            assertFailsWith<InvalidBackupFileError> {
                container.backupAndRestoreManager.restore(duplicateEntryId)
            }
            assertEquals(original, container.backupAndRestoreManager.exportJson())

            val zeroEntryId = backupJson.encodeToString(
                fixture.copy(fuelEntries = listOf(entry.copy(id = 0L)))
            )
            assertFailsWith<InvalidBackupFileError> {
                container.backupAndRestoreManager.restore(zeroEntryId)
            }
            assertEquals(original, container.backupAndRestoreManager.exportJson())

            val unknownEnum = v1Fixture.replace("\"fuelType\": \"DIESEL\"", "\"fuelType\": \"HYDROGEN\"")
            assertFailsWith<InvalidBackupFileError> {
                container.backupAndRestoreManager.restore(unknownEnum)
            }
            assertEquals(original, container.backupAndRestoreManager.exportJson())

            val emptyVehicles = backupJson.encodeToString(fixture.copy(vehicles = emptyList(), fuelEntries = emptyList()))
            assertFailsWith<EmptyRestoreDataError> {
                container.backupAndRestoreManager.restore(emptyVehicles)
            }
            assertEquals(original, container.backupAndRestoreManager.exportJson())
        }
    }

    @Test
    fun v2BackupWithGapsRoundTripsAndRecomputesStatistics() = runBlocking {
        val fixture = backupJson.decodeFromString<BackupData>(v1Fixture)
        val mainVehicle = fixture.vehicles.single()
        val emptyVehicle = mainVehicle.copy(id = 6, name = "Empty Bike", registrationNumber = "BIKE-06")
        val entries = listOf(
            BackupFuelEntry(1, 5, 1700000000000, 1000.0, 500.0, 100.0, 5.0, true),
            BackupFuelEntry(2, 5, 1700086400000, 1250.0, 500.0, 100.0, 5.0, true),
            BackupFuelEntry(3, 5, 1700172800000, 1600.0, 600.0, 100.0, 6.0, true),
            BackupFuelEntry(4, 5, 1700259200000, 1900.0, 600.0, 100.0, 6.0, true)
        )
        val gaps = listOf(
            BackupRefuellingGap(
                id = 10,
                vehicleId = 5,
                leftFuelEntryId = 2,
                rightFuelEntryId = 3,
                associatedFuelEntryId = 3,
                dateMillis = 1700130000000,
                startOdometerKm = 1260.0,
                endOdometerKm = 1580.0,
                reason = RefuellingGapReason.SERVICING,
                notes = "60k service"
            ),
            BackupRefuellingGap(
                id = 11,
                vehicleId = 6,
                leftFuelEntryId = null,
                rightFuelEntryId = null,
                reason = RefuellingGapReason.FORGOT_TO_RECORD,
                notes = "Standalone gap"
            )
        )
        val v2Backup = fixture.copy(
            version = BackupVersion.CURRENT,
            vehicles = listOf(mainVehicle, emptyVehicle).map { it.copy(currency = it.currency ?: fixture.settings.currency) },
            settings = fixture.settings.copy(fuelUnit = FuelUnit.US_GALLONS),
            fuelEntries = entries,
            refuellingGaps = gaps
        )
        val v2Json = backupJson.encodeToString(v2Backup)

        val exported = withTestBackup { container ->
            container.backupAndRestoreManager.restore(v2Json)
            val restoredEntries = container.fuelRepository.getAllEntriesList().filter { it.vehicleId == 5L }
            val restoredGaps = container.refuellingGapRepository.getForVehicle(5L)
            val stats = MileageCalculator.calculateStatistics(restoredEntries, restoredGaps)
            assertTrue(stats.hasRefuellingGaps)
            assertEquals(50.0, stats.lastVerifiedMileage, 0.0001)
            assertEquals(50.0, stats.averageVerifiedMileage, 0.0001)
            container.backupAndRestoreManager.exportJson()
        }

        val decodedExport = backupJson.decodeFromString<BackupData>(exported)
        assertEquals(BackupVersion.CURRENT, decodedExport.version)
        assertEquals(v2Backup.vehicles, decodedExport.vehicles)
        assertEquals(v2Backup.fuelEntries, decodedExport.fuelEntries)
        assertEquals(v2Backup.refuellingGaps, decodedExport.refuellingGaps)
        assertEquals(v2Backup.settings, decodedExport.settings)
    }

    @Test
    fun v2GapValidationRejectsCorruptAndInvalidReferencesWithoutMutatingData() = runBlocking {
        val fixture = backupJson.decodeFromString<BackupData>(v1Fixture)
        val vehicle1 = fixture.vehicles.single()
        val vehicle2 = vehicle1.copy(id = 6, name = "Second")
        val entry1 = BackupFuelEntry(1, 5, 1700000000000, 1000.0, 50.0, 5.0, 10.0, true)
        val entry2 = BackupFuelEntry(2, 5, 1700086400000, 1200.0, 50.0, 5.0, 10.0, true)
        val entryOtherVehicle = BackupFuelEntry(3, 6, 1700086400000, 500.0, 50.0, 5.0, 10.0, true)
        val baseV2 = fixture.copy(
            version = BackupVersion.CURRENT,
            vehicles = listOf(vehicle1, vehicle2).map { it.copy(currency = it.currency ?: fixture.settings.currency) },
            fuelEntries = listOf(entry1, entry2, entryOtherVehicle)
        )

        withTestBackup { container ->
            container.backupAndRestoreManager.restore(v1Fixture, DistanceUnit.KM, FuelUnit.LITRES)
            val original = container.backupAndRestoreManager.exportJson()

            val invalidPayloads = listOf(
                // v1 claiming gaps
                fixture.copy(
                    version = BackupVersion.LEGACY_V1,
                    refuellingGaps = listOf(BackupRefuellingGap(1, 5, leftFuelEntryId = 1))
                ),
                // Duplicate gap IDs
                baseV2.copy(
                    refuellingGaps = listOf(
                        BackupRefuellingGap(1, 5, leftFuelEntryId = 1, rightFuelEntryId = 2),
                        BackupRefuellingGap(1, 5, leftFuelEntryId = 2)
                    )
                ),
                // Zero gap ID
                baseV2.copy(
                    refuellingGaps = listOf(BackupRefuellingGap(0, 5, leftFuelEntryId = 1))
                ),
                // Dangling vehicleId
                baseV2.copy(
                    refuellingGaps = listOf(BackupRefuellingGap(1, 999))
                ),
                // Cross-vehicle leftFuelEntryId
                baseV2.copy(
                    refuellingGaps = listOf(BackupRefuellingGap(1, 5, leftFuelEntryId = 3))
                ),
                // Dangling rightFuelEntryId
                baseV2.copy(
                    refuellingGaps = listOf(BackupRefuellingGap(1, 5, rightFuelEntryId = 999))
                ),
                // Out-of-order boundary (left >= right)
                baseV2.copy(
                    refuellingGaps = listOf(BackupRefuellingGap(1, 5, leftFuelEntryId = 2, rightFuelEntryId = 1))
                ),
                // Associated entry mismatch
                baseV2.copy(
                    refuellingGaps = listOf(
                        BackupRefuellingGap(1, 5, leftFuelEntryId = 1, rightFuelEntryId = 2, associatedFuelEntryId = 1)
                    )
                ),
                // startOdometerKm > endOdometerKm
                baseV2.copy(
                    refuellingGaps = listOf(
                        BackupRefuellingGap(
                            1,
                            5,
                            leftFuelEntryId = 1,
                            rightFuelEntryId = 2,
                            startOdometerKm = 1200.0,
                            endOdometerKm = 1100.0
                        )
                    )
                ),
                // Negative odometer
                baseV2.copy(
                    refuellingGaps = listOf(
                        BackupRefuellingGap(1, 5, leftFuelEntryId = 1, startOdometerKm = -1.0)
                    )
                ),
                // Associated entry on a vehicle with no fuel entries
                baseV2.copy(
                    vehicles = listOf(vehicle1, vehicle2.copy(id = 7, name = "Empty")),
                    refuellingGaps = listOf(
                        BackupRefuellingGap(1, 7, associatedFuelEntryId = 1)
                    )
                )
            )

            invalidPayloads.forEach { payload ->
                assertFailsWith<InvalidBackupFileError> {
                    container.backupAndRestoreManager.restore(backupJson.encodeToString(payload))
                }
                assertEquals(original, container.backupAndRestoreManager.exportJson())
            }
        }
    }

    @Test
    fun v2NonAdjacentSpanningGapRoundTripsAfterEntryInsertion() = runBlocking {
        val fixture = backupJson.decodeFromString<BackupData>(v1Fixture)
        val entries = listOf(
            BackupFuelEntry(1, 5, 1700000000000, 1000.0, 500.0, 100.0, 5.0, true),
            BackupFuelEntry(10, 5, 1700043200000, 1250.0, 250.0, 100.0, 2.5, false),
            BackupFuelEntry(2, 5, 1700086400000, 1500.0, 500.0, 100.0, 5.0, true)
        )
        val spanningGap = BackupRefuellingGap(
            id = 20,
            vehicleId = 5,
            leftFuelEntryId = 1,
            rightFuelEntryId = 2
        )
        val payload = fixture.copy(
            version = BackupVersion.CURRENT,
            vehicles = fixture.vehicles.map { it.copy(currency = it.currency ?: fixture.settings.currency) },
            settings = fixture.settings.copy(fuelUnit = FuelUnit.US_GALLONS),
            fuelEntries = entries,
            refuellingGaps = listOf(spanningGap)
        )
        val jsonText = backupJson.encodeToString(payload)

        val exported = withTestBackup { container ->
            container.backupAndRestoreManager.restore(jsonText)
            container.backupAndRestoreManager.exportJson()
        }
        val decoded = backupJson.decodeFromString<BackupData>(exported)
        assertEquals(listOf(spanningGap), decoded.refuellingGaps)
    }

    @Test
    fun v2OneSidedGapAnchoredToNonEdgeEntryRoundTripsCleanly() = runBlocking {
        val fixture = backupJson.decodeFromString<BackupData>(v1Fixture)
        val entries = listOf(
            BackupFuelEntry(1, 5, 1700000000000, 1000.0, 500.0, 100.0, 5.0, true),
            BackupFuelEntry(2, 5, 1700086400000, 1200.0, 500.0, 100.0, 5.0, true)
        )
        val oneSidedGaps = listOf(
            BackupRefuellingGap(id = 21, vehicleId = 5, leftFuelEntryId = 1, rightFuelEntryId = null),
            BackupRefuellingGap(id = 22, vehicleId = 5, leftFuelEntryId = null, rightFuelEntryId = 2)
        )
        val payload = fixture.copy(
            version = BackupVersion.CURRENT,
            vehicles = fixture.vehicles.map { it.copy(currency = it.currency ?: fixture.settings.currency) },
            settings = fixture.settings.copy(fuelUnit = FuelUnit.US_GALLONS),
            fuelEntries = entries,
            refuellingGaps = oneSidedGaps
        )
        val jsonText = backupJson.encodeToString(payload)

        val exported = withTestBackup { container ->
            container.backupAndRestoreManager.restore(jsonText)
            container.backupAndRestoreManager.exportJson()
        }
        val decoded = backupJson.decodeFromString<BackupData>(exported)
        assertEquals(oneSidedGaps, decoded.refuellingGaps)
    }

    @Test
    fun v5DatabaseWithGallonsNormalizesAndRoundTripsBackup() = runBlocking {
        withTestDatabaseFile { file ->
            file.driver.open(file.path).use { connection ->
                connection.execSQL(
                    """
                    CREATE TABLE vehicles (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL,
                        registrationNumber TEXT NOT NULL, fuelType TEXT NOT NULL, type TEXT NOT NULL,
                        lastAmountPaid REAL NOT NULL, lastFuelPrice REAL NOT NULL
                    )
                    """.trimIndent()
                )
                connection.execSQL(
                    """
                    CREATE TABLE fuel_entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, vehicleId INTEGER NOT NULL,
                        dateMillis INTEGER NOT NULL, odometerKm REAL NOT NULL, amountPaid REAL NOT NULL,
                        fuelPrice REAL NOT NULL, fuelQuantity REAL NOT NULL, fullTank INTEGER NOT NULL,
                        FOREIGN KEY(vehicleId) REFERENCES vehicles(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                connection.execSQL("CREATE INDEX index_fuel_entries_vehicleId ON fuel_entries(vehicleId)")
                connection.execSQL(
                    """
                    CREATE TABLE app_settings (
                        id INTEGER NOT NULL PRIMARY KEY, theme_mode TEXT NOT NULL,
                        distance_unit TEXT NOT NULL, fuel_unit TEXT NOT NULL, currency TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                connection.execSQL(
                    """
                    CREATE TABLE refuelling_gaps (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, vehicleId INTEGER NOT NULL,
                        leftFuelEntryId INTEGER, rightFuelEntryId INTEGER, associatedFuelEntryId INTEGER,
                        dateMillis INTEGER, startOdometerKm REAL, endOdometerKm REAL,
                        reasonCode TEXT, notes TEXT,
                        FOREIGN KEY(vehicleId) REFERENCES vehicles(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                connection.execSQL("CREATE INDEX index_refuelling_gaps_vehicleId ON refuelling_gaps(vehicleId)")
                connection.execSQL("INSERT INTO app_settings VALUES (1, 'DARK', 'MILES', 'GALLONS', 'USD')")
                connection.execSQL("INSERT INTO vehicles VALUES (5, 'Touring', 'CAR-05', 'PETROL', 'CAR', 50, 5)")
                connection.execSQL("INSERT INTO fuel_entries VALUES (1, 5, 1700000000000, 1000, 50, 5, 10, 1)")
                connection.execSQL("PRAGMA user_version = 5")
            }

            lateinit var exportedJson: String
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val settings = container.preferencesRepository.getSettingsSnapshot()
                assertEquals(FuelUnit.US_GALLONS, settings.fuelUnit)
                assertEquals(DistanceUnit.MILES, settings.distanceUnit)
                assertEquals(Currency.USD, settings.currency)
                assertEquals(Currency.USD, container.vehicleRepository.getVehicleById(5L)?.currency)
                exportedJson = container.backupAndRestoreManager.exportJson()
            }

            withTestBackup { fresh ->
                fresh.backupAndRestoreManager.restore(exportedJson)
                assertEquals(FuelUnit.US_GALLONS, fresh.preferencesRepository.getSettingsSnapshot().fuelUnit)
                assertEquals(Currency.USD, fresh.vehicleRepository.getVehicleById(5L)?.currency)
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

    private val importedSettings = AppSettings(ThemeMode.DARK, DistanceUnit.MILES, FuelUnit.LITRES, Currency.EUR)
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
