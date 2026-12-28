package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.data.dao.UpiHandoffDao
import com.example.mileagetracker.domain.model.GapPlacementSelection
import com.example.mileagetracker.domain.payment.PaymentAppLauncher
import com.example.mileagetracker.domain.payment.UpiApp
import com.example.mileagetracker.domain.payment.UpiAppLaunchRequest
import com.example.mileagetracker.domain.payment.UpiHandoffStatus
import com.example.mileagetracker.domain.payment.UpiLaunchResult
import com.example.mileagetracker.domain.payment.generateUpiOperationId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Tracks a payment request until it is cancelled or its saved entry is acknowledged. */
internal class FuelUpiHandoff(
    private val _uiState: MutableStateFlow<FuelEntryUiState>,
    private val scope: CoroutineScope,
    private val upiHandoffDao: UpiHandoffDao?,
    private val activeUpiOperationIds: MutableStateFlow<Set<String>>?
) {
    private var acknowledgeJob: Job? = null
    private var pendingSaveMode: FuelEntrySaveMode = FuelEntrySaveMode.SAVE_ONLY
    private var upiDisclaimerConfirmed: Boolean = false
    private var pendingUpiGapSelection: GapPlacementSelection? = null
    private var activeUpiOperationId: String? = null
    private var savedUpiEntryId: Long? = null
    private var upiLaunchInFlight: Boolean = false

    val blocksSave get() = upiLaunchInFlight || savedUpiEntryId != null
    val requested get() = pendingSaveMode == FuelEntrySaveMode.SAVE_AND_PAY_UPI
    val awaitingConfirmation get() = requested && !upiDisclaimerConfirmed

    fun request() {
        resetIntent()
        pendingSaveMode = FuelEntrySaveMode.SAVE_AND_PAY_UPI
    }

    fun showConfirmation(selection: GapPlacementSelection?) {
        pendingUpiGapSelection = selection
        _uiState.update { it.copy(showUpiConfirmation = true) }
    }

    fun confirm(): GapPlacementSelection? {
        pendingSaveMode = FuelEntrySaveMode.SAVE_AND_PAY_UPI
        upiDisclaimerConfirmed = true
        activeUpiOperationId = generateUpiOperationId()
        _uiState.update { it.copy(showUpiConfirmation = false) }
        return pendingUpiGapSelection
    }

    fun beginOperation(): String? {
        if (!requested || !upiDisclaimerConfirmed) return null
        val operationId = activeUpiOperationId ?: generateUpiOperationId()
        activeUpiOperationId = operationId
        activeUpiOperationIds?.update { it + operationId }
        return operationId
    }

    fun finishOperation(operationId: String) {
        activeUpiOperationIds?.update { it - operationId }
    }

    fun markSaved(entryId: Long) {
        savedUpiEntryId = entryId
    }

    fun resetIntent() {
        pendingSaveMode = FuelEntrySaveMode.SAVE_ONLY
        upiDisclaimerConfirmed = false
        pendingUpiGapSelection = null
        activeUpiOperationId = null
    }

    fun acknowledgeUpiOutcome() {
        val outcome = _uiState.value.upiHandoffOutcome ?: return
        if (acknowledgeJob?.isActive == true) return
        acknowledgeJob = scope.launch {
            upiHandoffDao?.updateStatus(
                operationId = outcome.operationId,
                status = UpiHandoffStatus.ACKNOWLEDGED.name,
                errorMessage = null
            )
            resetIntent()
            _uiState.value = _uiState.value.copy(
                upiHandoffOutcome = null,
                saveSuccessful = true
            )
        }
    }

    suspend fun launchUpiForSavedEntry(
        operationId: String,
        upiLauncher: PaymentAppLauncher
    ): Boolean {
        val apps = try {
            withContext(Dispatchers.Default) { upiLauncher.getAvailableApps() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val reason = error.message ?: "Unable to query installed UPI apps."
            upiHandoffDao?.updateStatus(
                operationId = operationId,
                status = UpiHandoffStatus.LAUNCH_FAILED.name,
                errorMessage = reason
            )
            _uiState.value = _uiState.value.copy(
                upiHandoffOutcome = UpiHandoffOutcome(
                    operationId = operationId,
                    status = UpiHandoffStatus.LAUNCH_FAILED,
                    title = "Entry Saved — App Not Opened",
                    message = "Your fuel entry has been saved, but installed UPI apps could not be checked. Fuel Garage cannot confirm, track, or guarantee payment."
                )
            )
            return false
        }
        return when {
            apps.isEmpty() -> {
                val reason = "No compatible UPI app was found on this device."
                upiHandoffDao?.updateStatus(
                    operationId = operationId,
                    status = UpiHandoffStatus.LAUNCH_FAILED.name,
                    errorMessage = reason
                )
                _uiState.value = _uiState.value.copy(
                    upiHandoffOutcome = UpiHandoffOutcome(
                        operationId = operationId,
                        status = UpiHandoffStatus.LAUNCH_FAILED,
                        title = "Entry Saved — No UPI App Found",
                        message = "Your fuel entry has been saved, but no compatible UPI app was found on this device. Fuel Garage cannot confirm, track, or guarantee payment."
                    )
                )
                false
            }
            apps.size == 1 -> {
                openSelectedUpiApp(operationId, apps.first(), upiLauncher)
                false
            }
            else -> {
                _uiState.value = _uiState.value.copy(
                    upiAppPicker = UpiAppPickerState(
                        operationId = operationId,
                        apps = apps
                    )
                )
                true
            }
        }
    }

    fun selectUpiApp(app: UpiApp, upiLauncher: PaymentAppLauncher) {
        val picker = _uiState.value.upiAppPicker ?: return
        if (upiLaunchInFlight || acknowledgeJob?.isActive == true) return
        _uiState.value = _uiState.value.copy(upiAppPicker = null)
        scope.launch {
            try {
                openSelectedUpiApp(picker.operationId, app, upiLauncher)
            } finally {
                activeUpiOperationIds?.update { it - picker.operationId }
            }
        }
    }

    fun skipUpiAppPicker() {
        val picker = _uiState.value.upiAppPicker ?: return
        if (acknowledgeJob?.isActive == true) return
        acknowledgeJob = scope.launch {
            upiHandoffDao?.updateStatus(
                operationId = picker.operationId,
                status = UpiHandoffStatus.ACKNOWLEDGED.name,
                errorMessage = null
            )
            activeUpiOperationIds?.update { it - picker.operationId }
            resetIntent()
            _uiState.value = _uiState.value.copy(
                upiAppPicker = null,
                saveSuccessful = true
            )
        }
    }

    private suspend fun openSelectedUpiApp(
        operationId: String,
        app: UpiApp,
        upiLauncher: PaymentAppLauncher
    ) {
        if (upiLaunchInFlight) return
        upiLaunchInFlight = true
        try {
            val result = try {
                upiLauncher.launchApp(
                    UpiAppLaunchRequest(operationId = operationId, packageName = app.packageName)
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                UpiLaunchResult.Failed(error.message)
            }
            val outcome = when (result) {
                UpiLaunchResult.Launched -> {
                    upiHandoffDao?.updateStatus(
                        operationId = operationId,
                        status = UpiHandoffStatus.LAUNCH_ATTEMPTED.name,
                        errorMessage = null
                    )
                    UpiHandoffOutcome(
                        operationId = operationId,
                        status = UpiHandoffStatus.LAUNCH_ATTEMPTED,
                        title = "Fuel Entry Saved",
                        message = "Your fuel entry has been saved and ${app.label} was opened. Fuel Garage cannot prefill the amount, open the scanner directly, or confirm payment. Returning will not change this entry."
                    )
                }
                UpiLaunchResult.NoCompatibleApp -> {
                    val reason = "${app.label} could not be opened."
                    upiHandoffDao?.updateStatus(
                        operationId = operationId,
                        status = UpiHandoffStatus.LAUNCH_FAILED.name,
                        errorMessage = reason
                    )
                    UpiHandoffOutcome(
                        operationId = operationId,
                        status = UpiHandoffStatus.LAUNCH_FAILED,
                        title = "Entry Saved — App Not Opened",
                        message = "Your fuel entry has been saved, but ${app.label} could not be opened. Fuel Garage cannot confirm, track, or guarantee payment."
                    )
                }
                is UpiLaunchResult.Failed -> {
                    val reason = result.reason ?: "Unable to open ${app.label}."
                    upiHandoffDao?.updateStatus(
                        operationId = operationId,
                        status = UpiHandoffStatus.LAUNCH_FAILED.name,
                        errorMessage = reason
                    )
                    UpiHandoffOutcome(
                        operationId = operationId,
                        status = UpiHandoffStatus.LAUNCH_FAILED,
                        title = "Entry Saved — App Not Opened",
                        message = "Your fuel entry has been saved, but ${app.label} could not be opened. Fuel Garage cannot confirm, track, or guarantee payment."
                    )
                }
            }
            activeUpiOperationIds?.update { it - operationId }
            _uiState.value = _uiState.value.copy(upiHandoffOutcome = outcome)
        } finally {
            upiLaunchInFlight = false
        }
    }
}
