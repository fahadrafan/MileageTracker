package com.example.mileagetracker.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipException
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
        val archiveBytes = writeZip(payloadBytes, manifestBytes)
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

    override fun inspectArchive(bytes: ByteArray): BackupArchiveInspection {
        if (bytes.size.toLong() > limits.maxArchiveBytes) {
            throw InvalidBackupArchiveError("the ZIP is larger than the supported archive size limit.")
        }
        if (!BackupArchiveFormat.isZip(bytes)) {
            throw InvalidBackupArchiveError("the file is not a ZIP archive.")
        }

        val contents = readEntries(bytes)
        val payloadBytes = contents.payload
            ?: throw InvalidBackupArchiveError("$BACKUP_ARCHIVE_PAYLOAD_NAME is missing.")
        val manifestBytes = contents.manifest
            ?: throw InvalidBackupArchiveError("$BACKUP_ARCHIVE_MANIFEST_NAME is missing.")

        val manifest = parseManifest(manifestBytes)
        val payloadJson = decodeUtf8(payloadBytes, BACKUP_ARCHIVE_PAYLOAD_NAME)
        val payloadData = parsePayload(payloadJson)
        validateManifest(manifest, payloadBytes, payloadData)

        return BackupArchiveInspection(payloadJson = payloadJson, manifest = manifest)
    }

    private fun writeZip(payloadBytes: ByteArray, manifestBytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(BACKUP_ARCHIVE_PAYLOAD_NAME))
            zip.write(payloadBytes)
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(BACKUP_ARCHIVE_MANIFEST_NAME))
            zip.write(manifestBytes)
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    private fun readEntries(bytes: ByteArray): ArchiveContents {
        var payload: ByteArray? = null
        var manifest: ByteArray? = null
        var entryCount = 0
        var totalUncompressed = 0L
        val seenNames = HashSet<String>()

        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entryCount++
                    if (entryCount > limits.maxEntries) {
                        throw InvalidBackupArchiveError("the ZIP contains too many files.")
                    }

                    val name = entry.name.orEmpty()
                    if (name.startsWith(ATTACHMENTS_DIRECTORY)) {
                        throw UnsupportedBackupArchiveContentError(
                            "it contains image attachments, which this version of the app cannot restore."
                        )
                    }
                    if (name != BACKUP_ARCHIVE_PAYLOAD_NAME && name != BACKUP_ARCHIVE_MANIFEST_NAME) {
                        throw InvalidBackupArchiveError("the ZIP contains an unexpected file: $name.")
                    }
                    if (!seenNames.add(name)) {
                        throw InvalidBackupArchiveError("the ZIP contains duplicate files.")
                    }

                    val entryLimit = when (name) {
                        BACKUP_ARCHIVE_PAYLOAD_NAME -> limits.maxPayloadBytes
                        else -> limits.maxManifestBytes
                    }
                    val content = readEntry(zip, name, entryLimit)
                    totalUncompressed += content.size
                    if (totalUncompressed > limits.maxUncompressedBytes) {
                        throw InvalidBackupArchiveError(
                            "the ZIP contents are larger than the supported size limit."
                        )
                    }
                    if (totalUncompressed > limits.compressionRatioFloorBytes &&
                        totalUncompressed > bytes.size.toLong() * limits.maxCompressionRatio
                    ) {
                        throw InvalidBackupArchiveError(
                            "the ZIP is compressed beyond the supported limit."
                        )
                    }

                    when (name) {
                        BACKUP_ARCHIVE_PAYLOAD_NAME -> payload = content
                        else -> manifest = content
                    }
                }
            }
        } catch (error: ZipException) {
            throw InvalidBackupArchiveError("the ZIP file is corrupt or uses an unsupported feature.", error)
        } catch (error: IOException) {
            throw InvalidBackupArchiveError("the ZIP file could not be read.", error)
        }

        return ArchiveContents(payload = payload, manifest = manifest)
    }

    private fun readEntry(zip: ZipInputStream, name: String, maxBytes: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(READ_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = zip.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw InvalidBackupArchiveError("$name is larger than the supported size limit.")
            }
            out.write(buffer, 0, read)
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
        payloadBytes: ByteArray,
        payloadData: BackupData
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
        if (payloadRef.schemaVersion != payloadData.version) {
            throw InvalidBackupArchiveError(
                "$BACKUP_ARCHIVE_MANIFEST_NAME does not match the backup data version."
            )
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
        if (manifest.entryCount < 0 || manifest.entryCount != payloadData.fuelEntries.size) {
            throw InvalidBackupArchiveError(
                "$BACKUP_ARCHIVE_MANIFEST_NAME entry count does not match the backup data."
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

    private class ArchiveContents(
        val payload: ByteArray?,
        val manifest: ByteArray?
    )

    private companion object {
        const val ATTACHMENTS_DIRECTORY = "attachments/"
        const val READ_BUFFER_SIZE = 16 * 1024
        val UTC_OFFSET_REGEX = Regex("^[+-](\\d{2}):(\\d{2})$")
        val backupTimestampFormat: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMddHHmm", Locale.ROOT)
    }
}
