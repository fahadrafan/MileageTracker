package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.domain.model.GapPlacementReview
import com.example.mileagetracker.domain.model.VehicleType

enum class FuelEntryWarningKind {
    UNUSUAL_VALUES,
    RETROSPECTIVE_INSERT
}

data class FuelEntryWarning(
    val kind: FuelEntryWarningKind,
    val title: String,
    val message: String
)

data class FuelEntryUiState(
    val refillDateText: String = "",
    val odometer: String = "",
    val lastOdometer: String = "",
    val amountPaid: String = "",
    val fuelPrice: String = "",
    val fuelQuantity: String = "",
    val fullTank: Boolean = false,
    val saveSuccessful: Boolean = false,
    val vehicleType: VehicleType = VehicleType.CAR,
    val dateError: String? = null,
    val odometerError: String? = null,
    val fuelQuantityError: String? = null,
    val amountPaidError: String? = null,
    val fuelPriceError: String? = null,
    val chronologyError: String? = null,
    val odometerWarning: String? = null,
    val amountPaidWarning: String? = null,
    val fuelPriceWarning: String? = null,
    val fuelQuantityWarning: String? = null,
    val saveWarning: FuelEntryWarning? = null,
    val gapPlacementReview: GapPlacementReview? = null
)
