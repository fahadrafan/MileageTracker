package com.example.mileagetracker.data.database

import android.content.Context
import androidx.room.Room
import androidx.sqlite.driver.AndroidSQLiteDriver

internal fun openFuelGarageDatabase(context: Context): FuelGarageDatabase =
    buildFuelGarageDatabase(
        Room.databaseBuilder<FuelGarageDatabase>(context.applicationContext, DATABASE_NAME),
        AndroidSQLiteDriver()
    )
