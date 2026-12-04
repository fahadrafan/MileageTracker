package com.example.mileagetracker.data.database

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import androidx.sqlite.execSQL
import com.example.mileagetracker.data.entity.FuelEntry
import com.example.mileagetracker.data.entity.Vehicle
import com.example.mileagetracker.domain.model.FuelType
import com.example.mileagetracker.domain.model.VehicleType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FuelGarageDatabaseTest {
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
    fun upgradesAndroidV3DatabaseWithItsOriginalIdentityHash() = runBlocking {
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
                connection.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
                connection.execSQL("INSERT INTO room_master_table VALUES (42, 'b9a77938a86103dd837e4af1f67a2c72')")
                connection.execSQL("INSERT INTO vehicles VALUES (5, 'Car', 'CAR-123', 'DIESEL', 'CAR', 50, 5)")
                connection.execSQL("INSERT INTO fuel_entries VALUES (1, 5, 1700000000000, 1000, 50, 5, 10, 1)")
                connection.execSQL("PRAGMA user_version = 3")
            }

            file.open().useDatabase { database ->
                val vehicle = database.vehicleDao().getVehicleById(5)
                assertEquals("CAR-123", vehicle?.registrationNumber)
                assertEquals(FuelType.DIESEL, vehicle?.fuelType)
                assertEquals(entry(id = 1), database.fuelEntryDao().getEntryById(1))
                assertNull(database.settingsDao().read())
            }
        }
    }

    private fun entry(id: Long, odometer: Double = 1_000.0) = FuelEntry(
        id = id, vehicleId = 5, dateMillis = 1_700_000_000_000, odometerKm = odometer,
        amountPaid = 50.0, fuelPrice = 5.0, fuelQuantity = 10.0, fullTank = true
    )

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
