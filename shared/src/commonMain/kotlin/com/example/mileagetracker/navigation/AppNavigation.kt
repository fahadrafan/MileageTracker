package com.example.mileagetracker.navigation

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.mileagetracker.data.entity.UpiHandoffOperation
import com.example.mileagetracker.data.preferences.AppSettings
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.di.AppContainer
import com.example.mileagetracker.domain.payment.UpiApp
import com.example.mileagetracker.domain.payment.UpiAppLaunchRequest
import com.example.mileagetracker.domain.payment.UpiHandoffStatus
import com.example.mileagetracker.domain.payment.UpiLaunchResult
import com.example.mileagetracker.ui.dashboard.DashboardScreen
import com.example.mileagetracker.ui.dashboard.DashboardViewModel
import com.example.mileagetracker.ui.fuel.FuelEntryScreen
import com.example.mileagetracker.ui.fuel.FuelEntryViewModel
import com.example.mileagetracker.ui.fuel.UpiAppPickerDialog
import com.example.mileagetracker.ui.fuel.rememberPaymentAppLauncher
import com.example.mileagetracker.ui.history.HistoryScreen
import com.example.mileagetracker.ui.history.HistoryViewModel
import com.example.mileagetracker.ui.home.HomeScreen
import com.example.mileagetracker.ui.settings.SettingsScreen
import com.example.mileagetracker.ui.settings.SettingsViewModel
import com.example.mileagetracker.ui.vehicle.VehicleDeletionErrorDialog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
    val paymentAppLauncher = container.paymentAppLauncher ?: rememberPaymentAppLauncher()
    val activeUpiOperationIds by container.activeUpiOperationIds.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var pendingUpiRecovery by remember { mutableStateOf<UpiHandoffOperation?>(null) }
    var recoveryAppPicker by remember { mutableStateOf<Pair<UpiHandoffOperation, List<UpiApp>>?>(null) }
    var recoveryMessage by remember { mutableStateOf<Pair<String, String>?>(null) }

    suspend fun launchRecoveryApp(pending: UpiHandoffOperation, app: UpiApp) {
        val launcher = paymentAppLauncher ?: return
        val result = launcher.launchApp(
            UpiAppLaunchRequest(operationId = pending.operationId, packageName = app.packageName)
        )
        when (result) {
            UpiLaunchResult.Launched -> {
                container.upiHandoffDao.updateStatus(
                    operationId = pending.operationId,
                    status = UpiHandoffStatus.LAUNCH_ATTEMPTED.name
                )
                recoveryMessage = "UPI App Opened" to
                    "Fuel Garage opened ${app.label} for your saved entry, but cannot prefill the amount, open the scanner directly, or confirm payment."
            }
            UpiLaunchResult.NoCompatibleApp -> {
                container.upiHandoffDao.updateStatus(
                    operationId = pending.operationId,
                    status = UpiHandoffStatus.LAUNCH_FAILED.name,
                    errorMessage = "${app.label} could not be opened."
                )
                recoveryMessage = "App Not Opened" to
                    "Your fuel entry remains saved, but ${app.label} could not be opened."
            }
            is UpiLaunchResult.Failed -> {
                container.upiHandoffDao.updateStatus(
                    operationId = pending.operationId,
                    status = UpiHandoffStatus.LAUNCH_FAILED.name,
                    errorMessage = result.reason
                )
                recoveryMessage = "App Not Opened" to
                    "Your fuel entry remains saved, but ${app.label} could not be opened."
            }
        }
    }

    suspend fun reconcilePendingUpi() {
        if (recoveryAppPicker != null) return
        val pending = container.upiHandoffDao.getByStatus(UpiHandoffStatus.SAVED_PENDING_LAUNCH.name)
            .firstOrNull { it.operationId !in container.activeUpiOperationIds.value }
        pendingUpiRecovery = pending
    }

    LaunchedEffect(container) {
        reconcilePendingUpi()
    }

    DisposableEffect(lifecycleOwner, container) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch { reconcilePendingUpi() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    pendingUpiRecovery?.takeIf { it.operationId !in activeUpiOperationIds }?.let { pending ->
        AlertDialog(
            onDismissRequest = { },
            title = { Text("Entry saved; payment app was not opened") },
            text = {
                Text(
                    "Your fuel entry is already saved, but the UPI payment app was not opened. " +
                        "Fuel Garage only opens an external UPI app; it cannot confirm, track, or guarantee payment."
                )
            },
            confirmButton = {
                if (paymentAppLauncher != null) {
                    TextButton(
                        onClick = {
                            pendingUpiRecovery = null
                            scope.launch {
                                val entry = container.fuelRepository.getEntryById(pending.fuelEntryId)
                                val vehicle = container.vehicleRepository.getVehicleById(pending.vehicleId)
                                if (entry == null || vehicle == null || vehicle.currency != Currency.INR) {
                                    container.upiHandoffDao.updateStatus(
                                        operationId = pending.operationId,
                                        status = UpiHandoffStatus.ACKNOWLEDGED.name
                                    )
                                    return@launch
                                }
                                val apps = paymentAppLauncher.getAvailableApps()
                                when {
                                    apps.isEmpty() -> {
                                        container.upiHandoffDao.updateStatus(
                                            operationId = pending.operationId,
                                            status = UpiHandoffStatus.LAUNCH_FAILED.name,
                                            errorMessage = "No compatible UPI app found."
                                        )
                                        recoveryMessage = "No UPI App Found" to
                                            "Your fuel entry remains saved, but no compatible UPI app was found on this device."
                                    }
                                    apps.size == 1 -> launchRecoveryApp(pending, apps.first())
                                    else -> recoveryAppPicker = pending to apps
                                }
                            }
                        }
                    ) {
                        Text("Open UPI App")
                    }
                } else {
                    TextButton(
                        onClick = {
                            pendingUpiRecovery = null
                            scope.launch {
                                container.upiHandoffDao.updateStatus(
                                    operationId = pending.operationId,
                                    status = UpiHandoffStatus.ACKNOWLEDGED.name
                                )
                            }
                        }
                    ) {
                        Text("OK")
                    }
                }
            },
            dismissButton = if (paymentAppLauncher != null) {
                {
                    TextButton(
                        onClick = {
                            pendingUpiRecovery = null
                            scope.launch {
                                container.upiHandoffDao.updateStatus(
                                    operationId = pending.operationId,
                                    status = UpiHandoffStatus.ACKNOWLEDGED.name
                                )
                            }
                        }
                    ) {
                        Text("Dismiss")
                    }
                }
            } else {
                null
            }
        )
    }

    recoveryAppPicker?.let { (pending, apps) ->
        UpiAppPickerDialog(
            apps = apps,
            onSelectApp = { app ->
                recoveryAppPicker = null
                scope.launch { launchRecoveryApp(pending, app) }
            },
            onSkip = {
                recoveryAppPicker = null
                scope.launch {
                    container.upiHandoffDao.updateStatus(
                        operationId = pending.operationId,
                        status = UpiHandoffStatus.ACKNOWLEDGED.name
                    )
                }
            }
        )
    }

    recoveryMessage?.let { (title, message) ->
        AlertDialog(
            onDismissRequest = { recoveryMessage = null },
            title = { Text(title) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { recoveryMessage = null }) {
                    Text("OK")
                }
            }
        )
    }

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
                    },
                    vehicleRepository = container.vehicleRepository,
                    supportsUpiAppLaunch = paymentAppLauncher != null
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
                    container.refuellingGapRepository,
                    container.upiHandoffDao,
                    container.activeUpiOperationIds
                ).apply {
                    distanceUnit = settings.value.distanceUnit
                    fuelUnit = settings.value.fuelUnit
                    mileageUnit = settings.value.mileageUnit
                    upiAppLaunchEnabled = settings.value.upiAppLaunchEnabled
                    loadVehicleDefaults(vehicleId, initialOdometer)
                }
            }
            FuelEntryScreen(
                settings = settings.value,
                viewModel = viewModel,
                vehicleId = vehicleId,
                isEditMode = false,
                paymentAppLauncher = paymentAppLauncher,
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
