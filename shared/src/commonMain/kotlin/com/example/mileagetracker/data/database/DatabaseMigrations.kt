package com.example.mileagetracker.data.database

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

internal val databaseMigrations = arrayOf<Migration>(
    LegacyMigration(1),
    LegacyMigration(2),
    object : Migration(3, 4) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                """
                CREATE TABLE app_settings (
                    id INTEGER NOT NULL PRIMARY KEY,
                    theme_mode TEXT NOT NULL,
                    distance_unit TEXT NOT NULL,
                    fuel_unit TEXT NOT NULL,
                    currency TEXT NOT NULL
                )
                """.trimIndent()
            )
        }
    },
    object : Migration(4, 5) {
        override fun migrate(connection: SQLiteConnection) {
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
            connection.execSQL(
                "CREATE INDEX index_refuelling_gaps_vehicleId ON refuelling_gaps(vehicleId)"
            )
        }
    },
    object : Migration(5, 6) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE vehicles ADD COLUMN currency TEXT NOT NULL DEFAULT 'INR'")
            connection.execSQL(
                "UPDATE vehicles SET currency = COALESCE((SELECT currency FROM app_settings WHERE id = 1), 'INR')"
            )
            connection.execSQL(
                "ALTER TABLE app_settings ADD COLUMN mileage_unit TEXT NOT NULL DEFAULT 'AUTOMATIC'"
            )
            connection.execSQL(
                "UPDATE app_settings SET fuel_unit = 'US_GALLONS' WHERE fuel_unit = 'GALLONS'"
            )
        }
    },
    object : Migration(6, 7) {
        override fun migrate(connection: SQLiteConnection) {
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
            connection.execSQL(
                "CREATE INDEX index_upi_handoff_operations_vehicleId ON upi_handoff_operations(vehicleId)"
            )
            connection.execSQL(
                "CREATE INDEX index_upi_handoff_operations_fuelEntryId ON upi_handoff_operations(fuelEntryId)"
            )
            connection.execSQL(
                "ALTER TABLE app_settings ADD COLUMN upi_app_launch_enabled INTEGER NOT NULL DEFAULT 0"
            )
        }
    },
    object : Migration(7, 8) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                """
                CREATE TABLE fuel_entry_attachments (
                    id TEXT NOT NULL PRIMARY KEY,
                    fuelEntryId INTEGER NOT NULL,
                    fileName TEXT NOT NULL,
                    mediaType TEXT NOT NULL,
                    byteLength INTEGER NOT NULL,
                    sha256 TEXT NOT NULL,
                    createdAtMillis INTEGER NOT NULL,
                    sortOrder INTEGER NOT NULL,
                    FOREIGN KEY(fuelEntryId) REFERENCES fuel_entries(id) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            connection.execSQL(
                "CREATE INDEX index_fuel_entry_attachments_fuelEntryId ON fuel_entry_attachments(fuelEntryId)"
            )
            connection.execSQL(
                "CREATE UNIQUE INDEX index_fuel_entry_attachments_fileName ON fuel_entry_attachments(fileName)"
            )
            connection.execSQL(
                """
                CREATE TABLE pending_file_deletions (
                    fileName TEXT NOT NULL PRIMARY KEY,
                    createdAtMillis INTEGER NOT NULL
                )
                """.trimIndent()
            )
        }
    }
)

private class LegacyMigration(version: Int) : Migration(version, 3) {
    override fun migrate(connection: SQLiteConnection) {
        val vehicleColumns = connection.columns("vehicles")
        val fuelColumns = connection.columns("fuel_entries")

        // Keep the old tables until both copies succeed. Renaming a parent table can
        // rewrite foreign keys on newer SQLite releases, so rebuild the child first.
        connection.execSQL("ALTER TABLE fuel_entries RENAME TO legacy_fuel_entries")
        connection.execSQL("ALTER TABLE vehicles RENAME TO legacy_vehicles")
        connection.execSQL(
            """
            CREATE TABLE vehicles (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                name TEXT NOT NULL,
                registrationNumber TEXT NOT NULL,
                fuelType TEXT NOT NULL,
                type TEXT NOT NULL,
                lastAmountPaid REAL NOT NULL,
                lastFuelPrice REAL NOT NULL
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

        val registration = if ("registrationNumber" in vehicleColumns) "registrationNumber" else "''"
        val fuelType = if ("fuelType" in vehicleColumns) "fuelType" else "'PETROL'"
        val lastAmount = if ("lastAmountPaid" in vehicleColumns) "lastAmountPaid" else "0.0"
        val lastPrice = if ("lastFuelPrice" in vehicleColumns) "lastFuelPrice" else "0.0"
        connection.execSQL(
            """
            INSERT INTO vehicles (id, name, registrationNumber, fuelType, type, lastAmountPaid, lastFuelPrice)
            SELECT id, name, $registration, $fuelType, type, $lastAmount, $lastPrice
            FROM legacy_vehicles
            """.trimIndent()
        )

        val quantity = if ("fuelQuantity" in fuelColumns) "fuelQuantity" else "litres"
        val amount = if ("amountPaid" in fuelColumns) "amountPaid" else "cost"
        val price = if ("fuelPrice" in fuelColumns) "fuelPrice"
            else "COALESCE(cost / NULLIF($quantity, 0), 0.0)"
        connection.execSQL(
            """
            INSERT INTO fuel_entries (id, vehicleId, dateMillis, odometerKm, amountPaid, fuelPrice, fuelQuantity, fullTank)
            SELECT id, vehicleId, dateMillis, odometerKm, $amount, $price, $quantity, fullTank
            FROM legacy_fuel_entries
            """.trimIndent()
        )
        connection.prepare("PRAGMA foreign_key_check(fuel_entries)").use {
            check(!it.step()) { "The legacy database contains fuel entries without a vehicle." }
        }
        connection.preserveSequence("vehicles")
        connection.preserveSequence("fuel_entries")
        connection.execSQL("DROP TABLE legacy_fuel_entries")
        connection.execSQL("DROP TABLE legacy_vehicles")
        connection.execSQL("CREATE INDEX index_fuel_entries_vehicleId ON fuel_entries(vehicleId)")
    }
}

private fun SQLiteConnection.columns(table: String): Set<String> =
    prepare("PRAGMA table_info($table)").use { statement ->
        buildSet {
            while (statement.step()) add(statement.getText(1))
        }
    }

private fun SQLiteConnection.preserveSequence(table: String) {
    execSQL(
        """
        INSERT INTO sqlite_sequence (name, seq)
        SELECT '$table', 0
        WHERE NOT EXISTS (SELECT 1 FROM sqlite_sequence WHERE name = '$table')
        """.trimIndent()
    )
    execSQL(
        """
        UPDATE sqlite_sequence
        SET seq = MAX(seq, COALESCE((SELECT seq FROM sqlite_sequence WHERE name = 'legacy_$table'), 0))
        WHERE name = '$table'
        """.trimIndent()
    )
}
