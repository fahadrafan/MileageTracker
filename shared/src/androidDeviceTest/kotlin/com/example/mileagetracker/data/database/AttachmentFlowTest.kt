package com.example.mileagetracker.data.database

import android.graphics.Bitmap
import android.graphics.Color
import com.example.mileagetracker.attachment.AndroidAttachmentStore
import com.example.mileagetracker.backup.AndroidBackupArchiveService
import com.example.mileagetracker.backup.AndroidRestoreCoordinator
import com.example.mileagetracker.backup.BackupAndRestoreManager
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.example.mileagetracker.ui.fuel.FuelPickerDraft
import com.example.mileagetracker.backup.BackupData
import com.example.mileagetracker.backup.BackupImageStatus
import com.example.mileagetracker.backup.InternalRestoreSnapshot
import com.example.mileagetracker.backup.RestoreFailedError
import com.example.mileagetracker.backup.RestoreJournal
import com.example.mileagetracker.backup.RestoreJournalReadResult
import com.example.mileagetracker.backup.RestoreJournalRecord
import com.example.mileagetracker.backup.RestoreJournalState
import com.example.mileagetracker.backup.RestoreRecoveryState
import com.example.mileagetracker.backup.StandaloneJsonWithAttachmentsError
import com.example.mileagetracker.backup.backupJson
import com.example.mileagetracker.data.entity.UpiHandoffOperation
import com.example.mileagetracker.domain.payment.UpiHandoffStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import com.example.mileagetracker.data.preferences.AppSettings
import com.example.mileagetracker.data.preferences.UserPreferencesRepository
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.ThemeMode
import com.example.mileagetracker.data.repository.AttachmentSaveChanges
import com.example.mileagetracker.data.repository.FuelChronologyReviewRequired
import com.example.mileagetracker.data.repository.RefuellingGapMutationService
import com.example.mileagetracker.data.repository.RoomFuelRepository
import com.example.mileagetracker.data.repository.RoomRefuellingGapRepository
import com.example.mileagetracker.data.repository.RoomVehicleRepository
import com.example.mileagetracker.domain.attachment.AttachmentLimitExceededException
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.Vehicle
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.data.repository.toEntity
import com.example.mileagetracker.di.AppContainer
import com.example.mileagetracker.ui.fuel.FuelEntryLoadState
import com.example.mileagetracker.ui.fuel.FuelEntryMode
import com.example.mileagetracker.ui.fuel.FuelEntryViewModel
import com.example.mileagetracker.ui.fuel.FuelEntryWarningKind
import com.example.mileagetracker.ui.settings.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
    fun updateConfirmsOnlySavedRemovalsAndKeepsReplacementsOnCancel() = runBlocking {
        val tempDir = Files.createTempDirectory("fg_attachment_update").toFile()
        try {
            val store = AndroidAttachmentStore(tempDir)
            withTestDatabaseFile { file ->
                file.open().useDatabase { db ->
                    val app = AppContainer(db, attachmentStore = store)
                    val vehicleId = db.vehicleDao().insert(Vehicle(name = "Car", type = VehicleType.CAR).toEntity())
                    val otherId = db.vehicleDao().insert(Vehicle(name = "Bike", type = VehicleType.BIKE).toEntity())
                    val saved = List(2) { store.stageFromBytes(testJpegBytes()) }
                    val id = app.refuellingGapMutationService.saveFuelEntry(
                        entry = FuelEntry(
                            vehicleId = vehicleId, dateMillis = 1_700_000_000_000L, odometerKm = 1000.0,
                            amountPaid = 1000.0, fuelPrice = 100.0, fuelQuantity = 10.0, fullTank = false
                        ),
                        attachmentChanges = AttachmentSaveChanges(stagedAdditions = saved)
                    )
                    val counts = app.fuelRepository.observeAttachmentCounts(vehicleId)
                    assertEquals(mapOf(id to 2), counts.first())
                    assertTrue(app.fuelRepository.observeAttachmentCounts(otherId).first().isEmpty())

                    suspend fun editor(): FuelEntryViewModel {
                        val model = FuelEntryViewModel(
                            app.fuelRepository, app.vehicleRepository, app.refuellingGapMutationService,
                            app.refuellingGapRepository, attachmentDao = app.fuelEntryAttachmentDao, attachmentStore = store,
                            mode = FuelEntryMode.EDIT
                        )
                        withContext(Dispatchers.Main) { model.loadEntry(vehicleId, id) }
                        withTimeout(5000) { model.uiState.first { it.attachments.size == 2 } }
                        return model
                    }

                    val view = FuelEntryViewModel(
                        app.fuelRepository, app.vehicleRepository, app.refuellingGapMutationService,
                        app.refuellingGapRepository, attachmentDao = app.fuelEntryAttachmentDao,
                        attachmentStore = store, mode = FuelEntryMode.VIEW
                    )
                    withContext(Dispatchers.Main) {
                        view.loadEntry(vehicleId, id)
                    }
                    val snapshot = withTimeout(5000) {
                        view.uiState.first { it.loadState == FuelEntryLoadState.READY }
                    }
                    assertEquals(2, snapshot.attachments.size)
                    assertTrue(snapshot.isAdditionalInputsExpanded)
                    assertTrue(snapshot.attachments.none { it.isStaged })
                    val first = editor()
                    val disposable = store.stageFromBytes(testJpegBytes())
                    withContext(Dispatchers.Main) {
                        view.upiAppLaunchEnabled = true
                        view.updateOdometer("1200")
                        view.updateFullTank(true)
                        view.updateAmountPaid("250")
                        view.updateGapNotes("draft")
                        view.removeAttachment(snapshot.attachments.first())
                        view.onAttachmentStaged(disposable)
                        assertFalse(view.beginPicker(vehicleId, null))
                        view.saveFuel(vehicleId)
                        view.requestSaveAndPayUsingUpi(vehicleId, true)
                        assertEquals(snapshot, view.uiState.value)
                        first.onAttachmentStaged(disposable)
                        first.removeAttachment(first.uiState.value.attachments.last())
                        first.saveFuel(vehicleId)
                    }
                    withTimeout(5000) { first.uiState.first { it.saveSuccessful } }
                    assertEquals(mapOf(id to 2), counts.first())

                    for ((owner, key) in listOf(otherId to id, vehicleId to Long.MAX_VALUE)) {
                        val invalid = FuelEntryViewModel(
                            app.fuelRepository, app.vehicleRepository, app.refuellingGapMutationService,
                            mode = FuelEntryMode.EDIT
                        )
                        withContext(Dispatchers.Main) {
                            invalid.saveFuel(owner)
                            invalid.loadEntry(owner, key)
                        }
                        val unavailable = withTimeout(5000) {
                            invalid.uiState.first { it.loadState == FuelEntryLoadState.UNAVAILABLE }
                        }
                        invalid.updateOdometer("2000")
                        invalid.saveFuel(owner)
                        assertEquals(unavailable, invalid.uiState.value)
                    }

                    val model = editor()
                    val replacement = store.stageFromBytes(testJpegBytes(Color.RED))
                    withContext(Dispatchers.Main) {
                        model.uiState.value.attachments.forEach(model::removeAttachment)
                        model.onAttachmentStaged(replacement)
                        model.updateOdometer("1100")
                        model.saveFuel(vehicleId)
                    }
                    suspend fun warning() = withTimeout(5000) {
                        checkNotNull(model.uiState.first { it.saveWarning != null }.saveWarning)
                    }
                    val original = warning()
                    assertEquals(FuelEntryWarningKind.REMOVE_IMAGES, original.kind)
                    assertTrue(original.message.contains("2 saved images"))
                    withContext(Dispatchers.Main) { model.dismissSoftWarningDialog() }
                    assertEquals(1000.0, app.fuelRepository.getEntryById(id)?.odometerKm)
                    assertEquals(mapOf(id to 2), counts.first())
                    saved.forEach { assertTrue(store.exists(it.fileName)) }
                    assertEquals(replacement, model.uiState.value.attachments.single().staged)
                    assertEquals("1100", model.uiState.value.odometer)

                    withContext(Dispatchers.Main) { model.saveFuel(vehicleId) }
                    val current = warning()
                    withContext(Dispatchers.Main) {
                        model.confirmSoftWarningSave(vehicleId, original)
                        assertTrue(model.uiState.value.saveWarning === current)
                        model.confirmSoftWarningSave(vehicleId, current)
                    }
                    withTimeout(5000) { model.uiState.first { it.saveSuccessful } }
                    assertEquals(1100.0, app.fuelRepository.getEntryById(id)?.odometerKm)
                    assertEquals(mapOf(id to 1), counts.first())
                    saved.forEach { assertFalse(store.exists(it.fileName)) }
                    assertTrue(store.exists(replacement.fileName))
                    assertEquals(snapshot, view.uiState.value)
                    withContext(Dispatchers.Main) { view.loadEntry(vehicleId, id) }
                    val refreshed = withTimeout(5000) {
                        view.uiState.first { it.loadState == FuelEntryLoadState.READY }
                    }
                    assertEquals(1100.0, refreshed.odometer.toDouble())
                    assertEquals(replacement.fileName, refreshed.attachments.single().fileName)
                    assertFalse(refreshed.attachments.single().isStaged)
                    app.refuellingGapMutationService.deleteFuelEntry(id)
                    assertTrue(counts.first().isEmpty())
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun standaloneJsonRestoresDataWithoutReceiptsWhileZipPreservesThem() = runBlocking {
        val tempDir = Files.createTempDirectory("fg_json_receipts").toFile()
        try {
            val store = AndroidAttachmentStore(tempDir)
            val archive = AndroidBackupArchiveService(
                appVersion = "1.0", platform = "Android", attachmentStore = store
            )
            withTestDatabaseFile { file ->
                file.open().useDatabase { db ->
                    val app = AppContainer(db, backupArchiveService = archive, attachmentStore = store)
                    val manager = app.backupAndRestoreManager
                    val settings = SettingsViewModel(
                        app.preferencesRepository, manager, archive,
                        restoreCoordinator = AndroidRestoreCoordinator(manager, store, RestoreJournal(tempDir))
                    )
                    val vehicleId = app.vehicleRepository.addVehicle(
                        Vehicle(name = "Car", type = VehicleType.CAR, currency = Currency.INR)
                    )
                    val receipt = store.stageFromBytes(testJpegBytes())
                    app.refuellingGapMutationService.saveFuelEntry(
                        entry = FuelEntry(
                            vehicleId = vehicleId, dateMillis = 1_700_000_000_000L,
                            odometerKm = 500.0, amountPaid = 500.0, fuelPrice = 100.0,
                            fuelQuantity = 5.0, fullTank = true
                        ),
                        attachmentChanges = AttachmentSaveChanges(stagedAdditions = listOf(receipt))
                    )
                    val original = manager.exportSnapshotData()
                    assertEquals(receipt.id, original.attachments.single().id)
                    val json = settings.exportBackupJson()
                    val dataOnly = original.copy(attachments = emptyList())
                    assertEquals(dataOnly, backupJson.decodeFromString(BackupData.serializer(), json))
                    assertTrue(store.exists(receipt.fileName))
                    val zip = settings.exportBackupArchive()

                    val preview = settings.prepareRestore(json.encodeToByteArray())
                    assertEquals(0, preview.incomingImageCount)
                    assertTrue(preview.requiresImageLossWarning)
                    settings.restorePreparedBackup(preview)
                    assertEquals(dataOnly, manager.exportSnapshotData())
                    assertFalse(store.exists(receipt.fileName))

                    settings.restorePreparedBackup(settings.prepareRestore(zip.bytes))
                    assertEquals(original, manager.exportSnapshotData())
                    assertTrue(store.exists(receipt.fileName))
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

                    val settings = SettingsViewModel(prefsRepo, manager, archiveService, restoreCoordinator = coordinator)
                    val abandoned = settings.prepareRestore(fullExport.bytes)
                    val abandonedDir = File(checkNotNull(abandoned.inspection?.stagedAttachmentsDir))
                    settings.discardPreview(abandoned)
                    assertFalse(abandonedDir.exists())
                    assertFailsWith<IllegalStateException> { settings.restorePreparedBackup(abandoned) }

                    val corrupt = settings.prepareRestore(fullExport.bytes)
                    val corruptDir = File(checkNotNull(corrupt.inspection?.stagedAttachmentsDir))
                    corruptDir.listFiles()!!.first().writeText("broken")
                    assertFailsWith<RestoreFailedError> { settings.restorePreparedBackup(corrupt) }
                    assertFalse(corruptDir.exists())
                    assertEquals(RestoreRecoveryState.Ready, coordinator.recoveryState.value)

                    val failedWrite = AndroidRestoreCoordinator(manager, store, journal,
                        onBeforeJournalWrite = { if (it == RestoreJournalState.PREPARED) error("disk full") }
                    )
                    val rejected = archiveService.inspectArchive(fullExport.bytes)
                    assertFailsWith<RestoreFailedError> {
                        failedWrite.applyRestore(manager.prepareRestore(rejected.data), rejected.stagedAttachmentsDir, null, null)
                    }
                    assertFalse(File(checkNotNull(rejected.stagedAttachmentsDir)).exists())
                    staged.forEach { assertTrue(store.exists(it.fileName)) }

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
                    assertFalse(File(checkNotNull(fullInspection.stagedAttachmentsDir)).exists())
                    staged.forEach { assertTrue(store.exists(it.fileName)) }

                    // Simulate crash in PREPARED state after snapshotting attachments.
                    val previousSnapshot = manager.exportSnapshotData()
                    val backupDir = File(journal.recoveryDir, "attachments_backup")
                    store.snapshotCurrentAttachments(backupDir)
                    val payloadFile = journal.writeRollbackPayload(
                        backupJson.encodeToString(BackupData.serializer(), previousSnapshot)
                    )
                    store.deleteStored(staged.first().fileName)
                    assertFalse(store.exists(staged.first().fileName))
                    val journalSession = store.createRestoreSessionDir()
                    journal.write(
                        RestoreJournalRecord(
                            operationId = "crash-op",
                            state = RestoreJournalState.PREPARED,
                            createdAtMillis = 1_700_000_010_000L,
                            backupJsonPath = payloadFile.absolutePath,
                            attachmentsBackupDir = backupDir.absolutePath,
                            stagedAttachmentsDir = journalSession.absolutePath
                        )
                    )
                    val blocked = archiveService.inspectArchive(fullExport.bytes)
                    assertFailsWith<RestoreFailedError> {
                        coordinator.applyRestore(manager.prepareRestore(blocked.data), blocked.stagedAttachmentsDir, null, null)
                    }
                    assertFalse(File(checkNotNull(blocked.stagedAttachmentsDir)).exists())
                    assertTrue(journalSession.isDirectory)
                    coordinator.recoverUnfinishedRestore()
                    assertFalse(journalSession.exists())
                    assertEquals(RestoreRecoveryState.Ready, coordinator.recoveryState.value)
                    assertTrue(store.exists(staged.first().fileName))
                    assertTrue(journal.readResult() is RestoreJournalReadResult.Absent)
                    // Repeating recovery is idempotent.
                    coordinator.recoverUnfinishedRestore()
                    assertEquals(RestoreRecoveryState.Ready, coordinator.recoveryState.value)
                    assertEquals(2, db.fuelEntryAttachmentDao().countAll())
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun retrospectiveSaveConfirmationKeepsStagedReceiptAndUpiDuplicatePreservesCommittedFile() = runBlocking {
        val tempDir = Files.createTempDirectory("fg_att_f1").toFile()
        try {
            val store = AndroidAttachmentStore(tempDir)
            withTestDatabaseFile { file ->
                file.open().useDatabase { db ->
                    val vehicleId = db.vehicleDao().insert(
                        Vehicle(name = "Car", type = VehicleType.CAR, currency = Currency.INR).toEntity()
                    )
                    val service = RefuellingGapMutationService(
                        db, db.refuellingGapDao(), db.fuelEntryDao(), db.vehicleDao(),
                        upiHandoffDao = db.upiHandoffDao(),
                        attachmentDao = db.fuelEntryAttachmentDao(),
                        pendingDeletionDao = db.pendingFileDeletionDao(),
                        attachmentStore = store
                    )
                    service.saveFuelEntry(
                        FuelEntry(vehicleId = vehicleId, dateMillis = 1_700_000_000_000L, odometerKm = 1000.0, amountPaid = 1000.0, fuelPrice = 100.0, fuelQuantity = 10.0, fullTank = true)
                    )
                    service.saveFuelEntry(
                        FuelEntry(vehicleId = vehicleId, dateMillis = 1_700_200_000_000L, odometerKm = 2000.0, amountPaid = 1000.0, fuelPrice = 100.0, fuelQuantity = 10.0, fullTank = true)
                    )
                    val staged = store.stageFromBytes(testJpegBytes(Color.CYAN))
                    val retroEntry = FuelEntry(
                        vehicleId = vehicleId,
                        dateMillis = 1_700_100_000_000L,
                        odometerKm = 1500.0,
                        amountPaid = 1000.0,
                        fuelPrice = 100.0,
                        fuelQuantity = 10.0,
                        fullTank = true
                    )

                    // First attempt requires retrospective confirmation; staged file must remain untouched!
                    assertFailsWith<FuelChronologyReviewRequired> {
                        service.saveFuelEntry(
                            entry = retroEntry,
                            attachmentChanges = AttachmentSaveChanges(stagedAdditions = listOf(staged))
                        )
                    }
                    assertTrue(File(store.stagedPath(staged.fileName)).isFile)
                    assertFalse(store.exists(staged.fileName))

                    // Retrying after confirmation succeeds and persists the image.
                    val savedId = service.saveFuelEntry(
                        entry = retroEntry,
                        allowRetrospectiveInsert = true,
                        attachmentChanges = AttachmentSaveChanges(stagedAdditions = listOf(staged))
                    )
                    assertEquals(1, db.fuelEntryAttachmentDao().countForEntry(savedId))
                    assertTrue(store.exists(staged.fileName))

                    // Duplicate UPI save must never delete an already-committed attachment file.
                    val upiStaged = store.stageFromBytes(testJpegBytes(Color.MAGENTA))
                    val upiEntry = FuelEntry(
                        vehicleId = vehicleId,
                        dateMillis = 1_700_300_000_000L,
                        odometerKm = 2500.0,
                        amountPaid = 1000.0,
                        fuelPrice = 100.0,
                        fuelQuantity = 10.0,
                        fullTank = true
                    )
                    val first = service.saveFuelEntryForUpi(
                        operationId = "upi-dup-test",
                        entry = upiEntry,
                        expectedCurrency = Currency.INR,
                        attachmentChanges = AttachmentSaveChanges(stagedAdditions = listOf(upiStaged))
                    )
                    assertFalse(first.isDuplicate)
                    assertTrue(store.exists(upiStaged.fileName))

                    val second = service.saveFuelEntryForUpi(
                        operationId = "upi-dup-test",
                        entry = upiEntry,
                        expectedCurrency = Currency.INR,
                        attachmentChanges = AttachmentSaveChanges(stagedAdditions = listOf(upiStaged))
                    )
                    assertTrue(second.isDuplicate)
                    assertTrue(store.exists(upiStaged.fileName))
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun recoveryRestoresPreviousDatasetWhenCrashOccursBeforeDbAppliedAndHandlesEmptyGarage() = runBlocking {
        val tempDir = Files.createTempDirectory("fg_att_f2").toFile()
        try {
            val store = AndroidAttachmentStore(tempDir)
            val journal = RestoreJournal(tempDir)
            val archiveService = AndroidBackupArchiveService("1.0", "Android 16", attachmentStore = store)
            withTestDatabaseFile { file ->
                file.open().useDatabase { db ->
                    val vehicleRepo = RoomVehicleRepository(db.vehicleDao(), db.fuelEntryDao(), db, db.fuelEntryAttachmentDao(), db.pendingFileDeletionDao(), store)
                    val fuelRepo = RoomFuelRepository(db.fuelEntryDao())
                    val gapRepo = RoomRefuellingGapRepository(db.refuellingGapDao())
                    val prefsRepo = UserPreferencesRepository(db, vehicleDao = db.vehicleDao())
                    val service = RefuellingGapMutationService(db, db.refuellingGapDao(), db.fuelEntryDao(), db.vehicleDao(), attachmentDao = db.fuelEntryAttachmentDao(), pendingDeletionDao = db.pendingFileDeletionDao(), attachmentStore = store)
                    val manager = BackupAndRestoreManager(db, vehicleRepo, fuelRepo, prefsRepo, gapRepo, attachmentDao = db.fuelEntryAttachmentDao())

                    // Start with empty garage + non-default settings; force file promotion failure.
                    val customSettings = AppSettings(ThemeMode.DARK, DistanceUnit.MILES, FuelUnit.US_GALLONS, Currency.EUR)
                    prefsRepo.restoreSettings(customSettings)

                    val targetPayload = backupJson.encodeToString(
                        BackupData.serializer(),
                        BackupData(
                            version = 3,
                            vehicles = listOf(com.example.mileagetracker.backup.BackupVehicle(1L, "TargetCar", "XX", com.example.mileagetracker.domain.model.FuelType.PETROL, VehicleType.CAR, 50.0, 1.5, Currency.USD)),
                            fuelEntries = emptyList(),
                            settings = com.example.mileagetracker.backup.BackupSettings(ThemeMode.LIGHT, DistanceUnit.KM, FuelUnit.LITRES, Currency.USD)
                        )
                    )
                    val failingEmptyCoordinator = AndroidRestoreCoordinator(
                        manager, store, journal,
                        onBeforeFilePromotion = { error("Simulated promotion failure") }
                    )
                    assertFailsWith<RestoreFailedError> {
                        failingEmptyCoordinator.applyRestore(
                            prepared = manager.prepareRestore(targetPayload),
                            stagedAttachmentsDir = null,
                            legacySourceDistance = null,
                            legacySourceFuel = null
                        )
                    }
                    assertEquals(RestoreRecoveryState.Ready, failingEmptyCoordinator.recoveryState.value)
                    assertTrue(vehicleRepo.getAllVehiclesList().isEmpty())
                    assertEquals(customSettings, prefsRepo.readInitializedSettings())

                    // Standalone JSON with attachment references must be rejected.
                    val vId = vehicleRepo.addVehicle(Vehicle(name = "SourceBike", type = VehicleType.BIKE, currency = Currency.INR))
                    val att = store.stageFromBytes(testJpegBytes(Color.YELLOW))
                    service.saveFuelEntry(
                        FuelEntry(vehicleId = vId, dateMillis = 1_700_000_000_000L, odometerKm = 200.0, amountPaid = 200.0, fuelPrice = 100.0, fuelQuantity = 2.0, fullTank = true),
                        attachmentChanges = AttachmentSaveChanges(stagedAdditions = listOf(att))
                    )
                    val fullJson = manager.exportJson(includeImages = true)
                    assertFailsWith<StandaloneJsonWithAttachmentsError> {
                        manager.prepareRestore(fullJson, allowAttachments = false)
                    }

                    // Crash right after Room commits and BEFORE DB_APPLIED is written.
                    val crashAfterDbCommit = AndroidRestoreCoordinator(
                        manager, store, journal,
                        onBeforeJournalWrite = { state ->
                            if (state == RestoreJournalState.DB_APPLIED) throw RuntimeException("Simulated kill before DB_APPLIED")
                        }
                    )
                    assertFailsWith<RestoreFailedError> {
                        crashAfterDbCommit.applyRestore(
                            prepared = manager.prepareRestore(targetPayload),
                            stagedAttachmentsDir = null,
                            legacySourceDistance = null,
                            legacySourceFuel = null
                        )
                    }
                    assertEquals("SourceBike", vehicleRepo.getAllVehiclesList().single().name)
                    assertEquals(customSettings, prefsRepo.readInitializedSettings())
                    assertTrue(store.exists(att.fileName))

                    // Journal write failure after FILES_PROMOTED must NOT roll back only files.
                    val targetExport = archiveService.createArchive(targetPayload, includeImages = false, hasExistingImages = true)
                    val targetInspection = archiveService.inspectArchive(targetExport.bytes)
                    val failAfterPromote = AndroidRestoreCoordinator(
                        manager, store, journal,
                        onBeforeJournalWrite = { state ->
                            if (state == RestoreJournalState.FILES_PROMOTED) throw RuntimeException("Simulated write failure after promote")
                        }
                    )
                    failAfterPromote.applyRestore(
                        prepared = manager.prepareRestore(targetInspection.data),
                        stagedAttachmentsDir = targetInspection.stagedAttachmentsDir,
                        legacySourceDistance = null,
                        legacySourceFuel = null
                    )
                    assertEquals("TargetCar", vehicleRepo.getAllVehiclesList().single().name)
                    assertEquals(0, db.fuelEntryAttachmentDao().countAll())
                    assertTrue(store.listStoredFileNames().isEmpty())

                    // Corrupted journal must block normal use & refuse new restores.
                    File(tempDir, "restore_journal.json").writeText("{corrupt")
                    failAfterPromote.recoverUnfinishedRestore()
                    assertTrue(failAfterPromote.recoveryState.value is RestoreRecoveryState.RecoveryRequired)
                    assertFailsWith<RestoreFailedError> {
                        failAfterPromote.applyRestore(
                            prepared = manager.prepareRestore(targetPayload),
                            stagedAttachmentsDir = null,
                            legacySourceDistance = null,
                            legacySourceFuel = null
                        )
                    }
                    assertTrue(File(tempDir, "restore_journal.json").isFile)
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun pendingAttachmentProcessingBlocksSaveAndPreservesErrors() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { db ->
                val vRepo = RoomVehicleRepository(db.vehicleDao(), db.fuelEntryDao(), db)
                val fRepo = RoomFuelRepository(db.fuelEntryDao())
                val gRepo = RoomRefuellingGapRepository(db.refuellingGapDao())
                val service = RefuellingGapMutationService(db, db.refuellingGapDao(), db.fuelEntryDao(), db.vehicleDao())
                val vId = vRepo.addVehicle(Vehicle(name = "Car", type = VehicleType.CAR, currency = Currency.INR))
                val vm = FuelEntryViewModel(fRepo, vRepo, service, gRepo)
                vm.updateOdometer("1000")
                vm.updateAmountPaid("500")
                vm.updateFuelPrice("100")

                vm.onAttachmentProcessingStarted(2)
                assertTrue(vm.uiState.value.isProcessingAttachments)
                vm.saveFuel(vId)
                assertFalse(vm.uiState.value.saveSuccessful)
                assertEquals(0, fRepo.getAllEntriesList().size)

                vm.onAttachmentError("First image failed")
                vm.onAttachmentProcessingFinished(1)
                assertTrue(vm.uiState.value.isProcessingAttachments)
                vm.saveFuel(vId)
                assertEquals(0, fRepo.getAllEntriesList().size)

                vm.onAttachmentProcessingFinished(1)
                assertFalse(vm.uiState.value.isProcessingAttachments)
                assertEquals("First image failed", vm.uiState.value.attachmentError)
            }
        }
    }

    @Test
    fun incompleteSnapshotPreservesLiveReceiptAndOrphanDoesNotBlockRecovery() = runBlocking {
        val tempDir = Files.createTempDirectory("fg_att_ab").toFile()
        try {
            val store = AndroidAttachmentStore(tempDir)
            val journal = RestoreJournal(tempDir)
            withTestDatabaseFile { file ->
                file.open().useDatabase { db ->
                    val vRepo = RoomVehicleRepository(db.vehicleDao(), db.fuelEntryDao(), db, db.fuelEntryAttachmentDao(), db.pendingFileDeletionDao(), store)
                    val fRepo = RoomFuelRepository(db.fuelEntryDao())
                    val gRepo = RoomRefuellingGapRepository(db.refuellingGapDao())
                    val pRepo = UserPreferencesRepository(db, vehicleDao = db.vehicleDao())
                    val service = RefuellingGapMutationService(db, db.refuellingGapDao(), db.fuelEntryDao(), db.vehicleDao(), attachmentDao = db.fuelEntryAttachmentDao(), pendingDeletionDao = db.pendingFileDeletionDao(), attachmentStore = store)
                    val manager = BackupAndRestoreManager(db, vRepo, fRepo, pRepo, gRepo, attachmentDao = db.fuelEntryAttachmentDao(), upiHandoffDao = db.upiHandoffDao())

                    val vId = vRepo.addVehicle(Vehicle(name = "Car", type = VehicleType.CAR, currency = Currency.INR))
                    val staged = store.stageFromBytes(testJpegBytes(Color.BLUE))
                    service.saveFuelEntry(
                        FuelEntry(vehicleId = vId, dateMillis = 1_700_000_000_000L, odometerKm = 100.0, amountPaid = 500.0, fuelPrice = 100.0, fuelQuantity = 5.0, fullTank = true),
                        attachmentChanges = AttachmentSaveChanges(stagedAdditions = listOf(staged))
                    )
                    val liveBytes = store.readStoredBytes(staged.fileName)!!
                    val liveSha = AndroidAttachmentStore.sha256Hex(liveBytes)

                    // Finding A: PREPARED journal with rollback directory MISSING the receipt while live copy is intact.
                    val previousInternal = manager.exportInternalSnapshot()
                    val rollbackFile = journal.writeRollbackPayload(backupJson.encodeToString(InternalRestoreSnapshot.serializer(), previousInternal))
                    val incompleteBackupDir = File(journal.recoveryDir, "attachments_backup").apply { mkdirs() }
                    journal.write(
                        RestoreJournalRecord("op-missing", RestoreJournalState.PREPARED, 1L, rollbackFile.absolutePath, null, incompleteBackupDir.absolutePath, null)
                    )
                    val coordinator = AndroidRestoreCoordinator(manager, store, journal)
                    assertEquals(RestoreRecoveryState.Recovering, coordinator.recoveryState.value)
                    coordinator.recoverUnfinishedRestore()
                    assertEquals(RestoreRecoveryState.Ready, coordinator.recoveryState.value)
                    assertTrue(store.exists(staged.fileName))
                    assertEquals(liveSha, AndroidAttachmentStore.sha256Hex(store.readStoredBytes(staged.fileName)!!))

                    // Finding A (both copies corrupt/missing): must NOT delete live file even on repeated RecoveryRequired.
                    val rollbackFile2 = journal.writeRollbackPayload(backupJson.encodeToString(InternalRestoreSnapshot.serializer(), previousInternal))
                    val backupCorruptDir = File(journal.recoveryDir, "attachments_backup_2").apply { mkdirs() }
                    File(backupCorruptDir, staged.fileName).writeBytes("corrupt-bytes".encodeToByteArray())
                    File(store.attachmentsDir, staged.fileName).writeBytes("corrupt-live".encodeToByteArray())
                    journal.write(
                        RestoreJournalRecord("op-corrupt", RestoreJournalState.PREPARED, 2L, rollbackFile2.absolutePath, null, backupCorruptDir.absolutePath, null)
                    )
                    coordinator.recoverUnfinishedRestore()
                    assertTrue(coordinator.recoveryState.value is RestoreRecoveryState.RecoveryRequired)
                    assertTrue(store.exists(staged.fileName), "Live file must not be erased when rollback fails")
                    coordinator.recoverUnfinishedRestore()
                    assertTrue(coordinator.recoveryState.value is RestoreRecoveryState.RecoveryRequired)
                    assertTrue(store.exists(staged.fileName))

                    // Restore intact live bytes, then test Finding B: extra unreferenced orphan must NOT block recovery.
                    File(store.attachmentsDir, staged.fileName).writeBytes(liveBytes)
                    val orphanName = "orphan-file-1.jpg"
                    File(store.attachmentsDir, orphanName).writeBytes(testJpegBytes(Color.RED))
                    val rollbackFile3 = journal.writeRollbackPayload(backupJson.encodeToString(InternalRestoreSnapshot.serializer(), previousInternal))
                    val emptyBackupDir3 = File(journal.recoveryDir, "attachments_backup_3").apply { mkdirs() }
                    journal.write(
                        RestoreJournalRecord("op-orphan", RestoreJournalState.PREPARED, 3L, rollbackFile3.absolutePath, null, emptyBackupDir3.absolutePath, null)
                    )
                    coordinator.recoverUnfinishedRestore()
                    assertEquals(RestoreRecoveryState.Ready, coordinator.recoveryState.value)
                    assertTrue(store.exists(staged.fileName))
                    assertFalse(store.exists(orphanName))
                    assertTrue(File(store.quarantineDir, orphanName).isFile)
                    // Repeating recovery stays Ready.
                    coordinator.recoverUnfinishedRestore()
                    assertEquals(RestoreRecoveryState.Ready, coordinator.recoveryState.value)
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun reopenedDatabaseRecoversPreparedJournalPreservesUpiAndSerializesOperations() = runBlocking {
        val tempDir = Files.createTempDirectory("fg_att_cde").toFile()
        try {
            val store = AndroidAttachmentStore(tempDir)
            val journal = RestoreJournal(tempDir)
            withTestDatabaseFile { file ->
                var savedAttFile = ""
                var savedRollbackPath = ""
                var savedBackupDir = ""
                var expectedUpiId = "upi-pending-1"
                val targetPayload = backupJson.encodeToString(
                    BackupData.serializer(),
                    BackupData(
                        version = 3,
                        vehicles = listOf(com.example.mileagetracker.backup.BackupVehicle(9L, "TargetCar", "ZZ", com.example.mileagetracker.domain.model.FuelType.PETROL, VehicleType.CAR, 50.0, 1.5, Currency.USD)),
                        fuelEntries = emptyList(),
                        settings = com.example.mileagetracker.backup.BackupSettings(ThemeMode.LIGHT, DistanceUnit.KM, FuelUnit.LITRES, Currency.USD)
                    )
                )

                // Session 1: create source dataset with pending UPI handoff + receipt, persist PREPARED journal,
                // apply target DB (simulating crash right after Room commit and before DB_APPLIED).
                file.open().useDatabase { db ->
                    val vRepo = RoomVehicleRepository(db.vehicleDao(), db.fuelEntryDao(), db, db.fuelEntryAttachmentDao(), db.pendingFileDeletionDao(), store)
                    val fRepo = RoomFuelRepository(db.fuelEntryDao())
                    val gRepo = RoomRefuellingGapRepository(db.refuellingGapDao())
                    val pRepo = UserPreferencesRepository(db, vehicleDao = db.vehicleDao())
                    val service = RefuellingGapMutationService(db, db.refuellingGapDao(), db.fuelEntryDao(), db.vehicleDao(), upiHandoffDao = db.upiHandoffDao(), attachmentDao = db.fuelEntryAttachmentDao(), pendingDeletionDao = db.pendingFileDeletionDao(), attachmentStore = store)
                    val manager = BackupAndRestoreManager(db, vRepo, fRepo, pRepo, gRepo, attachmentDao = db.fuelEntryAttachmentDao(), upiHandoffDao = db.upiHandoffDao())

                    pRepo.restoreSettings(AppSettings(ThemeMode.DARK, DistanceUnit.MILES, FuelUnit.US_GALLONS, Currency.EUR))
                    val vId = vRepo.addVehicle(Vehicle(name = "SourceBike", type = VehicleType.BIKE, currency = Currency.INR))
                    val att = store.stageFromBytes(testJpegBytes(Color.GREEN))
                    savedAttFile = att.fileName
                    val savedUpi = service.saveFuelEntryForUpi(
                        operationId = expectedUpiId,
                        entry = FuelEntry(vehicleId = vId, dateMillis = 1_700_000_000_000L, odometerKm = 300.0, amountPaid = 300.0, fuelPrice = 100.0, fuelQuantity = 3.0, fullTank = true),
                        expectedCurrency = Currency.INR,
                        attachmentChanges = AttachmentSaveChanges(stagedAdditions = listOf(att))
                    )
                    assertEquals(UpiHandoffStatus.SAVED_PENDING_LAUNCH, savedUpi.status)

                    val prevInternal = manager.exportInternalSnapshot()
                    val backupDir = File(journal.recoveryDir, "attachments_backup")
                    assertTrue(store.snapshotReferencedAttachments(prevInternal.data.attachments, backupDir))
                    val rollbackFile = journal.writeRollbackPayload(backupJson.encodeToString(InternalRestoreSnapshot.serializer(), prevInternal))
                    savedRollbackPath = rollbackFile.absolutePath
                    savedBackupDir = backupDir.absolutePath

                    // Apply target DB directly without advancing journal beyond PREPARED.
                    manager.applyRestore(manager.prepareRestore(targetPayload))
                    journal.write(
                        RestoreJournalRecord("op-reopen", RestoreJournalState.PREPARED, 10L, savedRollbackPath, null, savedBackupDir, null)
                    )
                }

                // Session 2: reopen DB, construct a brand-new coordinator -> recovers source dataset + UPI handoff!
                file.open().useDatabase { db ->
                    val vRepo = RoomVehicleRepository(db.vehicleDao(), db.fuelEntryDao(), db, db.fuelEntryAttachmentDao(), db.pendingFileDeletionDao(), store)
                    val fRepo = RoomFuelRepository(db.fuelEntryDao())
                    val gRepo = RoomRefuellingGapRepository(db.refuellingGapDao())
                    val pRepo = UserPreferencesRepository(db, vehicleDao = db.vehicleDao())
                    val manager = BackupAndRestoreManager(db, vRepo, fRepo, pRepo, gRepo, attachmentDao = db.fuelEntryAttachmentDao(), upiHandoffDao = db.upiHandoffDao())

                    val freshCoordinator = AndroidRestoreCoordinator(manager, store, journal)
                    assertEquals(RestoreRecoveryState.Recovering, freshCoordinator.recoveryState.value)
                    freshCoordinator.recoverUnfinishedRestore()
                    assertEquals(RestoreRecoveryState.Ready, freshCoordinator.recoveryState.value)
                    assertEquals("SourceBike", vRepo.getAllVehiclesList().single().name)
                    assertEquals(ThemeMode.DARK, pRepo.readInitializedSettings().themeMode)
                    assertTrue(store.exists(savedAttFile))
                    val restoredUpi = db.upiHandoffDao().getById(expectedUpiId)
                    assertEquals(UpiHandoffStatus.SAVED_PENDING_LAUNCH.name, restoredUpi?.status)
                    assertEquals(1, db.upiHandoffDao().getAll().size)

                    // Finding D: permanent journal corruption offers recoverFromSavedSnapshot().
                    val prevInternal = manager.exportInternalSnapshot()
                    val backupDir = File(journal.recoveryDir, "attachments_backup")
                    assertTrue(store.snapshotReferencedAttachments(prevInternal.data.attachments, backupDir))
                    journal.writeRollbackPayload(backupJson.encodeToString(InternalRestoreSnapshot.serializer(), prevInternal))
                    File(tempDir, "restore_journal.json").writeText("{broken json")
                    val interrupted = store.createRestoreSessionDir()
                    val blocked = store.createInspectionDir()
                    val stillOpen = store.createInspectionDir()
                    freshCoordinator.recoverUnfinishedRestore()
                    val req = freshCoordinator.recoveryState.value as RestoreRecoveryState.RecoveryRequired
                    assertTrue(req.isPermanentCorruption)
                    assertTrue(req.canRestoreSavedSnapshot)
                    assertFailsWith<RestoreFailedError> {
                        freshCoordinator.applyRestore(manager.prepareRestore(targetPayload), blocked.absolutePath, null, null)
                    }
                    assertFalse(blocked.exists())
                    assertTrue(interrupted.exists())
                    freshCoordinator.recoverFromSavedSnapshot()
                    assertFalse(interrupted.exists())
                    assertTrue(stillOpen.exists())
                    store.discardRestoreSession(stillOpen)
                    assertEquals(RestoreRecoveryState.Ready, freshCoordinator.recoveryState.value)
                    assertEquals("SourceBike", vRepo.getAllVehiclesList().single().name)
                    assertEquals(1, db.upiHandoffDao().getAll().size)

                    // Finding C: concurrent recoverUnfinishedRestore() is ignored while applyRestore() holds the mutex.
                    val paused = CompletableDeferred<Unit>()
                    val release = CompletableDeferred<Unit>()
                    val lockCoordinator = AndroidRestoreCoordinator(
                        manager, store, journal,
                        onBeforeFilePromotion = {
                            paused.complete(Unit)
                            kotlinx.coroutines.runBlocking { release.await() }
                        }
                    )
                    val restoreJob = async {
                        lockCoordinator.applyRestore(
                            prepared = manager.prepareRestore(targetPayload),
                            stagedAttachmentsDir = null,
                            legacySourceDistance = null,
                            legacySourceFuel = null
                        )
                    }
                    paused.await()
                    try {
                        val concurrent = store.createInspectionDir()
                        assertFailsWith<RestoreFailedError> {
                            lockCoordinator.applyRestore(manager.prepareRestore(targetPayload), concurrent.absolutePath, null, null)
                        }
                        assertFalse(concurrent.exists())
                        assertEquals(RestoreRecoveryState.Restoring, lockCoordinator.recoveryState.value)
                        // A concurrent recovery must not interrupt the active restore.
                        lockCoordinator.recoverUnfinishedRestore()
                        assertEquals(RestoreRecoveryState.Restoring, lockCoordinator.recoveryState.value)
                    } finally {
                        release.complete(Unit)
                    }
                    restoreJob.await()
                    assertEquals(RestoreRecoveryState.Ready, lockCoordinator.recoveryState.value)
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun recreatedPickerRestoresFirstFillAndEditWithoutLosingStagedFiles() = runBlocking {
        val tempDir = Files.createTempDirectory("fg_picker_restart").toFile()
        try {
            val store = AndroidAttachmentStore(tempDir)
            withTestDatabaseFile { file ->
                file.open().useDatabase { db ->
                    val app = AppContainer(db, attachmentStore = store)
                    val vehicleId = db.vehicleDao().insert(Vehicle(name = "Car", type = VehicleType.CAR).toEntity())
                    suspend fun open(handle: SavedStateHandle, entryId: Long? = null): FuelEntryViewModel {
                        val vm = FuelEntryViewModel(
                            app.fuelRepository, app.vehicleRepository, app.refuellingGapMutationService,
                            app.refuellingGapRepository, attachmentDao = app.fuelEntryAttachmentDao,
                            attachmentStore = store, pickerState = handle,
                            mode = if (entryId == null) FuelEntryMode.ADD else FuelEntryMode.EDIT
                        )
                        withContext(Dispatchers.Main) {
                            if (entryId == null) vm.loadVehicleDefaults(vehicleId)
                            else vm.loadEntry(vehicleId, entryId)
                        }
                        withTimeout(5000) { vm.uiState.first { it.currency != null && !it.restoringPickerDraft } }
                        return vm
                    }

                    suspend fun restart(vm: FuelEntryViewModel, state: SavedStateHandle): SavedStateHandle {
                        val snapshot = withContext(Dispatchers.Main) {
                            val saved = checkNotNull(state.get<String>(FuelPickerDraft.KEY))
                            ViewModelStore().apply { put("fuel", vm) }.clear()
                            SavedStateHandle(mapOf(FuelPickerDraft.KEY to saved))
                        }
                        store.cleanupOrphanedStaging()
                        return snapshot
                    }

                    val camera = File(tempDir, "receipt_${java.util.UUID.randomUUID()}.jpg")
                    val firstHandle = SavedStateHandle()
                    val first = open(firstHandle)
                    withContext(Dispatchers.Main) {
                        first.updateOdometer("1000")
                        first.updateAmountPaid("1000")
                        first.updateFuelPrice("100")
                        first.toggleAdditionalInputs()
                        first.onDiscardCameraFile = { File(tempDir, it).delete() }
                        assertTrue(first.beginPicker(vehicleId, camera.name))
                        assertFalse(first.beginPicker(vehicleId, null))
                    }
                    camera.writeBytes(testJpegBytes())
                    val returnedHandle = restart(first, firstHandle)
                    val returned = open(returnedHandle)
                    assertEquals(camera.name, returned.pendingCameraFileName)
                    assertEquals("1000", returned.uiState.value.odometer)
                    assertEquals("1000", returned.uiState.value.amountPaid)
                    assertEquals("100", returned.uiState.value.fuelPrice)
                    assertEquals(10.0, returned.uiState.value.fuelQuantity.toDouble())
                    assertTrue(returned.uiState.value.isAdditionalInputsExpanded)
                    assertTrue(app.fuelRepository.getEntriesForVehicleList(vehicleId).isEmpty())
                    val captured = store.stageCapturedPhoto(camera)
                    withContext(Dispatchers.Main) {
                        returned.finishPicker()
                        assertFalse(returnedHandle.contains(FuelPickerDraft.KEY))
                        returned.onAttachmentStaged(captured)
                        returned.saveFuel(vehicleId)
                    }
                    withTimeout(5000) { returned.uiState.first { it.saveSuccessful } }
                    val id = app.fuelRepository.getEntriesForVehicleList(vehicleId).single().id
                    assertEquals(captured.id, db.fuelEntryAttachmentDao().getForEntry(id).single().id)

                    val editHandle = SavedStateHandle()
                    val edit = open(editHandle, id)
                    val staged = store.stageFromBytes(testJpegBytes(Color.RED))
                    withContext(Dispatchers.Main) {
                        edit.updateOdometer("1100")
                        edit.removeAttachment(edit.uiState.value.attachments.single())
                        edit.onAttachmentStaged(staged)
                        assertTrue(edit.beginPicker(vehicleId, null))
                    }
                    val galleryHandle = restart(edit, editHandle)
                    val restored = open(galleryHandle, id)
                    assertEquals("1100", restored.uiState.value.odometer)
                    assertEquals(staged, restored.uiState.value.attachments.single().staged)
                    assertTrue(store.isStagedAttachmentValid(staged))
                    withContext(Dispatchers.Main) {
                        restored.finishPicker() // Gallery cancelled.
                        assertFalse(galleryHandle.contains(FuelPickerDraft.KEY))
                        restored.saveFuel(vehicleId)
                    }
                    val warning = withTimeout(5000) { restored.uiState.first { it.saveWarning != null }.saveWarning }
                    assertEquals(FuelEntryWarningKind.REMOVE_IMAGES, warning?.kind)
                    withContext(Dispatchers.Main) {
                        restored.dismissSoftWarningDialog()
                        ViewModelStore().apply { put("fuel", restored) }.clear()
                    }
                    assertFalse(store.isStagedAttachmentValid(staged))
                    assertTrue(store.exists(captured.fileName))
                    assertEquals(1000.0, app.fuelRepository.getEntryById(id)?.odometerKm)
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun abandonedAndRejectedPickerDraftsReleaseOnlyTheirTemporaryFiles() = runBlocking {
        val tempDir = Files.createTempDirectory("fg_picker_abandon").toFile()
        try {
            val store = AndroidAttachmentStore(tempDir)
            withTestDatabaseFile { file ->
                file.open().useDatabase { db ->
                    val app = AppContainer(db, attachmentStore = store)
                    val id = db.vehicleDao().insert(Vehicle(name = "Car", type = VehicleType.CAR).toEntity())
                    val unrelated = store.stageFromBytes(testJpegBytes(Color.GREEN))
                    fun model(handle: SavedStateHandle) = FuelEntryViewModel(
                        app.fuelRepository, app.vehicleRepository, app.refuellingGapMutationService,
                        attachmentStore = store, pickerState = handle
                    )
                    for (rejectOnRecreation in listOf(false, true)) {
                        val handle = SavedStateHandle()
                        val staged = store.stageFromBytes(testJpegBytes())
                        val capture = File(tempDir, "receipt_${java.util.UUID.randomUUID()}.jpg").apply { writeText("pending") }
                        val initial = model(handle)
                        withContext(Dispatchers.Main) {
                            initial.onAttachmentStaged(staged)
                            assertTrue(initial.beginPicker(if (rejectOnRecreation) id + 1 else id, capture.name))
                            if (!rejectOnRecreation) {
                                initial.onDiscardCameraFile = { File(tempDir, it).delete() }
                                initial.abandonPickerDraft()
                            }
                            ViewModelStore().apply { put("fuel", initial) }.clear()
                        }
                        if (rejectOnRecreation) {
                            assertTrue(capture.exists())
                            val recreated = model(handle)
                            withContext(Dispatchers.Main) { recreated.loadVehicleDefaults(id) }
                            withTimeout(5000) { recreated.uiState.first { !it.restoringPickerDraft } }
                            withContext(Dispatchers.Main) {
                                recreated.onDiscardCameraFile = { File(tempDir, it).delete() }
                                ViewModelStore().apply { put("fuel", recreated) }.clear()
                            }
                        }
                        assertFalse(handle.contains(FuelPickerDraft.KEY))
                        assertFalse(capture.exists())
                        assertFalse(File(store.stagingDir, staged.fileName).exists())
                        assertTrue(store.isStagedAttachmentValid(unrelated))
                    }
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun viewModelCleanupDiscardsUnclaimedCameraAndLateStagedFiles() = runBlocking {
        val tempDir = Files.createTempDirectory("fg_att_f").toFile()
        try {
            val store = AndroidAttachmentStore(tempDir)
            withTestDatabaseFile { file ->
                file.open().useDatabase { db ->
                    val vRepo = RoomVehicleRepository(db.vehicleDao(), db.fuelEntryDao(), db)
                    val fRepo = RoomFuelRepository(db.fuelEntryDao())
                    val gRepo = RoomRefuellingGapRepository(db.refuellingGapDao())
                    val service = RefuellingGapMutationService(db, db.refuellingGapDao(), db.fuelEntryDao(), db.vehicleDao())
                    var cleanedCamera: String? = null
                    val vmStore = ViewModelStore()
                    val vm = FuelEntryViewModel(fRepo, vRepo, service, gRepo, attachmentStore = store)
                    vm.pendingCameraFileName = "receipt_pending.jpg"
                    vm.onDiscardCameraFile = { cleanedCamera = it }
                    vmStore.put("fuel", vm)

                    val stagedBeforeExit = store.stageFromBytes(testJpegBytes(Color.BLUE))
                    vm.onAttachmentStaged(stagedBeforeExit)
                    vmStore.clear()

                    assertEquals("receipt_pending.jpg", cleanedCamera)
                    assertFalse(File(store.stagingDir, stagedBeforeExit.fileName).exists())

                    // A late staging result arriving after onCleared() must be discarded immediately.
                    val lateStaged = store.stageFromBytes(testJpegBytes(Color.RED))
                    vm.onAttachmentStaged(lateStaged)
                    assertFalse(File(store.stagingDir, lateStaged.fileName).exists())
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun preparationFailureAndPostCommitHousekeepingNeverStickInRestoringAndUpiMismatchRollsBack() = runBlocking {
        val tempDir = Files.createTempDirectory("fg_att_r3").toFile()
        try {
            val now = 1_700_000_000_000L
            val store = AndroidAttachmentStore(tempDir, clock = { now })
            val journal = RestoreJournal(tempDir)
            withTestDatabaseFile { file ->
                file.open().useDatabase { db ->
                    val vRepo = RoomVehicleRepository(db.vehicleDao(), db.fuelEntryDao(), db, db.fuelEntryAttachmentDao(), db.pendingFileDeletionDao(), store)
                    val fRepo = RoomFuelRepository(db.fuelEntryDao())
                    val gRepo = RoomRefuellingGapRepository(db.refuellingGapDao())
                    val pRepo = UserPreferencesRepository(db, vehicleDao = db.vehicleDao())
                    val service = RefuellingGapMutationService(
                        db, db.refuellingGapDao(), db.fuelEntryDao(), db.vehicleDao(),
                        upiHandoffDao = db.upiHandoffDao(),
                        attachmentDao = db.fuelEntryAttachmentDao(),
                        pendingDeletionDao = db.pendingFileDeletionDao(),
                        attachmentStore = store
                    )
                    val manager = BackupAndRestoreManager(
                        db, vRepo, fRepo, pRepo, gRepo,
                        attachmentDao = db.fuelEntryAttachmentDao(),
                        upiHandoffDao = db.upiHandoffDao()
                    )

                    val vId = vRepo.addVehicle(Vehicle(name = "KeepMe", type = VehicleType.CAR, currency = Currency.INR))
                    val att = store.stageFromBytes(testJpegBytes(Color.BLUE))
                    service.saveFuelEntryForUpi(
                        operationId = "upi-keep-1",
                        entry = FuelEntry(vehicleId = vId, dateMillis = now, odometerKm = 500.0, amountPaid = 500.0, fuelPrice = 100.0, fuelQuantity = 5.0, fullTank = true),
                        expectedCurrency = Currency.INR,
                        attachmentChanges = AttachmentSaveChanges(stagedAdditions = listOf(att))
                    )
                    val targetPayload = backupJson.encodeToString(
                        BackupData.serializer(),
                        BackupData(
                            version = 3,
                            vehicles = listOf(com.example.mileagetracker.backup.BackupVehicle(2L, "NewCar", "XX", com.example.mileagetracker.domain.model.FuelType.PETROL, VehicleType.CAR, 50.0, 1.5, Currency.USD)),
                            fuelEntries = emptyList(),
                            settings = com.example.mileagetracker.backup.BackupSettings(ThemeMode.LIGHT, DistanceUnit.KM, FuelUnit.LITRES, Currency.USD)
                        )
                    )

                    // 1. Failing initial PREPARED journal write must return Ready, preserve live data, and clean temp recovery files.
                    val failPrep = AndroidRestoreCoordinator(
                        manager, store, journal,
                        onBeforeJournalWrite = { state ->
                            if (state == RestoreJournalState.PREPARED) throw RuntimeException("Disk error on initial journal")
                        }
                    )
                    assertFailsWith<RestoreFailedError> {
                        failPrep.applyRestore(manager.prepareRestore(targetPayload), null, null, null)
                    }
                    assertEquals(RestoreRecoveryState.Ready, failPrep.recoveryState.value)
                    assertEquals("KeepMe", vRepo.getAllVehiclesList().single().name)
                    assertTrue(store.exists(att.fileName))
                    assertTrue(journal.readResult() is RestoreJournalReadResult.Absent)
                    assertFalse(journal.recoveryDir.exists())

                    // 2. Identical DB data/images but missing UPI handoff row must still roll back and restore UPI op!
                    val prevWithUpi = manager.exportInternalSnapshot()
                    assertEquals(1, prevWithUpi.upiOperations.size)
                    val backupDir = File(journal.recoveryDir, "attachments_backup")
                    assertTrue(store.snapshotReferencedAttachments(prevWithUpi.data.attachments, backupDir))
                    val rollbackFile = journal.writeRollbackPayload(backupJson.encodeToString(InternalRestoreSnapshot.serializer(), prevWithUpi))
                    db.upiHandoffDao().deleteAll()
                    assertEquals(0, db.upiHandoffDao().getAll().size)
                    journal.write(RestoreJournalRecord("op-upi", RestoreJournalState.PREPARED, now, rollbackFile.absolutePath, null, backupDir.absolutePath, null))
                    failPrep.recoverUnfinishedRestore()
                    assertEquals(RestoreRecoveryState.Ready, failPrep.recoveryState.value)
                    assertEquals(1, db.upiHandoffDao().getAll().size)
                    assertEquals("upi-keep-1", db.upiHandoffDao().getAll().single().operationId)

                    // 3. Failing pendingDeletionNamesProvider after commit must NOT stick in Restoring!
                    val failHousekeeping = AndroidRestoreCoordinator(
                        manager, store, journal,
                        pendingDeletionNamesProvider = { throw RuntimeException("Transient DB error") }
                    )
                    failHousekeeping.applyRestore(manager.prepareRestore(targetPayload), null, null, null)
                    assertEquals(RestoreRecoveryState.Ready, failHousekeeping.recoveryState.value)
                    assertEquals("NewCar", vRepo.getAllVehiclesList().single().name)

                    // 4. Quarantine retention deletes only files older than 7 days.
                    val oldFile = File(store.quarantineDir, "old.jpg").apply {
                        writeBytes(byteArrayOf(1))
                        setLastModified(now - AndroidAttachmentStore.DEFAULT_QUARANTINE_RETENTION_MILLIS - 1_000L)
                    }
                    val freshFile = File(store.quarantineDir, "fresh.jpg").apply {
                        writeBytes(byteArrayOf(2))
                        setLastModified(now - 1_000L)
                    }
                    store.cleanupExpiredQuarantine(nowMillis = now)
                    assertFalse(oldFile.exists())
                    assertTrue(freshFile.exists())
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
