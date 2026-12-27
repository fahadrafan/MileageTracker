package com.example.mileagetracker.data.database

import android.graphics.Bitmap
import android.graphics.Color
import com.example.mileagetracker.attachment.AndroidAttachmentStore
import com.example.mileagetracker.backup.AndroidBackupArchiveService
import com.example.mileagetracker.backup.AndroidRestoreCoordinator
import com.example.mileagetracker.backup.BackupAndRestoreManager
import com.example.mileagetracker.backup.BackupImageStatus
import com.example.mileagetracker.backup.RestoreJournal
import com.example.mileagetracker.backup.RestoreJournalRecord
import com.example.mileagetracker.backup.RestoreJournalState
import com.example.mileagetracker.data.preferences.UserPreferencesRepository
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.repository.AttachmentSaveChanges
import com.example.mileagetracker.data.repository.RefuellingGapMutationService
import com.example.mileagetracker.data.repository.RoomFuelRepository
import com.example.mileagetracker.data.repository.RoomRefuellingGapRepository
import com.example.mileagetracker.data.repository.RoomVehicleRepository
import com.example.mileagetracker.domain.attachment.AttachmentLimitExceededException
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.Vehicle
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.data.repository.toEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class AttachmentFlowTest {

    private fun testJpegBytes(color: Int = Color.BLUE): ByteArray {
        val bmp = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        return ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
            bmp.recycle()
            out.toByteArray()
        }
    }

    @Test
    fun enforcesMaxFiveAndDeletesFilesOnEntryDelete() = runBlocking {
        val tempDir = Files.createTempDirectory("fg_att_flow").toFile()
        try {
            val store = AndroidAttachmentStore(tempDir)
            withTestDatabaseFile { file ->
                file.open().useDatabase { db ->
                    val vehicleId = db.vehicleDao().insert(
                        Vehicle(name = "Car", type = VehicleType.CAR, currency = Currency.INR).toEntity()
                    )
                    val service = RefuellingGapMutationService(
                        db,
                        db.refuellingGapDao(),
                        db.fuelEntryDao(),
                        db.vehicleDao(),
                        db.upiHandoffDao(),
                        attachmentDao = db.fuelEntryAttachmentDao(),
                        pendingDeletionDao = db.pendingFileDeletionDao(),
                        attachmentStore = store
                    )
                    val staged5 = (1..5).map { store.stageFromBytes(testJpegBytes(Color.BLUE + it)) }
                    val entryId = service.saveFuelEntry(
                        entry = FuelEntry(
                            vehicleId = vehicleId,
                            dateMillis = 1_700_000_000_000L,
                            odometerKm = 1000.0,
                            amountPaid = 1000.0,
                            fuelPrice = 100.0,
                            fuelQuantity = 10.0,
                            fullTank = true
                        ),
                        attachmentChanges = AttachmentSaveChanges(stagedAdditions = staged5)
                    )
                    assertEquals(5, db.fuelEntryAttachmentDao().countForEntry(entryId))
                    staged5.forEach { assertTrue(store.exists(it.fileName)) }

                    val extra = store.stageFromBytes(testJpegBytes(Color.RED))
                    assertFailsWith<AttachmentLimitExceededException> {
                        service.saveFuelEntry(
                            entry = FuelEntry(
                                id = entryId,
                                vehicleId = vehicleId,
                                dateMillis = 1_700_000_000_000L,
                                odometerKm = 1000.0,
                                amountPaid = 1000.0,
                                fuelPrice = 100.0,
                                fuelQuantity = 10.0,
                                fullTank = true
                            ),
                            attachmentChanges = AttachmentSaveChanges(stagedAdditions = listOf(extra))
                        )
                    }
                    assertFalse(store.exists(extra.fileName))

                    service.deleteFuelEntry(entryId)
                    assertEquals(0, db.fuelEntryAttachmentDao().countAll())
                    assertTrue(db.pendingFileDeletionDao().getAll().isEmpty())
                    staged5.forEach { assertFalse(store.exists(it.fileName)) }
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun fullArchiveRoundTripAndRestoreRecoveryPreserveImages() = runBlocking {
        val tempDir = Files.createTempDirectory("fg_att_restore").toFile()
        try {
            val store = AndroidAttachmentStore(tempDir)
            val journal = RestoreJournal(tempDir)
            val archiveService = AndroidBackupArchiveService(
                appVersion = "1.0",
                platform = "Android 16",
                attachmentStore = store
            )
            withTestDatabaseFile { file ->
                file.open().useDatabase { db ->
                    val vehicleRepo = RoomVehicleRepository(
                        db.vehicleDao(), db.fuelEntryDao(), db,
                        db.fuelEntryAttachmentDao(), db.pendingFileDeletionDao(), store
                    )
                    val fuelRepo = RoomFuelRepository(db.fuelEntryDao())
                    val gapRepo = RoomRefuellingGapRepository(db.refuellingGapDao())
                    val prefsRepo = UserPreferencesRepository(db, vehicleDao = db.vehicleDao())
                    val service = RefuellingGapMutationService(
                        db, db.refuellingGapDao(), db.fuelEntryDao(), db.vehicleDao(),
                        attachmentDao = db.fuelEntryAttachmentDao(),
                        pendingDeletionDao = db.pendingFileDeletionDao(),
                        attachmentStore = store
                    )
                    val manager = BackupAndRestoreManager(
                        db, vehicleRepo, fuelRepo, prefsRepo, gapRepo,
                        attachmentDao = db.fuelEntryAttachmentDao()
                    )
                    val coordinator = AndroidRestoreCoordinator(manager, store, journal)

                    val vehicleId = vehicleRepo.addVehicle(
                        Vehicle(name = "Bike", type = VehicleType.BIKE, currency = Currency.INR)
                    )
                    val staged = (1..2).map { store.stageFromBytes(testJpegBytes(Color.GREEN + it)) }
                    service.saveFuelEntry(
                        entry = FuelEntry(
                            vehicleId = vehicleId,
                            dateMillis = 1_700_000_000_000L,
                            odometerKm = 500.0,
                            amountPaid = 500.0,
                            fuelPrice = 100.0,
                            fuelQuantity = 5.0,
                            fullTank = true
                        ),
                        attachmentChanges = AttachmentSaveChanges(stagedAdditions = staged)
                    )

                    val fullExport = archiveService.createArchive(
                        manager.exportJson(includeImages = true),
                        includeImages = true,
                        hasExistingImages = true
                    )
                    val dataOnlyExport = archiveService.createArchive(
                        manager.exportJson(includeImages = false),
                        includeImages = false,
                        hasExistingImages = true
                    )

                    // Restore data-only -> removes images and records EXCLUDED.
                    val dataOnlyInspection = archiveService.inspectArchive(dataOnlyExport.bytes)
                    assertEquals(BackupImageStatus.EXCLUDED, dataOnlyInspection.manifest.imageStatus)
                    coordinator.applyRestore(
                        prepared = manager.prepareRestore(dataOnlyInspection.data),
                        stagedAttachmentsDir = dataOnlyInspection.stagedAttachmentsDir,
                        legacySourceDistance = null,
                        legacySourceFuel = null
                    )
                    assertEquals(0, db.fuelEntryAttachmentDao().countAll())
                    assertTrue(store.listStoredFileNames().isEmpty())

                    // Restore full archive -> brings both images back!
                    val fullInspection = archiveService.inspectArchive(fullExport.bytes)
                    assertEquals(BackupImageStatus.INCLUDED, fullInspection.manifest.imageStatus)
                    coordinator.applyRestore(
                        prepared = manager.prepareRestore(fullInspection.data),
                        stagedAttachmentsDir = fullInspection.stagedAttachmentsDir,
                        legacySourceDistance = null,
                        legacySourceFuel = null
                    )
                    assertEquals(2, db.fuelEntryAttachmentDao().countAll())
                    staged.forEach { assertTrue(store.exists(it.fileName)) }

                    // Simulate crash in PREPARED state after snapshotting attachments.
                    val backupDir = File(journal.recoveryDir, "attachments_backup")
                    store.snapshotCurrentAttachments(backupDir)
                    val payloadFile = journal.writeRollbackPayload(manager.exportJson(includeImages = true))
                    store.deleteStored(staged.first().fileName)
                    assertFalse(store.exists(staged.first().fileName))
                    journal.write(
                        RestoreJournalRecord(
                            operationId = "crash-op",
                            state = RestoreJournalState.PREPARED,
                            createdAtMillis = 1_700_000_010_000L,
                            backupJsonPath = payloadFile.absolutePath,
                            attachmentsBackupDir = backupDir.absolutePath,
                            stagedAttachmentsDir = null
                        )
                    )
                    coordinator.recoverUnfinishedRestore()
                    assertTrue(store.exists(staged.first().fileName))
                    assertEquals(null, journal.read())
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
