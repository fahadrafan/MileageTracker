package com.example.mileagetracker.utils

import com.example.mileagetracker.domain.fuel.GapNeighbours
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.RefuellingGap
import kotlin.math.abs

data class VerifiedMileageResult(
    val startOdometer: Double,
    val endOdometer: Double,
    val distanceKm: Double,
    val fuelUsedLitres: Double,
    val mileageKmPerLitre: Double,
    val costPaid: Double,
    val startEntryId: Long,
    val endEntryId: Long,
    val endDateMillis: Long
)

data class MileageAnomalyCandidate(
    val interval: VerifiedMileageResult,
    val baselineMedianKmPerLitre: Double,
    val relativeDeviation: Double
)

private data class IndexedFuelEntry(
    val index: Int,
    val entry: FuelEntry
)

object MileageCalculator {

    fun calculateEstimatedMileage(
        previousEntry: FuelEntry,
        currentEntry: FuelEntry
    ): Double {
        if (!currentEntry.fullTank) return 0.0
        val distance = currentEntry.odometerKm - previousEntry.odometerKm
        if (!distance.isFinite() || distance <= 0) return 0.0
        if (!currentEntry.fuelQuantity.isFinite() || currentEntry.fuelQuantity <= 0) return 0.0
        return distance / currentEntry.fuelQuantity
    }

    fun calculateVerifiedMileage(
        startFullTank: FuelEntry,
        endFullTank: FuelEntry,
        intermediateEntries: List<FuelEntry>
    ): Double {
        val distance = endFullTank.odometerKm - startFullTank.odometerKm
        if (!distance.isFinite() || distance <= 0) return 0.0
        val totalFuelUsed = intermediateEntries.sumOf { it.fuelQuantity } + endFullTank.fuelQuantity
        if (!totalFuelUsed.isFinite() || totalFuelUsed <= 0) return 0.0
        return distance / totalFuelUsed
    }

    /** Returns only finite, positive full-to-full intervals not crossed by a declared gap. */
    fun getVerifiedMileageRecords(
        entries: List<FuelEntry>,
        gaps: List<RefuellingGap> = emptyList()
    ): List<VerifiedMileageResult> {
        if (entries.size < 2) return emptyList()

        val ordered = entries
            .sortedWith(compareBy<FuelEntry> { it.odometerKm }.thenBy { it.id })
            .mapIndexed { index, entry -> IndexedFuelEntry(index, entry) }
        val indexById = ordered.associate { it.entry.id to it.index }
        val gapsBeforeEntry = mutableMapOf<Long, MutableList<RefuellingGap>>()
        val gapsAfterEntry = mutableMapOf<Long, MutableList<RefuellingGap>>()
        val gapsBeforeFirst = mutableListOf<RefuellingGap>()

        gaps.forEach { gap ->
            val rightIndex = gap.rightFuelEntryId?.let(indexById::get)
            val leftIndex = gap.leftFuelEntryId?.let(indexById::get)
            when {
                rightIndex != null -> gapsBeforeEntry.getOrPut(gap.rightFuelEntryId!!) { mutableListOf() }.add(gap)
                leftIndex != null -> gapsAfterEntry.getOrPut(gap.leftFuelEntryId!!) { mutableListOf() }.add(gap)
                ordered.isNotEmpty() -> gapsBeforeFirst += gap
            }
        }
        gapsBeforeEntry.values.forEach { it.sortBy(RefuellingGap::id) }
        gapsAfterEntry.values.forEach { it.sortBy(RefuellingGap::id) }
        gapsBeforeFirst.sortBy(RefuellingGap::id)

        val results = mutableListOf<VerifiedMileageResult>()
        var startFullTank: IndexedFuelEntry? = null
        val intermediateEntries = mutableListOf<FuelEntry>()

        ordered.forEach { indexed ->
            if (indexed.index == 0) {
                gapsBeforeFirst.forEach {
                    startFullTank = null
                    intermediateEntries.clear()
                }
            }
            gapsBeforeEntry[indexed.entry.id].orEmpty().forEach {
                startFullTank = null
                intermediateEntries.clear()
            }

            val entry = indexed.entry
            if (entry.fullTank) {
                val start = startFullTank
                if (start != null && !crossesUnresolvedGap(start.index, indexed.index, gaps, indexById)) {
                    val intervalEntries = intermediateEntries + entry
                    val distance = entry.odometerKm - start.entry.odometerKm
                    val litres = intervalEntries.sumOf { it.fuelQuantity }
                    val cost = intervalEntries.sumOf { it.amountPaid }
                    val validPurchases = intervalEntries.all {
                        it.fuelQuantity.isFinite() && it.fuelQuantity > 0.0 &&
                            it.amountPaid.isFinite() && it.amountPaid >= 0.0 &&
                            it.fuelPrice.isFinite() && it.fuelPrice > 0.0
                    }
                    val mileage = if (distance.isFinite() && distance > 0.0 &&
                        litres.isFinite() && litres > 0.0 && validPurchases
                    ) distance / litres else 0.0

                    if (mileage.isFinite() && mileage > 0.0 && cost.isFinite()) {
                        results += VerifiedMileageResult(
                            startOdometer = start.entry.odometerKm,
                            endOdometer = entry.odometerKm,
                            distanceKm = distance,
                            fuelUsedLitres = litres,
                            mileageKmPerLitre = mileage,
                            costPaid = cost,
                            startEntryId = start.entry.id,
                            endEntryId = entry.id,
                            endDateMillis = entry.dateMillis
                        )
                    }
                }
                startFullTank = indexed
                intermediateEntries.clear()
            } else if (startFullTank != null) {
                intermediateEntries += entry
            }

            gapsAfterEntry[entry.id].orEmpty().forEach {
                startFullTank = null
                intermediateEntries.clear()
            }
        }
        return results
    }

    fun calculateAverageVerifiedMileage(
        entries: List<FuelEntry>,
        gaps: List<RefuellingGap> = emptyList()
    ): Double {
        val records = getVerifiedMileageRecords(entries, gaps)
        return records.map { it.mileageKmPerLitre }.average().takeIf { it.isFinite() } ?: 0.0
    }

    fun calculateStatistics(
        entries: List<FuelEntry>,
        gaps: List<RefuellingGap> = emptyList()
    ): VehicleStatistics {
        val sortedEntries = entries.sortedWith(compareBy<FuelEntry> { it.odometerKm }.thenBy { it.id })
        val latestEntry = entries.maxByOrNull { it.dateMillis }
        val totalSpent = entries.sumOf { it.amountPaid }
        val fuelPurchased = entries.sumOf { it.fuelQuantity }
        val totalDistance = if (sortedEntries.size >= 2) {
            maxOf(0.0, sortedEntries.last().odometerKm - sortedEntries.first().odometerKm)
        } else {
            0.0
        }

        val verifiedRecords = getVerifiedMileageRecords(entries, gaps)
        val lastRecord = verifiedRecords.lastOrNull()
        val verifiedDistance = verifiedRecords.sumOf { it.distanceKm }
        val verifiedCost = verifiedRecords.sumOf { it.costPaid }
        val costPerKm = if (verifiedDistance.isFinite() && verifiedDistance > 0.0 && verifiedCost.isFinite()) {
            verifiedCost / verifiedDistance
        } else {
            0.0
        }

        val recoveryState = recoveryState(entries, gaps, verifiedRecords)
        val lastOrderedId = sortedEntries.lastOrNull()?.id
        val hasTrailingGap = if (lastOrderedId == null || gaps.isEmpty()) {
            false
        } else {
            val neighbours = GapNeighbours(sortedEntries)
            gaps.any { gap ->
                val resolved = neighbours.resolve(gap)
                resolved.leftFuelEntryId == lastOrderedId && resolved.rightFuelEntryId == null
            }
        }

        return VehicleStatistics(
            estimatedMileage = lastRecord?.mileageKmPerLitre ?: 0.0,
            lastVerifiedMileage = lastRecord?.mileageKmPerLitre ?: 0.0,
            averageVerifiedMileage = verifiedRecords.map { it.mileageKmPerLitre }.average()
                .takeIf { it.isFinite() } ?: 0.0,
            totalDistance = totalDistance,
            fuelConsumed = fuelPurchased,
            totalSpent = totalSpent,
            costPerKm = costPerKm,
            fuelEntryCount = entries.size,
            fullTankCount = entries.count { it.fullTank },
            lastRefuelDate = latestEntry?.dateMillis ?: 0L,
            lastVerifiedDateMillis = lastRecord?.endDateMillis,
            lastRefuelCost = latestEntry?.amountPaid ?: 0.0,
            lastRefuelLitres = latestEntry?.fuelQuantity ?: 0.0,
            lastRefuelFullTank = latestEntry?.fullTank ?: false,
            lastOdometerKm = latestEntry?.odometerKm ?: 0.0,
            hasRefuellingGaps = gaps.isNotEmpty(),
            hasTrailingGap = hasTrailingGap,
            mileageRecoveryState = recoveryState
        )
    }

    private fun crossesUnresolvedGap(
        intervalStartIndex: Int,
        intervalEndIndex: Int,
        gaps: List<RefuellingGap>,
        indexById: Map<Long, Int>
    ): Boolean = gaps.any { gap ->
        val leftIndex = gap.leftFuelEntryId?.let(indexById::get)
        val rightIndex = gap.rightFuelEntryId?.let(indexById::get)
        leftIndex != null && rightIndex != null &&
            intervalStartIndex < rightIndex && intervalEndIndex > leftIndex
    }

    private fun recoveryState(
        entries: List<FuelEntry>,
        gaps: List<RefuellingGap>,
        records: List<VerifiedMileageResult>
    ): MileageRecoveryState {
        if (gaps.isEmpty()) {
            return if (records.isEmpty()) MileageRecoveryState.NO_VERIFIED_MILEAGE
            else MileageRecoveryState.VERIFIED
        }

        val ordered = entries.sortedWith(compareBy<FuelEntry> { it.odometerKm }.thenBy { it.id })
        val indexById = ordered.mapIndexed { index, entry -> entry.id to index }.toMap()
        val latestGapPosition = gaps.maxOf { gap ->
            val rightIndex = gap.rightFuelEntryId?.let(indexById::get)
            val leftIndex = gap.leftFuelEntryId?.let(indexById::get)
            when {
                rightIndex != null -> rightIndex - 0.5
                leftIndex != null -> leftIndex + 0.5
                else -> -0.5
            }
        }
        val hasValidIntervalAfterGap = records.any { record ->
            (indexById[record.endEntryId]?.toDouble() ?: Double.NEGATIVE_INFINITY) > latestGapPosition
        }
        if (hasValidIntervalAfterGap) return MileageRecoveryState.VERIFIED

        val fullTanksAfterGap = ordered.count { entry ->
            entry.fullTank && indexById.getValue(entry.id).toDouble() > latestGapPosition
        }
        return if (fullTanksAfterGap == 0) MileageRecoveryState.GAP_AWAITING_BASELINE
        else MileageRecoveryState.GAP_AWAITING_VERIFICATION
    }

    /**
     * Detects valid intervals affected by [candidateEntry] whose mileage deviates by strictly
     * more than 40% from the median of at least five strictly preceding valid intervals.
     */
    fun detectMileageAnomalies(
        existingEntries: List<FuelEntry>,
        candidateEntry: FuelEntry,
        gaps: List<RefuellingGap> = emptyList()
    ): List<MileageAnomalyCandidate> {
        val syntheticId = if (candidateEntry.id != 0L) {
            candidateEntry.id
        } else {
            (existingEntries.minOfOrNull { it.id }?.coerceAtMost(0L) ?: 0L) - 1L
        }
        val effectiveCandidate = candidateEntry.copy(id = syntheticId)
        val simulatedEntries = if (candidateEntry.id != 0L && existingEntries.any { it.id == candidateEntry.id }) {
            existingEntries.map { if (it.id == candidateEntry.id) effectiveCandidate else it }
        } else {
            existingEntries + effectiveCandidate
        }

        val ordered = simulatedEntries.sortedWith(compareBy<FuelEntry> { it.odometerKm }.thenBy { it.id })
        val indexById = ordered.mapIndexed { index, entry -> entry.id to index }.toMap()
        val candidateIndex = indexById[effectiveCandidate.id] ?: return emptyList()

        val allRecords = getVerifiedMileageRecords(simulatedEntries, gaps)
        if (allRecords.size < MIN_ANOMALY_BASELINE_RECORDS + 1) return emptyList()

        return allRecords.mapIndexedNotNull { index, record ->
            val startIndex = indexById[record.startEntryId] ?: return@mapIndexedNotNull null
            val endIndex = indexById[record.endEntryId] ?: return@mapIndexedNotNull null
            if (candidateIndex !in startIndex..endIndex) return@mapIndexedNotNull null

            val preceding = allRecords.subList(0, index)
            if (preceding.size < MIN_ANOMALY_BASELINE_RECORDS) return@mapIndexedNotNull null

            val median = medianOf(preceding.map { it.mileageKmPerLitre })
            if (!median.isFinite() || median <= 0.0) return@mapIndexedNotNull null

            val deviation = abs(record.mileageKmPerLitre - median) / median
            if (deviation.isFinite() && deviation > ANOMALY_DEVIATION_THRESHOLD) {
                MileageAnomalyCandidate(
                    interval = record,
                    baselineMedianKmPerLitre = median,
                    relativeDeviation = deviation
                )
            } else {
                null
            }
        }
    }

    private fun medianOf(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }

    private const val MIN_ANOMALY_BASELINE_RECORDS = 5
    private const val ANOMALY_DEVIATION_THRESHOLD = 0.40
}
