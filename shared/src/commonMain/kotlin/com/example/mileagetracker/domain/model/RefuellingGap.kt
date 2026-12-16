package com.example.mileagetracker.domain.model

/** A user-declared break in the known refuelling history. */
data class RefuellingGap(
    val id: Long = 0,
    val vehicleId: Long,
    val leftFuelEntryId: Long? = null,
    val rightFuelEntryId: Long? = null,
    val associatedFuelEntryId: Long? = null,
    val dateMillis: Long? = null,
    val startOdometerKm: Double? = null,
    val endOdometerKm: Double? = null,
    val reason: RefuellingGapReason? = null,
    val notes: String? = null
)

enum class RefuellingGapReason {
    FORGOT_TO_RECORD,
    VEHICLE_USED_BY_SOMEONE_ELSE,
    SERVICING,
    OTHER
}
