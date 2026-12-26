package com.example.mileagetracker.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.mileagetracker.data.preferences.AppSettings
import com.example.mileagetracker.di.AppContainer
import com.example.mileagetracker.ui.dashboard.DashboardScreen
import com.example.mileagetracker.ui.dashboard.DashboardViewModel
import com.example.mileagetracker.ui.fuel.FuelEntryScreen
import com.example.mileagetracker.ui.fuel.FuelEntryViewModel
import com.example.mileagetracker.ui.history.HistoryScreen
import com.example.mileagetracker.ui.history.HistoryViewModel
import com.example.mileagetracker.ui.home.HomeScreen
import com.example.mileagetracker.ui.settings.SettingsScreen
import com.example.mileagetracker.ui.settings.SettingsViewModel
import com.example.mileagetracker.ui.vehicle.VehicleDeletionErrorDialog
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

@Serializable private data object Home
@Serializable private data object Settings
@Serializable private data class Dashboard(val vehicleId: Long)
@Serializable private data class AddFuel(val vehicleId: Long, val initialOdometer: String? = null)
@Serializable private data class EditFuel(val vehicleId: Long, val entryId: Long)
@Serializable private data class History(val vehicleId: Long)

@Composable
internal fun AppNavigation(container: AppContainer, settings: State<AppSettings>) {

    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = Home
    ) {

        composable<Home> {

            val viewModel = viewModel {
                DashboardViewModel(
                    container.vehicleRepository,
                    container.fuelRepository,
                    container.refuellingGapRepository
                )
            }

            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            VehicleDeletionErrorDialog(uiState.vehicleDeletionFailed, viewModel::clearVehicleDeletionError)

            HomeScreen(
                vehicles = uiState.vehicles,
                distanceUnit = settings.value.distanceUnit,
                fuelUnit = settings.value.fuelUnit,
                mileageUnit = settings.value.mileageUnit,
                defaultCurrency = settings.value.currency,
                vehiclesWithFuelEntries = uiState.vehiclesWithFuelEntries,
                mileageMap = uiState.vehicleMileageMap,
                vehicleValidationError = uiState.vehicleValidationError,
                onClearVehicleValidationError = {
                    viewModel.clearVehicleValidationError()
                },
                onVehicleClick = { vehicleId ->
                    navController.navigate(
                        Dashboard(vehicleId)
                    )
                },
                onAddVehicle = { name, registrationNumber, fuelType, type, currency ->
                    viewModel.addVehicle(
                        name = name,
                        registrationNumber = registrationNumber,
                        fuelType = fuelType,
                        type = type,
                        currency = currency
                    )
                },
                onUpdateVehicle = {
                        id,
                        name,
                        registrationNumber,
                        fuelType,
                        type,
                        currency ->

                    viewModel.updateVehicle(
                        vehicleId = id,
                        name = name,
                        registrationNumber = registrationNumber,
                        fuelType = fuelType,
                        type = type,
                        currency = currency
                    )
                },
                onDeleteVehicle = { vehicleId ->
                    viewModel.deleteVehicle(vehicleId)
                },
                onSettingsClick = {
                    navController.navigate(Settings)
                },
                vehicleSaveSuccessful =
                    uiState.vehicleSaveSuccessful,

                onVehicleSaveHandled = {
                    viewModel.clearVehicleSaveSuccessful()
                },
            )
        }

        composable<Settings> {

            val viewModel = viewModel {
                SettingsViewModel(
                    container.preferencesRepository,
                    container.backupAndRestoreManager,
                    container.backupArchiveService,
                    hasRecordedMeasurements = {
                        container.fuelRepository.getAllEntriesList().isNotEmpty() ||
                            container.refuellingGapRepository.getAll().isNotEmpty()
                    }
                )
            }

            SettingsScreen(
                viewModel = viewModel,
                onBackClick = {
                    navController.popBackStack()
                }
            )
        }

        composable<Dashboard> { backStackEntry ->
            val (vehicleId) = backStackEntry.toRoute<Dashboard>()

            val viewModel = viewModel {
                DashboardViewModel(
                    container.vehicleRepository,
                    container.fuelRepository,
                    container.refuellingGapRepository
                )
            }

            LaunchedEffect(vehicleId) {
                viewModel.selectVehicleById(vehicleId)
            }

            LaunchedEffect(backStackEntry, viewModel) {
                backStackEntry.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    viewModel.uiState.first { it.vehicleDeletionSuccessful }
                    viewModel.clearVehicleDeletionSuccess()
                    navController.popBackStack()
                }
            }

            DashboardScreen(
                settings = settings.value,
                viewModel = viewModel,
                onAddFuelClick = { initialOdometer ->
                    navController.navigate(
                        AddFuel(vehicleId, initialOdometer)
                    )
                },
                onHistoryClick = {
                    navController.navigate(
                        History(vehicleId)
                    )
                },
                onBack = {
                    navController.navigate(Home) {
                        popUpTo(Home) {
                            inclusive = false
                        }
                        launchSingleTop = true
                    }
                }
            )
        }

        composable<AddFuel> { backStackEntry ->
            val (vehicleId, initialOdometer) = backStackEntry.toRoute<AddFuel>()

            val viewModel = viewModel {
                FuelEntryViewModel(
                    container.fuelRepository,
                    container.vehicleRepository,
                    container.refuellingGapMutationService,
                    container.refuellingGapRepository
                ).apply {
                    distanceUnit = settings.value.distanceUnit
                    fuelUnit = settings.value.fuelUnit
                    mileageUnit = settings.value.mileageUnit
                    loadVehicleDefaults(vehicleId, initialOdometer)
                }
            }
            FuelEntryScreen(
                settings = settings.value,
                viewModel = viewModel,
                vehicleId = vehicleId,
                isEditMode = false,
                onBack = {
                    navController.popBackStack()
                }
            )
        }

        composable<EditFuel> { backStackEntry ->
            val (vehicleId, entryId) = backStackEntry.toRoute<EditFuel>()

            val viewModel = viewModel {
                FuelEntryViewModel(
                    container.fuelRepository,
                    container.vehicleRepository,
                    container.refuellingGapMutationService,
                    container.refuellingGapRepository
                ).apply {
                    distanceUnit = settings.value.distanceUnit
                    fuelUnit = settings.value.fuelUnit
                    mileageUnit = settings.value.mileageUnit
                    loadEntryForEdit(entryId)
                }
            }

            FuelEntryScreen(
                settings = settings.value,
                viewModel = viewModel,
                vehicleId = vehicleId,
                isEditMode = true,
                onBack = {
                    navController.popBackStack()
                }
            )
        }

        composable<History> { backStackEntry ->
            val (vehicleId) = backStackEntry.toRoute<History>()

            val historyViewModel = viewModel {
                HistoryViewModel(
                    container.fuelRepository,
                    container.vehicleRepository,
                    container.refuellingGapMutationService,
                    vehicleId,
                    container.refuellingGapRepository
                )
            }
            HistoryScreen(
                settings = settings.value,
                viewModel = historyViewModel,
                onBack = {
                    navController.popBackStack()
                },
                onEditEntry = { entry ->
                    navController.navigate(
                        EditFuel(
                            vehicleId = vehicleId,
                            entryId = entry.id
                        )
                    )
                },
                onAddFuel = {
                    navController.navigate(
                        AddFuel(vehicleId)
                    )
                }
            )
        }
    }
}
