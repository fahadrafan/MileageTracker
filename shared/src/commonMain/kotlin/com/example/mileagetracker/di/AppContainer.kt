package com.example.mileagetracker.di

import com.example.mileagetracker.backup.BackupAndRestoreManager
import com.example.mileagetracker.data.database.FuelGarageDatabase
import com.example.mileagetracker.data.preferences.AppSettings
import com.example.mileagetracker.data.preferences.UserPreferencesRepository
import com.example.mileagetracker.data.repository.RoomFuelRepository
import com.example.mileagetracker.data.repository.RoomVehicleRepository
import com.example.mileagetracker.domain.repository.FuelRepository
import com.example.mileagetracker.domain.repository.VehicleRepository

class AppContainer(
    database: FuelGarageDatabase,
    loadInitialSettings: suspend () -> AppSettings = { AppSettings() }
) {
    val vehicleRepository: VehicleRepository = RoomVehicleRepository(database.vehicleDao())
    val fuelRepository: FuelRepository = RoomFuelRepository(database.fuelEntryDao())
    val preferencesRepository = UserPreferencesRepository(database, loadInitialSettings)
    val backupAndRestoreManager = BackupAndRestoreManager(
        database,
        vehicleRepository,
        fuelRepository,
        preferencesRepository
    )
}
