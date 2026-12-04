package com.example.mileagetracker.data.database

import androidx.room.Room
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

internal class TestDatabase constructor() {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = kotlin.io.path.createTempDirectory(context.cacheDir.toPath()).toFile()
    val path = File(directory, DATABASE_NAME).absolutePath
    val driver: SQLiteDriver = AndroidSQLiteDriver()

    fun open(): FuelGarageDatabase =
        buildFuelGarageDatabase(Room.databaseBuilder<FuelGarageDatabase>(context, path), driver)

    fun delete() {
        directory.deleteRecursively()
    }
}
