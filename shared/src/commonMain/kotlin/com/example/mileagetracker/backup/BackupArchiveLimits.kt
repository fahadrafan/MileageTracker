package com.example.mileagetracker.backup

data class BackupArchiveLimits(
    val maxArchiveBytes: Long = 100L * 1024 * 1024,
    val maxUncompressedBytes: Long = 250L * 1024 * 1024,
    val maxPayloadBytes: Long = 20L * 1024 * 1024,
    val maxManifestBytes: Long = 1L * 1024 * 1024,
    val maxAttachmentsPerEntry: Int = 5,
    val maxAttachmentBytes: Long = 10L * 1024 * 1024,
    val maxTotalAttachmentsBytes: Long = 200L * 1024 * 1024,
    val maxEntries: Int = 1_000,
    val maxCompressionRatio: Int = 200,
    val compressionRatioFloorBytes: Long = 1L * 1024 * 1024
) {
    internal fun exceedsRatio(uncompressed: Long, archive: Long): Boolean =
        uncompressed > compressionRatioFloorBytes && uncompressed > archive * maxCompressionRatio
}

internal fun String.checkPayloadSize() {
    val limit = BackupArchiveLimits().maxPayloadBytes
    if (length > limit) throw BackupFileTooLargeError()
    if (length * 3L <= limit) return
    // Bound scratch space when checking a large String, including iOS document reads.
    var bytes = 0L
    var start = 0
    while (start < length) {
        var end = minOf(start + 8192, length)
        if (end < length && this[end - 1].isHighSurrogate()) end--
        bytes += encodeToByteArray(start, end).size
        if (bytes > limit) throw BackupFileTooLargeError()
        start = end
    }
}
