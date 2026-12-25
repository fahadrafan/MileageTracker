package com.example.mileagetracker.backup

import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.ThemeMode
import com.example.mileagetracker.domain.model.FuelType
import com.example.mileagetracker.domain.model.RefuellingGapReason
import com.example.mileagetracker.domain.model.VehicleType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AndroidBackupArchiveServiceTest {

    @Test
    fun archiveContainsOnlyPayloadAndManifestWithValidChecksums() {
        val export = service().createArchive(samplePayloadJson)

        assertEquals("fuel_garage_backup_202612201430.zip", export.fileName)
        val entries = zipEntries(export.bytes)
        assertEquals(setOf("backup.json", "manifest.json"), entries.keys)

        val payloadBytes = entries.getValue("backup.json")
        assertContentEquals(samplePayloadJson.encodeToByteArray(), payloadBytes)
        val manifestBytes = entries.getValue("manifest.json")
        val manifest = backupJson.decodeFromString(
            BackupArchiveManifest.serializer(), manifestBytes.decodeToString()
        )

        assertEquals(1, manifest.packageFormatVersion)
        assertEquals("2026-12-20T09:00:00Z", manifest.createdAt)
        assertEquals("+05:30", manifest.createdAtOffset)
        assertEquals("1.0", manifest.appVersion)
        assertEquals("Android 16", manifest.platform)
        assertEquals(BackupImageStatus.ABSENT, manifest.imageStatus)
        assertTrue(manifest.attachments.isEmpty())
        assertEquals(0, manifest.attachmentCount)
        assertEquals(2, manifest.entryCount)
        assertEquals("backup.json", manifest.backupPayload.path)
        assertEquals(BackupVersion.CURRENT, manifest.backupPayload.schemaVersion)
        assertEquals(payloadBytes.size.toLong(), manifest.backupPayload.byteLength)
        assertEquals(sha256Hex(payloadBytes), manifest.backupPayload.sha256)

        val inspection = service().inspectArchive(export.bytes)
        assertEquals(sampleData, inspection.data)
        assertEquals(manifest, inspection.manifest)
    }

    @Test
    fun legacyVersionOnePayloadRoundTripsThroughArchive() {
        val legacyPayload = backupJson.encodeToString(
            BackupData.serializer(),
            sampleData.copy(version = BackupVersion.LEGACY_V1, refuellingGaps = emptyList())
        )
        val export = service().createArchive(legacyPayload)
        val manifest = zipManifest(export.bytes)
        assertEquals(1, manifest.backupPayload.schemaVersion)

        val inspection = service().inspectArchive(export.bytes)
        assertEquals(sampleData.copy(version = BackupVersion.LEGACY_V1, refuellingGaps = emptyList()), inspection.data)
    }

    @Test
    fun sameMinuteExportsUseDeterministicSuffixesAndResetOnNextMinute() {
        var now = fixedMillis
        val service = AndroidBackupArchiveService(
            appVersion = "1.0",
            platform = "Android 16",
            clock = { now },
            zoneId = { ZoneId.of("Asia/Kolkata") }
        )

        val first = service.createArchive(samplePayloadJson).fileName
        val second = service.createArchive(samplePayloadJson).fileName
        val third = service.createArchive(samplePayloadJson).fileName
        assertEquals(
            listOf(
                "fuel_garage_backup_202612201430.zip",
                "fuel_garage_backup_202612201430_01.zip",
                "fuel_garage_backup_202612201430_02.zip"
            ),
            listOf(first, second, third)
        )
        assertEquals(3, setOf(first, second, third).size)

        now = fixedMillis + 60_000L
        assertEquals("fuel_garage_backup_202612201431.zip", service.createArchive(samplePayloadJson).fileName)
    }

    @Test
    fun filenameUsesLocalTimeWhileManifestKeepsUtcInstantAndOffset() {
        val winter = service(
            millis = Instant.parse("2026-03-08T06:30:00Z").toEpochMilli(),
            zone = ZoneId.of("America/New_York")
        ).createArchive(samplePayloadJson)
        assertEquals("fuel_garage_backup_202603080130.zip", winter.fileName)
        assertEquals("2026-03-08T06:30:00Z", zipManifest(winter.bytes).createdAt)
        assertEquals("-05:00", zipManifest(winter.bytes).createdAtOffset)

        val summer = service(
            millis = Instant.parse("2026-03-08T07:30:00Z").toEpochMilli(),
            zone = ZoneId.of("America/New_York")
        ).createArchive(samplePayloadJson)
        assertEquals("fuel_garage_backup_202603080330.zip", summer.fileName)
        assertEquals("2026-03-08T07:30:00Z", zipManifest(summer.bytes).createdAt)
        assertEquals("-04:00", zipManifest(summer.bytes).createdAtOffset)
    }

    @Test
    fun dstFallBackCollidingLocalTimesStillNeverReuseAFileName() {
        var now = Instant.parse("2026-11-01T05:30:00Z").toEpochMilli()
        val service = AndroidBackupArchiveService(
            appVersion = "1.0",
            platform = "Android 16",
            clock = { now },
            zoneId = { ZoneId.of("America/New_York") }
        )

        val first = service.createArchive(samplePayloadJson)
        now = Instant.parse("2026-11-01T06:30:00Z").toEpochMilli()
        val second = service.createArchive(samplePayloadJson)

        assertEquals("fuel_garage_backup_202611010130.zip", first.fileName)
        assertEquals("fuel_garage_backup_202611010130_01.zip", second.fileName)
        assertEquals("-04:00", zipManifest(first.bytes).createdAtOffset)
        assertEquals("-05:00", zipManifest(second.bytes).createdAtOffset)
    }

    @Test
    fun corruptTruncatedOrNonZipFilesAreRejected() {
        val export = service().createArchive(samplePayloadJson)

        assertFailsWith<InvalidBackupArchiveError> {
            service().inspectArchive(samplePayloadJson.encodeToByteArray())
        }
        assertFailsWith<InvalidBackupArchiveError> {
            service().inspectArchive("PK\u0003\u0004not a real zip".encodeToByteArray())
        }
        assertFailsWith<InvalidBackupArchiveError> {
            service().inspectArchive(export.bytes.copyOf(export.bytes.size / 2))
        }
        assertFailsWith<InvalidBackupArchiveError> {
            service().inspectArchive(ByteArray(0))
        }
    }

    @Test
    fun unexpectedUnsafeDuplicateEncryptedAndUnsupportedMethodEntriesAreRejected() {
        val validEntries = zipEntries(service().createArchive(samplePayloadJson).bytes)
        val payload = validEntries.getValue("backup.json")
        val manifest = validEntries.getValue("manifest.json")

        fun inspect(vararg entries: Pair<String, ByteArray>) =
            service().inspectArchive(zipOf(entries.toList()))

        assertFailsWith<InvalidBackupArchiveError> {
            inspect("evil.txt" to byteArrayOf(1), "backup.json" to payload, "manifest.json" to manifest)
        }
        assertFailsWith<InvalidBackupArchiveError> {
            inspect("../backup.json" to payload, "manifest.json" to manifest)
        }
        assertFailsWith<InvalidBackupArchiveError> {
            inspect("/backup.json" to payload, "manifest.json" to manifest)
        }
        assertFailsWith<InvalidBackupArchiveError> {
            inspect("nested/backup.json" to payload, "manifest.json" to manifest)
        }
        assertFailsWith<UnsupportedBackupArchiveContentError> {
            inspect(
                "backup.json" to payload,
                "manifest.json" to manifest,
                "attachments/image-1.jpg" to byteArrayOf(1, 2, 3)
            )
        }
        assertFailsWith<InvalidBackupArchiveError> {
            inspect("backup.json" to payload)
        }
        assertFailsWith<InvalidBackupArchiveError> {
            inspect("manifest.json" to manifest)
        }
        assertFailsWith<InvalidBackupArchiveError> {
            service().inspectArchive(zipOf(emptyList()))
        }

        assertFailsWith<InvalidBackupArchiveError> {
            service().inspectArchive(
                rawZip(
                    RawEntry("backup.json", payload),
                    RawEntry("backup.json", payload),
                    RawEntry("manifest.json", manifest)
                )
            )
        }
        assertFailsWith<InvalidBackupArchiveError> {
            service().inspectArchive(
                rawZip(
                    RawEntry("backup.json", payload, method = 99),
                    RawEntry("manifest.json", manifest)
                )
            )
        }
        assertFailsWith<InvalidBackupArchiveError> {
            service().inspectArchive(
                rawZip(
                    RawEntry("backup.json", payload, flags = 0x1),
                    RawEntry("manifest.json", manifest)
                )
            )
        }
    }

    @Test
    fun manifestValidationRejectsTamperingAndUnsupportedStates() {
        val export = service().createArchive(samplePayloadJson)
        val entries = zipEntries(export.bytes)
        val payloadBytes = entries.getValue("backup.json")
        val baseManifest = backupJson.decodeFromString(
            BackupArchiveManifest.serializer(), entries.getValue("manifest.json").decodeToString()
        )

        fun inspect(payload: ByteArray, manifest: BackupArchiveManifest) =
            service().inspectArchive(zipOf(listOf(
                "backup.json" to payload,
                "manifest.json" to backupJson.encodeToString(
                    BackupArchiveManifest.serializer(), manifest
                ).encodeToByteArray()
            )))

        assertFailsWith<InvalidBackupArchiveError> {
            inspect(payloadBytes + " ".encodeToByteArray(), baseManifest)
        }
        val sameLengthTamper = samplePayloadJson.replace("Civic", "Honda").encodeToByteArray()
        assertEquals(payloadBytes.size, sameLengthTamper.size)
        assertFailsWith<InvalidBackupArchiveError> { inspect(sameLengthTamper, baseManifest) }

        assertFailsWith<UnsupportedBackupArchiveVersionError> {
            inspect(payloadBytes, baseManifest.copy(packageFormatVersion = 2))
        }
        assertFailsWith<UnsupportedBackupVersionError> {
            inspect(payloadBytes, baseManifest.copy(backupPayload = baseManifest.backupPayload.copy(schemaVersion = BackupVersion.CURRENT + 1)))
        }
        val legacyPayload = backupJson.encodeToString(
            BackupData.serializer(), sampleData.copy(version = BackupVersion.LEGACY_V1, refuellingGaps = emptyList())
        ).encodeToByteArray()
        assertFailsWith<InvalidBackupArchiveError> {
            inspect(
                legacyPayload,
                baseManifest.copy(
                    backupPayload = baseManifest.backupPayload.copy(
                        schemaVersion = 2,
                        byteLength = legacyPayload.size.toLong(),
                        sha256 = sha256Hex(legacyPayload)
                    )
                )
            )
        }
        assertFailsWith<InvalidBackupArchiveError> {
            inspect(payloadBytes, baseManifest.copy(entryCount = 99))
        }
        assertFailsWith<InvalidBackupArchiveError> {
            inspect(payloadBytes, baseManifest.copy(createdAt = "2026-12-20 09:00:00"))
        }
        assertFailsWith<InvalidBackupArchiveError> {
            inspect(payloadBytes, baseManifest.copy(createdAt = "2026-12-20T09:00:00+05:30"))
        }
        assertFailsWith<InvalidBackupArchiveError> {
            inspect(payloadBytes, baseManifest.copy(createdAtOffset = "IST"))
        }
        assertFailsWith<InvalidBackupArchiveError> {
            inspect(payloadBytes, baseManifest.copy(createdAtOffset = "+19:00"))
        }
        assertFailsWith<InvalidBackupArchiveError> {
            inspect(
                payloadBytes,
                baseManifest.copy(backupPayload = baseManifest.backupPayload.copy(path = "other.json"))
            )
        }
        assertFailsWith<UnsupportedBackupArchiveContentError> {
            inspect(payloadBytes, baseManifest.copy(imageStatus = BackupImageStatus.INCLUDED))
        }
        assertFailsWith<InvalidBackupArchiveError> {
            inspect(payloadBytes, baseManifest.copy(attachmentCount = 1))
        }
        assertFailsWith<UnsupportedBackupArchiveContentError> {
            inspect(
                payloadBytes,
                baseManifest.copy(
                    attachmentCount = 1,
                    attachments = listOf(
                        BackupAttachmentReference("img-1", "attachments/img-1.jpg", "image/jpeg", 1L, "aa")
                    )
                )
            )
        }
        assertFailsWith<InvalidBackupArchiveError> {
            service().inspectArchive(zipOf(listOf(
                "backup.json" to payloadBytes,
                "manifest.json" to "not json".encodeToByteArray()
            )))
        }
        assertFailsWith<InvalidBackupArchiveError> {
            service().inspectArchive(zipOf(listOf(
                "backup.json" to payloadBytes,
                "manifest.json" to "{}".encodeToByteArray()
            )))
        }
    }

    @Test
    fun excludedImagesWithZeroAttachmentsAreRestorable() {
        val entries = zipEntries(service().createArchive(samplePayloadJson).bytes)
        val manifest = backupJson.decodeFromString(
            BackupArchiveManifest.serializer(), entries.getValue("manifest.json").decodeToString()
        )
        val inspection = service().inspectArchive(zipOf(listOf(
            "backup.json" to entries.getValue("backup.json"),
            "manifest.json" to backupJson.encodeToString(
                BackupArchiveManifest.serializer(), manifest.copy(imageStatus = BackupImageStatus.EXCLUDED)
            ).encodeToByteArray()
        )))
        assertEquals(BackupImageStatus.EXCLUDED, inspection.manifest.imageStatus)
    }

    @Test
    fun archiveSizeEntryCountAndPayloadLimitsAreEnforced() {
        val valid = service().createArchive(samplePayloadJson)

        assertFailsWith<BackupArchiveTooLargeError> {
            service(limits = BackupArchiveLimits(maxArchiveBytes = 10)).createArchive(samplePayloadJson)
        }
        assertFailsWith<InvalidBackupArchiveError> {
            service(limits = BackupArchiveLimits(maxArchiveBytes = 10)).inspectArchive(valid.bytes)
        }
        assertFailsWith<BackupArchiveTooLargeError> {
            service(limits = BackupArchiveLimits(maxPayloadBytes = 10)).createArchive(samplePayloadJson)
        }
        assertFailsWith<InvalidBackupArchiveError> {
            service(limits = BackupArchiveLimits(maxPayloadBytes = 10)).inspectArchive(valid.bytes)
        }
        assertFailsWith<BackupArchiveTooLargeError> {
            service(limits = BackupArchiveLimits(maxManifestBytes = 10)).createArchive(samplePayloadJson)
        }
        assertFailsWith<InvalidBackupArchiveError> {
            service(limits = BackupArchiveLimits(maxManifestBytes = 10)).inspectArchive(valid.bytes)
        }
        val payloadLength = samplePayloadJson.encodeToByteArray().size.toLong()
        assertFailsWith<BackupArchiveTooLargeError> {
            service(limits = BackupArchiveLimits(maxUncompressedBytes = payloadLength)).createArchive(samplePayloadJson)
        }
        assertFailsWith<InvalidBackupArchiveError> {
            service(limits = BackupArchiveLimits(maxUncompressedBytes = payloadLength)).inspectArchive(valid.bytes)
        }
        assertFailsWith<InvalidBackupArchiveError> {
            service(limits = BackupArchiveLimits(maxEntries = 1)).inspectArchive(valid.bytes)
        }
    }

    @Test
    fun implausibleCompressionRatioIsRejected() {
        val compressiblePayload = backupJson.encodeToString(
            BackupData.serializer(),
            sampleData.copy(
                vehicles = listOf(
                    sampleData.vehicles.single().copy(name = "A".repeat(50_000))
                )
            )
        )
        val export = service().createArchive(compressiblePayload)
        val strictLimits = BackupArchiveLimits(
            maxCompressionRatio = 2,
            compressionRatioFloorBytes = 100
        )
        assertFailsWith<InvalidBackupArchiveError> {
            service(limits = strictLimits).inspectArchive(export.bytes)
        }
    }

    @Test
    fun highlyCompressibleExportFallsBackToStoredAndRestoresUnderDefaultLimits() {
        val data = sampleData.copy(refuellingGaps = listOf(
            sampleData.refuellingGaps.single().copy(notes = "Missed one fill. ".repeat(80_000))
        ))
        val payload = backupJson.encodeToString(BackupData.serializer(), data)
        val export = service().createArchive(payload)
        ZipInputStream(export.bytes.inputStream()).use { zip ->
            assertEquals(ZipEntry.STORED, zip.nextEntry.method)
        }
        assertEquals(data, service().inspectArchive(export.bytes).data)
        assertFailsWith<BackupArchiveTooLargeError> {
            service(limits = BackupArchiveLimits(maxArchiveBytes = 100_000)).createArchive(payload)
        }
    }

    @Test
    fun directoryAndLocalRecordsMustDescribeTheSameRegularFiles() {
        val bytes = service().createArchive(samplePayloadJson).bytes
        val end = bytes.size - 22
        val central = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(end + 16)
        fun reject(input: ByteArray) {
            assertFailsWith<InvalidBackupArchiveError> { service().inspectArchive(input) }
        }
        reject(bytes.copyOf(end))
        reject(bytes.copyOf(end - 5) + bytes.copyOfRange(end, bytes.size))
        reject(bytes.copyOf().apply { this[end + 4] = 1 }) // multi-disk
        reject(bytes.copyOf().apply { fill(0xff.toByte(), end + 16, end + 20) }) // ZIP64 marker
        reject(bytes.copyOf().apply { this[central + 41] = 0xa0.toByte() }) // symbolic link
        reject(bytes.copyOf().apply { this[central + 41] = 0x10 }) // FIFO
        reject(bytes.copyOf().apply { this[central + 38] = 0x10 }) // directory
        reject(bytes.copyOf().apply { this[central + 46] = 'x'.code.toByte() })
        reject(bytes.copyOf().apply { this[30] = 'x'.code.toByte() })
        reject(bytes.copyOf().apply { this[central + 8] = 1 })
        reject(bytes.copyOf().apply { this[central + 16] = (this[central + 16].toInt() xor 1).toByte() })
    }

    @Test
    fun stagedFileUsesTheSameValidationAndStoredEntriesAreAccepted() {
        val entries = zipEntries(service().createArchive(samplePayloadJson).bytes)
        val bytes = rawZip(*entries.map { RawEntry(it.key, it.value) }.toTypedArray())
        val file = java.io.File.createTempFile("archive", ".zip")
        try {
            file.writeBytes(bytes)
            assertEquals(sampleData, service().inspectArchive(file).data)
            file.writeBytes(bytes.copyOf(bytes.size - 22))
            assertFailsWith<InvalidBackupArchiveError> { service().inspectArchive(file) }
        } finally {
            file.delete()
        }
    }

    private fun service(
        millis: Long = fixedMillis,
        zone: ZoneId = ZoneId.of("Asia/Kolkata"),
        limits: BackupArchiveLimits = BackupArchiveLimits()
    ) = AndroidBackupArchiveService(
        appVersion = "1.0",
        platform = "Android 16",
        limits = limits,
        clock = { millis },
        zoneId = { zone }
    )

    private fun zipManifest(bytes: ByteArray): BackupArchiveManifest =
        backupJson.decodeFromString(
            BackupArchiveManifest.serializer(),
            zipEntries(bytes).getValue("manifest.json").decodeToString()
        )

    private fun zipEntries(bytes: ByteArray): Map<String, ByteArray> {
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
            }
        }
        return entries
    }

    private fun zipOf(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, data) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private data class RawEntry(
        val name: String,
        val data: ByteArray,
        val method: Int = 0,
        val flags: Int = 0
    )

    private fun rawZip(vararg entries: RawEntry): ByteArray {
        val out = ByteArrayOutputStream()
        val central = ByteArrayOutputStream()
        entries.forEach { entry ->
            val offset = out.size()
            val name = entry.name.encodeToByteArray()
            val crc = CRC32().apply { update(entry.data) }.value.toInt()
            out.writeLeInt(0x04034b50)
            out.writeLeShort(20)
            out.writeLeShort(entry.flags)
            out.writeLeShort(entry.method)
            out.writeLeShort(0)
            out.writeLeShort(0)
            out.writeLeInt(crc)
            out.writeLeInt(entry.data.size)
            out.writeLeInt(entry.data.size)
            out.writeLeShort(name.size)
            out.writeLeShort(0)
            out.write(name)
            out.write(entry.data)

            central.writeLeInt(0x02014b50)
            central.writeLeShort(20)
            central.writeLeShort(20)
            central.writeLeShort(entry.flags)
            central.writeLeShort(entry.method)
            central.writeLeShort(0)
            central.writeLeShort(0)
            central.writeLeInt(crc)
            central.writeLeInt(entry.data.size)
            central.writeLeInt(entry.data.size)
            central.writeLeShort(name.size)
            central.writeLeShort(0)
            central.writeLeShort(0)
            central.writeLeShort(0)
            central.writeLeShort(0)
            central.writeLeInt(0)
            central.writeLeInt(offset)
            central.write(name)
        }
        val centralOffset = out.size()
        val centralBytes = central.toByteArray()
        out.write(centralBytes)
        out.writeLeInt(0x06054b50)
        out.writeLeShort(0)
        out.writeLeShort(0)
        out.writeLeShort(entries.size)
        out.writeLeShort(entries.size)
        out.writeLeInt(centralBytes.size)
        out.writeLeInt(centralOffset)
        out.writeLeShort(0)
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeLeShort(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
    }

    private fun ByteArrayOutputStream.writeLeInt(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
        write((value ushr 16) and 0xff)
        write((value ushr 24) and 0xff)
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { byte ->
            (byte.toInt() and 0xff).toString(16).padStart(2, '0')
        }

    private companion object {
        val fixedMillis: Long = Instant.parse("2026-12-20T09:00:00Z").toEpochMilli()

        val sampleData = BackupData(
            version = BackupVersion.CURRENT,
            vehicles = listOf(
                BackupVehicle(1L, "Civic", "KA-01-AB-1234", FuelType.PETROL, VehicleType.CAR, 55.0, 1.5)
            ),
            fuelEntries = listOf(
                BackupFuelEntry(100L, 1L, 1_700_000_000_000L, 12_000.0, 55.0, 1.5, 36.67, true),
                BackupFuelEntry(101L, 1L, 1_700_100_000_000L, 12_500.0, 60.0, 1.5, 40.0, false)
            ),
            settings = BackupSettings(ThemeMode.DARK, DistanceUnit.MILES, FuelUnit.US_GALLONS, Currency.EUR),
            refuellingGaps = listOf(
                BackupRefuellingGap(
                    id = 10L,
                    vehicleId = 1L,
                    leftFuelEntryId = 100L,
                    rightFuelEntryId = 101L,
                    associatedFuelEntryId = 101L,
                    dateMillis = 1_700_050_000_000L,
                    startOdometerKm = 12_000.0,
                    endOdometerKm = 12_500.0,
                    reason = RefuellingGapReason.FORGOT_TO_RECORD,
                    notes = "Missed one fill"
                )
            )
        )

        val samplePayloadJson: String =
            backupJson.encodeToString(BackupData.serializer(), sampleData)
    }
}
