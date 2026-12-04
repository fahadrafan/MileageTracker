package com.example.mileagetracker.data.database

import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteDriver

internal const val DATABASE_NAME = "fuel_garage.db"

internal fun buildFuelGarageDatabase(
    builder: RoomDatabase.Builder<FuelGarageDatabase>,
    driver: SQLiteDriver
): FuelGarageDatabase = builder
    .setDriver(driver)
    .addMigrations(*databaseMigrations)
    .build()
