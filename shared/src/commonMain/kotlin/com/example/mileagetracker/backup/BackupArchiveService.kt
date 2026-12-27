package com.example.mileagetracker.backup

interface BackupArchiveService {
    fun createArchive(payloadJson: String): BackupArchiveExport

    fun createArchive(
        payloadJson: String,
        includeImages: Boolean,
        hasExistingImages: Boolean
    ): BackupArchiveExport = createArchive(payloadJson)

    fun createArchiveFile(
        payloadJson: String,
        includeImages: Boolean = true,
        hasExistingImages: Boolean = false
    ): BackupArchiveFileExport {
        throw BackupArchiveUnavailableError()
    }

    fun inspectArchive(bytes: ByteArray): BackupArchiveInspection

    /** Deletes any staged files associated with an unapplied or cancelled inspection. */
    fun discardInspection(inspection: BackupArchiveInspection) = Unit
}

class BackupArchiveExport(
    val fileName: String,
    val bytes: ByteArray
)

class BackupArchiveFileExport(
    val fileName: String,
    val filePath: String,
    val byteLength: Long,
    val discard: () -> Unit = {}
)

class BackupArchiveInspection(
    val data: BackupData,
    val manifest: BackupArchiveManifest,
    val stagedAttachmentsDir: String? = null
)

object BackupArchiveFormat {
    fun isZip(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        if (bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) return false
        return (bytes[2] == 3.toByte() || bytes[2] == 5.toByte() || bytes[2] == 7.toByte()) &&
            (bytes[3] == 4.toByte() || bytes[3] == 6.toByte() || bytes[3] == 8.toByte())
    }
}
