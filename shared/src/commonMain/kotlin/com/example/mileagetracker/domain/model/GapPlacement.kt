package com.example.mileagetracker.domain.model

data class GapPlacement(val leftEntryId: Long?, val rightEntryId: Long?)

data class GapPlacementReview(val gaps: List<RefuellingGap>, val entries: List<FuelEntry>) {
    // Entries are in the order they would have after the pending change.
    val placements: List<GapPlacement> = (0..entries.size).map { index ->
        GapPlacement(entries.getOrNull(index - 1)?.id, entries.getOrNull(index)?.id)
    }
}

data class GapPlacementSelection(
    val review: GapPlacementReview,
    val placementsByGapId: Map<Long, GapPlacement>
)
