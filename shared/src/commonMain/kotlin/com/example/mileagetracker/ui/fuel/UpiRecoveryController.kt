package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.data.dao.UpiHandoffDao
import com.example.mileagetracker.data.entity.UpiHandoffOperation
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.domain.payment.PaymentAppLauncher
import com.example.mileagetracker.domain.payment.UpiApp
import com.example.mileagetracker.domain.payment.UpiAppLaunchRequest
import com.example.mileagetracker.domain.payment.UpiHandoffStatus
import com.example.mileagetracker.domain.payment.UpiLaunchResult
import com.example.mileagetracker.domain.repository.FuelRepository
import com.example.mileagetracker.domain.repository.VehicleRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

data class UpiRecoveryUiState(
    val pendingOperation: UpiHandoffOperation? = null,
    val appPicker: Pair<UpiHandoffOperation, List<UpiApp>>? = null,
    val message: Pair<String, String>? = null
)

/**
 * Coordinates startup/resume reconciliation for interrupted `SAVED_PENDING_LAUNCH` UPI
 * operations while keeping state across configuration changes and preventing duplicate prompts.
 */
class UpiRecoveryController(
    private val upiHandoffDao: UpiHandoffDao,
    private val fuelRepository: FuelRepository,
    private val vehicleRepository: VehicleRepository,
    private val activeOperationIds: MutableStateFlow<Set<String>>
) {
    private val _uiState = MutableStateFlow(UpiRecoveryUiState())
    val uiState: StateFlow<UpiRecoveryUiState> = _uiState.asStateFlow()

    private var operationInFlight = false

    suspend fun reconcile() {
        val current = _uiState.value
        if (operationInFlight || current.appPicker != null || current.message != null) return
        val active = activeOperationIds.value
        val pending = upiHandoffDao.getByStatus(UpiHandoffStatus.SAVED_PENDING_LAUNCH.name)
            .firstOrNull { it.operationId !in active }
        _uiState.update { it.copy(pendingOperation = pending) }
    }

    suspend fun openPending(pending: UpiHandoffOperation, launcher: PaymentAppLauncher) {
        if (operationInFlight) return
        operationInFlight = true
        activeOperationIds.update { it + pending.operationId }
        _uiState.update { it.copy(pendingOperation = null) }
        var keepActiveForPicker = false
        try {
            val entry = fuelRepository.getEntryById(pending.fuelEntryId)
            val vehicle = vehicleRepository.getVehicleById(pending.vehicleId)
            if (entry == null || vehicle == null || vehicle.currency != Currency.INR) {
                upiHandoffDao.updateStatus(
                    operationId = pending.operationId,
                    status = UpiHandoffStatus.ACKNOWLEDGED.name
                )
                return
            }

            val apps = try {
                withContext(Dispatchers.Default) { launcher.getAvailableApps() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                upiHandoffDao.updateStatus(
                    operationId = pending.operationId,
                    status = UpiHandoffStatus.LAUNCH_FAILED.name,
                    errorMessage = error.message ?: "Unable to query installed UPI apps."
                )
                activeOperationIds.update { it - pending.operationId }
                _uiState.update {
                    it.copy(
                        message = "App Not Opened" to
                            "Your fuel entry remains saved, but installed UPI apps could not be checked."
                    )
                }
                return
            }

            when {
                apps.isEmpty() -> {
                    upiHandoffDao.updateStatus(
                        operationId = pending.operationId,
                        status = UpiHandoffStatus.LAUNCH_FAILED.name,
                        errorMessage = "No compatible UPI app found."
                    )
                    activeOperationIds.update { it - pending.operationId }
                    _uiState.update {
                        it.copy(
                            message = "No UPI App Found" to
                                "Your fuel entry remains saved, but no compatible UPI app was found on this device."
                        )
                    }
                }
                apps.size == 1 -> {
                    launchAppInternal(pending, apps.first(), launcher)
                }
                else -> {
                    keepActiveForPicker = true
                    _uiState.update { it.copy(appPicker = pending to apps) }
                }
            }
        } finally {
            if (!keepActiveForPicker) {
                activeOperationIds.update { it - pending.operationId }
            }
            operationInFlight = false
        }
    }

    suspend fun selectApp(pending: UpiHandoffOperation, app: UpiApp, launcher: PaymentAppLauncher) {
        if (operationInFlight) return
        operationInFlight = true
        activeOperationIds.update { it + pending.operationId }
        _uiState.update { it.copy(appPicker = null) }
        try {
            launchAppInternal(pending, app, launcher)
        } finally {
            activeOperationIds.update { it - pending.operationId }
            operationInFlight = false
        }
    }

    suspend fun dismissPending(pending: UpiHandoffOperation) {
        if (operationInFlight) return
        operationInFlight = true
        try {
            upiHandoffDao.updateStatus(
                operationId = pending.operationId,
                status = UpiHandoffStatus.ACKNOWLEDGED.name
            )
            activeOperationIds.update { it - pending.operationId }
            _uiState.update { it.copy(pendingOperation = null) }
        } finally {
            operationInFlight = false
        }
    }

    suspend fun skipPicker(pending: UpiHandoffOperation) {
        if (operationInFlight) return
        operationInFlight = true
        try {
            upiHandoffDao.updateStatus(
                operationId = pending.operationId,
                status = UpiHandoffStatus.ACKNOWLEDGED.name
            )
            activeOperationIds.update { it - pending.operationId }
            _uiState.update { it.copy(appPicker = null) }
        } finally {
            operationInFlight = false
        }
    }

    fun dismissMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private suspend fun launchAppInternal(
        pending: UpiHandoffOperation,
        app: UpiApp,
        launcher: PaymentAppLauncher
    ) {
        val result = try {
            launcher.launchApp(
                UpiAppLaunchRequest(operationId = pending.operationId, packageName = app.packageName)
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            UpiLaunchResult.Failed(error.message)
        }

        val message = when (result) {
            UpiLaunchResult.Launched -> {
                upiHandoffDao.updateStatus(
                    operationId = pending.operationId,
                    status = UpiHandoffStatus.LAUNCH_ATTEMPTED.name
                )
                "UPI App Opened" to
                    "Fuel Garage opened ${app.label} for your saved entry, but cannot prefill the amount, open the scanner directly, or confirm payment."
            }
            UpiLaunchResult.NoCompatibleApp -> {
                upiHandoffDao.updateStatus(
                    operationId = pending.operationId,
                    status = UpiHandoffStatus.LAUNCH_FAILED.name,
                    errorMessage = "${app.label} could not be opened."
                )
                "App Not Opened" to
                    "Your fuel entry remains saved, but ${app.label} could not be opened."
            }
            is UpiLaunchResult.Failed -> {
                upiHandoffDao.updateStatus(
                    operationId = pending.operationId,
                    status = UpiHandoffStatus.LAUNCH_FAILED.name,
                    errorMessage = result.reason
                )
                "App Not Opened" to
                    "Your fuel entry remains saved, but ${app.label} could not be opened."
            }
        }
        activeOperationIds.update { it - pending.operationId }
        _uiState.update { it.copy(message = message) }
    }
}
