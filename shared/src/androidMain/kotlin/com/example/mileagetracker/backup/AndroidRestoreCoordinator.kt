package com.example.mileagetracker.backup

import com.example.mileagetracker.attachment.AndroidAttachmentStore
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * Android implementation of the Roadmap Section 14.4 atomic restore & recovery protocol.
 * Starts in [RestoreRecoveryState.Recovering], serializes restore and recovery behind one
 * mutex, preserves local-only UPI handoffs across rollback, never erases intact live copies
 * when a rollback snapshot is incomplete, and runs all heavy work off the main thread.
 */
class AndroidRestoreCoordinator(
    private val backupAndRestoreManager: BackupAndRestoreManager,
    private val attachmentStore: AndroidAttachmentStore,
    private val restoreJournal: RestoreJournal,
    private val clock: () -> Long = System::currentTimeMillis,
    private val json: Json = backupJson,
    internal val onBeforeJournalWrite: ((RestoreJournalState) -> Unit)? = null,
    internal val onBeforeFilePromotion: (() -> Unit)? = null,
    private val pendingDeletionNamesProvider: (suspend () -> Set<String>)? = null
) : RestoreCoordinator {

    private val operationMutex = Mutex()
    private val _recoveryState = MutableStateFlow<RestoreRecoveryState>(RestoreRecoveryState.Recovering)
    override val recoveryState: StateFlow<RestoreRecoveryState> = _recoveryState.asStateFlow()

    override suspend fun applyRestore(
        prepared: PreparedBackupRestore,
        stagedAttachmentsDir: String?,
        legacySourceDistance: DistanceUnit?,
        legacySourceFuel: FuelUnit?
    ) {
        val incoming = stagedAttachmentsDir?.let(::File)
        val locked = operationMutex.tryLock()
        var handedOff = false
        try {
            if (!locked) {
                throw RestoreFailedError(IllegalStateException("Another restore or recovery operation is already running."))
            }
            withContext(Dispatchers.IO) {
                handedOff = true
                applyLocked(prepared, incoming, legacySourceDistance, legacySourceFuel)
            }
        } finally {
            if (locked) operationMutex.unlock()
            // Also covers cancellation before the IO dispatcher ever starts.
            if (!handedOff && incoming != null) {
                withContext(NonCancellable + Dispatchers.IO) {
                    attachmentStore.discardRestoreSession(incoming)
                }
            }
        }
    }

    private suspend fun applyLocked(
        prepared: PreparedBackupRestore,
        stagedDir: File?,
        legacySourceDistance: DistanceUnit?,
        legacySourceFuel: FuelUnit?
    ) {
        var stagingToCleanup = stagedDir
        var journalOwnsSource = false
        try {
            val existingJournal = restoreJournal.readResult()
            if (existingJournal !is RestoreJournalReadResult.Absent) {
                journalOwnsSource = existingJournal is RestoreJournalReadResult.Present &&
                    existingJournal.record.stagedAttachmentsDir == stagedDir?.absolutePath
                val message = "An unfinished restore must be recovered before starting a new backup or restore."
                _recoveryState.value = buildRecoveryRequired(existingJournal, message)
                throw RestoreFailedError(IllegalStateException(message))
            }

            _recoveryState.value = RestoreRecoveryState.Restoring

            val opId = UUID.randomUUID().toString()
            val sourceDir = stagedDir ?: attachmentStore.createRestoreSessionDir("empty_$opId")
            stagingToCleanup = sourceDir

            // Validate incoming files BEFORE touching snapshots or live data.
            val targetData = backupAndRestoreManager.materializeTargetSnapshot(
                prepared = prepared,
                legacySourceDistance = legacySourceDistance,
                legacySourceFuel = legacySourceFuel
            )
            if (!attachmentStore.verifyReferencedFilesIn(targetData.attachments, sourceDir)) {
                _recoveryState.value = RestoreRecoveryState.Ready
                throw RestoreFailedError(IllegalStateException("Incoming receipt images failed verification."))
            }

            // Capture complete internal rollback snapshot (including empty garage + UPI handoffs)
            // and write the initial PREPARED journal before any live mutation occurs.
            val previousInternal: InternalRestoreSnapshot
            val backupAttachmentsDir = File(restoreJournal.recoveryDir, "attachments_backup")
            var journal: RestoreJournalRecord
            try {
                previousInternal = backupAndRestoreManager.exportInternalSnapshot()
                val previousData = previousInternal.data
                if (!attachmentStore.snapshotReferencedAttachments(previousData.attachments, backupAttachmentsDir)) {
                    throw IllegalStateException("Could not verify existing receipt images before restore. Nothing was changed.")
                }

                val rollbackPayloadFile = restoreJournal.writeRollbackPayload(
                    json.encodeToString(InternalRestoreSnapshot.serializer(), previousInternal)
                )
                val targetPayloadFile = restoreJournal.writeTargetPayload(
                    json.encodeToString(InternalRestoreSnapshot.serializer(), InternalRestoreSnapshot(targetData))
                )

                journal = RestoreJournalRecord(
                    operationId = opId,
                    state = RestoreJournalState.PREPARED,
                    createdAtMillis = clock(),
                    backupJsonPath = rollbackPayloadFile.absolutePath,
                    targetJsonPath = targetPayloadFile.absolutePath,
                    attachmentsBackupDir = backupAttachmentsDir.absolutePath,
                    stagedAttachmentsDir = sourceDir.absolutePath
                )
                onBeforeJournalWrite?.invoke(RestoreJournalState.PREPARED)
                restoreJournal.write(journal)
                journalOwnsSource = true
            } catch (error: Throwable) {
                // No live DB or file mutation has happened yet; clean up temporary recovery files.
                if (runCatching { restoreJournal.clear() }.getOrDefault(false)) {
                    _recoveryState.value = RestoreRecoveryState.Ready
                } else {
                    // A failed journal write may still have reached disk. Resolve its
                    // state in finally before deciding whether to release the source.
                    journalOwnsSource = true
                }
                if (error is CancellationException) throw error
                if (error is BackupError) throw error
                throw RestoreFailedError(error)
            }

            var filesPromoted = false
            var commitSucceeded = false
            try {
                backupAndRestoreManager.applyRestore(
                    prepared = prepared,
                    legacySourceDistance = legacySourceDistance,
                    legacySourceFuel = legacySourceFuel
                )
                journal = journal.copy(state = RestoreJournalState.DB_APPLIED)
                onBeforeJournalWrite?.invoke(RestoreJournalState.DB_APPLIED)
                restoreJournal.write(journal)

                onBeforeFilePromotion?.invoke()
                attachmentStore.replaceAllAttachmentsFrom(sourceDir, targetData.attachments)
                filesPromoted = true

                journal = journal.copy(state = RestoreJournalState.FILES_PROMOTED)
                onBeforeJournalWrite?.invoke(RestoreJournalState.FILES_PROMOTED)
                restoreJournal.write(journal)

                check(isConsistentWith(targetData)) {
                    "Restored data and image files did not match the target backup."
                }
                journal = journal.copy(state = RestoreJournalState.COMMITTED)
                onBeforeJournalWrite?.invoke(RestoreJournalState.COMMITTED)
                restoreJournal.write(journal)
                check(restoreJournal.clear()) { "Failed to clear restore journal after commit." }
                commitSucceeded = true
                _recoveryState.value = RestoreRecoveryState.Ready
            } catch (error: Throwable) {
                if (filesPromoted) {
                    val targetOk = runCatching { isConsistentWith(targetData) }.getOrDefault(false)
                    if (targetOk) {
                        val cleared = runCatching {
                            restoreJournal.write(journal.copy(state = RestoreJournalState.COMMITTED))
                            restoreJournal.clear()
                        }.getOrDefault(false)
                        if (cleared) {
                            commitSucceeded = true
                            _recoveryState.value = RestoreRecoveryState.Ready
                            return
                        }
                        _recoveryState.value = RestoreRecoveryState.RecoveryRequired(
                            message = "Restore completed, but finalizing the recovery journal failed. Please retry recovery."
                        )
                        if (error is CancellationException) throw error
                        if (error is BackupError) throw error
                        throw RestoreFailedError(error)
                    }
                }

                val rolledBack = runCatching {
                    rollbackToPreviousSafely(previousInternal, backupAttachmentsDir)
                }.getOrDefault(false)
                if (rolledBack) {
                    val cleared = runCatching {
                        restoreJournal.write(journal.copy(state = RestoreJournalState.ROLLED_BACK))
                        restoreJournal.clear()
                    }.getOrDefault(false)
                    if (cleared) {
                        _recoveryState.value = RestoreRecoveryState.Ready
                    } else {
                        _recoveryState.value = RestoreRecoveryState.RecoveryRequired(
                            message = "Original data was restored, but clearing the recovery journal failed. Please retry recovery."
                        )
                    }
                } else {
                    _recoveryState.value = RestoreRecoveryState.RecoveryRequired(
                        message = "Restore failed and automatic rollback could not complete. Your recovery snapshot has been kept safe."
                    )
                }
                if (error is CancellationException) throw error
                if (error is BackupError) throw error
                throw RestoreFailedError(error)
            } finally {
                if (commitSucceeded) {
                    // Best-effort post-commit housekeeping must never fail or roll back a committed restore.
                    runCatching { quarantineOrphansAfterConsistency(targetData) }
                }
            }
        } finally {
            // Invariant: never leave the application stuck in Restoring on any exit path.
            if (_recoveryState.value == RestoreRecoveryState.Restoring) {
                val journalState = runCatching { restoreJournal.readResult() }.getOrNull()
                _recoveryState.value = if (journalState is RestoreJournalReadResult.Absent) {
                    RestoreRecoveryState.Ready
                } else {
                    RestoreRecoveryState.RecoveryRequired(
                        message = "Restore was interrupted. Please retry recovery before continuing."
                    )
                }
            }
            stagingToCleanup?.let { dir ->
                if (!journalOwnsSource || _recoveryState.value == RestoreRecoveryState.Ready) {
                    runCatching { attachmentStore.discardRestoreSession(dir) }
                } else {
                    // Recovery owns this session until the journal is resolved.
                    attachmentStore.releaseInspection(dir)
                }
            }
        }
    }

    override suspend fun recoverUnfinishedRestore() = withContext(Dispatchers.IO) {
        if (!operationMutex.tryLock()) return@withContext
        try {
            _recoveryState.value = RestoreRecoveryState.Recovering
            when (val result = restoreJournal.readResult()) {
                RestoreJournalReadResult.Absent -> {
                    _recoveryState.value = RestoreRecoveryState.Ready
                }
                is RestoreJournalReadResult.Corrupted -> {
                    _recoveryState.value = buildRecoveryRequired(
                        result,
                        if (result.isPermanent) {
                            "Recovery journal is permanently corrupted. Existing data and recovery evidence have been preserved."
                        } else {
                            "Recovery journal could not be read due to a temporary storage error. Please retry recovery."
                        }
                    )
                }
                is RestoreJournalReadResult.Present -> {
                    val record = result.record
                    val recovered = runCatching { reconcileRecord(record) }.getOrDefault(false)
                    if (recovered) {
                        if (restoreJournal.clear()) {
                            record.stagedAttachmentsDir?.let { attachmentStore.discardRestoreSession(File(it)) }
                            _recoveryState.value = RestoreRecoveryState.Ready
                        } else {
                            _recoveryState.value = RestoreRecoveryState.RecoveryRequired(
                                message = "Data is consistent, but the recovery journal could not be cleared. Recovery files were preserved."
                            )
                        }
                    } else {
                        _recoveryState.value = RestoreRecoveryState.RecoveryRequired(
                            message = "Could not safely recover the interrupted restore. Your live data and recovery snapshot have been preserved."
                        )
                    }
                }
            }
        } finally {
            operationMutex.unlock()
        }
    }

    override suspend fun recoverFromSavedSnapshot() = withContext(Dispatchers.IO) {
        if (!operationMutex.tryLock()) return@withContext
        try {
            val savedFile = File(restoreJournal.recoveryDir, "previous_backup.json")
            val backupDir = File(restoreJournal.recoveryDir, "attachments_backup")
            val snapshot = readInternalSnapshotFile(savedFile.absolutePath)
            if (snapshot == null) {
                _recoveryState.value = RestoreRecoveryState.RecoveryRequired(
                    message = "No valid saved snapshot was found. Existing data has been left unchanged.",
                    isPermanentCorruption = true,
                    canRestoreSavedSnapshot = false
                )
                return@withContext
            }
            val ok = runCatching {
                rollbackToPreviousSafely(snapshot, backupDir)
            }.getOrDefault(false)
            if (ok && restoreJournal.quarantineCorruptedJournal(clock()) && restoreJournal.clear()) {
                // A permanently damaged journal cannot reliably identify its original session.
                runCatching { attachmentStore.cleanupRestoreStagingSessions() }
                _recoveryState.value = RestoreRecoveryState.Ready
            } else {
                _recoveryState.value = RestoreRecoveryState.RecoveryRequired(
                    message = "Could not complete recovery from the saved snapshot. Existing data and recovery files were preserved.",
                    isPermanentCorruption = true,
                    canRestoreSavedSnapshot = canSalvagePreviousSnapshot()
                )
            }
        } finally {
            operationMutex.unlock()
        }
    }

    private fun buildRecoveryRequired(
        result: RestoreJournalReadResult,
        message: String
    ): RestoreRecoveryState.RecoveryRequired {
        val permanent = (result as? RestoreJournalReadResult.Corrupted)?.isPermanent == true
        return RestoreRecoveryState.RecoveryRequired(
            message = message,
            isPermanentCorruption = permanent,
            canRestoreSavedSnapshot = permanent && canSalvagePreviousSnapshot()
        )
    }

    private fun canSalvagePreviousSnapshot(): Boolean {
        val savedFile = File(restoreJournal.recoveryDir, "previous_backup.json")
        val backupDir = File(restoreJournal.recoveryDir, "attachments_backup")
        val snapshot = readInternalSnapshotFile(savedFile.absolutePath) ?: return false
        return snapshot.data.attachments.all { att ->
            attachmentStore.verifyFileMatches(File(backupDir, att.fileName), att) ||
                attachmentStore.verifyFileMatches(File(attachmentStore.attachmentsDir, att.fileName), att)
        }
    }

    private suspend fun reconcileRecord(record: RestoreJournalRecord): Boolean {
        val previousSnapshot = readInternalSnapshotFile(record.backupJsonPath)
        val targetSnapshot = record.targetJsonPath?.let { readInternalSnapshotFile(it) }
        val backupAttachmentsDir = File(record.attachmentsBackupDir)

        return when (record.state) {
            RestoreJournalState.COMMITTED,
            RestoreJournalState.FILES_PROMOTED -> {
                if (targetSnapshot != null && isConsistentWith(targetSnapshot.data)) {
                    quarantineOrphansAfterConsistency(targetSnapshot.data)
                    true
                } else if (previousSnapshot != null && rollbackToPreviousSafely(previousSnapshot, backupAttachmentsDir)) {
                    true
                } else {
                    false
                }
            }
            RestoreJournalState.PREPARED,
            RestoreJournalState.DB_APPLIED,
            RestoreJournalState.ROLLED_BACK -> {
                if (previousSnapshot == null) return false
                rollbackToPreviousSafely(previousSnapshot, backupAttachmentsDir)
            }
        }
    }

    private suspend fun rollbackToPreviousSafely(
        previousSnapshot: InternalRestoreSnapshot,
        backupAttachmentsDir: File
    ): Boolean {
        // 1. Validate & safely restore files FIRST (never deleting an intact live copy if backupDir is incomplete!).
        if (!attachmentStore.restoreReferencedFilesSafely(previousSnapshot.data.attachments, backupAttachmentsDir)) {
            return false
        }
        // 2. Avoid rewriting DB only if canonical DB state AND local UPI handoffs both match.
        val currentInternal = backupAndRestoreManager.exportInternalSnapshot()
        val dbMatches = canonicalizeInternal(currentInternal) == canonicalizeInternal(previousSnapshot)
        if (!dbMatches) {
            backupAndRestoreManager.applyInternalSnapshot(previousSnapshot)
        }
        val afterInternal = backupAndRestoreManager.exportInternalSnapshot()
        if (canonicalizeInternal(afterInternal) != canonicalizeInternal(previousSnapshot)) {
            return false
        }
        if (!attachmentStore.verifyReferencedFilesIn(previousSnapshot.data.attachments, attachmentStore.attachmentsDir)) {
            return false
        }
        runCatching { quarantineOrphansAfterConsistency(previousSnapshot.data) }
        return true
    }

    private suspend fun isConsistentWith(expected: BackupData): Boolean {
        val current = backupAndRestoreManager.exportSnapshotData()
        if (canonicalize(current) != canonicalize(expected)) return false
        return attachmentStore.verifyReferencedFilesIn(expected.attachments, attachmentStore.attachmentsDir)
    }

    private suspend fun quarantineOrphansAfterConsistency(expected: BackupData) {
        val referenced = expected.attachments.map { it.fileName }.toSet()
        val protectedNames = runCatching { pendingDeletionNamesProvider?.invoke().orEmpty() }.getOrDefault(emptySet())
        runCatching {
            attachmentStore.quarantineUnreferencedFiles(referenced, protectedNames)
        }
    }

    private fun canonicalizeInternal(snapshot: InternalRestoreSnapshot): InternalRestoreSnapshot =
        snapshot.copy(
            data = canonicalize(snapshot.data),
            upiOperations = snapshot.upiOperations.sortedWith(
                compareBy<UpiHandoffOperationSnapshot> { it.operationId }.thenBy { it.createdAtMillis }
            )
        )

    private fun canonicalize(data: BackupData): BackupData = data.copy(
        vehicles = data.vehicles.sortedBy { it.id },
        fuelEntries = data.fuelEntries.sortedBy { it.id },
        refuellingGaps = data.refuellingGaps.sortedBy { it.id },
        attachments = data.attachments.sortedBy { it.id }
    )

    private fun readInternalSnapshotFile(path: String): InternalRestoreSnapshot? {
        val file = File(path)
        if (!file.isFile || !file.canRead()) return null
        val text = runCatching { file.readText() }.getOrNull() ?: return null
        // Support reading both the new InternalRestoreSnapshot envelope and older raw BackupData snapshots.
        return runCatching {
            json.decodeFromString(InternalRestoreSnapshot.serializer(), text)
        }.getOrElse {
            runCatching {
                InternalRestoreSnapshot(
                    data = json.decodeFromString(BackupData.serializer(), text)
                )
            }.getOrNull()
        }
    }
}
