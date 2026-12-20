package com.example.mileagetracker.ui.dashboard

import com.example.mileagetracker.ui.components.tooltip.FGInfoTooltipContent
import com.example.mileagetracker.ui.components.tooltip.FGInfoTooltipTone
import com.example.mileagetracker.utils.MileageRecoveryState
import com.example.mileagetracker.utils.VehicleStatistics

internal sealed interface DashboardTooltipKey {
    data object LastVerified : DashboardTooltipKey
    data object AverageMileage : DashboardTooltipKey
    data class FullTank(val entryId: Long) : DashboardTooltipKey
}

internal data class DashboardTooltipState(
    val active: DashboardTooltipKey? = null,
    val reopenNonce: Int = 0
) {
    fun toggle(key: DashboardTooltipKey): DashboardTooltipState =
        if (active == key) copy(active = null) else DashboardTooltipState(key, reopenNonce + 1)

    fun dismiss(key: DashboardTooltipKey): DashboardTooltipState =
        if (active == key) copy(active = null) else this
}

internal val fullTankTooltipContent = FGInfoTooltipContent(
    tone = FGInfoTooltipTone.GREEN,
    title = "Full Tank fill"
)

internal fun lastVerifiedTooltipContent(stats: VehicleStatistics): FGInfoTooltipContent =
    when (stats.mileageRecoveryState) {
        MileageRecoveryState.GAP_AWAITING_BASELINE -> FGInfoTooltipContent(
            tone = FGInfoTooltipTone.AMBER,
            title = "Gap recorded",
            message = "Some refuelling information is missing. Fill your tank completely to establish a new mileage baseline."
        )
        MileageRecoveryState.GAP_AWAITING_VERIFICATION -> FGInfoTooltipContent(
            tone = FGInfoTooltipTone.BLUE,
            title = "First full tank",
            message = "A new mileage baseline has been established. Your verified mileage will update after your next full-tank refill."
        )
        MileageRecoveryState.VERIFIED -> FGInfoTooltipContent(
            tone = FGInfoTooltipTone.GREEN,
            title = "Verified mileage",
            message = "This is your verified mileage, calculated between two full-tank refuelling entries."
        )
        MileageRecoveryState.NO_VERIFIED_MILEAGE -> FGInfoTooltipContent(
            tone = FGInfoTooltipTone.GREY,
            title = "Mileage not yet available",
            message = "Record two full-tank refuelling entries to calculate your first verified mileage."
        )
    }

internal fun averageMileageTooltipContent(stats: VehicleStatistics): FGInfoTooltipContent =
    if (stats.averageVerifiedMileage > 0.0) {
        val baseMessage = "This is the average of all your verified mileage records for this vehicle."
        val message = if (stats.hasRefuellingGaps) {
            "$baseMessage Intervals affected by refuelling gaps are excluded."
        } else {
            baseMessage
        }
        FGInfoTooltipContent(
            tone = FGInfoTooltipTone.GREEN,
            title = "Average mileage",
            message = message
        )
    } else {
        FGInfoTooltipContent(
            tone = FGInfoTooltipTone.GREY,
            title = "Average mileage not yet available",
            message = "Your average mileage will appear once your first verified mileage interval is completed."
        )
    }

internal fun heroMileageHelperText(stats: VehicleStatistics): String? {
    if (stats.fuelEntryCount <= 0 || stats.estimatedMileage > 0.0) return null
    return when (stats.mileageRecoveryState) {
        MileageRecoveryState.GAP_AWAITING_BASELINE ->
            "Add a Full Tank entry to set a new baseline"
        MileageRecoveryState.GAP_AWAITING_VERIFICATION ->
            "Add 1 more Full Tank entry to calculate mileage"
        MileageRecoveryState.NO_VERIFIED_MILEAGE,
        MileageRecoveryState.VERIFIED -> when (stats.fullTankCount) {
            0 -> "Add 2 Full Tank entries to calculate mileage"
            1 -> "Add 1 more Full Tank entry to calculate mileage"
            else -> "Add Full Tank entries to calculate mileage"
        }
    }
}
