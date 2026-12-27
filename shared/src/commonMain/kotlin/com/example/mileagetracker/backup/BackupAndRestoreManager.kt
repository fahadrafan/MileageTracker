package com.example.mileagetracker.backup

import androidx.room.deferredTransaction
import androidx.room.immediateTransaction
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import com.example.mileagetracker.data.dao.FuelEntryAttachmentDao
import com.example.mileagetracker.data.database.FuelGarageDatabase
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.repository.toDomain
import com.example.mileagetracker.data.repository.toEntity
import com.example.mileagetracker.domain.attachment.AttachmentPolicy
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.Vehicle
import com.example.mileagetracker.data.preferences.UserPreferencesRepository
import com.example.mileagetracker.domain.fuel.ChronologyValidator
import com.example.mileagetracker.domain.fuel.ValidationType
import com.example.mileagetracker.domain.repository.FuelRepository
import com.example.mileagetracker.domain.repository.RefuellingGapRepository
import com.example.mileagetracker.domain.repository.VehicleRepository
import com.example.mileagetracker.utils.UnitConverter
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class BackupAndRestoreManager(
    private val database: FuelGarageDatabase,
    private val vehicleRepository: VehicleRepository,
    private val fuelRepository: FuelRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val refuellingGapRepository: RefuellingGapRepository? = null,
    private val json: Json = backupJson,
    private val attachmentDao: FuelEntryAttachmentDao? = null
) {
    suspend fun countExistingAttachments(): Int = attachmentDao?.countAll() ?: 0

    suspend fun exportJson(includeImages: Boolean = true): String {
        preferencesRepository.initialize()
        val data = database.useReaderConnection { reader ->
            reader.deferredTransaction {
                val vehicles = vehicleRepository.getAllVehiclesList()
                if (vehicles.isEmpty()) throw EmptyBackupDataError()

                val attachments = if (includeImages) {
                    attachmentDao?.getAll().orEmpty().map { it.toDomain().toBackup() }
                } else {
                    emptyList()
                }
                BackupData(
                    version = BackupVersion.CURRENT,
                    vehicles = vehicles.map { it.toBackup() },
                    fuelEntries = fuelRepository.getAllEntriesList().map { it.toBackup() },
                    settings = preferencesRepository.readInitializedSettings().toBackup(),
                    refuellingGaps = refuellingGapRepository?.getAll().orEmpty().map { it.toBackup() },
                    attachments = attachments
                )
            }
        }
        // An export must satisfy the same data constraints as a restore.
        try {
            validateBackupPayload(data)
        } catch (error: InvalidBackupFileError) {
            throw BackupError("Cannot export data that would fail restore validation. Check the fuel history.", error)
        }
        return json.encodeToString(BackupData.serializer(), data).also {
            try {
                it.checkPayloadSize()
            } catch (error: BackupFileTooLargeError) {
                throw BackupArchiveTooLargeError("the backup data exceeds 20 MiB.")
            }
        }
    }

    suspend fun exportCsv(formatDate: (Long) -> String): String {
        val (vehicles, entries) = database.useReaderConnection { reader ->
            reader.deferredTransaction {
                val vehicles = vehicleRepository.getAllVehiclesList()
                if (vehicles.isEmpty()) throw EmptyBackupDataError()
                vehicles to fuelRepository.getAllEntriesList().groupBy { it.vehicleId }
            }
        }

        return buildString {
            appendLine(csvHeader)

            vehicles.forEach { vehicle ->
                val vehicleEntries = entries[vehicle.id].orEmpty()

                if (vehicleEntries.isEmpty()) {
                    appendLine(vehicleCsvPrefix(vehicle) + ",,,,,,")
                } else {
                    vehicleEntries.forEach { entry ->
                        appendLine(
                            listOf(
                                vehicle.name,
                                vehicle.registrationNumber,
                                vehicle.type.name,
                                vehicle.fuelType.name,
                                vehicle.currency.name,
                                formatDate(entry.dateMillis),
                                entry.odometerKm.toString(),
                                entry.amountPaid.toString(),
                                entry.fuelPrice.toString(),
                                entry.fuelQuantity.toString(),
                                entry.fullTank.toString()
                            ).joinToString(",") { it.csvCell() }
                        )
                    }
                }
            }
        }
    }

    suspend fun prepareRestore(jsonText: String): PreparedBackupRestore {
        jsonText.checkPayloadSize()
        val backup = try {
            json.decodeFromString(BackupData.serializer(), jsonText)
        } catch (error: SerializationException) {
            throw InvalidBackupFileError(error)
        } catch (error: IllegalArgumentException) {
            throw InvalidBackupFileError(error)
        }

        return prepareRestore(backup)
    }

    internal fun prepareRestore(backup: BackupData): PreparedBackupRestore {
        if (!BackupVersion.isSupported(backup.version)) {
            throw UnsupportedBackupVersionError(backup.version)
        }

        if (backup.version == BackupVersion.LEGACY_V1 && backup.refuellingGaps.isNotEmpty()) {
            throw InvalidBackupFileError()
        }

        if (backup.vehicles.isEmpty()) {
            throw EmptyRestoreDataError()
        }

        validateBackupPayload(backup)

        return PreparedBackupRestore(backup)
    }

    suspend fun applyRestore(
        prepared: PreparedBackupRestore,
        legacySourceDistance: DistanceUnit? = null,
        legacySourceFuel: FuelUnit? = null
    ) {
        val backup = prepared.data
        val isLegacy = backup.version < BackupVersion.CURRENT
        if (prepared.requiresLegacyUnitConfirmation) {
            require(
                legacySourceDistance != null &&
                    legacySourceFuel != null &&
                    legacySourceFuel != FuelUnit.GALLONS
            ) {
                "Legacy backups with measurements require explicit non-ambiguous source units."
            }
        }
        val sourceDistance = if (isLegacy) legacySourceDistance else null
        val sourceFuel = if (isLegacy && legacySourceFuel != FuelUnit.GALLONS) legacySourceFuel else null

        val rawSettings = backup.settings.toAppSettings()
        val settings = if (isLegacy && rawSettings.fuelUnit == FuelUnit.GALLONS) {
            rawSettings.copy(fuelUnit = sourceFuel ?: FuelUnit.US_GALLONS)
        } else {
            rawSettings
        }
        val vehicles = backup.vehicles.map { vehicle ->
            val entity = vehicle.toEntity(settings.currency)
            if (sourceFuel != null && entity.lastFuelPrice > 0.0) {
                entity.copy(lastFuelPrice = UnitConverter.priceToInternal(entity.lastFuelPrice, sourceFuel))
            } else {
                entity
            }
        }
        val entries = backup.fuelEntries.map { entry ->
            val entity = entry.toEntity()
            if (sourceDistance != null || sourceFuel != null) {
                entity.copy(
                    odometerKm = sourceDistance?.let { UnitConverter.odometerToInternal(entity.odometerKm, it) }
                        ?: entity.odometerKm,
                    fuelPrice = sourceFuel?.let { UnitConverter.priceToInternal(entity.fuelPrice, it) }
                        ?: entity.fuelPrice,
                    fuelQuantity = sourceFuel?.let { UnitConverter.quantityToInternal(entity.fuelQuantity, it) }
                        ?: entity.fuelQuantity
                )
            } else {
                entity
            }
        }
        val gaps = backup.refuellingGaps.map { gap ->
            val entity = gap.toEntity()
            if (sourceDistance != null) {
                entity.copy(
                    startOdometerKm = entity.startOdometerKm?.let {
                        UnitConverter.odometerToInternal(it, sourceDistance)
                    },
                    endOdometerKm = entity.endOdometerKm?.let {
                        UnitConverter.odometerToInternal(it, sourceDistance)
                    }
                )
            } else {
                entity
            }
        }
        val attachments = backup.attachments.map { it.toDomain().toEntity() }
        try {
            database.useWriterConnection<Unit> { writer ->
                writer.immediateTransaction {
                    attachmentDao?.deleteAll()
                    refuellingGapRepository?.deleteAll()
                    fuelRepository.deleteAllEntries()
                    vehicleRepository.deleteAllVehicles()
                    vehicleRepository.addVehicles(vehicles)
                    fuelRepository.addFuelEntries(entries)
                    refuellingGapRepository?.insertAll(gaps)
                    if (attachments.isNotEmpty()) {
                        attachmentDao?.insertAll(attachments)
                    }
                    preferencesRepository.restoreSettings(settings)
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw RestoreFailedError(error)
        }
    }

    suspend fun restore(
        jsonText: String,
        legacySourceDistance: DistanceUnit? = null,
        legacySourceFuel: FuelUnit? = null
    ) {
        applyRestore(
            prepareRestore(jsonText),
            legacySourceDistance = legacySourceDistance,
            legacySourceFuel = legacySourceFuel
        )
    }

    private fun validateBackupPayload(backup: BackupData) {
        val vehicleIds = backup.vehicles.map { it.id }.toSet()
        val entryIds = backup.fuelEntries.map { it.id }.toSet()
        val gapIds = backup.refuellingGaps.map { it.id }.toSet()

        if (0L in vehicleIds || vehicleIds.size != backup.vehicles.size ||
            0L in entryIds || entryIds.size != backup.fuelEntries.size ||
            0L in gapIds || gapIds.size != backup.refuellingGaps.size
        ) {
            throw InvalidBackupFileError()
        }

        val hasInvalidVehicle = backup.vehicles.any { vehicle ->
            vehicle.id < 0L ||
                (backup.version >= BackupVersion.CURRENT && vehicle.currency == null) ||
                !vehicle.lastAmountPaid.isFiniteNonNegative() ||
                !vehicle.lastFuelPrice.isFiniteNonNegative()
        }
        val hasInvalidEntry = backup.fuelEntries.any { entry ->
            entry.id < 0L ||
                entry.vehicleId !in vehicleIds ||
                !entry.odometerKm.isFiniteNonNegative() ||
                !entry.amountPaid.isFiniteNonNegative() ||
                !entry.fuelPrice.isFiniteNonNegative() ||
                !entry.fuelQuantity.isFiniteNonNegative()
        }
        if (hasInvalidVehicle || hasInvalidEntry) {
            throw InvalidBackupFileError()
        }
        if (backup.version >= BackupVersion.CURRENT && backup.settings.fuelUnit == FuelUnit.GALLONS) {
            throw InvalidBackupFileError()
        }

        val entriesByVehicle = backup.fuelEntries
            .map { it.toEntity() }
            .groupBy { it.vehicleId }
            .mapValues { (_, list) ->
                list.sortedWith(compareBy<FuelEntry> { it.odometerKm }.thenBy { it.id })
            }
        for (entries in entriesByVehicle.values) {
            if (ChronologyValidator.validateHistory(entries).type != ValidationType.VALID) {
                throw InvalidBackupFileError()
            }
        }
        val indexByVehicleAndId = entriesByVehicle.mapValues { (_, list) ->
            list.mapIndexed { index, entry -> entry.id to index }.toMap()
        }

        for (gap in backup.refuellingGaps) {
            if (gap.id < 0L || gap.vehicleId !in vehicleIds) {
                throw InvalidBackupFileError()
            }
            if (gap.startOdometerKm != null && !gap.startOdometerKm.isFiniteNonNegative()) {
                throw InvalidBackupFileError()
            }
            if (gap.endOdometerKm != null && !gap.endOdometerKm.isFiniteNonNegative()) {
                throw InvalidBackupFileError()
            }
            if (gap.startOdometerKm != null && gap.endOdometerKm != null &&
                gap.startOdometerKm > gap.endOdometerKm
            ) {
                throw InvalidBackupFileError()
            }
            if (gap.associatedFuelEntryId != null && gap.associatedFuelEntryId != gap.rightFuelEntryId) {
                throw InvalidBackupFileError()
            }

            val vehicleEntries = entriesByVehicle[gap.vehicleId].orEmpty()
            if (vehicleEntries.isEmpty()) {
                if (gap.leftFuelEntryId != null || gap.rightFuelEntryId != null) {
                    throw InvalidBackupFileError()
                }
                continue
            }

            if (gap.leftFuelEntryId == null && gap.rightFuelEntryId == null) {
                throw InvalidBackupFileError()
            }

            val indexMap = indexByVehicleAndId[gap.vehicleId].orEmpty()
            val leftIndex = gap.leftFuelEntryId?.let { indexMap[it] ?: throw InvalidBackupFileError() }
            val rightIndex = gap.rightFuelEntryId?.let { indexMap[it] ?: throw InvalidBackupFileError() }

            if (leftIndex != null && rightIndex != null && leftIndex >= rightIndex) {
                throw InvalidBackupFileError()
            }
        }

        val limits = BackupArchiveLimits()
        val attachmentIds = mutableSetOf<String>()
        val attachmentFiles = mutableSetOf<String>()
        val countsByEntry = mutableMapOf<Long, Int>()
        for (attachment in backup.attachments) {
            if (!AttachmentPolicy.isValidId(attachment.id) || !attachmentIds.add(attachment.id)) {
                throw InvalidBackupFileError()
            }
            if (!AttachmentPolicy.isSafeFileName(attachment.fileName) || !attachmentFiles.add(attachment.fileName)) {
                throw InvalidBackupFileError()
            }
            val expectedExt = AttachmentPolicy.extensionForMediaType(attachment.mediaType)
                ?: throw InvalidBackupFileError()
            if (!attachment.fileName.endsWith(".$expectedExt", ignoreCase = true)) {
                throw InvalidBackupFileError()
            }
            if (attachment.fuelEntryId !in entryIds) {
                throw InvalidBackupFileError()
            }
            val nextCount = (countsByEntry[attachment.fuelEntryId] ?: 0) + 1
            if (nextCount > limits.maxAttachmentsPerEntry) {
                throw InvalidBackupFileError()
            }
            countsByEntry[attachment.fuelEntryId] = nextCount
            if (attachment.byteLength <= 0L || attachment.byteLength > limits.maxAttachmentBytes) {
                throw InvalidBackupFileError()
            }
            if (attachment.sha256.length != 64 || !attachment.sha256.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) {
                throw InvalidBackupFileError()
            }
            if (attachment.sortOrder < 0) {
                throw InvalidBackupFileError()
            }
        }
    }

    private fun Double.isFiniteNonNegative(): Boolean = isFinite() && this >= 0.0

    private fun vehicleCsvPrefix(vehicle: Vehicle): String {
        return listOf(
            vehicle.name,
            vehicle.registrationNumber,
            vehicle.type.name,
            vehicle.fuelType.name,
            vehicle.currency.name
        ).joinToString(",") { it.csvCell() }
    }

    private fun String.csvCell(): String {
        val escaped = replace("\"", "\"\"")
        return if (any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"$escaped\""
        } else {
            escaped
        }
    }
}

class PreparedBackupRestore internal constructor(
    internal val data: BackupData
) {
    val vehicleCount: Int get() = data.vehicles.size
    val entryCount: Int get() = data.fuelEntries.size
    val gapCount: Int get() = data.refuellingGaps.size
    val attachmentCount: Int get() = data.attachments.size
    val isLegacyVersion: Boolean get() = data.version < BackupVersion.CURRENT
    val hasAmbiguousGallons: Boolean get() = isLegacyVersion && data.settings.fuelUnit == FuelUnit.GALLONS
    val requiresLegacyUnitConfirmation: Boolean
        get() = isLegacyVersion && (
            data.fuelEntries.isNotEmpty() ||
                data.refuellingGaps.isNotEmpty() ||
                data.vehicles.any { it.lastFuelPrice > 0.0 }
            )
    val defaultLegacyDistanceUnit: DistanceUnit get() = data.settings.distanceUnit
    val defaultLegacyFuelUnit: FuelUnit
        get() = if (data.settings.fuelUnit == FuelUnit.GALLONS) {
            FuelUnit.US_GALLONS
        } else {
            data.settings.fuelUnit
        }
}

internal val backupJson = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private val csvHeader = listOf(
    "vehicle_name",
    "registration_number",
    "vehicle_type",
    "fuel_type",
    "currency",
    "date",
    "odometer_km",
    "amount_paid",
    "fuel_price_per_litre",
    "fuel_quantity_litres",
    "full_tank"
).joinToString(",")
