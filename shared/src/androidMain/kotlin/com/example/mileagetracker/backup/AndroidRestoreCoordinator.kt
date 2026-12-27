package com.example.mileagetracker.backup

import com.example.mileagetracker.attachment.AndroidAttachmentStore
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException

/**
 * Android implementation of the Roadmap Section 14.4 atomic restore & recovery protocol.
 */
class AndroidRestoreCoordinator(
    private val backupAndRestoreManager: BackupAndRestoreManager,
    private val attachmentStore: AndroidAttachmentStore,
    private val restoreJournal: RestoreJournal,
    private val clock: () -> Long = System::currentTimeMillis
) : RestoreCoordinator {

    override suspend fun applyRestore(
        prepared: PreparedBackupRestore,
        stagedAttachmentsDir: String?,
        legacySourceDistance: DistanceUnit?,
        legacySourceFuel: FuelUnit?
    ) {
        val opId = UUID.randomUUID().toString()
        val stagedDir = stagedAttachmentsDir?.let { File(it) }
        val emptyDir = if (stagedDir == null) {
            attachmentStore.createRestoreSessionDir("empty_$opId")
        } else {
            null
        }
        val sourceDir = stagedDir ?: checkNotNull(emptyDir)

        val backupJsonText = runCatching { backupAndRestoreManager.exportJson(includeImages = true) }
            .getOrElse { error ->
                if (error is EmptyBackupDataError) "" else throw error
            }
        val rollbackPayloadFile = restoreJournal.writeRollbackPayload(backupJsonText)
        val backupAttachmentsDir = File(restoreJournal.recoveryDir, "attachments_backup")
        attachmentStore.snapshotCurrentAttachments(backupAttachmentsDir)

        var journal = RestoreJournalRecord(
            operationId = opId,
            state = RestoreJournalState.PREPARED,
            createdAtMillis = clock(),
            backupJsonPath = rollbackPayloadFile.absolutePath,
            attachmentsBackupDir = backupAttachmentsDir.absolutePath,
            stagedAttachmentsDir = sourceDir.absolutePath
        )
        restoreJournal.write(journal)

        try {
            backupAndRestoreManager.applyRestore(
                prepared = prepared,
                legacySourceDistance = legacySourceDistance,
                legacySourceFuel = legacySourceFuel
            )
            journal = journal.copy(state = RestoreJournalState.DB_APPLIED)
            restoreJournal.write(journal)

            attachmentStore.replaceAllAttachmentsFrom(sourceDir)
            journal = journal.copy(state = RestoreJournalState.FILES_PROMOTED)
            restoreJournal.write(journal)

            journal = journal.copy(state = RestoreJournalState.COMMITTED)
            restoreJournal.write(journal)
            restoreJournal.clear()
        } catch (error: Throwable) {
            // Attempt complete rollback; keep recovery snapshot intact if rollback itself fails.
            val rolledBack = runCatching {
                rollback(journal)
            }.isSuccess
            if (rolledBack) {
                restoreJournal.write(journal.copy(state = RestoreJournalState.ROLLED_BACK))
                restoreJournal.clear()
            }
            if (error is CancellationException) throw error
            if (error is BackupError) throw error
            throw RestoreFailedError(error)
        } finally {
            if (stagedDir != null) attachmentStore.deleteDirectoryRecursively(stagedDir)
            if (emptyDir != null) attachmentStore.deleteDirectoryRecursively(emptyDir)
        }
    }

    override suspend fun recoverUnfinishedRestore() {
        val record = restoreJournal.read() ?: return
        when (record.state) {
            RestoreJournalState.COMMITTED,
            RestoreJournalState.ROLLED_BACK,
            RestoreJournalState.FILES_PROMOTED -> {
                // DB and files are already consistent at target; clean up recovery artifacts.
                record.stagedAttachmentsDir?.let { attachmentStore.deleteDirectoryRecursively(File(it)) }
                restoreJournal.clear()
            }
            RestoreJournalState.PREPARED,
            RestoreJournalState.DB_APPLIED -> {
                val ok = runCatching { rollback(record) }.isSuccess
                if (ok) {
                    record.stagedAttachmentsDir?.let { attachmentStore.deleteDirectoryRecursively(File(it)) }
                    restoreJournal.clear()
                }
            }
        }
    }

    private suspend fun rollback(record: RestoreJournalRecord) {
        val backupAttachmentsDir = File(record.attachmentsBackupDir)
        if (backupAttachmentsDir.isDirectory) {
            attachmentStore.restoreFromSnapshot(backupAttachmentsDir)
        }
        val payloadFile = File(record.backupJsonPath)
        if (record.state == RestoreJournalState.DB_APPLIED && payloadFile.isFile) {
            val payloadJson = payloadFile.readText()
            if (payloadJson.isNotBlank()) {
                val previous = backupAndRestoreManager.prepareRestore(payloadJson)
                backupAndRestoreManager.applyRestore(previous)
            }
        }
    }
}
