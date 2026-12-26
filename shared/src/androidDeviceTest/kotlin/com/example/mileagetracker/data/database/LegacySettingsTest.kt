package com.example.mileagetracker.data.database

import android.content.Context
import android.content.ContextWrapper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mileagetracker.data.preferences.AppSettings
import com.example.mileagetracker.data.preferences.PreferenceKeys
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.ThemeMode
import com.example.mileagetracker.data.preferences.readLegacySettings
import com.example.mileagetracker.di.AppContainer
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class LegacySettingsTest {
    @Test
    fun importsExistingDataStoreFileOnce() = runBlocking {
        withTestDatabaseFile { file ->
            val base = InstrumentationRegistry.getInstrumentation().targetContext
            val directory = File(file.path).parentFile!!
            val context = object : ContextWrapper(base) {
                override fun getApplicationContext(): Context = this
                override fun getFilesDir(): File = directory
            }
            val job = Job()
            try {
                val legacyStore = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
                    File(directory, "datastore/user_preferences.preferences_pb")
                }
                legacyStore.edit {
                    it[PreferenceKeys.THEME_MODE] = "LIGHT"
                    it[PreferenceKeys.DISTANCE_UNIT] = "MILES"
                    it[PreferenceKeys.FUEL_UNIT] = "GALLONS"
                    it[PreferenceKeys.CURRENCY] = "EUR"
                }
            } finally {
                job.cancelAndJoin()
            }

            file.open().useDatabase { database ->
                val repository = AppContainer(database) { readLegacySettings(context) }.preferencesRepository
                assertEquals(
                    AppSettings(ThemeMode.LIGHT, DistanceUnit.MILES, FuelUnit.US_GALLONS, Currency.EUR),
                    repository.getSettingsSnapshot()
                )
                repository.setCurrency(Currency.USD)
            }
            file.open().useDatabase { database ->
                val repository = AppContainer(database) { readLegacySettings(context) }.preferencesRepository
                assertEquals(
                    AppSettings(ThemeMode.LIGHT, DistanceUnit.MILES, FuelUnit.US_GALLONS, Currency.USD),
                    repository.getSettingsSnapshot()
                )
            }
        }
    }
}
