package com.example.mileagetracker.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackupArchiveNamingTest {

    @Test
    fun fileName_usesLowercasePrefixLocalTimestampAndZipExtension() {
        assertEquals(
            "fuel_garage_backup_202612201430.zip",
            BackupArchiveNaming.fileName("202612201430")
        )
    }

    @Test
    fun sameMinuteSequence_appendsDeterministicSuffixBeforeExtension() {
        assertEquals(
            "fuel_garage_backup_202612201430_01.zip",
            BackupArchiveNaming.fileName("202612201430", 1)
        )
        assertEquals(
            "fuel_garage_backup_202612201430_02.zip",
            BackupArchiveNaming.fileName("202612201430", 2)
        )
        assertEquals(
            "fuel_garage_backup_202612201430_12.zip",
            BackupArchiveNaming.fileName("202612201430", 12)
        )
        assertEquals(
            "fuel_garage_backup_202612201430_100.zip",
            BackupArchiveNaming.fileName("202612201430", 100)
        )
    }

    @Test
    fun invalidTimestampOrSequence_isRejected() {
        assertFailsWith<IllegalArgumentException> { BackupArchiveNaming.fileName("2026-12-20") }
        assertFailsWith<IllegalArgumentException> { BackupArchiveNaming.fileName("20261220143") }
        assertFailsWith<IllegalArgumentException> { BackupArchiveNaming.fileName("20261220143a") }
        assertFailsWith<IllegalArgumentException> { BackupArchiveNaming.fileName("202612201430", -1) }
    }
}

class BackupArchiveManifestTest {

    private val manifest = BackupArchiveManifest(
        packageFormatVersion = 1,
        createdAt = "2026-12-20T09:00:00Z",
        createdAtOffset = "+05:30",
        appVersion = "1.0",
        platform = "Android 16",
        backupPayload = BackupPayloadReference(
            path = "backup.json",
            schemaVersion = 2,
            byteLength = 1234L,
            sha256 = "ab".repeat(32)
        ),
        imageStatus = BackupImageStatus.ABSENT,
        attachments = emptyList(),
        entryCount = 4,
        attachmentCount = 0
    )

    @Test
    fun manifest_serializesWithAgreedFieldNamesAndRoundTrips() {
        val encoded = backupJson.encodeToString(BackupArchiveManifest.serializer(), manifest)

        assertTrue(encoded.contains("\"packageFormatVersion\": 1"))
        assertTrue(encoded.contains("\"createdAt\": \"2026-12-20T09:00:00Z\""))
        assertTrue(encoded.contains("\"createdAtOffset\": \"+05:30\""))
        assertTrue(encoded.contains("\"appVersion\": \"1.0\""))
        assertTrue(encoded.contains("\"platform\": \"Android 16\""))
        assertTrue(encoded.contains("\"backupPayload\""))
        assertTrue(encoded.contains("\"schemaVersion\": 2"))
        assertTrue(encoded.contains("\"imageStatus\": \"absent\""))
        assertTrue(encoded.contains("\"attachments\": []"))
        assertTrue(encoded.contains("\"entryCount\": 4"))
        assertTrue(encoded.contains("\"attachmentCount\": 0"))

        val decoded = backupJson.decodeFromString(BackupArchiveManifest.serializer(), encoded)
        assertEquals(manifest, decoded)
    }

    @Test
    fun imageStatus_usesStableLowercaseNames() {
        assertEquals(
            "\"included\"",
            backupJson.encodeToString(BackupImageStatus.serializer(), BackupImageStatus.INCLUDED)
        )
        assertEquals(
            "\"excluded\"",
            backupJson.encodeToString(BackupImageStatus.serializer(), BackupImageStatus.EXCLUDED)
        )
        assertEquals(
            "\"absent\"",
            backupJson.encodeToString(BackupImageStatus.serializer(), BackupImageStatus.ABSENT)
        )
    }

    @Test
    fun manifest_ignoresUnknownOptionalFields() {
        val encoded = backupJson.encodeToString(BackupArchiveManifest.serializer(), manifest)
        val withExtra = encoded.dropLast(1) + ",\"futureField\":true}"
        assertEquals(
            manifest,
            backupJson.decodeFromString(BackupArchiveManifest.serializer(), withExtra)
        )
    }

    @Test
    fun archiveFormat_detectsZipLocalAndEmptySignatures() {
        assertTrue(BackupArchiveFormat.isZip(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00)))
        assertTrue(BackupArchiveFormat.isZip(byteArrayOf(0x50, 0x4B, 0x05, 0x06)))
        assertTrue(BackupArchiveFormat.isZip(byteArrayOf(0x50, 0x4B, 0x07, 0x08)))
        assertFalse(BackupArchiveFormat.isZip("{\"version\":1}".encodeToByteArray()))
        assertFalse(BackupArchiveFormat.isZip(byteArrayOf(0x50, 0x4B, 0x03)))
        assertFalse(BackupArchiveFormat.isZip(byteArrayOf(0x50, 0x4B, 0x01, 0x04)))
        assertFalse(BackupArchiveFormat.isZip(ByteArray(0)))
    }
}
