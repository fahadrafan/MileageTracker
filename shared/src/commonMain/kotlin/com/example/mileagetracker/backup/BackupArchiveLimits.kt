package com.example.mileagetracker.backup

data class BackupArchiveLimits(
    val maxArchiveBytes: Long = 100L * 1024 * 1024,
    val maxUncompressedBytes: Long = 250L * 1024 * 1024,
    val maxPayloadBytes: Long = 20L * 1024 * 1024,
    val maxManifestBytes: Long = 1L * 1024 * 1024,
    val maxEntries: Int = 1_000,
    val maxCompressionRatio: Int = 200,
    val compressionRatioFloorBytes: Long = 1L * 1024 * 1024
)
