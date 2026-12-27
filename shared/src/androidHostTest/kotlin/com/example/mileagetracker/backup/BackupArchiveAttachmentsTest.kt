package com.example.mileagetracker.backup

import com.example.mileagetracker.attachment.AndroidAttachmentStore
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.ThemeMode
import com.example.mileagetracker.domain.attachment.AttachmentPolicy
import com.example.mileagetracker.domain.model.FuelType
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.ui.settings.RestorePreview
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BackupArchiveAttachmentsTest {
    private lateinit var tempDir: File
    private lateinit var store: AndroidAttachmentStore

    @BeforeTest
    fun setUp() {
        tempDir = Files.createTempDirectory("fg_archive_att_test").toFile()
        store = AndroidAttachmentStore(tempDir)
    }

    @AfterTest
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun createService(limits: BackupArchiveLimits = BackupArchiveLimits()) =
        AndroidBackupArchiveService(
            appVersion = "1.0",
            platform = "Android 16",
            limits = limits,
            clock = { Instant.parse("2026-12-27T10:00:00Z").toEpochMilli() },
            zoneId = { ZoneId.of("Asia/Kolkata") },
            attachmentStore = store
        )

    private fun putStoredAttachment(id: String, bytes: ByteArray, ext: String = "jpg"): BackupFuelEntryAttachment {
        val mediaType = if (ext == "png") AttachmentPolicy.MEDIA_TYPE_PNG else AttachmentPolicy.MEDIA_TYPE_JPEG
        val fileName = "$id.$ext"
        File(store.attachmentsDir, fileName).writeBytes(bytes)
        return BackupFuelEntryAttachment(
            id = id,
            fuelEntryId = 100L,
            fileName = fileName,
            mediaType = mediaType,
            byteLength = bytes.size.toLong(),
            sha256 = AndroidAttachmentStore.sha256Hex(bytes),
            createdAtMillis = 1_700_000_001_000L,
            sortOrder = 0
        )
    }

    private fun sampleData(attachments: List<BackupFuelEntryAttachment>) = BackupData(
        version = BackupVersion.CURRENT,
        vehicles = listOf(
            BackupVehicle(1L, "Civic", "KA-01-AB-1234", FuelType.PETROL, VehicleType.CAR, 55.0, 1.5, Currency.INR)
        ),
        fuelEntries = listOf(
            BackupFuelEntry(100L, 1L, 1_700_000_000_000L, 12_000.0, 55.0, 1.5, 36.67, true)
        ),
        settings = BackupSettings(ThemeMode.DARK, DistanceUnit.KM, FuelUnit.LITRES, Currency.INR),
        attachments = attachments
    )

    @Test
    fun roundTripsFiveAttachmentsOnOneFuelEntry() {
        val service = createService()
        val rawFiles = (1..5).map { idx ->
            val bytes = "image-payload-$idx".repeat(30).encodeToByteArray()
            putStoredAttachment("att-$idx", bytes, if (idx == 5) "png" else "jpg").copy(sortOrder = idx - 1) to bytes
        }
        val data = sampleData(rawFiles.map { it.first })
        val payloadJson = backupJson.encodeToString(BackupData.serializer(), data)

        val export = service.createArchive(payloadJson, includeImages = true, hasExistingImages = true)
        val inspection = service.inspectArchive(export.bytes)
        try {
            assertEquals(BackupImageStatus.INCLUDED, inspection.manifest.imageStatus)
            assertEquals(5, inspection.manifest.attachmentCount)
            assertEquals(5, inspection.data.attachments.size)
            assertNotNull(inspection.stagedAttachmentsDir)

            val stagedDir = File(inspection.stagedAttachmentsDir!!)
            for ((att, expectedBytes) in rawFiles) {
                val stagedFile = File(stagedDir, att.fileName)
                assertTrue(stagedFile.isFile)
                assertContentEquals(expectedBytes, stagedFile.readBytes())
            }
        } finally {
            service.discardInspection(inspection)
        }
    }

    @Test
    fun previewCanBeDiscardedOrClaimedExactlyOnce() {
        val service = createService()
        val data = sampleData(listOf(putStoredAttachment("photo", byteArrayOf(1, 2, 3))))
        val archive = service.createArchive(backupJson.encodeToString(BackupData.serializer(), data), true, true)
        fun preview() = RestorePreview(
            PreparedBackupRestore(data), isArchive = true, imagesExcluded = false,
            inspection = service.inspectArchive(archive.bytes)
        )
        val cancelled = preview()
        val confirmed = preview()
        val discarded = checkNotNull(cancelled.discardIfPending())
        service.discardInspection(discarded)
        assertFalse(File(checkNotNull(discarded.stagedAttachmentsDir)).exists())
        assertEquals(null, cancelled.discardIfPending())
        assertFailsWith<IllegalStateException> { cancelled.claim() }

        confirmed.claim()
        assertEquals(null, confirmed.discardIfPending())
        assertFailsWith<IllegalStateException> { confirmed.claim() }
        val active = checkNotNull(confirmed.inspection)
        assertTrue(File(checkNotNull(active.stagedAttachmentsDir), "photo.jpg").isFile)
        service.discardInspection(active)
    }

    @Test
    fun recoverySweepProtectsOpenInspectionsAndLiveFiles() {
        val orphan = store.createRestoreSessionDir()
        val preview = store.createInspectionDir()
        val live = File(store.attachmentsDir, "saved.jpg").apply { writeText("live") }
        store.cleanupRestoreStagingSessions()
        assertFalse(orphan.exists())
        assertTrue(preview.isDirectory)
        store.releaseInspection(preview)
        store.cleanupRestoreStagingSessions()
        assertFalse(preview.exists())
        store.discardRestoreSession(store.attachmentsDir)
        assertTrue(live.isFile)
    }

    @Test
    fun excludedBackupOmitsImagesAndSetsExcludedStatus() {
        val service = createService()
        val data = sampleData(emptyList())
        val payloadJson = backupJson.encodeToString(BackupData.serializer(), data)

        val export = service.createArchive(payloadJson, includeImages = false, hasExistingImages = true)
        val inspection = service.inspectArchive(export.bytes)
        assertEquals(BackupImageStatus.EXCLUDED, inspection.manifest.imageStatus)
        assertEquals(0, inspection.manifest.attachmentCount)
        assertTrue(inspection.data.attachments.isEmpty())
    }

    @Test
    fun oversizedImagesThrowDistinctFallbackError() {
        val tightService = createService(
            limits = BackupArchiveLimits(maxTotalAttachmentsBytes = 50L)
        )
        val att = putStoredAttachment("big-1", ByteArray(100) { 7 })
        val data = sampleData(listOf(att))
        val payloadJson = backupJson.encodeToString(BackupData.serializer(), data)

        assertFailsWith<BackupArchiveTooLargeWithImagesError> {
            tightService.createArchive(payloadJson, includeImages = true, hasExistingImages = true)
        }
    }

    @Test
    fun rejectsMissingUnreferencedAndCorruptAttachmentInArchive() {
        val service = createService()
        val bytes = "receipt-bytes".encodeToByteArray()
        val att = putStoredAttachment("chk-1", bytes)
        val data = sampleData(listOf(att))
        val payloadBytes = backupJson.encodeToString(BackupData.serializer(), data).encodeToByteArray()
        val manifest = BackupArchiveManifest(
            packageFormatVersion = BACKUP_ARCHIVE_FORMAT_VERSION,
            createdAt = "2026-12-27T10:00:00Z",
            createdAtOffset = "+05:30",
            appVersion = "1.0",
            platform = "Android 16",
            backupPayload = BackupPayloadReference(
                path = BACKUP_ARCHIVE_PAYLOAD_NAME,
                schemaVersion = data.version,
                byteLength = payloadBytes.size.toLong(),
                sha256 = AndroidAttachmentStore.sha256Hex(payloadBytes)
            ),
            imageStatus = BackupImageStatus.INCLUDED,
            attachments = listOf(
                BackupAttachmentReference(
                    id = att.id,
                    path = AttachmentPolicy.archivePathFor(att.fileName),
                    mediaType = att.mediaType,
                    byteLength = att.byteLength,
                    sha256 = att.sha256
                )
            ),
            entryCount = data.fuelEntries.size,
            attachmentCount = 1
        )
        val manifestBytes = backupJson.encodeToString(BackupArchiveManifest.serializer(), manifest).encodeToByteArray()

        // Missing file promised by manifest
        assertFailsWith<InvalidBackupArchiveError> {
            service.inspectArchive(
                zipOf(
                    BACKUP_ARCHIVE_PAYLOAD_NAME to payloadBytes,
                    BACKUP_ARCHIVE_MANIFEST_NAME to manifestBytes
                )
            )
        }

        // Checksum mismatch
        assertFailsWith<InvalidBackupArchiveError> {
            service.inspectArchive(
                zipOf(
                    BACKUP_ARCHIVE_PAYLOAD_NAME to payloadBytes,
                    BACKUP_ARCHIVE_MANIFEST_NAME to manifestBytes,
                    AttachmentPolicy.archivePathFor(att.fileName) to "corrupt-bytes".encodeToByteArray()
                )
            )
        }

        // Unreferenced extra attachment file
        assertFailsWith<InvalidBackupArchiveError> {
            service.inspectArchive(
                zipOf(
                    BACKUP_ARCHIVE_PAYLOAD_NAME to payloadBytes,
                    BACKUP_ARCHIVE_MANIFEST_NAME to manifestBytes,
                    AttachmentPolicy.archivePathFor(att.fileName) to bytes,
                    "attachments/extra.jpg" to byteArrayOf(1, 2, 3)
                )
            )
        }

        // Unsafe traversal filename
        assertFailsWith<InvalidBackupArchiveError> {
            service.inspectArchive(
                zipOf(
                    BACKUP_ARCHIVE_PAYLOAD_NAME to payloadBytes,
                    BACKUP_ARCHIVE_MANIFEST_NAME to manifestBytes,
                    "attachments/../evil.jpg" to byteArrayOf(1, 2, 3)
                )
            )
        }
    }

    @Test
    fun streamingExportEnforcesArchiveLimitDuringWriteAndCleansUpTempFile() {
        val exportDir = File(tempDir, "exports").apply { mkdirs() }
        val tightArchiveService = AndroidBackupArchiveService(
            appVersion = "1.0",
            platform = "Android 16",
            limits = BackupArchiveLimits(maxArchiveBytes = 2_000L),
            clock = { Instant.parse("2026-12-27T10:00:00Z").toEpochMilli() },
            zoneId = { ZoneId.of("Asia/Kolkata") },
            attachmentStore = store,
            exportDir = exportDir
        )
        // High-entropy incompressible bytes so compressed ZIP exceeds 2,000 bytes during write.
        val randomBytes = java.util.Random(42).let { rng -> ByteArray(5_000).also { rng.nextBytes(it) } }
        val att = putStoredAttachment("stream-1", randomBytes)
        val data = sampleData(listOf(att))
        val payloadJson = backupJson.encodeToString(BackupData.serializer(), data)

        assertFailsWith<BackupArchiveTooLargeWithImagesError> {
            tightArchiveService.createArchiveFile(payloadJson, includeImages = true, hasExistingImages = true)
        }
        assertTrue(exportDir.listFiles().orEmpty().isEmpty(), "Temp export file must be cleaned up on limit overflow")
    }

    @Test
    fun restoreJournalDistinguishesAbsentPresentAndCorrupted() {
        val journal = RestoreJournal(tempDir)
        assertTrue(journal.readResult() is RestoreJournalReadResult.Absent)

        val record = RestoreJournalRecord(
            operationId = "op-1",
            state = RestoreJournalState.PREPARED,
            createdAtMillis = 123L,
            backupJsonPath = "/tmp/prev.json",
            targetJsonPath = "/tmp/target.json",
            attachmentsBackupDir = "/tmp/backup",
            stagedAttachmentsDir = null
        )
        journal.write(record)
        val present = journal.readResult()
        assertTrue(present is RestoreJournalReadResult.Present)
        assertEquals(record, present.record)

        File(tempDir, "restore_journal.json").writeText("{not valid json")
        val corrupted = journal.readResult()
        assertTrue(corrupted is RestoreJournalReadResult.Corrupted)
        assertTrue(corrupted.isPermanent)

        // Quarantine preserves the corrupt journal file as forensic evidence.
        assertTrue(journal.quarantineCorruptedJournal(999L))
        assertTrue(journal.readResult() is RestoreJournalReadResult.Absent)
        assertTrue(File(tempDir, "restore_journal.corrupt_999.json").isFile)
        File(tempDir, "restore_journal.json").writeText("{second error")
        assertTrue(journal.quarantineCorruptedJournal(999L))
        val copies = tempDir.listFiles()!!.filter { it.name.startsWith("restore_journal.corrupt_999") }
        assertEquals(2, copies.size)
        assertEquals(setOf("{not valid json", "{second error"), copies.map { it.readText() }.toSet())
    }

    @Test
    fun restoreJournalClearPreservesSnapshotsIfJournalCannotBeDeleted() {
        val journal = RestoreJournal(tempDir)
        val snap = journal.writeRollbackPayload("{}")
        journal.write(
            RestoreJournalRecord(
                operationId = "op-del",
                state = RestoreJournalState.PREPARED,
                createdAtMillis = 123L,
                backupJsonPath = snap.absolutePath,
                targetJsonPath = null,
                attachmentsBackupDir = tempDir.absolutePath,
                stagedAttachmentsDir = null
            )
        )
        // On non-root POSIX hosts, making parent directory read-only blocks unlink.
        val readOnlySet = tempDir.setWritable(false)
        try {
            if (readOnlySet && !tempDir.canWrite()) {
                assertTrue(!journal.clear(), "clear() must return false when journal unlink fails")
                assertTrue(snap.isFile, "recovery snapshot must be preserved when journal deletion fails")
            }
        } finally {
            tempDir.setWritable(true)
        }
        assertTrue(journal.clear())
        assertTrue(!snap.exists())
    }

    private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
