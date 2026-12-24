package com.example.mileagetracker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mileagetracker.backup.BackupAndRestoreManager
import com.example.mileagetracker.backup.BackupArchiveExport
import com.example.mileagetracker.backup.BackupArchiveFormat
import com.example.mileagetracker.backup.BackupArchiveService
import com.example.mileagetracker.backup.BackupImageStatus
import com.example.mileagetracker.backup.InvalidBackupFileError
import com.example.mileagetracker.backup.PreparedBackupRestore
import com.example.mileagetracker.data.preferences.UserPreferencesRepository
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.ThemeMode
import com.example.mileagetracker.utils.ISO_LOCAL_DATE_PATTERN
import com.example.mileagetracker.utils.formatLocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RestorePreview(
    val vehicleCount: Int,
    val entryCount: Int,
    val gapCount: Int,
    val isArchive: Boolean,
    val imagesExcluded: Boolean
)

class SettingsViewModel(
    private val preferencesRepository: UserPreferencesRepository,
    private val backupAndRestoreManager: BackupAndRestoreManager? = null,
    private val backupArchiveService: BackupArchiveService? = null
) : ViewModel() {

    private var pendingRestore: PreparedBackupRestore? = null

    val supportsBackupArchive: Boolean
        get() = backupArchiveService != null

    val themeMode =
        preferencesRepository.themeMode
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = ThemeMode.SYSTEM
            )

    val distanceUnit =
        preferencesRepository.distanceUnit
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = DistanceUnit.KM
            )

    val fuelUnit =
        preferencesRepository.fuelUnit
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = FuelUnit.LITRES
            )

    val currency =
        preferencesRepository.currency
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = Currency.INR
            )

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(mode)
        }
    }

    fun setDistanceUnit(unit: DistanceUnit) {

        viewModelScope.launch {
            preferencesRepository.setDistanceUnit(unit)
        }
    }

    fun setFuelUnit(unit: FuelUnit) {

        viewModelScope.launch {
            preferencesRepository.setFuelUnit(unit)
        }
    }

    fun setCurrency(currency: Currency) {

        viewModelScope.launch {
            preferencesRepository.setCurrency(currency)
        }
    }

    suspend fun exportBackupJson(): String = withContext(Dispatchers.Default) {
        requireNotNull(backupAndRestoreManager).exportJson()
    }

    suspend fun exportBackupCsv(): String = withContext(Dispatchers.Default) {
        requireNotNull(backupAndRestoreManager).exportCsv { millis ->
            formatLocalDate(millis, ISO_LOCAL_DATE_PATTERN)
        }
    }

    suspend fun exportBackupArchive(): BackupArchiveExport = withContext(Dispatchers.Default) {
        val manager = requireNotNull(backupAndRestoreManager)
        val archive = requireNotNull(backupArchiveService)
        archive.createArchive(manager.exportJson())
    }

    suspend fun prepareRestore(bytes: ByteArray): RestorePreview = withContext(Dispatchers.Default) {
        val manager = requireNotNull(backupAndRestoreManager)
        val archive = backupArchiveService
        if (archive != null && BackupArchiveFormat.isZip(bytes)) {
            val inspection = archive.inspectArchive(bytes)
            val prepared = manager.prepareRestore(inspection.payloadJson)
            pendingRestore = prepared
            RestorePreview(
                vehicleCount = prepared.vehicleCount,
                entryCount = prepared.entryCount,
                gapCount = prepared.gapCount,
                isArchive = true,
                imagesExcluded = inspection.manifest.imageStatus == BackupImageStatus.EXCLUDED
            )
        } else {
            val text = try {
                bytes.decodeToString(throwOnInvalidSequence = true)
            } catch (error: CharacterCodingException) {
                throw InvalidBackupFileError(error)
            }
            val prepared = manager.prepareRestore(text)
            pendingRestore = prepared
            RestorePreview(
                vehicleCount = prepared.vehicleCount,
                entryCount = prepared.entryCount,
                gapCount = prepared.gapCount,
                isArchive = false,
                imagesExcluded = false
            )
        }
    }

    suspend fun restorePreparedBackup() {
        val prepared = checkNotNull(pendingRestore) {
            "No validated backup is ready to restore."
        }
        pendingRestore = null
        withContext(Dispatchers.Default) {
            requireNotNull(backupAndRestoreManager).applyRestore(prepared)
        }
    }

    fun discardPreparedBackup() {
        pendingRestore = null
    }

    suspend fun restoreBackupJson(jsonText: String) = withContext(Dispatchers.Default) {
        requireNotNull(backupAndRestoreManager).restore(jsonText)
    }
}
