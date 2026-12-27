package com.example.mileagetracker.backup

import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

sealed interface RestoreRecoveryState {
    data object Ready : RestoreRecoveryState
    data object Recovering : RestoreRecoveryState
    data object Restoring : RestoreRecoveryState
    data class RecoveryRequired(
        val message: String,
        val isPermanentCorruption: Boolean = false,
        val canRestoreSavedSnapshot: Boolean = false
    ) : RestoreRecoveryState
}

/**
 * Coordinates atomic restore across the database, settings, and managed attachment files.
 */
interface RestoreCoordinator {
    val recoveryState: StateFlow<RestoreRecoveryState>
        get() = MutableStateFlow(RestoreRecoveryState.Ready)

    /** Takes ownership of a fresh inspection directory, including on failure or cancellation.
     * Callers must not reuse or delete the directory after handing it off. */
    suspend fun applyRestore(
        prepared: PreparedBackupRestore,
        stagedAttachmentsDir: String?,
        legacySourceDistance: DistanceUnit?,
        legacySourceFuel: FuelUnit?
    )

    suspend fun recoverUnfinishedRestore()

    suspend fun recoverFromSavedSnapshot() = Unit
}
