package com.example.mileagetracker.data.preferences

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.example.mileagetracker.data.database.FuelGarageDatabase
import com.example.mileagetracker.data.dao.VehicleDao
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.MileageUnit
import com.example.mileagetracker.data.preferences.model.ThemeMode
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

class UserPreferencesRepository(
    private val database: FuelGarageDatabase,
    private val loadInitialSettings: suspend () -> AppSettings = { AppSettings() },
    private val vehicleDao: VehicleDao? = null
) {
    private val dao = database.settingsDao()
    internal val settings = dao.observe()
        .onStart { initialize() }
        .map { requireNotNull(it).toAppSettings() }

    val themeMode = settings.map { it.themeMode }.distinctUntilChanged()
    val distanceUnit = settings.map { it.distanceUnit }.distinctUntilChanged()
    val fuelUnit = settings.map { it.fuelUnit }.distinctUntilChanged()
    val mileageUnit = settings.map { it.mileageUnit }.distinctUntilChanged()
    val currency = settings.map { it.currency }.distinctUntilChanged()
    val upiAppLaunchEnabled = settings.map { it.upiAppLaunchEnabled }.distinctUntilChanged()

    suspend fun setThemeMode(mode: ThemeMode) {
        initialize()
        dao.setThemeMode(mode.name)
    }

    suspend fun setDistanceUnit(unit: DistanceUnit) {
        initialize()
        dao.setDistanceUnit(unit.name)
    }

    suspend fun setFuelUnit(unit: FuelUnit) {
        initialize()
        val normalized = if (unit == FuelUnit.GALLONS) FuelUnit.US_GALLONS else unit
        dao.setFuelUnit(normalized.name)
    }

    suspend fun setMileageUnit(unit: MileageUnit) {
        initialize()
        dao.setMileageUnit(unit.name)
    }

    suspend fun setMeasurementUnits(
        distanceUnit: DistanceUnit,
        fuelUnit: FuelUnit,
        mileageUnit: MileageUnit
    ) {
        initialize()
        val normalizedFuel = if (fuelUnit == FuelUnit.GALLONS) FuelUnit.US_GALLONS else fuelUnit
        dao.setMeasurementUnits(distanceUnit.name, normalizedFuel.name, mileageUnit.name)
    }

    suspend fun setCurrency(currency: Currency) {
        initialize()
        dao.setCurrency(currency.name)
    }

    suspend fun setUpiAppLaunchEnabled(enabled: Boolean) {
        initialize()
        dao.setUpiAppLaunchEnabled(enabled)
    }

    suspend fun getSettingsSnapshot(): AppSettings {
        initialize()
        return readInitializedSettings()
    }

    internal suspend fun initialize() {
        if (dao.read() == null) {
            // An import or a concurrent caller may have already stored newer settings.
            val initialSettings = loadInitialSettings()
            database.useWriterConnection<Unit> { writer ->
                writer.immediateTransaction {
                    val insertedRowId = dao.initialize(initialSettings.toStoredSettings())
                    if (insertedRowId != -1L) {
                        vehicleDao?.seedCurrencyForExistingVehicles(initialSettings.currency.name)
                    }
                }
            }
        }
    }

    internal suspend fun readInitializedSettings(): AppSettings =
        requireNotNull(dao.read()).toAppSettings()

    internal suspend fun restoreSettings(settings: AppSettings) {
        dao.restore(settings.toStoredSettings())
    }
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val fuelUnit: FuelUnit = FuelUnit.LITRES,
    val currency: Currency = Currency.INR,
    val mileageUnit: MileageUnit = MileageUnit.AUTOMATIC,
    val upiAppLaunchEnabled: Boolean = false
) {
    companion object {
        fun fromStoredValues(
            themeMode: String?,
            distanceUnit: String?,
            fuelUnit: String?,
            mileageUnit: String?,
            currency: String?,
            upiAppLaunchEnabled: Boolean = false
        ): AppSettings {
            val rawFuelUnit = FuelUnit.entries.find { it.name == fuelUnit } ?: FuelUnit.LITRES
            val normalizedFuelUnit = if (rawFuelUnit == FuelUnit.GALLONS) FuelUnit.US_GALLONS else rawFuelUnit
            return AppSettings(
                ThemeMode.entries.find { it.name == themeMode } ?: ThemeMode.SYSTEM,
                DistanceUnit.entries.find { it.name == distanceUnit } ?: DistanceUnit.KM,
                normalizedFuelUnit,
                Currency.entries.find { it.name == currency } ?: Currency.INR,
                MileageUnit.entries.find { it.name == mileageUnit } ?: MileageUnit.AUTOMATIC,
                upiAppLaunchEnabled
            )
        }
    }
}

private fun StoredSettings.toAppSettings() = AppSettings.fromStoredValues(
    themeMode, distanceUnit, fuelUnit, mileageUnit, currency, upiAppLaunchEnabled
)

private fun AppSettings.toStoredSettings() = StoredSettings(
    themeMode = themeMode.name,
    distanceUnit = distanceUnit.name,
    fuelUnit = fuelUnit.name,
    mileageUnit = mileageUnit.name,
    currency = currency.name,
    upiAppLaunchEnabled = upiAppLaunchEnabled
)
