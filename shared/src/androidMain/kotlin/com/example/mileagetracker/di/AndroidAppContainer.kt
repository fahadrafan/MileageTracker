package com.example.mileagetracker.di

import android.content.Context
import com.example.mileagetracker.data.database.openFuelGarageDatabase
import com.example.mileagetracker.data.preferences.readLegacySettings

fun openAndroidAppContainer(context: Context): AppContainer {
    val applicationContext = context.applicationContext
    return AppContainer(openFuelGarageDatabase(applicationContext)) {
        readLegacySettings(applicationContext)
    }
}
