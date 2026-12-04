package com.example.mileagetracker.data.database

import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.NativeSQLiteDriver
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID

internal class TestDatabase constructor() {
    val path = "${NSTemporaryDirectory()}/${NSUUID().UUIDString}.db"
    val driver: SQLiteDriver = NativeSQLiteDriver()

    fun open(): FuelGarageDatabase = openFuelGarageDatabase(path)

    @OptIn(ExperimentalForeignApi::class)
    fun delete() {
        for (suffix in listOf("", "-wal", "-shm")) {
            NSFileManager.defaultManager.removeItemAtPath(path + suffix, error = null)
        }
    }
}
