package com.example.mileagetracker.ui.dashboard

import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.ui.components.tooltip.FGInfoTooltipTone
import com.example.mileagetracker.utils.MileageCalculator
import com.example.mileagetracker.utils.MileageRecoveryState
import com.example.mileagetracker.utils.VehicleStatistics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DashboardTooltipsTest {

    @Test
    fun fullTankUsesGreenTitleOnlyBubble() {
        assertEquals(FGInfoTooltipTone.GREEN, fullTankTooltipContent.tone)
        assertEquals("Full Tank fill", fullTankTooltipContent.title)
        assertEquals("", fullTankTooltipContent.message)
    }

    @Test
    fun switchingBetweenStatsAndFullTankRowsKeepsOnlyTheLatestTooltip() {
        val first = DashboardTooltipKey.FullTank(1)
        val second = DashboardTooltipKey.FullTank(2)
        val average = DashboardTooltipKey.AverageMileage
        val verified = DashboardTooltipKey.LastVerified
        var state = DashboardTooltipState()
        assertNull(state.active)
        for (key in listOf(average, first, second, verified, first)) {
            val previous = state.active
            state = state.toggle(key)
            if (previous != null) state = state.dismiss(previous)
            assertEquals(key, state.active)
        }
        assertNull(state.dismiss(first).active)
    }

    @Test
    fun tappingSameBadgeClosesItAndReopeningRestartsTimeout() {
        val badge = DashboardTooltipKey.FullTank(7)
        val opened = DashboardTooltipState().toggle(badge)
        val closed = opened.toggle(badge)
        assertNull(closed.active)
        val reopened = closed.toggle(badge)
        assertEquals(badge, reopened.active)
        assertEquals(opened.reopenNonce + 1, reopened.reopenNonce)
    }

    @Test
    fun lastVerifiedTooltipMatchesAllFourStates() {
        val awaitingBaseline = lastVerifiedTooltipContent(
            VehicleStatistics(mileageRecoveryState = MileageRecoveryState.GAP_AWAITING_BASELINE)
        )
        assertEquals(FGInfoTooltipTone.AMBER, awaitingBaseline.tone)
        assertEquals("Gap recorded", awaitingBaseline.title)
        assertEquals(
            "Some refuelling information is missing. Fill your tank completely to establish a new mileage baseline.",
            awaitingBaseline.message
        )

        val awaitingVerification = lastVerifiedTooltipContent(
            VehicleStatistics(mileageRecoveryState = MileageRecoveryState.GAP_AWAITING_VERIFICATION)
        )
        assertEquals(FGInfoTooltipTone.BLUE, awaitingVerification.tone)
        assertEquals("First full tank", awaitingVerification.title)
        assertEquals(
            "A new mileage baseline has been established. Your verified mileage will update after your next full-tank refill.",
            awaitingVerification.message
        )

        val verified = lastVerifiedTooltipContent(
            VehicleStatistics(
                lastVerifiedMileage = 18.5,
                mileageRecoveryState = MileageRecoveryState.VERIFIED
            )
        )
        assertEquals(FGInfoTooltipTone.GREEN, verified.tone)
        assertEquals("Verified mileage", verified.title)
        assertEquals(
            "This is your verified mileage, calculated between two full-tank refuelling entries.",
            verified.message
        )

        val unavailable = lastVerifiedTooltipContent(
            VehicleStatistics(mileageRecoveryState = MileageRecoveryState.NO_VERIFIED_MILEAGE)
        )
        assertEquals(FGInfoTooltipTone.GREY, unavailable.tone)
        assertEquals("Mileage not yet available", unavailable.title)
        assertEquals(
            "Record two full-tank refuelling entries to calculate your first verified mileage.",
            unavailable.message
        )
    }

    @Test
    fun averageMileageTooltipUsesGreenOrGreyOnlyAndAppendsGapNote() {
        val noIntervalsWithGap = averageMileageTooltipContent(
            VehicleStatistics(
                averageVerifiedMileage = 0.0,
                hasRefuellingGaps = true,
                mileageRecoveryState = MileageRecoveryState.GAP_AWAITING_BASELINE
            )
        )
        assertEquals(FGInfoTooltipTone.GREY, noIntervalsWithGap.tone)
        assertEquals("Average mileage not yet available", noIntervalsWithGap.title)
        assertEquals(
            "Your average mileage will appear once your first verified mileage interval is completed.",
            noIntervalsWithGap.message
        )

        val validWithoutGap = averageMileageTooltipContent(
            VehicleStatistics(
                averageVerifiedMileage = 19.2,
                hasRefuellingGaps = false,
                mileageRecoveryState = MileageRecoveryState.VERIFIED
            )
        )
        assertEquals(FGInfoTooltipTone.GREEN, validWithoutGap.tone)
        assertEquals("Average mileage", validWithoutGap.title)
        assertEquals(
            "This is the average of all your verified mileage records for this vehicle.",
            validWithoutGap.message
        )

        val validDuringRecoveryWithGap = averageMileageTooltipContent(
            VehicleStatistics(
                averageVerifiedMileage = 19.2,
                hasRefuellingGaps = true,
                mileageRecoveryState = MileageRecoveryState.GAP_AWAITING_VERIFICATION
            )
        )
        assertEquals(FGInfoTooltipTone.GREEN, validDuringRecoveryWithGap.tone)
        assertEquals("Average mileage", validDuringRecoveryWithGap.title)
        assertEquals(
            "This is the average of all your verified mileage records for this vehicle. Intervals affected by refuelling gaps are excluded.",
            validDuringRecoveryWithGap.message
        )
    }

    @Test
    fun heroMileageHelperTextAlignsWithRecoveryState() {
        assertNull(heroMileageHelperText(VehicleStatistics(fuelEntryCount = 0)))
        assertNull(heroMileageHelperText(VehicleStatistics(fuelEntryCount = 2, estimatedMileage = 15.0)))

        assertEquals(
            "Add a Full Tank entry to set a new baseline",
            heroMileageHelperText(
                VehicleStatistics(
                    fuelEntryCount = 2,
                    fullTankCount = 2,
                    mileageRecoveryState = MileageRecoveryState.GAP_AWAITING_BASELINE
                )
            )
        )
        assertEquals(
            "Add 1 more Full Tank entry to calculate mileage",
            heroMileageHelperText(
                VehicleStatistics(
                    fuelEntryCount = 3,
                    fullTankCount = 3,
                    mileageRecoveryState = MileageRecoveryState.GAP_AWAITING_VERIFICATION
                )
            )
        )
        assertEquals(
            "Add 2 Full Tank entries to calculate mileage",
            heroMileageHelperText(
                VehicleStatistics(
                    fuelEntryCount = 1,
                    fullTankCount = 0,
                    mileageRecoveryState = MileageRecoveryState.NO_VERIFIED_MILEAGE
                )
            )
        )
    }

    @Test
    fun recoveryWithoutPriorVerifiedRecordsAndNoFalseRecovery() {
        val entries = listOf(
            FuelEntry(
                id = 1L,
                vehicleId = 1L,
                dateMillis = 1_000L,
                odometerKm = 1000.0,
                fuelQuantity = 10.0,
                fuelPrice = 100.0,
                amountPaid = 1000.0,
                fullTank = true
            ),
            FuelEntry(
                id = 2L,
                vehicleId = 1L,
                dateMillis = 2_000L,
                odometerKm = 1000.0,
                fuelQuantity = 0.0,
                fuelPrice = 100.0,
                amountPaid = 0.0,
                fullTank = true
            )
        )
        val gap = RefuellingGap(
            id = 10L,
            vehicleId = 1L,
            leftFuelEntryId = 1L,
            rightFuelEntryId = null
        )

        val stats = MileageCalculator.calculateStatistics(entries, listOf(gap))
        assertEquals(0.0, stats.lastVerifiedMileage)
        assertEquals(0.0, stats.costPerKm)
        assertEquals(MileageRecoveryState.GAP_AWAITING_VERIFICATION, stats.mileageRecoveryState)
        assertEquals(FGInfoTooltipTone.BLUE, lastVerifiedTooltipContent(stats).tone)
        assertEquals(FGInfoTooltipTone.GREY, averageMileageTooltipContent(stats).tone)
    }
}
