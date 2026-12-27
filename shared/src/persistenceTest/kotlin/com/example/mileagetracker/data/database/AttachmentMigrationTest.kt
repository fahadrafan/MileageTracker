package com.example.mileagetracker.data.database

import androidx.sqlite.execSQL
import com.example.mileagetracker.data.entity.FuelEntryAttachment
import com.example.mileagetracker.data.entity.PendingFileDeletion
import com.example.mileagetracker.data.preferences.model.Currency
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class AttachmentMigrationTest {
    @Test
    fun upgradesV7ToV8WithoutLosingDataAndCascadesOnDelete() = runBlocking {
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
                    CREATE TABLE upi_handoff_operations (
                        operationId TEXT NOT NULL PRIMARY KEY,
                        vehicleId INTEGER NOT NULL,
                        fuelEntryId INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        errorMessage TEXT,
                        FOREIGN KEY(vehicleId) REFERENCES vehicles(id) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(fuelEntryId) REFERENCES fuel_entries(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                connection.execSQL("CREATE INDEX index_upi_handoff_operations_vehicleId ON upi_handoff_operations(vehicleId)")
                connection.execSQL("CREATE INDEX index_upi_handoff_operations_fuelEntryId ON upi_handoff_operations(fuelEntryId)")
                connection.execSQL(
                    """
                    CREATE TABLE app_settings (
                        id INTEGER NOT NULL PRIMARY KEY,
                        theme_mode TEXT NOT NULL,
                        distance_unit TEXT NOT NULL,
                        fuel_unit TEXT NOT NULL,
                        currency TEXT NOT NULL,
                        mileage_unit TEXT NOT NULL,
                        upi_app_launch_enabled INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                connection.execSQL(
                    "INSERT INTO vehicles VALUES (5, 'City', 'MH01AB1234', 'PETROL', 'CAR', 1500.0, 100.0, 'INR')"
                )
                connection.execSQL(
                    "INSERT INTO fuel_entries VALUES (10, 5, 1700000000000, 1000.0, 1500.0, 100.0, 15.0, 1)"
                )
                connection.execSQL(
                    "INSERT INTO app_settings VALUES (1, 'SYSTEM', 'KM', 'LITRES', 'INR', 'AUTOMATIC', 1)"
                )
                connection.execSQL("PRAGMA user_version = 7")
            }

            file.open().useDatabase { database ->
                val vehicle = database.vehicleDao().getVehicleById(5)
                assertEquals(Currency.INR, vehicle?.currency)
                assertEquals(1, database.fuelEntryDao().getAllEntriesList().size)
                assertTrue(database.settingsDao().read()?.upiAppLaunchEnabled == true)
                assertTrue(database.fuelEntryAttachmentDao().getAll().isEmpty())
                assertTrue(database.pendingFileDeletionDao().getAll().isEmpty())

                val attachment = FuelEntryAttachment(
                    id = "11111111-1111-4111-8111-111111111111",
                    fuelEntryId = 10,
                    fileName = "11111111-1111-4111-8111-111111111111.jpg",
                    mediaType = "image/jpeg",
                    byteLength = 1234L,
                    sha256 = "0".repeat(64),
                    createdAtMillis = 1700000001000L,
                    sortOrder = 0
                )
                database.fuelEntryAttachmentDao().insertAll(listOf(attachment))
                assertEquals(listOf(attachment), database.fuelEntryAttachmentDao().getForEntry(10))

                val pending = PendingFileDeletion(
                    fileName = "orphan.jpg",
                    createdAtMillis = 1700000002000L
                )
                database.pendingFileDeletionDao().insertAll(listOf(pending))
                assertEquals(listOf(pending), database.pendingFileDeletionDao().getAll())
                database.pendingFileDeletionDao().delete("orphan.jpg")
                assertTrue(database.pendingFileDeletionDao().getAll().isEmpty())

                // Deleting the fuel entry cascades attachment metadata removal.
                database.fuelEntryDao().deleteEntry(10)
                assertTrue(database.fuelEntryAttachmentDao().getForEntry(10).isEmpty())
            }
        }
    }
}
