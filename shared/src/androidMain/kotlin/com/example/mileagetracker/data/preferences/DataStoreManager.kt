package com.example.mileagetracker.data.preferences

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.legacyDataStore by preferencesDataStore(name = "user_preferences")

internal suspend fun readLegacySettings(context: Context): AppSettings {
    val preferences = context.legacyDataStore.data.first()
    return AppSettings.fromStoredValues(
        preferences[PreferenceKeys.THEME_MODE],
        preferences[PreferenceKeys.DISTANCE_UNIT],
        preferences[PreferenceKeys.FUEL_UNIT],
        null,
        preferences[PreferenceKeys.CURRENCY]
    )
}
