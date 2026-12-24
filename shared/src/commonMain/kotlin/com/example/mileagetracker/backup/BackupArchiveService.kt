package com.example.mileagetracker.backup

interface BackupArchiveService {
    fun createArchive(payloadJson: String): BackupArchiveExport

    fun inspectArchive(bytes: ByteArray): BackupArchiveInspection
}

class BackupArchiveExport(
    val fileName: String,
    val bytes: ByteArray
)

class BackupArchiveInspection(
    val payloadJson: String,
    val manifest: BackupArchiveManifest
)

object BackupArchiveFormat {
    fun isZip(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        if (bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) return false
        return (bytes[2] == 3.toByte() || bytes[2] == 5.toByte() || bytes[2] == 7.toByte()) &&
            (bytes[3] == 4.toByte() || bytes[3] == 6.toByte() || bytes[3] == 8.toByte())
    }
}
