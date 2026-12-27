package com.example.mileagetracker.backup

import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit

/**
 * Coordinates atomic restore across the database, settings, and managed attachment files.
 */
interface RestoreCoordinator {
    suspend fun applyRestore(
        prepared: PreparedBackupRestore,
        stagedAttachmentsDir: String?,
        legacySourceDistance: DistanceUnit?,
        legacySourceFuel: FuelUnit?
    )

    suspend fun recoverUnfinishedRestore()
}
