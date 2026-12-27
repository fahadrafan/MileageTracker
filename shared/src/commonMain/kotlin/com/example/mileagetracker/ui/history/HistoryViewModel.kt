package com.example.mileagetracker.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mileagetracker.data.repository.FuelEntryGapDeletionChoice
import com.example.mileagetracker.data.repository.FuelEntryDeletionResult
import com.example.mileagetracker.data.repository.RefuellingGapMutationService
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.GapPlacement
import com.example.mileagetracker.domain.model.GapPlacementReview
import com.example.mileagetracker.domain.model.GapPlacementSelection
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.domain.model.RefuellingGapReason
import com.example.mileagetracker.domain.repository.FuelRepository
import com.example.mileagetracker.domain.repository.RefuellingGapRepository
import com.example.mileagetracker.domain.repository.VehicleRepository
import com.example.mileagetracker.data.preferences.model.Currency
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HistoryViewModel(
    private val repository: FuelRepository,
    private val vehicleRepository: VehicleRepository,
    private val gapMutationService: RefuellingGapMutationService,
    private val vehicleId: Long,
    private val refuellingGapRepository: RefuellingGapRepository? = null
) : ViewModel() {

    private val _pendingGapDeletion = MutableStateFlow<PendingGapDeletion?>(null)
    val pendingGapDeletion: StateFlow<PendingGapDeletion?> = _pendingGapDeletion.asStateFlow()

    private val _gapError = MutableStateFlow<String?>(null)
    val gapError: StateFlow<String?> = _gapError.asStateFlow()

    val vehicleCurrency: StateFlow<Currency?> = flow {
        emit(vehicleRepository.getVehicleById(vehicleId)?.currency)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = null
    )

    val entries: StateFlow<List<FuelEntry>> =
        repository
            .getFuelEntriesForVehicle(vehicleId)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val attachmentCounts = repository.observeAttachmentCounts(vehicleId)

    val gaps: StateFlow<List<RefuellingGap>> =
        (refuellingGapRepository?.observeForVehicle(vehicleId) ?: flowOf(emptyList()))
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    fun deleteEntry(entryId: Long) {
        viewModelScope.launch {
            when (val result = gapMutationService.deleteFuelEntry(entryId)) {
                is FuelEntryDeletionResult.NeedsGapDecision -> {
                    _pendingGapDeletion.value = PendingGapDeletion(entryId, result.affectedGaps)
                }
                is FuelEntryDeletionResult.NeedsGapPlacement -> error("Deletion without confirmation cannot request placement.")
                FuelEntryDeletionResult.Deleted -> refreshFuelDefaults()
                FuelEntryDeletionResult.Cancelled -> Unit
            }
        }
    }

    fun resolveGapDeletion(choice: FuelEntryGapDeletionChoice, selection: GapPlacementSelection? = null) {
        val pending = _pendingGapDeletion.value ?: return
        if (selection != null && selection.review != pending.placementReview) return
        viewModelScope.launch {
            when (val result = gapMutationService.deleteFuelEntry(
                pending.fuelEntryId, choice, pending.affectedGaps, selection
            )) {
                FuelEntryDeletionResult.Deleted -> {
                    _pendingGapDeletion.value = null
                    refreshFuelDefaults()
                }
                FuelEntryDeletionResult.Cancelled -> _pendingGapDeletion.value = null
                is FuelEntryDeletionResult.NeedsGapDecision -> {
                    _pendingGapDeletion.value = PendingGapDeletion(pending.fuelEntryId, result.affectedGaps)
                }
                is FuelEntryDeletionResult.NeedsGapPlacement -> {
                    _pendingGapDeletion.value = pending.copy(placementReview = result.review)
                }
            }
        }
    }

    private suspend fun refreshFuelDefaults() {
        val latestEntry = repository.getLatestEntry(vehicleId)
        vehicleRepository.updateFuelDefaults(
            vehicleId,
            latestEntry?.amountPaid ?: 0.0,
            latestEntry?.fuelPrice ?: 0.0
        )
    }

    fun addGap(
        placement: GapPlacement,
        dateMillis: Long?,
        startOdometerKm: Double?,
        endOdometerKm: Double?,
        reason: RefuellingGapReason?,
        notes: String?
    ) {
        viewModelScope.launch {
            runCatching {
                gapMutationService.add(
                    RefuellingGap(
                        vehicleId = vehicleId,
                        leftFuelEntryId = placement.leftEntryId,
                        rightFuelEntryId = placement.rightEntryId,
                        dateMillis = dateMillis,
                        startOdometerKm = startOdometerKm,
                        endOdometerKm = endOdometerKm,
                        reason = reason,
                        notes = notes?.trim()?.ifBlank { null }
                    )
                )
            }.onFailure { error ->
                _gapError.value = error.message ?: "Unable to save refuelling gap."
            }
        }
    }

    fun updateGap(
        existing: RefuellingGap,
        placement: GapPlacement,
        dateMillis: Long?,
        startOdometerKm: Double?,
        endOdometerKm: Double?,
        reason: RefuellingGapReason?,
        notes: String?
    ) {
        viewModelScope.launch {
            runCatching {
                gapMutationService.update(
                    existing.copy(
                        leftFuelEntryId = placement.leftEntryId,
                        rightFuelEntryId = placement.rightEntryId,
                        associatedFuelEntryId = existing.associatedFuelEntryId?.takeIf {
                            it == placement.rightEntryId
                        },
                        dateMillis = dateMillis,
                        startOdometerKm = startOdometerKm,
                        endOdometerKm = endOdometerKm,
                        reason = reason,
                        notes = notes?.trim()?.ifBlank { null }
                    )
                )
            }.onFailure { error ->
                _gapError.value = error.message ?: "Unable to update refuelling gap."
            }
        }
    }

    fun deleteGap(gapId: Long) {
        viewModelScope.launch {
            runCatching {
                gapMutationService.delete(gapId)
            }.onFailure { error ->
                _gapError.value = error.message ?: "Unable to remove refuelling gap."
            }
        }
    }

    fun clearGapError() {
        _gapError.value = null
    }
}

data class PendingGapDeletion(
    val fuelEntryId: Long,
    val affectedGaps: List<RefuellingGap>,
    val placementReview: GapPlacementReview? = null
)
