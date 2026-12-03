package com.example.mileagetracker.utils

import com.example.mileagetracker.domain.model.FuelEntry
import kotlin.test.Test
import kotlin.test.assertEquals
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
        assertEquals(110.0 / 500.0, stats.costPerKm, 0.001)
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
}
