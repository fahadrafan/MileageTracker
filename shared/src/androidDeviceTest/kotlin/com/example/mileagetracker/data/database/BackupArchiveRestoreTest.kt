package com.example.mileagetracker.data.database

import com.example.mileagetracker.backup.AndroidBackupArchiveService
import com.example.mileagetracker.backup.BackupArchiveManifest
import com.example.mileagetracker.backup.BackupData
import com.example.mileagetracker.backup.BackupImageStatus
import com.example.mileagetracker.backup.InvalidBackupFileError
import com.example.mileagetracker.backup.backupJson
import com.example.mileagetracker.di.AppContainer
import com.example.mileagetracker.ui.settings.SettingsViewModel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class BackupArchiveRestoreTest {

    @Test
    fun zipArchiveRoundTripPreservesVehiclesEntriesGapsAndSettings() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(
                    database = database,
                    backupArchiveService = AndroidBackupArchiveService(
                        appVersion = "1.0",
                        platform = "Android test"
                    )
                )
                val viewModel = SettingsViewModel(
                    container.preferencesRepository,
                    container.backupAndRestoreManager,
                    container.backupArchiveService
                )
                container.backupAndRestoreManager.restore(
                    legacyV2BackupJson,
                    com.example.mileagetracker.data.preferences.model.DistanceUnit.KM,
                    com.example.mileagetracker.data.preferences.model.FuelUnit.LITRES
                )
                val original = viewModel.exportBackupJson()
                val archive = viewModel.exportBackupArchive()
                assertTrue(archive.fileName.startsWith("fuel_garage_backup_"))
                assertTrue(archive.fileName.endsWith(".zip"))

                container.backupAndRestoreManager.restore(
                    legacyV1BackupJson,
                    com.example.mileagetracker.data.preferences.model.DistanceUnit.KM,
                    com.example.mileagetracker.data.preferences.model.FuelUnit.LITRES
                )
                val current = viewModel.exportBackupJson()
                assertNotEquals(original, current)

                val preview = viewModel.prepareRestore(archive.bytes)
                assertTrue(preview.isArchive)
                assertFalse(preview.imagesExcluded)
                assertEquals(1, preview.vehicleCount)
                assertEquals(2, preview.entryCount)
                assertEquals(1, preview.gapCount)
                assertEquals(current, viewModel.exportBackupJson())

                viewModel.restorePreparedBackup(
                    preview,
                    com.example.mileagetracker.data.preferences.model.DistanceUnit.KM,
                    com.example.mileagetracker.data.preferences.model.FuelUnit.LITRES
                )
                assertFailsWith<IllegalStateException> { viewModel.restorePreparedBackup(preview) }
                assertEquals(original, viewModel.exportBackupJson())
            }
        }
    }

    @Test
    fun legacyJsonRemainsRestorableWhenArchiveSupportIsInstalled() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(
                    database = database,
                    backupArchiveService = AndroidBackupArchiveService(
                        appVersion = "1.0",
                        platform = "Android test"
                    )
                )
                val viewModel = SettingsViewModel(
                    container.preferencesRepository,
                    container.backupAndRestoreManager,
                    container.backupArchiveService
                )
                container.backupAndRestoreManager.restore(
                    legacyV2BackupJson,
                    com.example.mileagetracker.data.preferences.model.DistanceUnit.KM,
                    com.example.mileagetracker.data.preferences.model.FuelUnit.LITRES
                )
                val v2 = viewModel.exportBackupJson()

                val preview = viewModel.prepareRestore(legacyV1BackupJson.encodeToByteArray())
                assertFalse(preview.isArchive)
                viewModel.restorePreparedBackup(
                    preview,
                    com.example.mileagetracker.data.preferences.model.DistanceUnit.KM,
                    com.example.mileagetracker.data.preferences.model.FuelUnit.LITRES
                )
                val v1 = viewModel.exportBackupJson()
                assertNotEquals(v2, v1)

                viewModel.restorePreparedBackup(viewModel.prepareRestore(v2.encodeToByteArray()))
                assertEquals(v2, viewModel.exportBackupJson())
            }
        }
    }

    @Test
    fun archiveImagesExcludedStatusIsSurfacedInRestorePreview() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val archiveService = AndroidBackupArchiveService(
                    appVersion = "1.0",
                    platform = "Android test"
                )
                val container = AppContainer(database, backupArchiveService = archiveService)
                val viewModel = SettingsViewModel(
                    container.preferencesRepository,
                    container.backupAndRestoreManager,
                    container.backupArchiveService
                )
                container.backupAndRestoreManager.restore(
                    legacyV1BackupJson,
                    com.example.mileagetracker.data.preferences.model.DistanceUnit.KM,
                    com.example.mileagetracker.data.preferences.model.FuelUnit.LITRES
                )
                val archive = viewModel.exportBackupArchive()

                val entries = zipEntries(archive.bytes)
                val manifest = backupJson.decodeFromString(
                    BackupArchiveManifest.serializer(),
                    entries.getValue("manifest.json").decodeToString()
                )
                assertEquals(BackupImageStatus.ABSENT, manifest.imageStatus)

                val excludedBytes = zipOf(
                    listOf(
                        "backup.json" to entries.getValue("backup.json"),
                        "manifest.json" to backupJson.encodeToString(
                            BackupArchiveManifest.serializer(),
                            manifest.copy(imageStatus = BackupImageStatus.EXCLUDED)
                        ).encodeToByteArray()
                    )
                )
                val preview = viewModel.prepareRestore(excludedBytes)
                assertTrue(preview.isArchive)
                assertTrue(preview.imagesExcluded)
            }
        }
    }

    @Test
    fun zipArchiveWithInvalidChronologyIsRejectedBeforeConfirmation() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val archiveService = AndroidBackupArchiveService(
                    appVersion = "1.0",
                    platform = "Android test"
                )
                val container = AppContainer(database, backupArchiveService = archiveService)
                val viewModel = SettingsViewModel(
                    container.preferencesRepository,
                    container.backupAndRestoreManager,
                    container.backupArchiveService
                )
                container.backupAndRestoreManager.restore(
                    legacyV1BackupJson,
                    com.example.mileagetracker.data.preferences.model.DistanceUnit.KM,
                    com.example.mileagetracker.data.preferences.model.FuelUnit.LITRES
                )
                val original = viewModel.exportBackupJson()
                val fixture = backupJson.decodeFromString<BackupData>(legacyV2BackupJson)
                val reversed = fixture.copy(
                    fuelEntries = listOf(
                        fixture.fuelEntries[0].copy(dateMillis = 1700200000000L),
                        fixture.fuelEntries[1].copy(dateMillis = 1700100000000L)
                    )
                )
                val archive = archiveService.createArchive(
                    backupJson.encodeToString(BackupData.serializer(), reversed)
                )

                assertFailsWith<InvalidBackupFileError> {
                    viewModel.prepareRestore(archive.bytes)
                }
                assertEquals(original, viewModel.exportBackupJson())
            }
        }
    }

    private fun zipEntries(bytes: ByteArray): Map<String, ByteArray> {
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
            }
        }
        return entries
    }

    private fun zipOf(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, data) ->
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
