package com.example.mileagetracker.data.preferences

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "app_settings")
internal data class StoredSettings(
    @PrimaryKey val id: Int = 1,
    @ColumnInfo(name = "theme_mode") val themeMode: String,
    @ColumnInfo(name = "distance_unit") val distanceUnit: String,
    @ColumnInfo(name = "fuel_unit") val fuelUnit: String,
    @ColumnInfo(name = "mileage_unit") val mileageUnit: String = "AUTOMATIC",
    val currency: String,
    @ColumnInfo(name = "upi_app_launch_enabled") val upiAppLaunchEnabled: Boolean = false
)

@Dao
internal interface SettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun observe(): Flow<StoredSettings?>

    @Query("SELECT * FROM app_settings WHERE id = 1")
    suspend fun read(): StoredSettings?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun initialize(settings: StoredSettings): Long

    @Upsert
    suspend fun restore(settings: StoredSettings)

    @Query("UPDATE app_settings SET theme_mode = :value WHERE id = 1")
    suspend fun setThemeMode(value: String)

    @Query("UPDATE app_settings SET distance_unit = :value WHERE id = 1")
    suspend fun setDistanceUnit(value: String)

    @Query("UPDATE app_settings SET fuel_unit = :value WHERE id = 1")
    suspend fun setFuelUnit(value: String)

    @Query("UPDATE app_settings SET mileage_unit = :value WHERE id = 1")
    suspend fun setMileageUnit(value: String)

    @Query("UPDATE app_settings SET currency = :value WHERE id = 1")
    suspend fun setCurrency(value: String)

    @Query("UPDATE app_settings SET distance_unit = :distance, fuel_unit = :fuel, mileage_unit = :mileage WHERE id = 1")
    suspend fun setMeasurementUnits(distance: String, fuel: String, mileage: String)

    @Query("UPDATE app_settings SET upi_app_launch_enabled = :enabled WHERE id = 1")
    suspend fun setUpiAppLaunchEnabled(enabled: Boolean)
}
