package com.example.mileagetracker.backup

import androidx.room.deferredTransaction
import androidx.room.immediateTransaction
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import com.example.mileagetracker.data.database.FuelGarageDatabase
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.Vehicle
import com.example.mileagetracker.data.preferences.UserPreferencesRepository
import com.example.mileagetracker.domain.fuel.ChronologyValidator
import com.example.mileagetracker.domain.fuel.ValidationType
import com.example.mileagetracker.domain.repository.FuelRepository
import com.example.mileagetracker.domain.repository.RefuellingGapRepository
import com.example.mileagetracker.domain.repository.VehicleRepository
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class BackupAndRestoreManager(
    private val database: FuelGarageDatabase,
    private val vehicleRepository: VehicleRepository,
    private val fuelRepository: FuelRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val refuellingGapRepository: RefuellingGapRepository? = null,
    private val json: Json = backupJson
) {
    suspend fun exportJson(): String {
        preferencesRepository.initialize()
        val data = database.useReaderConnection { reader ->
            reader.deferredTransaction {
                val vehicles = vehicleRepository.getAllVehiclesList()
                if (vehicles.isEmpty()) throw EmptyBackupDataError()

                BackupData(
                    version = BackupVersion.CURRENT,
                    vehicles = vehicles.map { it.toBackup() },
                    fuelEntries = fuelRepository.getAllEntriesList().map { it.toBackup() },
                    settings = preferencesRepository.readInitializedSettings().toBackup(),
                    refuellingGaps = refuellingGapRepository?.getAll().orEmpty().map { it.toBackup() }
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

    suspend fun applyRestore(prepared: PreparedBackupRestore) {
        val backup = prepared.data
        val vehicles = backup.vehicles.map { it.toEntity() }
        val entries = backup.fuelEntries.map { it.toEntity() }
        val gaps = backup.refuellingGaps.map { it.toEntity() }
        val settings = backup.settings.toAppSettings()
        try {
            database.useWriterConnection<Unit> { writer ->
                writer.immediateTransaction {
                    refuellingGapRepository?.deleteAll()
                    fuelRepository.deleteAllEntries()
                    vehicleRepository.deleteAllVehicles()
                    vehicleRepository.addVehicles(vehicles)
                    fuelRepository.addFuelEntries(entries)
                    refuellingGapRepository?.insertAll(gaps)
                    preferencesRepository.restoreSettings(settings)
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw RestoreFailedError(error)
        }
    }

    suspend fun restore(jsonText: String) {
        applyRestore(prepareRestore(jsonText))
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
    }

    private fun Double.isFiniteNonNegative(): Boolean = isFinite() && this >= 0.0

    private fun vehicleCsvPrefix(vehicle: Vehicle): String {
        return listOf(
            vehicle.name,
            vehicle.registrationNumber,
            vehicle.type.name,
            vehicle.fuelType.name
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
    "date",
    "odometer_km",
    "amount_paid",
    "fuel_price",
    "fuel_quantity",
    "full_tank"
).joinToString(",")
