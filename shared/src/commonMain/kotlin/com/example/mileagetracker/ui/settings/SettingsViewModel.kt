package com.example.mileagetracker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mileagetracker.backup.BackupAndRestoreManager
import com.example.mileagetracker.backup.BackupArchiveExport
import com.example.mileagetracker.backup.BackupArchiveFileExport
import com.example.mileagetracker.backup.BackupArchiveFormat
import com.example.mileagetracker.backup.BackupArchiveInspection
import com.example.mileagetracker.backup.BackupArchiveLimits
import com.example.mileagetracker.backup.BackupArchiveService
import com.example.mileagetracker.backup.BackupFileTooLargeError
import com.example.mileagetracker.backup.BackupImageStatus
import com.example.mileagetracker.backup.InvalidBackupFileError
import com.example.mileagetracker.backup.PreparedBackupRestore
import com.example.mileagetracker.backup.RestoreCoordinator
import com.example.mileagetracker.data.preferences.UserPreferencesRepository
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.MileageUnit
import com.example.mileagetracker.data.preferences.model.ThemeMode
import com.example.mileagetracker.domain.repository.VehicleRepository
import com.example.mileagetracker.utils.ISO_LOCAL_DATE_PATTERN
import com.example.mileagetracker.utils.formatLocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class RestorePreview internal constructor(
    private val prepared: PreparedBackupRestore,
    val isArchive: Boolean,
    val imagesExcluded: Boolean,
    val existingLocalImageCount: Int = 0,
    internal val inspection: BackupArchiveInspection? = null
) {
    val vehicleCount get() = prepared.vehicleCount
    val entryCount get() = prepared.entryCount
    val gapCount get() = prepared.gapCount
    val incomingImageCount get() = prepared.attachmentCount
    val willLoseExistingImages get() = existingLocalImageCount > 0 && incomingImageCount == 0
    val requiresImageLossWarning get() = imagesExcluded || willLoseExistingImages
    val requiresLegacyUnitConfirmation get() = prepared.requiresLegacyUnitConfirmation
    val hasAmbiguousGallons get() = prepared.hasAmbiguousGallons
    val defaultLegacyDistanceUnit get() = prepared.defaultLegacyDistanceUnit
    val defaultLegacyFuelUnit get() = prepared.defaultLegacyFuelUnit

    // Confirmation and abandonment compete for the same single ownership transfer.
    private val consumed = MutableStateFlow(false)

    internal fun discardIfPending(): BackupArchiveInspection? =
        if (consumed.compareAndSet(false, true)) inspection else null

    internal fun claim(): PreparedBackupRestore {
        check(consumed.compareAndSet(false, true)) { "This backup was already confirmed." }
        return prepared
    }
}

class SettingsViewModel(
    private val preferencesRepository: UserPreferencesRepository,
    private val backupAndRestoreManager: BackupAndRestoreManager? = null,
    private val backupArchiveService: BackupArchiveService? = null,
    private val hasRecordedMeasurements: suspend () -> Boolean = { false },
    vehicleRepository: VehicleRepository? = null,
    val supportsUpiAppLaunch: Boolean = false,
    private val restoreCoordinator: RestoreCoordinator? = null
) : ViewModel() {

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

    val mileageUnit =
        preferencesRepository.mileageUnit
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = MileageUnit.AUTOMATIC
            )

    val currency =
        preferencesRepository.currency
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = Currency.INR
            )

    val loadedCurrency =
        preferencesRepository.currency
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = null
            )

    val upiAppLaunchEnabled =
        preferencesRepository.upiAppLaunchEnabled
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = false
            )

    val hasInrVehicle =
        (vehicleRepository?.getVehicles()
            ?.map { vehicles -> vehicles.any { it.currency == Currency.INR } }
            ?: flowOf(false))
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = false
            )

    fun setUpiAppLaunchEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUpiAppLaunchEnabled(enabled)
        }
    }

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

    fun setMeasurementUnits(
        distanceUnit: DistanceUnit,
        fuelUnit: FuelUnit,
        mileageUnit: MileageUnit
    ) {
        viewModelScope.launch {
            preferencesRepository.setMeasurementUnits(distanceUnit, fuelUnit, mileageUnit)
        }
    }

    suspend fun hasRecordedMeasurements(): Boolean = hasRecordedMeasurements.invoke()

    fun setCurrency(currency: Currency) {

        viewModelScope.launch {
            preferencesRepository.setCurrency(currency)
        }
    }

    suspend fun exportBackupJson(): String = withContext(Dispatchers.Default) {
        requireNotNull(backupAndRestoreManager).exportJson(includeImages = false)
    }

    suspend fun exportBackupCsv(): String = withContext(Dispatchers.Default) {
        requireNotNull(backupAndRestoreManager).exportCsv { millis ->
            formatLocalDate(millis, ISO_LOCAL_DATE_PATTERN)
        }
    }

    suspend fun exportBackupArchive(
        includeImages: Boolean = true
    ): BackupArchiveExport = withContext(Dispatchers.Default) {
        val manager = requireNotNull(backupAndRestoreManager)
        val archive = requireNotNull(backupArchiveService)
        val hasExistingImages = manager.countExistingAttachments() > 0
        archive.createArchive(
            payloadJson = manager.exportJson(includeImages = includeImages),
            includeImages = includeImages,
            hasExistingImages = hasExistingImages
        )
    }

    suspend fun exportBackupArchiveFile(
        includeImages: Boolean = true
    ): BackupArchiveFileExport = withContext(Dispatchers.Default) {
        val manager = requireNotNull(backupAndRestoreManager)
        val archive = requireNotNull(backupArchiveService)
        val hasExistingImages = manager.countExistingAttachments() > 0
        archive.createArchiveFile(
            payloadJson = manager.exportJson(includeImages = includeImages),
            includeImages = includeImages,
            hasExistingImages = hasExistingImages
        )
    }

    internal suspend fun prepareRestore(document: ImportDocument): RestorePreview {
        var inspection: BackupArchiveInspection? = null
        try {
            return withContext(Dispatchers.Default) {
                val manager = requireNotNull(backupAndRestoreManager)
                val existingImages = manager.countExistingAttachments()
                // Keep the inspection reachable if the screen disappears as IO returns.
                val input = withContext(NonCancellable) {
                    document.read(backupArchiveService).also {
                        inspection = (it as? BackupInput.Archive)?.inspection
                    }
                }
                when (input) {
                    null -> error("The selected file could not be opened. Please choose another backup file.")
                    is BackupInput.Archive -> RestorePreview(
                        prepared = manager.prepareRestore(input.inspection.data),
                        isArchive = true,
                        imagesExcluded = input.inspection.manifest.imageStatus == BackupImageStatus.EXCLUDED,
                        existingLocalImageCount = existingImages,
                        inspection = input.inspection
                    )
                    is BackupInput.Legacy -> RestorePreview(
                        prepared = manager.prepareRestore(input.json, allowAttachments = false),
                        isArchive = false,
                        imagesExcluded = false,
                        existingLocalImageCount = existingImages
                    )
                }
            }
        } catch (error: Throwable) {
            inspection?.let { backupArchiveService?.discardInspection(it) }
            throw error
        }
    }

    fun discardPreview(preview: RestorePreview) {
        preview.discardIfPending()?.let { backupArchiveService?.discardInspection(it) }
    }

    suspend fun prepareRestore(bytes: ByteArray): RestorePreview = prepareRestore(
        ImportDocument { archive ->
            if (archive != null && BackupArchiveFormat.isZip(bytes)) {
                BackupInput.Archive(archive.inspectArchive(bytes))
            } else {
                if (bytes.size > BackupArchiveLimits().maxPayloadBytes) throw BackupFileTooLargeError()
                try {
                    BackupInput.Legacy(bytes.decodeToString(throwOnInvalidSequence = true))
                } catch (error: CharacterCodingException) {
                    throw InvalidBackupFileError(error)
                }
            }
        }
    )

    suspend fun restorePreparedBackup(
        preview: RestorePreview,
        legacySourceDistance: DistanceUnit? = null,
        legacySourceFuel: FuelUnit? = null
    ) {
        if (preview.requiresLegacyUnitConfirmation) {
            require(
                legacySourceDistance != null &&
                    legacySourceFuel != null &&
                    legacySourceFuel != FuelUnit.GALLONS
            ) {
                "Legacy backups with measurements require explicit non-ambiguous source units."
            }
        }
        val prepared = preview.claim()
        val coordinator = restoreCoordinator
        if (coordinator != null) {
            coordinator.applyRestore(
                prepared = prepared,
                stagedAttachmentsDir = preview.inspection?.stagedAttachmentsDir,
                legacySourceDistance = legacySourceDistance,
                legacySourceFuel = legacySourceFuel
            )
        } else {
            try {
                withContext(Dispatchers.Default) {
                    requireNotNull(backupAndRestoreManager).applyRestore(
                        prepared,
                        legacySourceDistance = legacySourceDistance,
                        legacySourceFuel = legacySourceFuel
                    )
                }
            } finally {
                preview.inspection?.let { backupArchiveService?.discardInspection(it) }
            }
        }
    }
}
