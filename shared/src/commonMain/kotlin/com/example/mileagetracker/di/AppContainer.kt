package com.example.mileagetracker.di

import com.example.mileagetracker.backup.BackupAndRestoreManager
import com.example.mileagetracker.backup.BackupArchiveService
import com.example.mileagetracker.data.dao.UpiHandoffDao
import com.example.mileagetracker.data.database.FuelGarageDatabase
import com.example.mileagetracker.data.preferences.AppSettings
import com.example.mileagetracker.data.preferences.UserPreferencesRepository
import com.example.mileagetracker.data.repository.RoomFuelRepository
import com.example.mileagetracker.data.repository.RoomRefuellingGapRepository
import com.example.mileagetracker.data.repository.RefuellingGapMutationService
import com.example.mileagetracker.data.repository.RoomVehicleRepository
import com.example.mileagetracker.domain.payment.PaymentAppLauncher
import com.example.mileagetracker.domain.repository.FuelRepository
import com.example.mileagetracker.domain.repository.RefuellingGapRepository
import com.example.mileagetracker.domain.repository.VehicleRepository
import kotlinx.coroutines.flow.MutableStateFlow

class AppContainer(
    database: FuelGarageDatabase,
    val backupArchiveService: BackupArchiveService? = null,
    val paymentAppLauncher: PaymentAppLauncher? = null,
    loadInitialSettings: suspend () -> AppSettings = { AppSettings() }
) {
    val vehicleRepository: VehicleRepository = RoomVehicleRepository(
        vehicleDao = database.vehicleDao(),
        fuelEntryDao = database.fuelEntryDao(),
        database = database
    )
    val fuelRepository: FuelRepository = RoomFuelRepository(database.fuelEntryDao())
    val refuellingGapRepository: RefuellingGapRepository =
        RoomRefuellingGapRepository(database.refuellingGapDao())
    val upiHandoffDao: UpiHandoffDao = database.upiHandoffDao()
    internal val activeUpiOperationIds = MutableStateFlow<Set<String>>(emptySet())
    val refuellingGapMutationService = RefuellingGapMutationService(
        database,
        database.refuellingGapDao(),
        database.fuelEntryDao(),
        database.vehicleDao(),
        upiHandoffDao
    )
    val preferencesRepository = UserPreferencesRepository(
        database,
        loadInitialSettings,
        database.vehicleDao()
    )
    val backupAndRestoreManager = BackupAndRestoreManager(
        database,
        vehicleRepository,
        fuelRepository,
        preferencesRepository,
        refuellingGapRepository
    )
}
