package com.example.mileagetracker.utils

import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.RefuellingGap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MileageCalculatorTest {

    private fun createEntry(
        id: Long,
        odometerKm: Double,
        amountPaid: Double = 50.0,
        fuelPrice: Double = 1.5,
        fuelQuantity: Double = 33.33,
        fullTank: Boolean = true,
        dateMillis: Long = 1000L * id
    ) = FuelEntry(
        id = id,
        vehicleId = 1L,
        dateMillis = dateMillis,
        odometerKm = odometerKm,
        amountPaid = amountPaid,
        fuelPrice = fuelPrice,
        fuelQuantity = fuelQuantity,
        fullTank = fullTank
    )

    @Test
    fun calculateEstimatedMileage_fullTank_returnsCorrectValue() {
        val prev = createEntry(id = 1, odometerKm = 10000.0)
        val current = createEntry(id = 2, odometerKm = 10500.0, fuelQuantity = 25.0, fullTank = true)

        val mileage = MileageCalculator.calculateEstimatedMileage(prev, current)

        assertEquals(20.0, mileage, 0.001)
    }

    @Test
    fun calculateEstimatedMileage_partialTank_returnsZero() {
        val prev = createEntry(id = 1, odometerKm = 10000.0)
        val current = createEntry(id = 2, odometerKm = 10500.0, fuelQuantity = 25.0, fullTank = false)

        val mileage = MileageCalculator.calculateEstimatedMileage(prev, current)

        assertEquals(0.0, mileage, 0.001)
    }

    @Test
    fun calculateEstimatedMileage_zeroOrNegativeDistance_returnsZero() {
        val prev = createEntry(id = 1, odometerKm = 10000.0)
        val current = createEntry(id = 2, odometerKm = 10000.0, fuelQuantity = 25.0, fullTank = true)

        val mileage = MileageCalculator.calculateEstimatedMileage(prev, current)

        assertEquals(0.0, mileage, 0.001)
    }

    @Test
    fun calculateVerifiedMileage_withIntermediatePartials_includesAllFuel() {
        val startFull = createEntry(id = 1, odometerKm = 10000.0, fullTank = true)
        val partial1 = createEntry(id = 2, odometerKm = 10200.0, fuelQuantity = 10.0, fullTank = false)
        val partial2 = createEntry(id = 3, odometerKm = 10400.0, fuelQuantity = 15.0, fullTank = false)
        val endFull = createEntry(id = 4, odometerKm = 10600.0, fuelQuantity = 25.0, fullTank = true)

        val intermediate = listOf(partial1, partial2)
        val mileage = MileageCalculator.calculateVerifiedMileage(startFull, endFull, intermediate)

        assertEquals(12.0, mileage, 0.001)
    }

    @Test
    fun getVerifiedMileageRecords_multipleFullTanks_returnsRecords() {
        val entry1 = createEntry(id = 1, odometerKm = 10000.0, fullTank = true)
        val entry2 = createEntry(id = 2, odometerKm = 10500.0, fuelQuantity = 25.0, fullTank = true)
        val entry3 = createEntry(id = 3, odometerKm = 11100.0, fuelQuantity = 30.0, fullTank = true)

        val records = MileageCalculator.getVerifiedMileageRecords(listOf(entry1, entry2, entry3))

        assertEquals(2, records.size)
        assertEquals(20.0, records[0].mileageKmPerLitre, 0.001)
        assertEquals(500.0, records[0].distanceKm, 0.001)
        assertEquals(25.0, records[0].fuelUsedLitres, 0.001)

        assertEquals(20.0, records[1].mileageKmPerLitre, 0.001)
        assertEquals(600.0, records[1].distanceKm, 0.001)
        assertEquals(30.0, records[1].fuelUsedLitres, 0.001)
    }

    @Test
    fun calculateStatistics_emptyList_returnsDefaultStats() {
        val stats = MileageCalculator.calculateStatistics(emptyList())

        assertEquals(0.0, stats.totalDistance, 0.001)
        assertEquals(0.0, stats.totalSpent, 0.001)
        assertEquals(0.0, stats.fuelConsumed, 0.001)
        assertEquals(0.0, stats.costPerKm, 0.001)
        assertEquals(0, stats.fuelEntryCount)
    }

    @Test
    fun calculateStatistics_validEntries_calculatesAllMetricsCorrectly() {
        val e1 = createEntry(id = 1, odometerKm = 10000.0, amountPaid = 50.0, fuelQuantity = 25.0, fullTank = true, dateMillis = 1000L)
        val e2 = createEntry(id = 2, odometerKm = 10500.0, amountPaid = 60.0, fuelQuantity = 30.0, fullTank = true, dateMillis = 2000L)

        val stats = MileageCalculator.calculateStatistics(listOf(e1, e2))

        assertEquals(500.0, stats.totalDistance, 0.001)
        assertEquals(110.0, stats.totalSpent, 0.001)
        assertEquals(55.0, stats.fuelConsumed, 0.001)
        assertEquals(60.0 / 500.0, stats.costPerKm, 0.001)
        assertEquals(2, stats.fuelEntryCount)
        assertEquals(2, stats.fullTankCount)
        assertEquals(2000L, stats.lastRefuelDate)
        assertEquals(60.0, stats.lastRefuelCost, 0.001)
        assertEquals(30.0, stats.lastRefuelLitres, 0.001)
        assertTrue(stats.lastRefuelFullTank)
        assertEquals(10500.0, stats.lastOdometerKm, 0.001)
    }

    @Test
    fun calculateStatistics_usesOdometerForMileageAndDateForLastRefuel() {
        val first = createEntry(id = 1, odometerKm = 1000.0)
        val partial = createEntry(id = 2, odometerKm = 1100.0, fuelQuantity = 5.0, fullTank = false)
        val secondFull = createEntry(id = 3, odometerKm = 1300.0, fuelQuantity = 15.0)
        val thirdFull = createEntry(id = 4, odometerKm = 1500.0, fuelQuantity = 20.0, dateMillis = 2500L)

        val stats = MileageCalculator.calculateStatistics(listOf(thirdFull, partial, secondFull, first))

        assertEquals(10.0, stats.estimatedMileage)
        assertEquals(10.0, stats.lastVerifiedMileage)
        assertEquals(12.5, stats.averageVerifiedMileage)
        assertEquals(3000L, stats.lastRefuelDate)
        assertEquals(1300.0, stats.lastOdometerKm)
    }

    private fun createGap(
        id: Long,
        leftFuelEntryId: Long?,
        rightFuelEntryId: Long?,
        associatedFuelEntryId: Long? = null
    ) = RefuellingGap(
        id = id,
        vehicleId = 1L,
        leftFuelEntryId = leftFuelEntryId,
        rightFuelEntryId = rightFuelEntryId,
        associatedFuelEntryId = associatedFuelEntryId
    )

    @Test
    fun calculateStatistics_section5Fixture_matchesExpectedVerifiedAndCostPerKm() {
        val e1 = createEntry(id = 1, odometerKm = 10000.0, amountPaid = 500.0, fuelPrice = 100.0, fuelQuantity = 5.0, fullTank = true, dateMillis = 1000L)
        val e2 = createEntry(id = 2, odometerKm = 10250.0, amountPaid = 500.0, fuelPrice = 100.0, fuelQuantity = 5.0, fullTank = true, dateMillis = 2000L)
        val gap = createGap(id = 10, leftFuelEntryId = 2L, rightFuelEntryId = 3L)
        val e3 = createEntry(id = 3, odometerKm = 10400.0, amountPaid = 300.0, fuelPrice = 100.0, fuelQuantity = 3.0, fullTank = false, dateMillis = 3000L)
        val e4 = createEntry(id = 4, odometerKm = 10600.0, amountPaid = 400.0, fuelPrice = 100.0, fuelQuantity = 4.0, fullTank = true, dateMillis = 4000L)
        val e5 = createEntry(id = 5, odometerKm = 10700.0, amountPaid = 200.0, fuelPrice = 100.0, fuelQuantity = 2.0, fullTank = false, dateMillis = 5000L)
        val e6 = createEntry(id = 6, odometerKm = 10900.0, amountPaid = 400.0, fuelPrice = 100.0, fuelQuantity = 4.0, fullTank = true, dateMillis = 6000L)

        val entries = listOf(e1, e2, e3, e4, e5, e6)
        val records = MileageCalculator.getVerifiedMileageRecords(entries, listOf(gap))
        assertEquals(2, records.size)
        assertEquals(1L to 2L, records[0].startEntryId to records[0].endEntryId)
        assertEquals(50.0, records[0].mileageKmPerLitre, 0.001)
        assertEquals(4L to 6L, records[1].startEntryId to records[1].endEntryId)
        assertEquals(50.0, records[1].mileageKmPerLitre, 0.001)

        val stats = MileageCalculator.calculateStatistics(entries, listOf(gap))
        assertEquals(50.0, stats.lastVerifiedMileage, 0.001)
        assertEquals(50.0, stats.averageVerifiedMileage, 0.001)
        assertEquals(2.0, stats.costPerKm, 0.001)
        assertEquals(900.0, stats.totalDistance, 0.001)
        assertEquals(2300.0, stats.totalSpent, 0.001)
        assertEquals(23.0, stats.fuelConsumed, 0.001)
        assertEquals(6000L, stats.lastVerifiedDateMillis)
        assertTrue(stats.hasRefuellingGaps)
        assertEquals(MileageRecoveryState.VERIFIED, stats.mileageRecoveryState)
    }

    @Test
    fun getVerifiedMileageRecords_retrospectiveOverlappingAndRepeatedGaps_excludesAffectedOnce() {
        val e1 = createEntry(id = 1, odometerKm = 1000.0, fuelQuantity = 10.0, fullTank = true)
        val e2 = createEntry(id = 2, odometerKm = 1200.0, fuelQuantity = 10.0, fullTank = true) // 20 km/L
        val e3 = createEntry(id = 3, odometerKm = 1350.0, fuelQuantity = 5.0, fullTank = false)
        val e4 = createEntry(id = 4, odometerKm = 1600.0, fuelQuantity = 15.0, fullTank = true) // excluded by gaps
        val e5 = createEntry(id = 5, odometerKm = 1800.0, fuelQuantity = 10.0, fullTank = true) // baseline
        val e6 = createEntry(id = 6, odometerKm = 2100.0, fuelQuantity = 15.0, fullTank = true) // 20 km/L

        val gaps = listOf(
            createGap(id = 1, leftFuelEntryId = 2L, rightFuelEntryId = 3L),
            createGap(id = 2, leftFuelEntryId = 2L, rightFuelEntryId = 3L),
            createGap(id = 3, leftFuelEntryId = 3L, rightFuelEntryId = 4L)
        )

        val records = MileageCalculator.getVerifiedMileageRecords(listOf(e1, e2, e3, e4, e5, e6), gaps)
        assertEquals(listOf(1L to 2L, 4L to 5L, 5L to 6L), records.map { it.startEntryId to it.endEntryId })
        assertEquals(20.0, MileageCalculator.calculateAverageVerifiedMileage(listOf(e1, e2, e3, e4, e5, e6), gaps), 0.001)
    }

    @Test
    fun getVerifiedMileageRecords_edgeGapsAndStandaloneEmptyHistory_behaveCorrectly() {
        val emptyWithGap = MileageCalculator.calculateStatistics(
            entries = emptyList(),
            gaps = listOf(createGap(id = 1, leftFuelEntryId = null, rightFuelEntryId = null))
        )
        assertTrue(emptyWithGap.hasRefuellingGaps)
        assertEquals(MileageRecoveryState.GAP_AWAITING_BASELINE, emptyWithGap.mileageRecoveryState)
        assertEquals(0.0, emptyWithGap.lastVerifiedMileage, 0.001)
        assertNull(emptyWithGap.lastVerifiedDateMillis)

        val e1 = createEntry(id = 1, odometerKm = 1000.0, fuelQuantity = 10.0, fullTank = true, dateMillis = 1000L)
        val e2 = createEntry(id = 2, odometerKm = 1200.0, fuelQuantity = 10.0, fullTank = true, dateMillis = 2000L)
        val beforeFirstGap = createGap(id = 2, leftFuelEntryId = null, rightFuelEntryId = 1L)
        val afterLastGap = createGap(id = 3, leftFuelEntryId = 2L, rightFuelEntryId = null)

        val beforeStats = MileageCalculator.calculateStatistics(listOf(e1, e2), listOf(beforeFirstGap))
        assertEquals(20.0, beforeStats.lastVerifiedMileage, 0.001)
        assertEquals(MileageRecoveryState.VERIFIED, beforeStats.mileageRecoveryState)

        val afterStats = MileageCalculator.calculateStatistics(listOf(e1, e2), listOf(afterLastGap))
        assertEquals(20.0, afterStats.lastVerifiedMileage, 0.001)
        assertEquals(2000L, afterStats.lastVerifiedDateMillis)
        assertEquals(MileageRecoveryState.GAP_AWAITING_BASELINE, afterStats.mileageRecoveryState)
    }

    @Test
    fun calculateStatistics_recoveryStates_handleNoPriorHistoryAndInvalidSecondFullTank() {
        val e1 = createEntry(id = 1, odometerKm = 1000.0, fuelQuantity = 10.0, fullTank = true)
        val gap = createGap(id = 1, leftFuelEntryId = 1L, rightFuelEntryId = null)
        val awaitingBaseline = MileageCalculator.calculateStatistics(listOf(e1), listOf(gap))
        assertEquals(MileageRecoveryState.GAP_AWAITING_BASELINE, awaitingBaseline.mileageRecoveryState)
        assertEquals(0.0, awaitingBaseline.lastVerifiedMileage, 0.001)

        val e2 = createEntry(id = 2, odometerKm = 1200.0, fuelQuantity = 10.0, fullTank = true)
        val awaitingVerification = MileageCalculator.calculateStatistics(listOf(e1, e2), listOf(gap))
        assertEquals(MileageRecoveryState.GAP_AWAITING_VERIFICATION, awaitingVerification.mileageRecoveryState)
        assertEquals(0.0, awaitingVerification.lastVerifiedMileage, 0.001)

        // Equal odometer second full tank cannot produce a valid interval -> must not falsely report VERIFIED
        val e3EqualOdo = createEntry(id = 3, odometerKm = 1200.0, fuelQuantity = 5.0, fullTank = true)
        val invalidSecond = MileageCalculator.calculateStatistics(listOf(e1, e2, e3EqualOdo), listOf(gap))
        assertEquals(MileageRecoveryState.GAP_AWAITING_VERIFICATION, invalidSecond.mileageRecoveryState)
        assertEquals(0.0, invalidSecond.lastVerifiedMileage, 0.001)
    }

    @Test
    fun getVerifiedMileageRecords_excludesInvalidQuantitiesAndZeroDistance() {
        val e1 = createEntry(id = 1, odometerKm = 1000.0, fuelQuantity = 10.0, fullTank = true)
        val e2ZeroQty = createEntry(id = 2, odometerKm = 1200.0, fuelQuantity = 0.0, fullTank = true)
        val e3EqualOdo = createEntry(id = 3, odometerKm = 1200.0, fuelQuantity = 10.0, fullTank = true)
        val e4Valid = createEntry(id = 4, odometerKm = 1400.0, fuelQuantity = 10.0, fullTank = true)

        val records = MileageCalculator.getVerifiedMileageRecords(listOf(e1, e2ZeroQty, e3EqualOdo, e4Valid))
        assertEquals(listOf(3L to 4L), records.map { it.startEntryId to it.endEntryId })
        assertEquals(20.0, records.single().mileageKmPerLitre, 0.001)
    }

    @Test
    fun detectMileageAnomalies_requiresAtLeastFivePrecedingValidIntervals() {
        // 5 full tanks -> 4 intervals before candidate -> should not trigger
        val entries = (1..5).map { idx ->
            createEntry(id = idx.toLong(), odometerKm = 1000.0 * idx, fuelQuantity = 50.0, fullTank = true) // 20 km/L each
        }
        val candidate = createEntry(id = 0L, odometerKm = 6000.0, fuelQuantity = 10.0, fullTank = true) // 100 km/L

        val anomalies = MileageCalculator.detectMileageAnomalies(entries, candidate)
        assertTrue(anomalies.isEmpty())
    }

    @Test
    fun detectMileageAnomalies_oddAndEvenMedians_andExact40PercentBoundary() {
        // 6 full tanks -> 5 preceding valid intervals: 18, 19, 20, 21, 22 km/L -> median = 20.0
        val mileages = listOf(18.0, 19.0, 20.0, 21.0, 22.0)
        val oddBaseline = mutableListOf(createEntry(id = 1, odometerKm = 1000.0, fuelQuantity = 10.0, fullTank = true))
        mileages.forEachIndexed { i, m ->
            oddBaseline += createEntry(
                id = (i + 2).toLong(),
                odometerKm = 1000.0 + (i + 1) * 200.0,
                fuelQuantity = 200.0 / m,
                fullTank = true
            )
        }

        // Exact +40% (28.0 km/L) and exact -40% (12.0 km/L) must NOT trigger
        val exactHigh = createEntry(id = 0L, odometerKm = 2200.0, fuelQuantity = 200.0 / 28.0, fullTank = true)
        val exactLow = createEntry(id = 0L, odometerKm = 2200.0, fuelQuantity = 200.0 / 12.0, fullTank = true)
        assertTrue(MileageCalculator.detectMileageAnomalies(oddBaseline, exactHigh).isEmpty())
        assertTrue(MileageCalculator.detectMileageAnomalies(oddBaseline, exactLow).isEmpty())

        // Strictly > 40% in both directions must trigger
        val tooHigh = createEntry(id = 0L, odometerKm = 2200.0, fuelQuantity = 200.0 / 28.1, fullTank = true)
        val tooLow = createEntry(id = 0L, odometerKm = 2200.0, fuelQuantity = 200.0 / 11.9, fullTank = true)
        val highResult = MileageCalculator.detectMileageAnomalies(oddBaseline, tooHigh)
        val lowResult = MileageCalculator.detectMileageAnomalies(oddBaseline, tooLow)
        assertEquals(1, highResult.size)
        assertEquals(20.0, highResult.single().baselineMedianKmPerLitre, 0.001)
        assertTrue(highResult.single().relativeDeviation > 0.40)
        assertEquals(1, lowResult.size)
        assertEquals(20.0, lowResult.single().baselineMedianKmPerLitre, 0.001)
        assertTrue(lowResult.single().relativeDeviation > 0.40)

        // 6 preceding valid intervals (even count): 18, 19, 20, 22, 23, 24 -> median = (20 + 22)/2 = 21.0
        val evenBaseline = listOf(
            createEntry(id = 1, odometerKm = 1000.0, fuelQuantity = 10.0, fullTank = true),
            createEntry(id = 2, odometerKm = 1200.0, fuelQuantity = 200.0 / 18.0, fullTank = true),
            createEntry(id = 3, odometerKm = 1400.0, fuelQuantity = 200.0 / 19.0, fullTank = true),
            createEntry(id = 4, odometerKm = 1600.0, fuelQuantity = 200.0 / 20.0, fullTank = true),
            createEntry(id = 5, odometerKm = 1800.0, fuelQuantity = 200.0 / 22.0, fullTank = true),
            createEntry(id = 6, odometerKm = 2000.0, fuelQuantity = 200.0 / 23.0, fullTank = true),
            createEntry(id = 7, odometerKm = 2200.0, fuelQuantity = 200.0 / 24.0, fullTank = true)
        )
        // 21.0 * 1.40 = 29.4 (exact -> no trigger); 29.5 -> trigger
        val evenExact = createEntry(id = 0L, odometerKm = 2400.0, fuelQuantity = 200.0 / 29.4, fullTank = true)
        val evenTrigger = createEntry(id = 0L, odometerKm = 2400.0, fuelQuantity = 200.0 / 29.5, fullTank = true)
        assertTrue(MileageCalculator.detectMileageAnomalies(evenBaseline, evenExact).isEmpty())
        val evenAnomalies = MileageCalculator.detectMileageAnomalies(evenBaseline, evenTrigger)
        assertEquals(1, evenAnomalies.size)
        assertEquals(21.0, evenAnomalies.single().baselineMedianKmPerLitre, 0.001)
    }

    @Test
    fun detectMileageAnomalies_excludesGapAffectedHistoryAndDetectsRetrospectiveEdit() {
        // 6 entries -> 5 intervals, but one is gap-affected, leaving only 4 valid preceding intervals
        val entries = (1..6).map { idx ->
            createEntry(id = idx.toLong(), odometerKm = 1000.0 * idx, fuelQuantity = 50.0, fullTank = true)
        }
        val gap = createGap(id = 1, leftFuelEntryId = 2L, rightFuelEntryId = 3L)
        val candidate = createEntry(id = 0L, odometerKm = 7000.0, fuelQuantity = 10.0, fullTank = true)
        assertTrue(MileageCalculator.detectMileageAnomalies(entries, candidate, listOf(gap)).isEmpty())

        // Without gap, editing entry 7 (completing 6th interval) from 20 km/L to 50 km/L triggers anomaly
        val sevenEntries = entries + createEntry(id = 7L, odometerKm = 7000.0, fuelQuantity = 50.0, fullTank = true)
        val edited = sevenEntries.last().copy(fuelQuantity = 20.0) // 1000 / 20 = 50 km/L vs median 20 km/L
        val editAnomalies = MileageCalculator.detectMileageAnomalies(sevenEntries, edited)
        assertEquals(1, editAnomalies.size)
        assertEquals(6L to 7L, editAnomalies.single().interval.startEntryId to editAnomalies.single().interval.endEntryId)
        assertFalse(editAnomalies.single().interval.mileageKmPerLitre.isNaN())
    }

    @Test
    fun calculateStatistics_flagsTrailingGapOnlyWhenUnclosedAfterLastEntry() {
        val entries = listOf(
            createEntry(id = 1L, odometerKm = 1000.0, fuelQuantity = 10.0, fullTank = true),
            createEntry(id = 2L, odometerKm = 1200.0, fuelQuantity = 10.0, fullTank = true)
        )
        val historicalGap = createGap(id = 1L, leftFuelEntryId = 1L, rightFuelEntryId = 2L)
        assertFalse(MileageCalculator.calculateStatistics(entries, listOf(historicalGap)).hasTrailingGap)

        val trailingGap = createGap(id = 2L, leftFuelEntryId = 2L, rightFuelEntryId = null)
        assertTrue(MileageCalculator.calculateStatistics(entries, listOf(trailingGap)).hasTrailingGap)

        // Adding a newer fill resolves the one-sided after-gap into a historical gap.
        val newerFill = createEntry(id = 3L, odometerKm = 1500.0, fuelQuantity = 15.0, fullTank = true)
        assertFalse(MileageCalculator.calculateStatistics(entries + newerFill, listOf(trailingGap)).hasTrailingGap)

        // Before-first gap is never a trailing gap.
        val beforeFirstGap = createGap(id = 3L, leftFuelEntryId = null, rightFuelEntryId = 1L)
        assertFalse(MileageCalculator.calculateStatistics(entries, listOf(beforeFirstGap)).hasTrailingGap)

        // Standalone gap with no entries has no last entry to trail.
        val standaloneGap = createGap(id = 4L, leftFuelEntryId = null, rightFuelEntryId = null)
        assertFalse(MileageCalculator.calculateStatistics(emptyList(), listOf(standaloneGap)).hasTrailingGap)
    }
}
