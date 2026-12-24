package com.example.mileagetracker.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class AndroidBackupArchiveService(
    private val appVersion: String,
    private val platform: String,
    private val limits: BackupArchiveLimits = BackupArchiveLimits(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val zoneId: () -> ZoneId = { ZoneId.systemDefault() },
    private val json: Json = backupJson
) : BackupArchiveService {

    private var lastNameTimestamp: String? = null
    private var lastSequence = 0

    override fun createArchive(payloadJson: String): BackupArchiveExport {
        val payloadBytes = payloadJson.encodeToByteArray()
        if (payloadBytes.size.toLong() > limits.maxPayloadBytes) {
            throw BackupArchiveTooLargeError(
                "the backup data is larger than the supported ${limits.maxPayloadBytes} byte limit."
            )
        }
        val data = try {
            json.decodeFromString(BackupData.serializer(), payloadJson)
        } catch (error: SerializationException) {
            throw InvalidBackupFileError(error)
        } catch (error: IllegalArgumentException) {
            throw InvalidBackupFileError(error)
        }

        val instant = Instant.ofEpochMilli(clock())
        val localTime = instant.atZone(zoneId())
        val manifest = BackupArchiveManifest(
            packageFormatVersion = BACKUP_ARCHIVE_FORMAT_VERSION,
            createdAt = instant.truncatedTo(ChronoUnit.SECONDS).toString(),
            createdAtOffset = formatUtcOffset(localTime.offset.id),
            appVersion = appVersion,
            platform = platform,
            backupPayload = BackupPayloadReference(
                path = BACKUP_ARCHIVE_PAYLOAD_NAME,
                schemaVersion = data.version,
                byteLength = payloadBytes.size.toLong(),
                sha256 = sha256Hex(payloadBytes)
            ),
            imageStatus = BackupImageStatus.ABSENT,
            attachments = emptyList(),
            entryCount = data.fuelEntries.size,
            attachmentCount = 0
        )
        val manifestBytes = json.encodeToString(BackupArchiveManifest.serializer(), manifest)
            .encodeToByteArray()
        if (manifestBytes.size.toLong() > limits.maxManifestBytes) {
            throw BackupArchiveTooLargeError("the backup manifest is larger than the supported size limit.")
        }
        if (payloadBytes.size.toLong() + manifestBytes.size.toLong() > limits.maxUncompressedBytes) {
            throw BackupArchiveTooLargeError("the backup contents are larger than the supported size limit.")
        }
        if (limits.maxEntries < 2) throw BackupArchiveTooLargeError("the ZIP entry limit is too low.")
        val total = payloadBytes.size.toLong() + manifestBytes.size
        var archiveBytes = writeZip(payloadBytes, manifestBytes, stored = false)
        if (limits.exceedsRatio(total, archiveBytes.size.toLong())) {
            archiveBytes = writeZip(payloadBytes, manifestBytes, stored = true)
        }
        if (limits.exceedsRatio(total, archiveBytes.size.toLong())) {
            throw BackupArchiveTooLargeError("the ZIP exceeds the supported compression ratio.")
        }
        if (archiveBytes.size.toLong() > limits.maxArchiveBytes) {
            throw BackupArchiveTooLargeError("the backup ZIP is larger than the supported size limit.")
        }

        val localTimestamp = localTime.format(backupTimestampFormat)
        val fileName = synchronized(this) {
            val sequence = if (localTimestamp == lastNameTimestamp) lastSequence + 1 else 0
            lastNameTimestamp = localTimestamp
            lastSequence = sequence
            BackupArchiveNaming.fileName(localTimestamp, sequence)
        }
        return BackupArchiveExport(fileName = fileName, bytes = archiveBytes)
    }

    override fun inspectArchive(bytes: ByteArray): BackupArchiveInspection =
        inspect(bytes.size.toLong(), { offset, count ->
            bytes.copyOfRange(offset.toInt(), offset.toInt() + count)
        }) { ByteArrayInputStream(bytes) }

    internal fun inspectArchive(file: File): BackupArchiveInspection =
        RandomAccessFile(file, "r").use { source ->
            inspect(source.length(), { offset, count ->
                source.seek(offset)
                ByteArray(count).also { source.readFully(it) }
            }) { file.inputStream().buffered() }
        }

    private fun inspect(
        length: Long,
        read: (Long, Int) -> ByteArray,
        open: () -> InputStream
    ): BackupArchiveInspection {
        if (length > limits.maxArchiveBytes) {
            throw InvalidBackupArchiveError("the ZIP is larger than the supported archive size limit.")
        }
        val contents = try {
            val entries = BackupZipDirectory(length, read).entries(limits)
            val total = entries.sumOf { it.size }
            if (total > limits.maxUncompressedBytes || limits.exceedsRatio(total, length)) {
                throw InvalidBackupArchiveError("the ZIP exceeds the size or compression limit.")
            }
            ZipInputStream(open()).use { zip ->
                entries.associate { expected ->
                    val entry = zip.nextEntry ?: throw InvalidBackupArchiveError("missing ZIP entry.")
                    if (entry.name != expected.name || entry.method != expected.method) {
                        throw InvalidBackupArchiveError("the ZIP entries do not match the directory.")
                    }
                    // The directory sizes have already passed all limits. Read exactly that many
                    // bytes and require EOF so actual decompression cannot exceed the budget.
                    val bytes = ByteArray(expected.size.toInt())
                    var offset = 0
                    while (offset < bytes.size) {
                        val count = zip.read(bytes, offset, minOf(READ_BUFFER_SIZE, bytes.size - offset))
                        if (count <= 0) throw InvalidBackupArchiveError("a ZIP entry is incomplete.")
                        offset += count
                    }
                    if (zip.read() != -1 || entry.crc != expected.crc ||
                        entry.size != expected.size || entry.compressedSize != expected.compressed
                    ) throw InvalidBackupArchiveError("a ZIP entry size or checksum is inconsistent.")
                    entry.name to bytes
                }.also {
                    if (zip.nextEntry != null) throw InvalidBackupArchiveError("unexpected ZIP entry.")
                }
            }
        } catch (error: IOException) {
            throw InvalidBackupArchiveError("the ZIP file could not be read.", error)
        }
        val manifest = parseManifest(contents.getValue(BACKUP_ARCHIVE_MANIFEST_NAME))
        val payload = contents.getValue(BACKUP_ARCHIVE_PAYLOAD_NAME)
        validateManifest(manifest, payload)
        val data = parsePayload(decodeUtf8(payload, BACKUP_ARCHIVE_PAYLOAD_NAME))
        if (manifest.backupPayload.schemaVersion != data.version || manifest.entryCount != data.fuelEntries.size) {
            throw InvalidBackupArchiveError("the manifest version or entry count does not match the payload.")
        }
        return BackupArchiveInspection(data, manifest)
    }

    private fun writeZip(payloadBytes: ByteArray, manifestBytes: ByteArray, stored: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun write(name: String, bytes: ByteArray) {
                val entry = ZipEntry(name)
                if (stored) {
                    entry.method = ZipEntry.STORED
                    entry.size = bytes.size.toLong()
                    entry.compressedSize = entry.size
                    entry.crc = CRC32().apply { update(bytes) }.value
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
            write(BACKUP_ARCHIVE_PAYLOAD_NAME, payloadBytes)
            write(BACKUP_ARCHIVE_MANIFEST_NAME, manifestBytes)
        }
        return out.toByteArray()
    }

    private fun parseManifest(bytes: ByteArray): BackupArchiveManifest {
        val text = decodeUtf8(bytes, BACKUP_ARCHIVE_MANIFEST_NAME)
        return try {
            json.decodeFromString(BackupArchiveManifest.serializer(), text)
        } catch (error: SerializationException) {
            throw InvalidBackupArchiveError("$BACKUP_ARCHIVE_MANIFEST_NAME is malformed.", error)
        } catch (error: IllegalArgumentException) {
            throw InvalidBackupArchiveError("$BACKUP_ARCHIVE_MANIFEST_NAME is malformed.", error)
        }
    }

    private fun parsePayload(payloadJson: String): BackupData = try {
        json.decodeFromString(BackupData.serializer(), payloadJson)
    } catch (error: SerializationException) {
        throw InvalidBackupArchiveError("$BACKUP_ARCHIVE_PAYLOAD_NAME is malformed.", error)
    } catch (error: IllegalArgumentException) {
        throw InvalidBackupArchiveError("$BACKUP_ARCHIVE_PAYLOAD_NAME is malformed.", error)
    }

    private fun validateManifest(
        manifest: BackupArchiveManifest,
        payloadBytes: ByteArray
    ) {
        if (manifest.packageFormatVersion != BACKUP_ARCHIVE_FORMAT_VERSION) {
            throw UnsupportedBackupArchiveVersionError(manifest.packageFormatVersion)
        }
        if (!manifest.createdAt.endsWith("Z") || runCatching { Instant.parse(manifest.createdAt) }.isFailure) {
            throw InvalidBackupArchiveError("$BACKUP_ARCHIVE_MANIFEST_NAME has an invalid creation time.")
        }
        if (!isValidUtcOffset(manifest.createdAtOffset)) {
            throw InvalidBackupArchiveError("$BACKUP_ARCHIVE_MANIFEST_NAME has an invalid UTC offset.")
        }

        val payloadRef = manifest.backupPayload
        if (payloadRef.path != BACKUP_ARCHIVE_PAYLOAD_NAME) {
            throw InvalidBackupArchiveError(
                "$BACKUP_ARCHIVE_MANIFEST_NAME references an unexpected backup file."
            )
        }
        if (!BackupVersion.isSupported(payloadRef.schemaVersion)) {
            throw UnsupportedBackupVersionError(payloadRef.schemaVersion)
        }
        if (payloadRef.byteLength != payloadBytes.size.toLong()) {
            throw InvalidBackupArchiveError(
                "$BACKUP_ARCHIVE_PAYLOAD_NAME size does not match $BACKUP_ARCHIVE_MANIFEST_NAME."
            )
        }
        if (!payloadRef.sha256.equals(sha256Hex(payloadBytes), ignoreCase = true)) {
            throw InvalidBackupArchiveError("$BACKUP_ARCHIVE_PAYLOAD_NAME failed its integrity check.")
        }

        if (manifest.attachmentCount != manifest.attachments.size) {
            throw InvalidBackupArchiveError(
                "$BACKUP_ARCHIVE_MANIFEST_NAME attachment counts are inconsistent."
            )
        }
        if (manifest.attachmentCount != 0 || manifest.attachments.isNotEmpty()) {
            throw UnsupportedBackupArchiveContentError(
                "it contains image attachments, which this version of the app cannot restore."
            )
        }
        if (manifest.imageStatus == BackupImageStatus.INCLUDED) {
            throw UnsupportedBackupArchiveContentError(
                "it includes image attachments, which this version of the app cannot restore."
            )
        }
    }

    private fun decodeUtf8(bytes: ByteArray, name: String): String = try {
        bytes.decodeToString(throwOnInvalidSequence = true)
    } catch (error: CharacterCodingException) {
        throw InvalidBackupArchiveError("$name is not valid UTF-8.", error)
    }

    private fun formatUtcOffset(offsetId: String): String =
        if (offsetId == "Z") "+00:00" else offsetId

    private fun isValidUtcOffset(offset: String): Boolean {
        val match = UTC_OFFSET_REGEX.matchEntire(offset) ?: return false
        val hours = match.groupValues[1].toInt()
        val minutes = match.groupValues[2].toInt()
        if (hours > 18 || minutes > 59) return false
        return hours < 18 || minutes == 0
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { byte ->
            (byte.toInt() and 0xff).toString(16).padStart(2, '0')
        }

    private companion object {
        const val READ_BUFFER_SIZE = 16 * 1024
        val UTC_OFFSET_REGEX = Regex("^[+-](\\d{2}):(\\d{2})$")
        val backupTimestampFormat: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMddHHmm", Locale.ROOT)
    }
}
