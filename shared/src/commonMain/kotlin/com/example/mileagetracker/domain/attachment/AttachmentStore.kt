package com.example.mileagetracker.domain.attachment

import com.example.mileagetracker.backup.BackupArchiveLimits
import com.example.mileagetracker.domain.model.FuelEntryAttachment

object AttachmentPolicy {
    const val MEDIA_TYPE_JPEG = "image/jpeg"
    const val MEDIA_TYPE_PNG = "image/png"
    const val MAX_PER_ENTRY = 5
    const val MAX_EDGE_PX = 2048
    const val JPEG_QUALITY = 82
    val MAX_BYTES: Long = BackupArchiveLimits().maxAttachmentBytes

    private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")
    private val SAFE_FILE_NAME_REGEX = Regex("^[A-Za-z0-9_-]{1,64}\\.(jpg|png)$")

    fun isValidId(id: String): Boolean = SAFE_ID_REGEX.matches(id)

    fun isSafeFileName(fileName: String): Boolean = SAFE_FILE_NAME_REGEX.matches(fileName)

    fun extensionForMediaType(mediaType: String): String? = when (mediaType) {
        MEDIA_TYPE_JPEG -> "jpg"
        MEDIA_TYPE_PNG -> "png"
        else -> null
    }

    fun mediaTypeForFileName(fileName: String): String? = when {
        fileName.endsWith(".jpg", ignoreCase = true) -> MEDIA_TYPE_JPEG
        fileName.endsWith(".png", ignoreCase = true) -> MEDIA_TYPE_PNG
        else -> null
    }

    fun archivePathFor(fileName: String): String = "attachments/$fileName"

    fun fileNameFor(id: String, mediaType: String): String {
        require(isValidId(id)) { "Invalid attachment ID: $id" }
        val ext = extensionForMediaType(mediaType)
            ?: throw IllegalArgumentException("Unsupported media type: $mediaType")
        return "$id.$ext"
    }
}

sealed class AttachmentException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

class AttachmentLimitExceededException(
    val maxPerEntry: Int = AttachmentPolicy.MAX_PER_ENTRY
) : AttachmentException("A fuel entry can have at most $maxPerEntry receipt images.")

class AttachmentTooLargeException(
    val maxBytes: Long = AttachmentPolicy.MAX_BYTES
) : AttachmentException(
    "This image is still larger than 10 MiB after optimization. Please choose a smaller image."
)

class UnsupportedAttachmentFormatException(cause: Throwable? = null) :
    AttachmentException("Unsupported or unreadable image file.", cause)

class InsufficientStorageException(
    message: String = "Not enough free storage to save this image."
) : AttachmentException(message)

/**
 * Metadata for an optimized image waiting in the staging directory before the user saves.
 */
@kotlinx.serialization.Serializable
data class StagedAttachment(
    val id: String,
    val fileName: String,
    val mediaType: String,
    val byteLength: Long,
    val originalByteLength: Long,
    val sha256: String,
    val createdAtMillis: Long
) {
    fun toDomain(fuelEntryId: Long, sortOrder: Int) = FuelEntryAttachment(
        id = id,
        fuelEntryId = fuelEntryId,
        fileName = fileName,
        mediaType = mediaType,
        byteLength = byteLength,
        sha256 = sha256,
        createdAtMillis = createdAtMillis,
        sortOrder = sortOrder
    )
}

/**
 * Platform-specific managed storage for receipt/image attachments.
 * Binary files never live inside Room; only stable filenames and metadata do.
 */
interface AttachmentStore {
    /** Optimizes raw image bytes into staging, returning metadata for the staged file. */
    fun stageFromBytes(bytes: ByteArray, declaredMediaType: String? = null): StagedAttachment

    /**
     * Verifies and atomically moves a staged file into the permanent attachments directory.
     * Returns true if this call moved the file from staging, or false if it was already stored.
     */
    fun promoteStaged(fileName: String): Boolean

    /** Moves a newly promoted file back into staging so a failed or cancelled save preserves the draft. */
    fun restoreToStaged(fileName: String)

    /** Check a recovered draft's private file before offering it for save. */
    fun isStagedAttachmentValid(attachment: StagedAttachment): Boolean

    /** Deletes a staged file if it exists. */
    fun discardStaged(fileName: String)

    /** Deletes a stored attachment file if it exists. Returns true when absent after the call. */
    fun deleteStored(fileName: String): Boolean

    /** Returns true if the stored file exists in the managed attachments directory. */
    fun exists(fileName: String): Boolean

    /** Reads bytes of a stored attachment, or null if absent. */
    fun readStoredBytes(fileName: String): ByteArray?

    /** Returns the platform path for UI preview/rendering of a stored attachment. */
    fun storedPath(fileName: String): String

    /** Returns the platform path for UI preview/rendering of a staged attachment. */
    fun stagedPath(fileName: String): String

    /** Lists filenames currently stored in the managed attachments directory. */
    fun listStoredFileNames(): List<String>

    /** Removes leftover temporary files from interrupted staging operations. */
    fun cleanupOrphanedStaging()
}
