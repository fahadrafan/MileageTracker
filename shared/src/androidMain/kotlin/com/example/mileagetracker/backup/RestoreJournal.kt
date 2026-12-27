package com.example.mileagetracker.backup

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
enum class RestoreJournalState {
    PREPARED,
    DB_APPLIED,
    FILES_PROMOTED,
    COMMITTED,
    ROLLED_BACK
}

@Serializable
data class RestoreJournalRecord(
    val operationId: String,
    val state: RestoreJournalState,
    val createdAtMillis: Long,
    val backupJsonPath: String,
    val targetJsonPath: String? = null,
    val attachmentsBackupDir: String,
    val stagedAttachmentsDir: String?
)

sealed interface RestoreJournalReadResult {
    data object Absent : RestoreJournalReadResult
    data class Present(val record: RestoreJournalRecord) : RestoreJournalReadResult
    data class Corrupted(val cause: Throwable, val isPermanent: Boolean) : RestoreJournalReadResult
}

/**
 * Durable on-disk restore journal (Roadmap Section 14.4).
 * Writes atomically via temp file + fsync + atomic rename so crash recovery
 * can distinguish absent, transient I/O errors, permanent corruption, and unfinished operations.
 */
class RestoreJournal(
    private val baseDir: File,
    private val json: Json = backupJson
) {
    val journalFile = File(baseDir, "restore_journal.json")
    private val tempFile = File(baseDir, ".restore_journal.json.tmp")
    val recoveryDir = File(baseDir, "restore_recovery")

    fun readResult(): RestoreJournalReadResult {
        if (!journalFile.exists()) return RestoreJournalReadResult.Absent
        return try {
            val text = journalFile.readText()
            val record = json.decodeFromString(RestoreJournalRecord.serializer(), text)
            RestoreJournalReadResult.Present(record)
        } catch (error: SerializationException) {
            RestoreJournalReadResult.Corrupted(error, isPermanent = true)
        } catch (error: IllegalArgumentException) {
            RestoreJournalReadResult.Corrupted(error, isPermanent = true)
        } catch (error: IOException) {
            RestoreJournalReadResult.Corrupted(error, isPermanent = false)
        } catch (error: Throwable) {
            RestoreJournalReadResult.Corrupted(error, isPermanent = false)
        }
    }

    fun read(): RestoreJournalRecord? = when (val result = readResult()) {
        is RestoreJournalReadResult.Present -> result.record
        RestoreJournalReadResult.Absent,
        is RestoreJournalReadResult.Corrupted -> null
    }

    fun write(record: RestoreJournalRecord) {
        journalFile.parentFile?.mkdirs()
        val encoded = json.encodeToString(RestoreJournalRecord.serializer(), record).encodeToByteArray()
        atomicWrite(tempFile, journalFile, encoded)
    }

    fun writeRollbackPayload(payloadJson: String): File =
        writeSnapshot("previous_backup.json", payloadJson)

    fun writeTargetPayload(payloadJson: String): File =
        writeSnapshot("target_backup.json", payloadJson)

    fun writeSnapshot(fileName: String, payloadJson: String): File {
        recoveryDir.mkdirs()
        val target = File(recoveryDir, fileName)
        val tmp = File(recoveryDir, ".$fileName.tmp")
        atomicWrite(tmp, target, payloadJson.encodeToByteArray())
        return target
    }

    /** Moves a permanently corrupted journal aside so forensic evidence is preserved. */
    fun quarantineCorruptedJournal(timestampMillis: Long = System.currentTimeMillis()): Boolean {
        if (!journalFile.exists()) return true
        val prefix = "restore_journal.corrupt_$timestampMillis"
        var quarantined = File(baseDir, "$prefix.json")
        if (quarantined.exists()) {
            quarantined = File(baseDir, "${prefix}_${java.util.UUID.randomUUID()}.json")
        }
        return try {
            // Never replace an earlier copy, even if the destination appeared after the check.
            Files.move(journalFile.toPath(), quarantined.toPath())
            !journalFile.exists()
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Clears the journal BEFORE removing snapshots so a failed journal deletion
     * never leaves a journal pointing to deleted recovery material.
     */
    fun clear(): Boolean {
        if (journalFile.exists()) {
            journalFile.delete()
            if (journalFile.exists()) return false
        }
        tempFile.delete()
        deleteRecursively(recoveryDir)
        return true
    }

    private fun atomicWrite(tmp: File, target: File, bytes: ByteArray) {
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun deleteRecursively(file: File) {
        if (!file.exists()) return
        if (file.isDirectory) {
            file.listFiles()?.forEach { deleteRecursively(it) }
        }
        file.delete()
    }
}
