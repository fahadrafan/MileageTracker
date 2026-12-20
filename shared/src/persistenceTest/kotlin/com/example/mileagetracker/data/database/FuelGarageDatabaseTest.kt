package com.example.mileagetracker.data.database

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.example.mileagetracker.data.entity.FuelEntry
import com.example.mileagetracker.data.entity.RefuellingGap
import com.example.mileagetracker.data.entity.Vehicle
import com.example.mileagetracker.data.preferences.StoredSettings
import com.example.mileagetracker.data.repository.FuelChronologyReviewRequired
import com.example.mileagetracker.data.repository.FuelEntryDeletionResult
import com.example.mileagetracker.data.repository.FuelEntryGapDeletionChoice
import com.example.mileagetracker.data.repository.GapPlacementRequired
import com.example.mileagetracker.data.repository.RefuellingGapMutationService
import com.example.mileagetracker.data.repository.RoomFuelRepository
import com.example.mileagetracker.data.repository.toDomain
import com.example.mileagetracker.domain.fuel.GapAnchorConflict
import com.example.mileagetracker.domain.fuel.ValidationType
import com.example.mileagetracker.domain.model.FuelType
import com.example.mileagetracker.domain.model.GapPlacement
import com.example.mileagetracker.domain.model.GapPlacementSelection
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.ui.history.historyEntryNumbers
import com.example.mileagetracker.ui.history.historyGapsByRowAbove
import com.example.mileagetracker.utils.ISO_LOCAL_DATE_PATTERN
import com.example.mileagetracker.utils.MileageCalculator
import com.example.mileagetracker.utils.parseLocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class FuelGarageDatabaseTest {
    @Test
    fun januaryInsertReviewsOnlyConflictingGapsAndCommitsTheChosenPlacementAtomically() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val vehicles = database.vehicleDao()
                val service = RefuellingGapMutationService(database, gaps, fuel, vehicles)
                fun day(date: String) = requireNotNull(parseLocalDate(date, ISO_LOCAL_DATE_PATTERN))
                vehicles.insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                val first = entry(1, 1000.0).copy(dateMillis = day("2026-01-01"))
                fuel.insert(first)
                val after = RefuellingGap(id = 1, vehicleId = 5, leftFuelEntryId = 1,
                    dateMillis = day("2026-01-20"), startOdometerKm = 1600.0, notes = "Keep me")
                val second = after.copy(id = 2, dateMillis = null, startOdometerKm = null, endOdometerKm = 1700.0)
                val compatible = after.copy(id = 3, dateMillis = day("2026-01-10"), startOdometerKm = 1500.0)
                for (gap in listOf(after, second, compatible)) service.add(gap.toDomain())
                val draft = entry(0, 1500.0).copy(dateMillis = day("2026-01-10")).toDomain()
                val review = assertFailsWith<GapPlacementRequired> { service.saveFuelEntry(draft) }.review
                assertEquals(setOf(1L, 2L), review.gaps.map { it.id }.toSet())
                val valid = GapPlacementSelection(review, mapOf(1L to GapPlacement(0, null), 2L to GapPlacement(0, null)))
                val invalid = valid.copy(placementsByGapId = valid.placementsByGapId + (2L to GapPlacement(1, 0)))
                assertFailsWith<GapPlacementRequired> { service.saveFuelEntry(draft, selection = invalid) }
                assertEquals(listOf(first), fuel.getEntriesForVehicleChronology(5))
                assertEquals(after, gaps.getById(1))
                assertEquals(second, gaps.getById(2))
                val id = service.saveFuelEntry(draft, selection = valid)
                assertEquals(after.copy(leftFuelEntryId = id), gaps.getById(1))
                assertEquals(second.copy(leftFuelEntryId = id), gaps.getById(2))
                assertEquals(compatible, gaps.getById(3))
                assertEquals(2, fuel.getEntriesForVehicleChronology(5).size)
            }
        }
    }

    @Test
    fun beforeFirstGapStillNeedsReviewAfterAcceptingRetrospectiveWarning() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val vehicles = database.vehicleDao()
                val service = RefuellingGapMutationService(database, gaps, fuel, vehicles)
                vehicles.insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                fuel.insert(entry(1, 2000.0))
                val before = RefuellingGap(id = 1, vehicleId = 5, rightFuelEntryId = 1, endOdometerKm = 1200.0)
                service.add(before.toDomain())
                val draft = entry(0, 1500.0).toDomain()
                assertFailsWith<FuelChronologyReviewRequired> { service.saveFuelEntry(draft) }
                val review = assertFailsWith<GapPlacementRequired> {
                    service.saveFuelEntry(draft, allowRetrospectiveInsert = true)
                }.review
                val choice = GapPlacementSelection(review, mapOf(1L to GapPlacement(null, 0)))
                val id = service.saveFuelEntry(draft, selection = choice, allowRetrospectiveInsert = true)
                assertEquals(before.copy(rightFuelEntryId = id), gaps.getById(1))
            }
        }
    }

    @Test
    fun movingAnUnrelatedEntryIntoAnImplicitIntervalRequiresReview() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val vehicles = database.vehicleDao()
                val service = RefuellingGapMutationService(database, gaps, fuel, vehicles)
                vehicles.insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                fuel.insert(entry(1, 1000.0))
                val gap = RefuellingGap(id = 1, vehicleId = 5, leftFuelEntryId = 1, startOdometerKm = 1600.0)
                service.add(gap.toDomain())
                val upperId = service.saveFuelEntry(entry(0, 2000.0).toDomain())
                val id = service.saveFuelEntry(entry(0, 3000.0).toDomain())
                val moved = entry(id, 1500.0).toDomain()
                val review = assertFailsWith<GapPlacementRequired> { service.saveFuelEntry(moved) }.review
                assertEquals(listOf(gap.toDomain()), review.gaps)
                assertEquals(3000.0, fuel.getEntryById(id)?.odometerKm)
                val choice = GapPlacementSelection(review, mapOf(1L to GapPlacement(id, upperId)))
                service.saveFuelEntry(moved, selection = choice)
                assertEquals(gap.copy(leftFuelEntryId = id, rightFuelEntryId = upperId), gaps.getById(1))
            }
        }
    }

    @Test
    fun inPlaceAnchorEditsRespectHistoryAndAttachedDetailsBeforeAnyWrite() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                database.vehicleDao().insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, database.vehicleDao())
                fun jan(day: Int) = requireNotNull(parseLocalDate("2026-01-${day.toString().padStart(2, '0')}", ISO_LOCAL_DATE_PATTERN))
                val left = entry(1, 1000.0).copy(dateMillis = jan(1))
                val right = entry(2, 2000.0).copy(dateMillis = jan(30))
                fuel.insertAll(listOf(left, right))
                val history = RefuellingGap(
                    id = 1, vehicleId = 5, leftFuelEntryId = 1, rightFuelEntryId = 2,
                    dateMillis = jan(20), startOdometerKm = 1100.0, endOdometerKm = 1950.0
                )
                gaps.insert(history)
                assertFailsWith<GapAnchorConflict.Date> {
                    mutations.saveFuelEntry(right.toDomain().copy(dateMillis = jan(15)))
                }
                assertFailsWith<GapAnchorConflict.Odometer> {
                    mutations.saveFuelEntry(right.toDomain().copy(odometerKm = 1900.0))
                }
                assertFailsWith<GapAnchorConflict.Date> {
                    mutations.saveFuelEntry(left.toDomain().copy(dateMillis = jan(21)))
                }
                assertFailsWith<GapAnchorConflict.Odometer> {
                    mutations.saveFuelEntry(left.toDomain().copy(odometerKm = 1200.0))
                }
                val attached = history.copy(id = 2, associatedFuelEntryId = 2, dateMillis = jan(25), endOdometerKm = 1980.0)
                gaps.insert(attached)
                val draft = attached.toDomain().copy(dateMillis = null, endOdometerKm = null, notes = "Changed")
                assertFailsWith<GapAnchorConflict.Date> {
                    mutations.saveFuelEntry(right.toDomain().copy(dateMillis = jan(22)), draft)
                }
                val edit = right.toDomain().copy(odometerKm = 1950.0)
                assertFailsWith<GapAnchorConflict.Odometer> { mutations.saveFuelEntry(edit, draft) }
                assertFailsWith<GapAnchorConflict.Odometer> {
                    mutations.saveFuelEntry(edit.copy(odometerKm = 1900.0), removeAssociatedGap = true)
                }
                assertEquals(listOf(left, right), fuel.getEntriesForVehicleChronology(5))
                assertEquals(history, gaps.getById(1))
                assertEquals(attached, gaps.getById(2))

                mutations.saveFuelEntry(edit.copy(dateMillis = jan(20)), removeAssociatedGap = true)
                assertNull(gaps.getById(2))
                assertEquals(history, gaps.getById(1))
                assertEquals(right.copy(odometerKm = 1950.0, dateMillis = jan(20)), fuel.getEntryById(2))
            }
        }
    }

    @Test
    fun crudOrderingAndCascadeSurviveReopen() = runBlocking {
        withTestDatabaseFile { file ->
            val vehicle = Vehicle(id = 5, name = "Car", type = VehicleType.CAR)
            val older = entry(id = 1, odometer = 1_100.0)
            val newer = entry(id = 2, odometer = 1_300.0)
            file.open().useDatabase { database ->
                val vehicles = database.vehicleDao()
                val entries = database.fuelEntryDao()
                assertEquals(5L, vehicles.insert(vehicle))
                entries.insert(newer)
                entries.insert(older)
                entries.updateEntry(older.copy(amountPaid = 60.0))
                vehicles.updateVehicle(vehicle.copy(name = "Touring"))
                assertEquals(listOf(newer.id, older.id), entries.getEntriesForVehicle(5).first().map { it.id })
                assertEquals(listOf(older.id, newer.id), entries.getEntriesForVehicleChronology(5).map { it.id })
            }
            file.open().useDatabase { database ->
                assertEquals("Touring", database.vehicleDao().getVehicleById(5)?.name)
                assertEquals(60.0, database.fuelEntryDao().getEntryById(1)?.amountPaid)
                database.fuelEntryDao().deleteEntry(2)
                assertNull(database.fuelEntryDao().getEntryById(2))
                database.vehicleDao().deleteVehicle(5)
                assertTrue(database.fuelEntryDao().getAllEntriesList().isEmpty())
            }
        }
    }

    @Test
    fun gapAfterJanuaryFillUsesFebruaryFillAsItsUpperLimit() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val vehicles = database.vehicleDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, vehicles)
                fun day(value: String) = requireNotNull(parseLocalDate(value, ISO_LOCAL_DATE_PATTERN))
                vehicles.insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                fuel.insert(entry(2, 2000.0).copy(dateMillis = day("2026-01-30")))
                val gap = RefuellingGap(id = 1, vehicleId = 5, leftFuelEntryId = 2).toDomain()
                mutations.add(gap)
                val february = entry(0, 2500.0).copy(dateMillis = day("2026-02-10")).toDomain()
                val id = mutations.saveFuelEntry(february)
                assertFailsWith<IllegalArgumentException> {
                    mutations.update(gap.copy(dateMillis = day("2026-03-30")))
                }
                assertFailsWith<IllegalArgumentException> { mutations.update(gap.copy(endOdometerKm = 2501.0)) }
                assertEquals(gap, gaps.getById(1)?.toDomain())
                val valid = gap.copy(dateMillis = day("2026-02-05"), endOdometerKm = 2500.0)
                mutations.update(valid)
                assertFailsWith<GapAnchorConflict.Date> {
                    mutations.saveFuelEntry(february.copy(id = id, dateMillis = day("2026-02-03")))
                }
                assertEquals(valid, gaps.getById(1)?.toDomain())
            }
        }
    }

    @Test
    fun gapAfterLatestStaysBesideItsAnchorAfterSaveEditAndDelete() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val vehicles = database.vehicleDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, vehicles)
                vehicles.insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                val seven = entry(id = 7, odometer = 10_000.0).copy(fullTank = false)
                fuel.insert(seven)
                val gap = RefuellingGap(id = 1, vehicleId = 5, leftFuelEntryId = seven.id)
                mutations.add(gap.toDomain())

                suspend fun checkRowAbove(expected: Long?) {
                    val entries = fuel.getEntriesForVehicleChronology(5).map { it.toDomain() }
                    val markers = gaps.getForVehicle(5).map { it.toDomain() }
                    assertEquals(listOf(gap.toDomain()), markers)
                    assertEquals(mapOf(expected to markers), historyGapsByRowAbove(entries, markers))
                }

                checkRowAbove(null)
                val eight = seven.copy(id = 0, odometerKm = 10_010.0).toDomain()
                val eightId = mutations.saveFuelEntry(eight)
                checkRowAbove(eightId)
                mutations.saveFuelEntry(eight.copy(id = eightId, fullTank = true))
                checkRowAbove(eightId)
                val nineId = mutations.saveFuelEntry(eight.copy(odometerKm = 10_100.0))
                checkRowAbove(eightId)
                mutations.deleteFuelEntry(eightId)
                checkRowAbove(nineId)
                mutations.deleteFuelEntry(nineId)
                checkRowAbove(null)
            }
        }
    }

    @Test
    fun historyRenumbersAfterInsertEditAndDelete() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                database.vehicleDao().insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                val repository = RoomFuelRepository(database.fuelEntryDao())
                val entries = repository.getFuelEntriesForVehicle(5)
                val first = entry(id = 1, odometer = 1_000.0)
                val last = entry(id = 2, odometer = 1_500.0)
                val middle = entry(id = 3, odometer = 1_200.0)

                database.fuelEntryDao().insert(first)
                database.fuelEntryDao().insert(last)
                assertEquals(listOf(2L to 2, 1L to 1), historyEntryNumbers(entries.first()).toList())

                database.fuelEntryDao().insert(middle)
                assertEquals(listOf(2L to 3, 3L to 2, 1L to 1), historyEntryNumbers(entries.first()).toList())

                database.fuelEntryDao().updateEntry(middle.copy(odometerKm = 1_700.0))
                assertEquals(listOf(3L to 3, 2L to 2, 1L to 1), historyEntryNumbers(entries.first()).toList())

                repository.deleteEntry(first.id)
                assertEquals(listOf(3L to 2, 2L to 1), historyEntryNumbers(entries.first()).toList())
            }
        }
    }

    @Test
    fun invalidForeignKeyRollsBackEntireWriteTransaction() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                assertFails {
                    database.useWriterConnection { writer ->
                        writer.immediateTransaction {
                            database.vehicleDao().insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                            database.fuelEntryDao().insert(entry(id = 1).copy(vehicleId = 999))
                        }
                    }
                }
                assertEquals(0, database.vehicleDao().getVehicleCount())
                assertTrue(database.fuelEntryDao().getAllEntriesList().isEmpty())
            }
        }
    }

    @Test
    fun upgradesHistoricalV1AndV2LayoutsWithoutLosingRowsOrIds() = runBlocking {
        val layouts = listOf(
            Triple(1, "litres REAL NOT NULL, cost REAL NOT NULL", "10, 50"),
            Triple(1, "amountPaid REAL NOT NULL, fuelPrice REAL NOT NULL, litres REAL NOT NULL", "50, 5, 10"),
            Triple(2, "amountPaid REAL NOT NULL, fuelPrice REAL NOT NULL, litres REAL NOT NULL", "50, 5, 10"),
            Triple(2, "amountPaid REAL NOT NULL, fuelPrice REAL NOT NULL, fuelQuantity REAL NOT NULL", "50, 5, 10")
        )
        for ((version, columns, values) in layouts) {
            withTestDatabaseFile { file ->
                file.driver.open(file.path).use { connection ->
                    val defaults = if (version == 1) "" else ", lastAmountPaid REAL NOT NULL, lastFuelPrice REAL NOT NULL"
                    val defaultValues = if (version == 1) "" else ", 100, 5"
                    val foreignKey = if (version == 1) "" else ", FOREIGN KEY(vehicleId) REFERENCES vehicles(id) ON DELETE CASCADE"
                    connection.execSQL("CREATE TABLE vehicles (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, type TEXT NOT NULL$defaults)")
                    connection.execSQL("CREATE TABLE fuel_entries (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, vehicleId INTEGER NOT NULL, dateMillis INTEGER NOT NULL, odometerKm REAL NOT NULL, $columns, fullTank INTEGER NOT NULL$foreignKey)")
                    connection.execSQL("INSERT INTO vehicles VALUES (5, 'Bike', 'BIKE'$defaultValues)")
                    connection.execSQL("INSERT INTO vehicles VALUES (10, 'Deleted', 'CAR'$defaultValues)")
                    connection.execSQL("DELETE FROM vehicles WHERE id = 10")
                    connection.execSQL("INSERT INTO fuel_entries VALUES (1, 5, 1700000000000, 1000, $values, 1)")
                    if (version == 2) connection.execSQL("CREATE INDEX index_fuel_entries_vehicleId ON fuel_entries(vehicleId)")
                    connection.execSQL("PRAGMA user_version = $version")
                }
                file.open().useDatabase { database ->
                    val vehicle = database.vehicleDao().getVehicleById(5)
                    assertEquals(if (version == 1) 0.0 else 100.0, vehicle?.lastAmountPaid)
                    assertEquals("", vehicle?.registrationNumber)
                    assertEquals(FuelType.PETROL, vehicle?.fuelType)
                    assertEquals(VehicleType.BIKE, vehicle?.type)
                    assertEquals(entry(id = 1), database.fuelEntryDao().getEntryById(1))
                    assertEquals(11L, database.vehicleDao().insert(Vehicle(name = "New", type = VehicleType.CAR)))
                    database.vehicleDao().deleteVehicle(5)
                    assertTrue(database.fuelEntryDao().getAllEntriesList().isEmpty())
                }
            }
        }
    }

    @Test
    fun failedUpgradeRestoresLegacySchemaRowsAndSequences() = runBlocking {
        withTestDatabaseFile { file ->
            val legacyState = file.driver.open(file.path).use { connection ->
                connection.execSQL(
                    """
                    CREATE TABLE vehicles (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL,
                        type TEXT NOT NULL, lastAmountPaid REAL NOT NULL, lastFuelPrice REAL NOT NULL
                    )
                    """.trimIndent()
                )
                connection.execSQL(
                    """
                    CREATE TABLE fuel_entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, vehicleId INTEGER NOT NULL,
                        dateMillis INTEGER NOT NULL, odometerKm REAL NOT NULL, amountPaid REAL NOT NULL,
                        fuelPrice REAL NOT NULL, litres REAL NOT NULL, fullTank INTEGER NOT NULL,
                        FOREIGN KEY(vehicleId) REFERENCES vehicles(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                connection.execSQL("CREATE INDEX index_fuel_entries_vehicleId ON fuel_entries(vehicleId)")
                connection.execSQL("INSERT INTO vehicles VALUES (5, 'Bike', 'BIKE', 50, 5)")
                connection.execSQL("INSERT INTO fuel_entries VALUES (1, 5, 1700000000000, 1000, 50, 5, 10, 1)")
                connection.execSQL("UPDATE sqlite_sequence SET seq = 20 WHERE name = 'vehicles'")
                connection.execSQL("UPDATE sqlite_sequence SET seq = 30 WHERE name = 'fuel_entries'")
                // Block the 3-to-4 step after the 2-to-3 step has rebuilt the legacy tables.
                connection.execSQL("CREATE TABLE app_settings (marker TEXT NOT NULL)")
                connection.execSQL("PRAGMA user_version = 2")
                connection.readMigrationState()
            }

            val database = file.open()
            val error = try {
                assertFails { database.vehicleDao().getVehicleCount() }
            } finally {
                // Android's Room pool retries its lazy open when closed after a failed upgrade.
                runCatching { database.close() }.onFailure {
                    if (!it.isSettingsTableConflict()) throw it
                }
            }
            assertTrue(
                error.isSettingsTableConflict(),
                "Expected the 3-to-4 migration to fail on app_settings, but got $error"
            )

            file.driver.open(file.path).use { connection ->
                assertEquals(legacyState, connection.readMigrationState())
                connection.execSQL("DROP TABLE app_settings")
            }

            file.open().useDatabase { database ->
                assertEquals(entry(id = 1), database.fuelEntryDao().getEntryById(1))
                assertEquals(21L, database.vehicleDao().insert(Vehicle(name = "New", type = VehicleType.CAR)))
            }
        }
    }

    @Test
    fun upgradesAndroidV3DatabaseWithItsOriginalIdentityHash() = runBlocking {
        withTestDatabaseFile { file ->
            file.driver.open(file.path).use { connection ->
                connection.createV3AndV4FuelTables()
                connection.execSQL("INSERT INTO room_master_table VALUES (42, 'b9a77938a86103dd837e4af1f67a2c72')")
                connection.execSQL("PRAGMA user_version = 3")
            }

            file.open().useDatabase { database ->
                val vehicle = database.vehicleDao().getVehicleById(5)
                assertEquals("CAR-123", vehicle?.registrationNumber)
                assertEquals(FuelType.DIESEL, vehicle?.fuelType)
                assertEquals(entry(id = 1), database.fuelEntryDao().getEntryById(1))
                assertNull(database.settingsDao().read())
                assertTrue(database.refuellingGapDao().getAll().isEmpty())
            }
        }
    }

    @Test
    fun upgradesV4WithoutChangingExistingDataOrInferringGaps() = runBlocking {
        withTestDatabaseFile { file ->
            file.driver.open(file.path).use { connection ->
                connection.createV3AndV4FuelTables()
                // Match the checked-in Room schema for version 4.
                connection.execSQL(
                    """
                    CREATE TABLE app_settings (
                        id INTEGER NOT NULL PRIMARY KEY, theme_mode TEXT NOT NULL,
                        distance_unit TEXT NOT NULL, fuel_unit TEXT NOT NULL, currency TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                connection.execSQL("INSERT INTO room_master_table VALUES (42, '4669addb857c7d0ae02b8da9972abe81')")
                connection.execSQL("INSERT INTO app_settings VALUES (1, 'DARK', 'KM', 'LITRES', 'INR')")
                connection.execSQL("PRAGMA user_version = 4")
            }

            file.open().useDatabase { database ->
                val vehicle = Vehicle(
                    id = 5, name = "Car", registrationNumber = "CAR-123", fuelType = FuelType.DIESEL,
                    type = VehicleType.CAR, lastAmountPaid = 50.0, lastFuelPrice = 5.0
                )
                assertEquals(vehicle, database.vehicleDao().getVehicleById(5))
                assertEquals(entry(id = 1), database.fuelEntryDao().getEntryById(1))
                assertEquals(
                    StoredSettings(themeMode = "DARK", distanceUnit = "KM", fuelUnit = "LITRES", currency = "INR"),
                    database.settingsDao().read()
                )
                assertTrue(database.refuellingGapDao().getAll().isEmpty())

                val gapId = database.refuellingGapDao().insert(RefuellingGap(vehicleId = 5, rightFuelEntryId = 1))
                assertEquals(1L, database.refuellingGapDao().getById(gapId)?.rightFuelEntryId)
                database.vehicleDao().deleteVehicle(5)
                assertNull(database.refuellingGapDao().getById(gapId))
            }
        }
    }

    @Test
    fun combinedSaveRollsBackIfItTriesToReuseAnotherVehiclesGap() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val vehicles = database.vehicleDao()
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, vehicles)
                vehicles.insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                vehicles.insert(Vehicle(id = 6, name = "Bike", type = VehicleType.BIKE))
                val carEntry = entry(id = 1)
                fuel.insert(carEntry)
                fuel.insert(entry(id = 2).copy(vehicleId = 6))
                val bikeGap = RefuellingGap(id = 3, vehicleId = 6, rightFuelEntryId = 2, associatedFuelEntryId = 2)
                gaps.insert(bikeGap)

                assertFailsWith<IllegalArgumentException> {
                    mutations.saveFuelEntry(
                        carEntry.copy(odometerKm = 1_200.0).toDomain(),
                        bikeGap.toDomain().copy(vehicleId = 5)
                    )
                }

                assertEquals(carEntry, fuel.getEntryById(carEntry.id))
                assertEquals(listOf(bikeGap), gaps.getAll())
            }
        }
    }

    @Test
    fun fuelDeletionRequiresARefreshWhenAnAdditionalGapIsAddedAfterPreview() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val vehicles = database.vehicleDao()
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, vehicles)
                vehicles.insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                val entry = entry(id = 1)
                fuel.insert(entry)
                val originalGap = RefuellingGap(id = 3, vehicleId = 5, rightFuelEntryId = 1)
                gaps.insert(originalGap)
                val preview = assertIs<FuelEntryDeletionResult.NeedsGapDecision>(mutations.deleteFuelEntry(entry.id))

                val extraGap = RefuellingGap(id = 4, vehicleId = 5, leftFuelEntryId = 1)
                gaps.insert(extraGap)
                val refreshed = assertIs<FuelEntryDeletionResult.NeedsGapDecision>(
                    mutations.deleteFuelEntry(entry.id, FuelEntryGapDeletionChoice.DELETE_GAPS, preview.affectedGaps)
                )
                assertEquals(listOf(originalGap.toDomain(), extraGap.toDomain()), refreshed.affectedGaps)
                assertEquals(entry, fuel.getEntryById(entry.id))
                assertEquals(listOf(originalGap, extraGap), gaps.getAll())

                assertEquals(
                    FuelEntryDeletionResult.Deleted,
                    mutations.deleteFuelEntry(entry.id, FuelEntryGapDeletionChoice.DELETE_GAPS, refreshed.affectedGaps)
                )
                assertNull(fuel.getEntryById(entry.id))
                assertTrue(gaps.getAll().isEmpty())
            }
        }
    }

    @Test
    fun keepingGapsDetachesOnlyTheDeletedEntry() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val vehicles = database.vehicleDao()
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, vehicles)
                vehicles.insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                fuel.insert(entry(id = 1, odometer = 1_000.0))
                fuel.insert(entry(id = 2, odometer = 1_200.0))
                fuel.insert(entry(id = 3, odometer = 1_400.0))
                val attachedToDeleted = RefuellingGap(
                    id = 1, vehicleId = 5, leftFuelEntryId = 1, rightFuelEntryId = 2, associatedFuelEntryId = 2
                )
                val attachedToRetained = attachedToDeleted.copy(
                    id = 2, leftFuelEntryId = 2, rightFuelEntryId = 3, associatedFuelEntryId = 3
                )
                gaps.insert(attachedToDeleted)
                gaps.insert(attachedToRetained)
                val preview = assertIs<FuelEntryDeletionResult.NeedsGapDecision>(mutations.deleteFuelEntry(2))

                assertEquals(
                    FuelEntryDeletionResult.Deleted,
                    mutations.deleteFuelEntry(2, FuelEntryGapDeletionChoice.KEEP_GAPS, preview.affectedGaps)
                )
                assertNull(fuel.getEntryById(2))
                assertEquals(attachedToDeleted.copy(rightFuelEntryId = 3, associatedFuelEntryId = null), gaps.getById(1))
                assertEquals(attachedToRetained.copy(leftFuelEntryId = 1), gaps.getById(2))
            }
        }
    }

    @Test
    fun movingAnAnchorRequiresExplicitPlacementAndKeepsTheOriginalGapUntilConfirmed() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val vehicles = database.vehicleDao()
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, vehicles)
                vehicles.insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                fuel.insert(entry(id = 1, odometer = 1_000.0))
                val anchor = entry(id = 2, odometer = 1_200.0)
                fuel.insert(anchor)
                fuel.insert(entry(id = 3, odometer = 1_400.0))
                val gap = RefuellingGap(
                    id = 1, vehicleId = 5, leftFuelEntryId = 1, rightFuelEntryId = 2, associatedFuelEntryId = 2
                )
                gaps.insert(gap)

                val moved = anchor.copy(odometerKm = 1_600.0).toDomain()
                val review = assertFailsWith<GapPlacementRequired> { mutations.saveFuelEntry(moved) }.review
                assertEquals(anchor, fuel.getEntryById(2))
                assertEquals(gap, gaps.getById(1))
                assertEquals(listOf(1L, 3L, 2L), review.entries.map { it.id })

                val invalid = GapPlacementSelection(review, mapOf(1L to GapPlacement(1, 2)))
                assertFailsWith<GapPlacementRequired> { mutations.saveFuelEntry(moved, selection = invalid) }
                val selection = GapPlacementSelection(review, mapOf(1L to GapPlacement(1, 3)))
                assertEquals(2L, mutations.saveFuelEntry(moved, selection = selection))
                assertEquals(moved, fuel.getEntryById(2)?.toDomain())
                assertEquals(gap.copy(rightFuelEntryId = 3, associatedFuelEntryId = null), gaps.getById(1))
            }
        }
    }

    @Test
    fun insertingAFullTankBetweenGapAnchorsKeepsMileageExcluded() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, database.vehicleDao())
                val originalGap = seedGapBetweenFullTanks(database)

                val inserted = entry(id = 0, odometer = 10_200.0)
                val insertedId = mutations.saveFuelEntry(inserted.toDomain(), allowRetrospectiveInsert = true)

                val savedGaps = gaps.getForVehicle(originalGap.vehicleId)
                val history = fuel.getEntriesForVehicleChronology(originalGap.vehicleId)
                assertEquals(listOf(1L, 2L, insertedId, 3L, 4L), history.map { it.id })
                assertEquals(inserted.copy(id = insertedId), history[2])
                assertEquals(listOf(originalGap), savedGaps)
                val verified = MileageCalculator.getVerifiedMileageRecords(
                    history.map { it.toDomain() }, savedGaps.map { it.toDomain() }
                )
                assertEquals(listOf(1L to 2L, 3L to 4L), verified.map { it.startEntryId to it.endEntryId })
            }
        }
    }

    @Test
    fun editingANonAnchorFullTankIntoAGapKeepsMileageExcluded() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, database.vehicleDao())
                val originalGap = seedGapBetweenFullTanks(database)
                val outside = entry(id = 5, odometer = 10_800.0)
                fuel.insert(outside)

                val moved = outside.copy(odometerKm = 10_200.0)
                assertEquals(outside.id, mutations.saveFuelEntry(moved.toDomain()))

                val savedGaps = gaps.getForVehicle(originalGap.vehicleId)
                val history = fuel.getEntriesForVehicleChronology(originalGap.vehicleId)
                assertEquals(listOf(1L, 2L, moved.id, 3L, 4L), history.map { it.id })
                assertEquals(moved, history[2])
                assertEquals(listOf(originalGap), savedGaps)
                val verified = MileageCalculator.getVerifiedMileageRecords(
                    history.map { it.toDomain() }, savedGaps.map { it.toDomain() }
                )
                assertEquals(listOf(1L to 2L, 3L to 4L), verified.map { it.startEntryId to it.endEntryId })
            }
        }
    }

    @Test
    fun keepingAGapAfterDeletingANonAdjacentAnchorRequiresPlacement() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val vehicles = database.vehicleDao()
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, vehicles)
                vehicles.insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                fuel.insert(entry(id = 1, odometer = 1_000.0))
                val anchor = entry(id = 3, odometer = 1_400.0)
                fuel.insert(anchor)
                val gap = RefuellingGap(id = 1, vehicleId = 5, leftFuelEntryId = 1, rightFuelEntryId = 3)
                gaps.insert(gap)
                fuel.insert(entry(id = 2, odometer = 1_200.0))
                fuel.insert(entry(id = 4, odometer = 1_600.0))

                val preview = assertIs<FuelEntryDeletionResult.NeedsGapDecision>(mutations.deleteFuelEntry(3))
                val keep = FuelEntryGapDeletionChoice.KEEP_GAPS
                val review = assertIs<FuelEntryDeletionResult.NeedsGapPlacement>(
                    mutations.deleteFuelEntry(3, keep, preview.affectedGaps)
                ).review
                assertEquals(anchor, fuel.getEntryById(3))
                assertEquals(gap, gaps.getById(1))

                val stale = GapPlacementSelection(review, mapOf(1L to GapPlacement(2, 4)))
                fuel.insert(entry(id = 5, odometer = 1_500.0))
                val refreshed = assertIs<FuelEntryDeletionResult.NeedsGapPlacement>(
                    mutations.deleteFuelEntry(3, keep, preview.affectedGaps, stale)
                ).review
                assertEquals(anchor, fuel.getEntryById(3))
                val selection = GapPlacementSelection(refreshed, mapOf(1L to GapPlacement(2, 5)))
                assertEquals(FuelEntryDeletionResult.Deleted, mutations.deleteFuelEntry(3, keep, preview.affectedGaps, selection))
                assertNull(fuel.getEntryById(3))
                assertEquals(gap.copy(leftFuelEntryId = 2, rightFuelEntryId = 5), gaps.getById(1))
            }
        }
    }

    @Test
    fun gapWritesCheckCurrentAnchorsAndPreserveExistingDetails() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, database.vehicleDao())
                val original = seedGapBetweenFullTanks(database)
                val attached = original.copy(
                    dateMillis = entry(3).dateMillis,
                    startOdometerKm = 10_100.5,
                    endOdometerKm = 10_350.25
                )
                mutations.update(attached.toDomain())
                val draft = attached.toDomain().copy(id = 0, associatedFuelEntryId = null)
                assertFailsWith<IllegalArgumentException> { mutations.add(draft.copy(dateMillis = 0L)) }
                assertFailsWith<IllegalArgumentException> { mutations.add(draft.copy(endOdometerKm = 10_401.0)) }
                assertFailsWith<IllegalArgumentException> {
                    mutations.update(draft.copy(id = original.id, leftFuelEntryId = 1, rightFuelEntryId = 2))
                }
                assertEquals(listOf(attached), gaps.getForVehicle(5))

                val edited = requireNotNull(fuel.getEntryById(3)).toDomain().copy(amountPaid = 75.0)
                mutations.saveFuelEntry(edited, original.toDomain().copy(notes = "New note"))
                assertEquals(attached.copy(notes = "New note"), gaps.getById(original.id))

                // Legacy data can be corrected one field at a time without erasing other values.
                val legacy = attached.copy(dateMillis = 0L, startOdometerKm = 9_000.0)
                gaps.update(legacy)
                mutations.update(legacy.toDomain().copy(notes = "Keep details"))
                assertEquals(legacy.copy(notes = "Keep details"), gaps.getById(original.id))
                mutations.update(legacy.toDomain().copy(dateMillis = attached.dateMillis))
                assertEquals(legacy.copy(dateMillis = attached.dateMillis), gaps.getById(original.id))
            }
        }
    }

    @Test
    fun incompatibleFirstPlacementDoesNotCommitFuelOrMoveGap() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val vehicles = database.vehicleDao()
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, vehicles)
                vehicles.insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                val gap = RefuellingGap(id = 1, vehicleId = 5, endOdometerKm = 900.0)
                mutations.add(gap.toDomain())
                val first = entry(0, odometer = 1_000.0).toDomain()
                val review = assertFailsWith<GapPlacementRequired> { mutations.saveFuelEntry(first) }.review
                val after = GapPlacementSelection(review, mapOf(1L to GapPlacement(0, null)))
                assertFailsWith<GapPlacementRequired> { mutations.saveFuelEntry(first, selection = after) }
                assertTrue(fuel.getAllEntriesList().isEmpty())
                assertEquals(gap, gaps.getById(1))
                val before = GapPlacementSelection(review, mapOf(1L to GapPlacement(null, 0)))
                val savedId = mutations.saveFuelEntry(first, selection = before)
                assertEquals(gap.copy(rightFuelEntryId = savedId), gaps.getById(1))
            }
        }
    }

    @Test
    fun addingTheFirstFuelEntryRequiresPlacementOfAnExistingGap() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val vehicles = database.vehicleDao()
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, vehicles)
                vehicles.insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                val gap = RefuellingGap(id = 1, vehicleId = 5)
                gaps.insert(gap)
                val first = entry(id = 0).toDomain()

                val review = assertFailsWith<GapPlacementRequired> { mutations.saveFuelEntry(first) }.review
                assertTrue(fuel.getAllEntriesList().isEmpty())
                val selection = GapPlacementSelection(review, mapOf(1L to GapPlacement(0, null)))
                val entryId = mutations.saveFuelEntry(first, selection = selection)
                assertEquals(gap.copy(leftFuelEntryId = entryId), gaps.getById(1))
            }
        }
    }

    @Test
    fun concurrentDuplicateSavesWriteOnlyOneFuelEntryAndAttachedGap() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val vehicles = database.vehicleDao()
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, vehicles)
                vehicles.insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                val draft = entry(id = 0).toDomain()
                val gap = RefuellingGap(vehicleId = 5).toDomain()

                val results = List(2) {
                    async {
                        try {
                            ValidationType.VALID to mutations.saveFuelEntry(draft, gap)
                        } catch (required: FuelChronologyReviewRequired) {
                            assertEquals(1, required.result.conflictEntryNumber)
                            required.result.type to required.result.conflictEntryId
                        }
                    }
                }.awaitAll().toMap()

                val saved = fuel.getAllEntriesList().single()
                assertEquals(mapOf(ValidationType.VALID to saved.id, ValidationType.HARD_BLOCK to saved.id), results)
                assertEquals(draft.copy(id = saved.id), saved.toDomain())
                val savedGap = gaps.getAll().single()
                assertEquals(saved.id, savedGap.rightFuelEntryId)
                assertEquals(saved.id, savedGap.associatedFuelEntryId)
                assertNull(savedGap.leftFuelEntryId)
            }
        }
    }

    @Test
    fun retrospectiveConfirmationCannotOverrideAnImpossibleDate() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val vehicles = database.vehicleDao()
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, vehicles)
                vehicles.insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                val latest = entry(id = 1, odometer = 1_200.0)
                fuel.insert(latest)
                val draft = entry(id = 0).toDomain()
                val gap = RefuellingGap(vehicleId = 5).toDomain()

                val warning = assertFailsWith<FuelChronologyReviewRequired> {
                    mutations.saveFuelEntry(draft, gap)
                }
                assertEquals(ValidationType.SOFT_WARNING, warning.result.type)
                val block = assertFailsWith<FuelChronologyReviewRequired> {
                    mutations.saveFuelEntry(
                        draft.copy(dateMillis = latest.dateMillis + 1),
                        gap,
                        allowRetrospectiveInsert = true
                    )
                }
                assertEquals(ValidationType.HARD_BLOCK, block.result.type)
                assertEquals(listOf(latest), fuel.getAllEntriesList())
                assertTrue(gaps.getAll().isEmpty())

                val savedId = mutations.saveFuelEntry(draft, gap, allowRetrospectiveInsert = true)
                assertEquals(draft.copy(id = savedId), fuel.getEntryById(savedId)?.toDomain())
                assertEquals(savedId, gaps.getAll().single().associatedFuelEntryId)
            }
        }
    }

    @Test
    fun concurrentAnchorDeletionsRequireASecondConfirmationAfterTheGapMoves() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val vehicles = database.vehicleDao()
                val fuel = database.fuelEntryDao()
                val gaps = database.refuellingGapDao()
                val mutations = RefuellingGapMutationService(database, gaps, fuel, vehicles)
                vehicles.insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
                fuel.insert(entry(id = 1, odometer = 1_000.0))
                fuel.insert(entry(id = 2, odometer = 1_200.0))
                fuel.insert(entry(id = 3, odometer = 1_400.0))
                val gap = RefuellingGap(
                    id = 1, vehicleId = 5, leftFuelEntryId = 1, rightFuelEntryId = 2, associatedFuelEntryId = 2
                )
                gaps.insert(gap)

                val anchorIds = listOf(1L, 2L)
                val previews = anchorIds.map { id ->
                    assertIs<FuelEntryDeletionResult.NeedsGapDecision>(mutations.deleteFuelEntry(id)).affectedGaps
                }
                val results = anchorIds.zip(previews).map { (id, confirmedGaps) ->
                    async { mutations.deleteFuelEntry(id, FuelEntryGapDeletionChoice.KEEP_GAPS, confirmedGaps) }
                }.awaitAll()

                val deletedIndex = results.indexOf(FuelEntryDeletionResult.Deleted)
                assertTrue(deletedIndex in anchorIds.indices)
                val remainingIndex = 1 - deletedIndex
                val refreshed = assertIs<FuelEntryDeletionResult.NeedsGapDecision>(results[remainingIndex])
                val expected = if (deletedIndex == 0) gap.copy(leftFuelEntryId = null)
                else gap.copy(rightFuelEntryId = 3, associatedFuelEntryId = null)
                assertEquals(listOf(expected.toDomain()), refreshed.affectedGaps)
                assertEquals(listOf(expected), gaps.getAll())
                assertEquals(listOf(anchorIds[remainingIndex], 3L), fuel.getEntriesForVehicleChronology(5).map { it.id })
            }
        }
    }

    // The two exported schemas use identical vehicle and fuel-entry table definitions.
    private fun SQLiteConnection.createV3AndV4FuelTables() {
        execSQL(
            """
            CREATE TABLE vehicles (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL,
                registrationNumber TEXT NOT NULL, fuelType TEXT NOT NULL, type TEXT NOT NULL,
                lastAmountPaid REAL NOT NULL, lastFuelPrice REAL NOT NULL
            )
            """.trimIndent()
        )
        execSQL(
            """
            CREATE TABLE fuel_entries (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, vehicleId INTEGER NOT NULL,
                dateMillis INTEGER NOT NULL, odometerKm REAL NOT NULL, amountPaid REAL NOT NULL,
                fuelPrice REAL NOT NULL, fuelQuantity REAL NOT NULL, fullTank INTEGER NOT NULL,
                FOREIGN KEY(vehicleId) REFERENCES vehicles(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        execSQL("CREATE INDEX index_fuel_entries_vehicleId ON fuel_entries(vehicleId)")
        execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
        execSQL("INSERT INTO vehicles VALUES (5, 'Car', 'CAR-123', 'DIESEL', 'CAR', 50, 5)")
        execSQL("INSERT INTO fuel_entries VALUES (1, 5, 1700000000000, 1000, 50, 5, 10, 1)")
    }

    private suspend fun seedGapBetweenFullTanks(database: FuelGarageDatabase): RefuellingGap {
        database.vehicleDao().insert(Vehicle(id = 5, name = "Car", type = VehicleType.CAR))
        database.fuelEntryDao().insertAll(
            listOf(
                entry(id = 1, odometer = 9_800.0),
                entry(id = 2, odometer = 10_000.0),
                entry(id = 3, odometer = 10_400.0),
                entry(id = 4, odometer = 10_600.0)
            )
        )
        val gap = RefuellingGap(
            id = 1, vehicleId = 5, leftFuelEntryId = 2, rightFuelEntryId = 3, associatedFuelEntryId = 3
        )
        database.refuellingGapDao().insert(gap)
        return gap
    }

    private fun entry(id: Long, odometer: Double = 1_000.0) = FuelEntry(
        id = id, vehicleId = 5, dateMillis = 1_700_000_000_000, odometerKm = odometer,
        amountPaid = 50.0, fuelPrice = 5.0, fuelQuantity = 10.0, fullTank = true
    )

    private fun SQLiteConnection.readMigrationState() = mapOf(
        "version" to readRows("PRAGMA user_version"),
        "schema" to readRows("SELECT type, name, sql FROM sqlite_master ORDER BY type, name"),
        "vehicles" to readRows("SELECT * FROM vehicles ORDER BY id"),
        "fuel entries" to readRows("SELECT * FROM fuel_entries ORDER BY id"),
        "foreign keys" to readRows("PRAGMA foreign_key_list(fuel_entries)"),
        "sequences" to readRows("SELECT name, seq FROM sqlite_sequence ORDER BY name")
    )

    private fun SQLiteConnection.readRows(sql: String): List<List<String>> =
        prepare(sql).use { statement ->
            buildList {
                while (statement.step()) {
                    add(List(statement.getColumnCount()) { statement.getText(it) })
                }
            }
        }

    private fun Throwable.isSettingsTableConflict(): Boolean =
        generateSequence(this) { it.cause }.any {
            val message = it.message.orEmpty()
            "app_settings" in message && "already exists" in message
        }
}

internal inline fun withTestDatabaseFile(block: (TestDatabase) -> Unit) {
    val file = TestDatabase()
    try {
        block(file)
    } finally {
        file.delete()
    }
}

internal inline fun FuelGarageDatabase.useDatabase(block: (FuelGarageDatabase) -> Unit) {
    try {
        block(this)
    } finally {
        close()
    }
}
