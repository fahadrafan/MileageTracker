package com.example.mileagetracker.utils

enum class MileageRecoveryState {
    NO_VERIFIED_MILEAGE,
    VERIFIED,
    GAP_AWAITING_BASELINE,
    GAP_AWAITING_VERIFICATION
}

data class VehicleStatistics(
    val estimatedMileage: Double = 0.0,
    val lastVerifiedMileage: Double = 0.0,
    val averageVerifiedMileage: Double = 0.0,
    val totalDistance: Double = 0.0,
    val fuelConsumed: Double = 0.0,
    val totalSpent: Double = 0.0,
    val costPerKm: Double = 0.0,
    val fuelEntryCount: Int = 0,
    val fullTankCount: Int = 0,
    val lastRefuelDate: Long = 0L,
    val lastVerifiedDateMillis: Long? = null,
    val lastRefuelCost: Double = 0.0,
    val lastRefuelLitres: Double = 0.0,
    val lastRefuelFullTank: Boolean = false,
    val lastOdometerKm: Double = 0.0,
    val hasRefuellingGaps: Boolean = false,
    val hasTrailingGap: Boolean = false,
    val mileageRecoveryState: MileageRecoveryState = MileageRecoveryState.NO_VERIFIED_MILEAGE
)
