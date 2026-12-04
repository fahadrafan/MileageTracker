package com.example.mileagetracker.ui.history

import com.example.mileagetracker.domain.model.FuelEntry

/** Numbers the odometer-descending entries from the repository, oldest first. */
internal fun historyEntryNumbers(entries: List<FuelEntry>): Map<Long, Int> =
    entries.mapIndexed { index, entry -> entry.id to (entries.size - index) }.toMap()
