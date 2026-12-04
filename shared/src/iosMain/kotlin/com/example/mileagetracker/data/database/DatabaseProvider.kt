package com.example.mileagetracker.data.database

import androidx.room.Room
import androidx.sqlite.driver.NativeSQLiteDriver
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask

internal fun openFuelGarageDatabase(): FuelGarageDatabase =
    openFuelGarageDatabase("${applicationSupportPath()}/$DATABASE_NAME")

internal fun openFuelGarageDatabase(path: String): FuelGarageDatabase =
    buildFuelGarageDatabase(Room.databaseBuilder<FuelGarageDatabase>(name = path), NativeSQLiteDriver())

@OptIn(ExperimentalForeignApi::class)
internal fun applicationSupportPath(): String = requireNotNull(
    NSFileManager.defaultManager.URLForDirectory(
        directory = NSApplicationSupportDirectory,
        inDomain = NSUserDomainMask,
        appropriateForURL = null,
        create = true,
        error = null
    )?.path
) { "Unable to open the Application Support directory." }
