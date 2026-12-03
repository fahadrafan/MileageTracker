package com.example.mileagetracker.di

import android.content.Context
import com.example.mileagetracker.backup.BackupAndRestoreManager
import com.example.mileagetracker.data.database.DatabaseProvider
import com.example.mileagetracker.data.preferences.UserPreferencesRepository
import com.example.mileagetracker.data.repository.RoomVehicleRepository
import com.example.mileagetracker.domain.repository.VehicleRepository
import com.example.mileagetracker.data.repository.RoomFuelRepository
import com.example.mileagetracker.domain.repository.FuelRepository

class AppContainer(context: Context) {
    private val database = DatabaseProvider.getDatabase(context)
    val vehicleRepository: VehicleRepository = RoomVehicleRepository(database.vehicleDao())
    val fuelRepository: FuelRepository = RoomFuelRepository(database.fuelEntryDao())
    val preferencesRepository = UserPreferencesRepository(context.applicationContext)

    val backupAndRestoreManager = BackupAndRestoreManager(
        database,
        vehicleRepository,
        fuelRepository,
        preferencesRepository
    )
}
