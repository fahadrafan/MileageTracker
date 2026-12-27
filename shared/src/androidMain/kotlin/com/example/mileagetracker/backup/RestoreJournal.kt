package com.example.mileagetracker.backup

import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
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
    val attachmentsBackupDir: String,
    val stagedAttachmentsDir: String?
)

/**
 * Durable on-disk restore journal (Roadmap Section 14.4).
 * Writes atomically via temp file + fsync + atomic rename so crash recovery
 * can determine whether to finish committing or roll back to the previous snapshot.
 */
class RestoreJournal(
    baseDir: File,
    private val json: Json = backupJson
) {
    private val journalFile = File(baseDir, "restore_journal.json")
    private val tempFile = File(baseDir, ".restore_journal.json.tmp")
    val recoveryDir = File(baseDir, "restore_recovery")

    fun read(): RestoreJournalRecord? {
        if (!journalFile.isFile) return null
        return runCatching {
            json.decodeFromString(RestoreJournalRecord.serializer(), journalFile.readText())
        }.getOrNull()
    }

    fun write(record: RestoreJournalRecord) {
        journalFile.parentFile?.mkdirs()
        val encoded = json.encodeToString(RestoreJournalRecord.serializer(), record).encodeToByteArray()
        FileOutputStream(tempFile).use { out ->
            out.write(encoded)
            out.fd.sync()
        }
        try {
            Files.move(
                tempFile.toPath(),
                journalFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tempFile.toPath(), journalFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    fun writeRollbackPayload(payloadJson: String): File {
        recoveryDir.mkdirs()
        val target = File(recoveryDir, "previous_backup.json")
        val tmp = File(recoveryDir, ".previous_backup.json.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(payloadJson.encodeToByteArray())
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
        return target
    }

    fun clear() {
        journalFile.delete()
        tempFile.delete()
        deleteRecursively(recoveryDir)
    }

    private fun deleteRecursively(file: File) {
        if (!file.exists()) return
        if (file.isDirectory) {
            file.listFiles()?.forEach { deleteRecursively(it) }
        }
        file.delete()
    }
}
