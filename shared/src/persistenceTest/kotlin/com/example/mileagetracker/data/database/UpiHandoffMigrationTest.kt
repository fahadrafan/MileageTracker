package com.example.mileagetracker.data.database

import androidx.sqlite.execSQL
import com.example.mileagetracker.data.entity.FuelEntry
import com.example.mileagetracker.data.entity.Vehicle
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.repository.FuelChronologyReviewRequired
import com.example.mileagetracker.data.repository.RefuellingGapMutationService
import com.example.mileagetracker.data.repository.VehicleCurrencyChangedException
import com.example.mileagetracker.data.repository.toDomain
import com.example.mileagetracker.domain.model.FuelType
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.domain.payment.UpiHandoffStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class UpiHandoffMigrationTest {
    @Test
    fun upgradesV6ToV7WithoutLosingDataAndCascadesOnDelete() = runBlocking {
        withTestDatabaseFile { file ->
            file.driver.open(file.path).use { connection ->
                connection.execSQL(
                    """
                    CREATE TABLE vehicles (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        registrationNumber TEXT NOT NULL,
                        fuelType TEXT NOT NULL,
                        type TEXT NOT NULL,
                        lastAmountPaid REAL NOT NULL,
                        lastFuelPrice REAL NOT NULL,
                        currency TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                connection.execSQL(
                    """
                    CREATE TABLE fuel_entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        vehicleId INTEGER NOT NULL,
                        dateMillis INTEGER NOT NULL,
                        odometerKm REAL NOT NULL,
                        amountPaid REAL NOT NULL,
                        fuelPrice REAL NOT NULL,
                        fuelQuantity REAL NOT NULL,
                        fullTank INTEGER NOT NULL,
                        FOREIGN KEY(vehicleId) REFERENCES vehicles(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                connection.execSQL("CREATE INDEX index_fuel_entries_vehicleId ON fuel_entries(vehicleId)")
                connection.execSQL(
                    """
                    CREATE TABLE refuelling_gaps (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        vehicleId INTEGER NOT NULL,
                        leftFuelEntryId INTEGER,
                        rightFuelEntryId INTEGER,
                        associatedFuelEntryId INTEGER,
                        dateMillis INTEGER,
                        startOdometerKm REAL,
                        endOdometerKm REAL,
                        reasonCode TEXT,
                        notes TEXT,
                        FOREIGN KEY(vehicleId) REFERENCES vehicles(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                connection.execSQL("CREATE INDEX index_refuelling_gaps_vehicleId ON refuelling_gaps(vehicleId)")
                connection.execSQL(
                    """
                    CREATE TABLE app_settings (
                        id INTEGER NOT NULL PRIMARY KEY,
                        theme_mode TEXT NOT NULL,
                        distance_unit TEXT NOT NULL,
                        fuel_unit TEXT NOT NULL,
                        currency TEXT NOT NULL,
                        mileage_unit TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                connection.execSQL(
                    "INSERT INTO vehicles VALUES (5, 'City', 'MH01AB1234', 'PETROL', 'CAR', 1500.0, 100.0, 'INR')"
                )
                connection.execSQL(
                    "INSERT INTO fuel_entries VALUES (1, 5, 1700000000000, 1000.0, 1500.0, 100.0, 15.0, 1)"
                )
                connection.execSQL(
                    "INSERT INTO app_settings VALUES (1, 'SYSTEM', 'KM', 'LITRES', 'INR', 'AUTOMATIC')"
                )
                connection.execSQL("PRAGMA user_version = 6")
            }

            file.open().useDatabase { database ->
                val vehicle = database.vehicleDao().getVehicleById(5)
                assertEquals(Currency.INR, vehicle?.currency)
                assertEquals(FuelType.PETROL, vehicle?.fuelType)
                assertEquals(1, database.fuelEntryDao().getAllEntriesList().size)
                assertFalse(database.settingsDao().read()?.upiAppLaunchEnabled ?: true)
                assertTrue(database.upiHandoffDao().getByStatus(UpiHandoffStatus.SAVED_PENDING_LAUNCH.name).isEmpty())

                val service = RefuellingGapMutationService(
                    database,
                    database.refuellingGapDao(),
                    database.fuelEntryDao(),
                    database.vehicleDao(),
                    database.upiHandoffDao()
                )
                val saved = service.saveFuelEntryForUpi(
                    operationId = "op-migrate-1",
                    entry = FuelEntry(
                        vehicleId = 5,
                        dateMillis = 1700100000000L,
                        odometerKm = 1300.0,
                        amountPaid = 1000.0,
                        fuelPrice = 100.0,
                        fuelQuantity = 10.0,
                        fullTank = true
                    ).toDomain(),
                    expectedCurrency = Currency.INR
                )
                assertFalse(saved.isDuplicate)
                assertNotNull(database.upiHandoffDao().getById("op-migrate-1"))

                database.fuelEntryDao().deleteEntry(saved.entryId)
                assertNull(database.upiHandoffDao().getById("op-migrate-1"))
            }
        }
    }

    @Test
    fun saveFuelEntryForUpiIsIdempotentAndAtomicOnFailures() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val vehicleId = database.vehicleDao().insert(
                    Vehicle(name = "Car", type = VehicleType.CAR, currency = Currency.INR)
                )
                val service = RefuellingGapMutationService(
                    database,
                    database.refuellingGapDao(),
                    database.fuelEntryDao(),
                    database.vehicleDao(),
                    database.upiHandoffDao()
                )
                val firstEntry = FuelEntry(
                    vehicleId = vehicleId,
                    dateMillis = 1700000000000L,
                    odometerKm = 1000.0,
                    amountPaid = 1000.0,
                    fuelPrice = 100.0,
                    fuelQuantity = 10.0,
                    fullTank = true
                ).toDomain()

                val first = service.saveFuelEntryForUpi(
                    operationId = "op-dup-1",
                    entry = firstEntry,
                    expectedCurrency = Currency.INR
                )
                val second = service.saveFuelEntryForUpi(
                    operationId = "op-dup-1",
                    entry = firstEntry.copy(odometerKm = 1100.0),
                    expectedCurrency = Currency.INR
                )
                assertFalse(first.isDuplicate)
                assertTrue(second.isDuplicate)
                assertEquals(first.entryId, second.entryId)
                assertEquals(1, database.fuelEntryDao().getEntriesForVehicleChronology(vehicleId).size)

                // Duplicate odometer fails chronology and leaves no handoff row.
                assertFailsWith<FuelChronologyReviewRequired> {
                    service.saveFuelEntryForUpi(
                        operationId = "op-bad-chrono",
                        entry = firstEntry,
                        expectedCurrency = Currency.INR
                    )
                }
                assertNull(database.upiHandoffDao().getById("op-bad-chrono"))

                // Currency mismatch leaves no entry or handoff row.
                assertFailsWith<VehicleCurrencyChangedException> {
                    service.saveFuelEntryForUpi(
                        operationId = "op-bad-currency",
                        entry = firstEntry.copy(odometerKm = 1500.0),
                        expectedCurrency = Currency.USD
                    )
                }
                assertNull(database.upiHandoffDao().getById("op-bad-currency"))
                assertEquals(1, database.fuelEntryDao().getEntriesForVehicleChronology(vehicleId).size)
            }
        }
    }
}
