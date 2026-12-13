package com.example.mileagetracker.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mileagetracker.data.repository.FuelEntryGapDeletionChoice
import com.example.mileagetracker.data.repository.FuelEntryDeletionResult
import com.example.mileagetracker.data.repository.RefuellingGapMutationService
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.GapPlacementReview
import com.example.mileagetracker.domain.model.GapPlacementSelection
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.domain.repository.FuelRepository
import com.example.mileagetracker.domain.repository.VehicleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HistoryViewModel(
    private val repository: FuelRepository,
    private val vehicleRepository: VehicleRepository,
    private val gapMutationService: RefuellingGapMutationService,
    private val vehicleId: Long
) : ViewModel() {

    private val _pendingGapDeletion = MutableStateFlow<PendingGapDeletion?>(null)
    val pendingGapDeletion: StateFlow<PendingGapDeletion?> = _pendingGapDeletion.asStateFlow()

    val entries: StateFlow<List<FuelEntry>> =
        repository
            .getFuelEntriesForVehicle(vehicleId)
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
}

data class PendingGapDeletion(
    val fuelEntryId: Long,
    val affectedGaps: List<RefuellingGap>,
    val placementReview: GapPlacementReview? = null
)
