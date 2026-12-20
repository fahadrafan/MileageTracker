package com.example.mileagetracker.ui.history

import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.RefuellingGap

/**
 * Groups gaps by the fuel row directly above them in newest-first History.
 * A null key means the gap is still newer than every recorded fill.
 */
internal fun historyGapsByRowAbove(
    entriesAscending: List<FuelEntry>,
    gaps: List<RefuellingGap>
): Map<Long?, List<RefuellingGap>> {
    if (gaps.isEmpty()) return emptyMap()
    val nextEntryId = entriesAscending.mapIndexed { index, entry ->
        entry.id to entriesAscending.getOrNull(index + 1)?.id
    }.toMap()

    return gaps.sortedBy { it.id }.groupBy { gap ->
        when {
            gap.rightFuelEntryId in nextEntryId -> gap.rightFuelEntryId
            // An “after” gap stays beside its original fill as newer fills arrive.
            gap.leftFuelEntryId in nextEntryId -> nextEntryId[gap.leftFuelEntryId]
            else -> entriesAscending.firstOrNull()?.id
        }
    }
}
