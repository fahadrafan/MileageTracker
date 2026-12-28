package com.example.mileagetracker.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.backhandler.BackHandler
import com.example.mileagetracker.backup.RestoreRecoveryState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import com.example.mileagetracker.ui.fuel.FuelEntryMode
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
private const val UPDATED_ENTRY = "updatedFuelEntry"
@Serializable private data class ViewFuel(val vehicleId: Long, val entryId: Long)
@Serializable private data class EditFuel(val vehicleId: Long, val entryId: Long)
@Serializable private data class History(val vehicleId: Long)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun AppNavigation(container: AppContainer, settings: State<AppSettings>) {

    val navController = rememberNavController()
    val paymentAppLauncher = container.paymentAppLauncher ?: rememberPaymentAppLauncher()
    val activeUpiOperationIds by container.activeUpiOperationIds.collectAsStateWithLifecycle()
    val recoveryController = container.upiRecoveryController
    val recoveryState by recoveryController.uiState.collectAsStateWithLifecycle()
    val coordinator = container.restoreCoordinator
    val recoveryUiState = if (coordinator != null) {
        coordinator.recoveryState.collectAsStateWithLifecycle().value
    } else {
        RestoreRecoveryState.Ready
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(container) {
        // A recreated Activity can reuse a container that completed startup. Re-entering
        // recovery in that case would tear down the NavHost during picker result delivery.
        if (coordinator?.recoveryState?.value == RestoreRecoveryState.Recovering) {
            coordinator.recoverUnfinishedRestore()
        }
    }

    LaunchedEffect(container, recoveryUiState) {
        if (recoveryUiState == RestoreRecoveryState.Ready) {
            container.refuellingGapMutationService.flushPendingFileDeletions()
            recoveryController.reconcile()
        }
    }

    if (recoveryUiState is RestoreRecoveryState.Recovering) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator()
                    Text("Checking data consistency...", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        return
    }

    if (recoveryUiState is RestoreRecoveryState.RecoveryRequired) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(24.dp)) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = "Restore Recovery Required",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = recoveryUiState.message,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (recoveryUiState.canRestoreSavedSnapshot) {
                        Button(
                            onClick = {
                                scope.launch {
                                    coordinator?.recoverFromSavedSnapshot()
                                }
                            }
                        ) {
                            Text("Restore Saved Snapshot")
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    coordinator?.recoverUnfinishedRestore()
                                }
                            }
                        ) {
                            Text("Retry Recovery")
                        }
                    } else {
                        Button(
                            onClick = {
                                scope.launch {
                                    coordinator?.recoverUnfinishedRestore()
                                }
                            }
                        ) {
                            Text("Retry Recovery")
                        }
                    }
                }
            }
        }
        return
    }

    DisposableEffect(lifecycleOwner, container, recoveryUiState) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && recoveryUiState == RestoreRecoveryState.Ready) {
                scope.launch { recoveryController.reconcile() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    recoveryState.pendingOperation?.takeIf { it.operationId !in activeUpiOperationIds }?.let { pending ->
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
                            scope.launch {
                                recoveryController.openPending(pending, paymentAppLauncher)
                            }
                        }
                    ) {
                        Text("Open UPI App")
                    }
                } else {
                    TextButton(
                        onClick = {
                            scope.launch { recoveryController.dismissPending(pending) }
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
                            scope.launch { recoveryController.dismissPending(pending) }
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

    recoveryState.appPicker?.let { (pending, apps) ->
        UpiAppPickerDialog(
            apps = apps,
            onSelectApp = { app ->
                if (paymentAppLauncher != null) {
                    scope.launch {
                        recoveryController.selectApp(pending, app, paymentAppLauncher)
                    }
                }
            },
            onSkip = {
                scope.launch { recoveryController.skipPicker(pending) }
            }
        )
    }

    recoveryState.message?.let { (title, message) ->
        AlertDialog(
            onDismissRequest = recoveryController::dismissMessage,
            title = { Text(title) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = recoveryController::dismissMessage) {
                    Text("OK")
                }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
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
                observeAttachmentCounts = viewModel::observeAttachmentCounts,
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
                    supportsUpiAppLaunch = paymentAppLauncher != null,
                    restoreCoordinator = container.restoreCoordinator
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
                onViewEntry = { id ->
                    if (navController.currentBackStackEntry == backStackEntry) {
                        navController.navigate(ViewFuel(vehicleId, id))
                    }
                },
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
                    container.activeUpiOperationIds,
                    container.fuelEntryAttachmentDao,
                    container.attachmentStore,
                    pickerState = backStackEntry.savedStateHandle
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
                paymentAppLauncher = paymentAppLauncher,
                onBack = {
                    if (navController.currentBackStackEntry == backStackEntry) navController.popBackStack()
                }
            )
        }

        composable<ViewFuel> { backStackEntry ->
            val (vehicleId, entryId) = backStackEntry.toRoute<ViewFuel>()

            val viewModel = viewModel {
                FuelEntryViewModel(
                    container.fuelRepository,
                    container.vehicleRepository,
                    container.refuellingGapMutationService,
                    container.refuellingGapRepository,
                    attachmentDao = container.fuelEntryAttachmentDao,
                    attachmentStore = container.attachmentStore,
                    mode = FuelEntryMode.VIEW
                ).apply {
                    // A recreated destination always reads storage, including any pending update.
                    backStackEntry.savedStateHandle.set<Long?>(UPDATED_ENTRY, null)
                    distanceUnit = settings.value.distanceUnit
                    fuelUnit = settings.value.fuelUnit
                    mileageUnit = settings.value.mileageUnit
                    loadEntry(vehicleId, entryId)
                }
            }

            val handle = backStackEntry.savedStateHandle
            val updated by handle.getStateFlow<Long?>(UPDATED_ENTRY, null).collectAsStateWithLifecycle()
            LaunchedEffect(viewModel, updated) {
                if (updated == entryId) {
                    viewModel.loadEntry(vehicleId, entryId)
                }
                if (updated != null) handle.set<Long?>(UPDATED_ENTRY, null)
            }
            FuelEntryScreen(
                settings = settings.value,
                viewModel = viewModel,
                vehicleId = vehicleId,
                onEdit = {
                    if (navController.currentBackStackEntry == backStackEntry) {
                        navController.navigate(EditFuel(vehicleId, entryId))
                    }
                },
                onBack = {
                    if (navController.currentBackStackEntry == backStackEntry) navController.popBackStack()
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
                    container.refuellingGapRepository,
                    attachmentDao = container.fuelEntryAttachmentDao,
                    attachmentStore = container.attachmentStore,
                    mode = FuelEntryMode.EDIT,
                    pickerState = backStackEntry.savedStateHandle
                ).apply {
                    distanceUnit = settings.value.distanceUnit
                    fuelUnit = settings.value.fuelUnit
                    mileageUnit = settings.value.mileageUnit
                    loadEntry(vehicleId, entryId)
                }
            }

            FuelEntryScreen(
                settings = settings.value,
                viewModel = viewModel,
                vehicleId = vehicleId,
                onSaved = {
                    if (navController.currentBackStackEntry == backStackEntry) {
                        val previous = navController.previousBackStackEntry
                        if (previous?.destination?.hasRoute<ViewFuel>() == true) {
                            previous.savedStateHandle[UPDATED_ENTRY] = entryId
                        }
                        navController.popBackStack()
                    }
                },
                onBack = {
                    if (navController.currentBackStackEntry == backStackEntry) navController.popBackStack()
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
                onViewEntry = { id ->
                    if (navController.currentBackStackEntry == backStackEntry) {
                        navController.navigate(ViewFuel(vehicleId, id))
                    }
                },
                settings = settings.value,
                viewModel = historyViewModel,
                onBack = {
                    navController.popBackStack()
                },
                onEditEntry = { entry ->
                    if (navController.currentBackStackEntry == backStackEntry) navController.navigate(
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

    if (recoveryUiState is RestoreRecoveryState.Restoring) {
        BackHandler(enabled = true) { }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { }
                ),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                tonalElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator()
                    Text("Restoring backup...", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Please keep Fuel Garage open until restore finishes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
    }
}
