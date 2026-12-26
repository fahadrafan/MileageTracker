package com.example.mileagetracker.ui.dashboard

import com.example.mileagetracker.domain.model.Vehicle
import com.example.mileagetracker.utils.VehicleStatistics
import com.example.mileagetracker.domain.model.FuelEntry

data class DashboardUiState(
    val vehicles: List<Vehicle> = emptyList(),
    val selectedVehicle: Vehicle? = null,
    val statistics: VehicleStatistics = VehicleStatistics(),
    val recentEntries: List<FuelEntry> = emptyList(),
    val vehicleMileageMap: Map<Long, Double> = emptyMap(),
    val vehiclesWithFuelEntries: Set<Long> = emptySet(),
    val vehicleValidationError: String? = null,
    val vehicleSaveSuccessful: Boolean = false,
    val vehicleDeletionFailed: Boolean = false,
    val vehicleDeletionSuccessful: Boolean = false,
)
