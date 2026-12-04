package com.example.mileagetracker.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.repository.FuelRepository
import com.example.mileagetracker.domain.repository.VehicleRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HistoryViewModel(
    private val repository: FuelRepository,
    private val vehicleRepository: VehicleRepository,
    private val vehicleId: Long
) : ViewModel() {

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
            repository.deleteEntry(entryId)
            val latestEntry = repository.getLatestEntry(vehicleId)

            if (latestEntry != null) {
                vehicleRepository.updateFuelDefaults(
                    vehicleId,
                    latestEntry.amountPaid,
                    latestEntry.fuelPrice
                )
            } else {
                vehicleRepository.updateFuelDefaults(
                    vehicleId,
                    0.0,
                    0.0)
            }
        }
    }
}
