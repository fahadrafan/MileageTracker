package com.example.mileagetracker.backup

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val BACKUP_ARCHIVE_FORMAT_VERSION = 1
const val BACKUP_ARCHIVE_PAYLOAD_NAME = "backup.json"
const val BACKUP_ARCHIVE_MANIFEST_NAME = "manifest.json"

@Serializable
data class BackupArchiveManifest(
    val packageFormatVersion: Int,
    val createdAt: String,
    val createdAtOffset: String,
    val appVersion: String,
    val platform: String,
    val backupPayload: BackupPayloadReference,
    val imageStatus: BackupImageStatus,
    val attachments: List<BackupAttachmentReference>,
    val entryCount: Int,
    val attachmentCount: Int
)

@Serializable
data class BackupPayloadReference(
    val path: String,
    val schemaVersion: Int,
    val byteLength: Long,
    val sha256: String
)

@Serializable
data class BackupAttachmentReference(
    val id: String,
    val path: String,
    val mediaType: String,
    val byteLength: Long,
    val sha256: String
)

@Serializable
enum class BackupImageStatus {
    @SerialName("included")
    INCLUDED,

    @SerialName("excluded")
    EXCLUDED,

    @SerialName("absent")
    ABSENT
}
