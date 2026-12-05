package com.example.mileagetracker.backup

import androidx.room.deferredTransaction
import androidx.room.immediateTransaction
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import com.example.mileagetracker.data.database.FuelGarageDatabase
import com.example.mileagetracker.domain.model.Vehicle
import com.example.mileagetracker.data.preferences.UserPreferencesRepository
import com.example.mileagetracker.domain.repository.FuelRepository
import com.example.mileagetracker.domain.repository.VehicleRepository
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class BackupAndRestoreManager(
    private val database: FuelGarageDatabase,
    private val vehicleRepository: VehicleRepository,
    private val fuelRepository: FuelRepository,
    private val preferencesRepository: UserPreferencesRepository,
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
                    settings = preferencesRepository.readInitializedSettings().toBackup()
                )
            }
        }
        return json.encodeToString(BackupData.serializer(), data)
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

    suspend fun restore(jsonText: String) {
        val backup = try {
            json.decodeFromString(BackupData.serializer(), jsonText)
        } catch (error: SerializationException) {
            throw InvalidBackupFileError(error)
        } catch (error: IllegalArgumentException) {
            throw InvalidBackupFileError(error)
        }

        if (!BackupVersion.isSupported(backup.version)) {
            throw UnsupportedBackupVersionError(backup.version)
        }

        if (backup.vehicles.isEmpty()) {
            throw EmptyRestoreDataError()
        }

        val vehicleIds = backup.vehicles.map { it.id }.toSet()
        val entryIds = backup.fuelEntries.map { it.id }.toSet()
        if (0L in vehicleIds || vehicleIds.size != backup.vehicles.size ||
            0L in entryIds || entryIds.size != backup.fuelEntries.size ||
            backup.fuelEntries.any { it.vehicleId !in vehicleIds }
        ) {
            throw InvalidBackupFileError()
        }

        val vehicles = backup.vehicles.map { it.toEntity() }
        val entries = backup.fuelEntries.map { it.toEntity() }
        val settings = backup.settings.toAppSettings()
        try {
            database.useWriterConnection<Unit> { writer ->
                writer.immediateTransaction {
                    fuelRepository.deleteAllEntries()
                    vehicleRepository.deleteAllVehicles()
                    vehicleRepository.addVehicles(vehicles)
                    fuelRepository.addFuelEntries(entries)
                    preferencesRepository.restoreSettings(settings)
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw RestoreFailedError(error)
        }
    }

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
