package com.example.mileagetracker.backup

import com.example.mileagetracker.attachment.AndroidAttachmentStore
import com.example.mileagetracker.domain.attachment.AttachmentPolicy
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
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
    private val json: Json = backupJson,
    private val attachmentStore: AndroidAttachmentStore? = null,
    private val exportDir: File? = null
) : BackupArchiveService {

    private var lastNameTimestamp: String? = null
    private var lastSequence = 0

    override fun createArchive(payloadJson: String): BackupArchiveExport =
        createArchive(payloadJson, includeImages = true, hasExistingImages = false)

    override fun createArchive(
        payloadJson: String,
        includeImages: Boolean,
        hasExistingImages: Boolean
    ): BackupArchiveExport {
        val fileExport = createArchiveFile(payloadJson, includeImages, hasExistingImages)
        return try {
            BackupArchiveExport(
                fileName = fileExport.fileName,
                bytes = File(fileExport.filePath).readBytes()
            )
        } finally {
            fileExport.discard()
        }
    }

    override fun createArchiveFile(
        payloadJson: String,
        includeImages: Boolean,
        hasExistingImages: Boolean
    ): BackupArchiveFileExport {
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

        if (!includeImages && data.attachments.isNotEmpty()) {
            throw InvalidBackupFileError(
                IllegalArgumentException("Data-only backups must not reference attachments.")
            )
        }

        val attachmentEntries = mutableListOf<Pair<BackupAttachmentReference, File>>()
        var totalAttachmentBytes = 0L
        if (includeImages && data.attachments.isNotEmpty()) {
            val store = attachmentStore
                ?: throw BackupError("Attachment storage is unavailable for creating an image backup.")
            if (data.attachments.size + 2 > limits.maxEntries) {
                throw BackupArchiveTooLargeWithImagesError("the archive exceeds the ${limits.maxEntries} entry limit.")
            }
            for (attachment in data.attachments) {
                if (!AttachmentPolicy.isValidId(attachment.id) ||
                    !AttachmentPolicy.isSafeFileName(attachment.fileName)
                ) {
                    throw BackupError("Invalid attachment metadata for ${attachment.id}.")
                }
                val file = store.storedFile(attachment.fileName)
                if (!file.isFile) {
                    throw BackupError("A receipt image is missing on this device (${attachment.fileName}).")
                }
                val fileSize = file.length()
                if (fileSize != attachment.byteLength) {
                    throw BackupError("A receipt image failed its size check (${attachment.fileName}).")
                }
                if (fileSize > limits.maxAttachmentBytes) {
                    throw BackupArchiveTooLargeWithImagesError("an attachment exceeds the 10 MiB limit.")
                }
                val sha = AndroidAttachmentStore.sha256Hex(file)
                if (!sha.equals(attachment.sha256, ignoreCase = true)) {
                    throw BackupError("A receipt image failed its integrity check (${attachment.fileName}).")
                }
                totalAttachmentBytes += fileSize
                if (totalAttachmentBytes > limits.maxTotalAttachmentsBytes) {
                    throw BackupArchiveTooLargeWithImagesError("receipt images exceed the 200 MiB limit.")
                }
                attachmentEntries.add(
                    BackupAttachmentReference(
                        id = attachment.id,
                        path = AttachmentPolicy.archivePathFor(attachment.fileName),
                        mediaType = attachment.mediaType,
                        byteLength = fileSize,
                        sha256 = sha
                    ) to file
                )
            }
        }

        val imageStatus = when {
            attachmentEntries.isNotEmpty() -> BackupImageStatus.INCLUDED
            !includeImages && hasExistingImages -> BackupImageStatus.EXCLUDED
            else -> BackupImageStatus.ABSENT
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
            imageStatus = imageStatus,
            attachments = attachmentEntries.map { it.first },
            entryCount = data.fuelEntries.size,
            attachmentCount = attachmentEntries.size
        )
        val manifestBytes = json.encodeToString(BackupArchiveManifest.serializer(), manifest)
            .encodeToByteArray()
        if (manifestBytes.size.toLong() > limits.maxManifestBytes) {
            throw BackupArchiveTooLargeError("the backup manifest is larger than the supported size limit.")
        }
        val total = payloadBytes.size.toLong() + manifestBytes.size.toLong() + totalAttachmentBytes
        if (total > limits.maxUncompressedBytes) {
            if (attachmentEntries.isNotEmpty()) {
                throw BackupArchiveTooLargeWithImagesError("the uncompressed backup exceeds the 250 MiB limit.")
            }
            throw BackupArchiveTooLargeError("the backup contents are larger than the supported size limit.")
        }
        if (limits.maxEntries < 2 + attachmentEntries.size) {
            throw BackupArchiveTooLargeError("the ZIP entry limit is too low.")
        }
        val targetDir = exportDir ?: attachmentStore?.stagingDir
            ?: File(System.getProperty("java.io.tmpdir") ?: ".")
        targetDir.mkdirs()
        var tempFile = File.createTempFile("fg_export_", ".zip.tmp", targetDir)
        try {
            var writtenBytes = writeZipToFile(
                target = tempFile,
                payloadBytes = payloadBytes,
                manifestBytes = manifestBytes,
                attachments = attachmentEntries,
                stored = false,
                hasAttachments = attachmentEntries.isNotEmpty()
            )
            if (limits.exceedsRatio(total, writtenBytes)) {
                tempFile.delete()
                tempFile = File.createTempFile("fg_export_", ".zip.tmp", targetDir)
                writtenBytes = writeZipToFile(
                    target = tempFile,
                    payloadBytes = payloadBytes,
                    manifestBytes = manifestBytes,
                    attachments = attachmentEntries,
                    stored = true,
                    hasAttachments = attachmentEntries.isNotEmpty()
                )
            }
            if (limits.exceedsRatio(total, writtenBytes)) {
                throw BackupArchiveTooLargeError("the ZIP exceeds the supported compression ratio.")
            }
            if (writtenBytes > limits.maxArchiveBytes) {
                if (attachmentEntries.isNotEmpty()) {
                    throw BackupArchiveTooLargeWithImagesError("the ZIP exceeds the 100 MiB archive limit.")
                }
                throw BackupArchiveTooLargeError("the backup ZIP is larger than the supported size limit.")
            }

            val localTimestamp = localTime.format(backupTimestampFormat)
            val fileName = synchronized(this) {
                val sequence = if (localTimestamp == lastNameTimestamp) lastSequence + 1 else 0
                lastNameTimestamp = localTimestamp
                lastSequence = sequence
                BackupArchiveNaming.fileName(localTimestamp, sequence)
            }
            val exportedFile = tempFile
            return BackupArchiveFileExport(
                fileName = fileName,
                filePath = exportedFile.absolutePath,
                byteLength = writtenBytes,
                discard = { exportedFile.delete() }
            )
        } catch (error: Throwable) {
            tempFile.delete()
            throw error
        }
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

    override fun discardInspection(inspection: BackupArchiveInspection) {
        val dirPath = inspection.stagedAttachmentsDir ?: return
        val dir = File(dirPath)
        val store = attachmentStore
        if (store != null) {
            store.deleteDirectoryRecursively(dir)
        } else {
            dir.deleteRecursively()
        }
    }

    private fun inspect(
        length: Long,
        read: (Long, Int) -> ByteArray,
        open: () -> InputStream
    ): BackupArchiveInspection {
        if (length > limits.maxArchiveBytes) {
            throw InvalidBackupArchiveError("the ZIP is larger than the supported archive size limit.")
        }
        var stagedDir: File? = null
        try {
            val entries = BackupZipDirectory(length, read).entries(limits)
            val total = entries.sumOf { it.size }
            if (total > limits.maxUncompressedBytes || limits.exceedsRatio(total, length)) {
                throw InvalidBackupArchiveError("the ZIP exceeds the size or compression limit.")
            }

            var payloadBytes: ByteArray? = null
            var manifestBytes: ByteArray? = null
            val stagedAttachments = mutableMapOf<String, Pair<Long, String>>() // archivePath -> (size, sha256)

            val hasAttachments = entries.any { it.name.startsWith("attachments/") }
            if (hasAttachments) {
                stagedDir = attachmentStore?.createRestoreSessionDir()
                    ?: java.nio.file.Files.createTempDirectory("fg_restore_att_").toFile()
            }

            ZipInputStream(open()).use { zip ->
                for (expected in entries) {
                    val entry = zip.nextEntry ?: throw InvalidBackupArchiveError("missing ZIP entry.")
                    if (entry.name != expected.name || entry.method != expected.method) {
                        throw InvalidBackupArchiveError("the ZIP entries do not match the directory.")
                    }
                    when {
                        entry.name == BACKUP_ARCHIVE_PAYLOAD_NAME -> {
                            payloadBytes = readExactBytes(zip, expected.size.toInt())
                        }
                        entry.name == BACKUP_ARCHIVE_MANIFEST_NAME -> {
                            manifestBytes = readExactBytes(zip, expected.size.toInt())
                        }
                        entry.name.startsWith("attachments/") -> {
                            val fileName = entry.name.removePrefix("attachments/")
                            if (!AttachmentPolicy.isSafeFileName(fileName)) {
                                throw InvalidBackupArchiveError("invalid attachment path in ZIP.")
                            }
                            val target = File(checkNotNull(stagedDir), fileName)
                            val digest = MessageDigest.getInstance("SHA-256")
                            var remaining = expected.size
                            FileOutputStream(target).use { out ->
                                val buffer = ByteArray(READ_BUFFER_SIZE)
                                while (remaining > 0L) {
                                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                                    val count = zip.read(buffer, 0, toRead)
                                    if (count <= 0) {
                                        throw InvalidBackupArchiveError("an attachment ZIP entry is incomplete.")
                                    }
                                    out.write(buffer, 0, count)
                                    digest.update(buffer, 0, count)
                                    remaining -= count
                                }
                                out.fd.sync()
                            }
                            val sha = digest.digest().joinToString("") { "%02x".format(it) }
                            stagedAttachments[entry.name] = expected.size to sha
                        }
                        else -> throw InvalidBackupArchiveError("unexpected ZIP entry.")
                    }
                    if (zip.read() != -1 || entry.crc != expected.crc ||
                        entry.size != expected.size || entry.compressedSize != expected.compressed
                    ) throw InvalidBackupArchiveError("a ZIP entry size or checksum is inconsistent.")
                }
                if (zip.nextEntry != null) throw InvalidBackupArchiveError("unexpected ZIP entry.")
            }

            val manifest = parseManifest(manifestBytes ?: throw InvalidBackupArchiveError("missing $BACKUP_ARCHIVE_MANIFEST_NAME."))
            val payload = payloadBytes ?: throw InvalidBackupArchiveError("missing $BACKUP_ARCHIVE_PAYLOAD_NAME.")
            validateManifest(manifest, payload, stagedAttachments)
            val data = parsePayload(decodeUtf8(payload, BACKUP_ARCHIVE_PAYLOAD_NAME))
            if (manifest.backupPayload.schemaVersion != data.version || manifest.entryCount != data.fuelEntries.size) {
                throw InvalidBackupArchiveError("the manifest version or entry count does not match the payload.")
            }
            validateAttachmentConsistency(manifest, data, stagedAttachments)
            return BackupArchiveInspection(
                data = data,
                manifest = manifest,
                stagedAttachmentsDir = stagedDir?.absolutePath
            )
        } catch (error: IOException) {
            cleanupDir(stagedDir)
            throw InvalidBackupArchiveError("the ZIP file could not be read.", error)
        } catch (error: Throwable) {
            cleanupDir(stagedDir)
            throw error
        }
    }

    private fun readExactBytes(zip: ZipInputStream, size: Int): ByteArray {
        val bytes = ByteArray(size)
        var offset = 0
        while (offset < bytes.size) {
            val count = zip.read(bytes, offset, minOf(READ_BUFFER_SIZE, bytes.size - offset))
            if (count <= 0) throw InvalidBackupArchiveError("a ZIP entry is incomplete.")
            offset += count
        }
        return bytes
    }

    private fun writeZipToFile(
        target: File,
        payloadBytes: ByteArray,
        manifestBytes: ByteArray,
        attachments: List<Pair<BackupAttachmentReference, File>>,
        stored: Boolean,
        hasAttachments: Boolean
    ): Long {
        FileOutputStream(target).use { fileOut ->
            val buffered = BufferedOutputStream(fileOut, READ_BUFFER_SIZE)
            val counting = BoundedCountingOutputStream(
                delegate = buffered,
                maxBytes = limits.maxArchiveBytes,
                tooLargeError = {
                    if (hasAttachments) {
                        BackupArchiveTooLargeWithImagesError("the ZIP exceeds the ${limits.maxArchiveBytes} byte archive limit.")
                    } else {
                        BackupArchiveTooLargeError("the backup ZIP is larger than the supported size limit.")
                    }
                }
            )
            val zip = ZipOutputStream(counting)
            fun writeBytes(name: String, bytes: ByteArray) {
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
            writeBytes(BACKUP_ARCHIVE_PAYLOAD_NAME, payloadBytes)
            writeBytes(BACKUP_ARCHIVE_MANIFEST_NAME, manifestBytes)
            val buf = ByteArray(READ_BUFFER_SIZE)
            for ((ref, file) in attachments) {
                val entry = ZipEntry(ref.path)
                if (stored) {
                    val crc = CRC32()
                    file.inputStream().buffered().use { input ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            crc.update(buf, 0, read)
                        }
                    }
                    entry.method = ZipEntry.STORED
                    entry.size = ref.byteLength
                    entry.compressedSize = ref.byteLength
                    entry.crc = crc.value
                }
                zip.putNextEntry(entry)
                file.inputStream().buffered().use { input ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        zip.write(buf, 0, read)
                    }
                }
                zip.closeEntry()
            }
            zip.finish()
            counting.flush()
            fileOut.fd.sync()
            return counting.bytesWritten
        }
    }

    private class BoundedCountingOutputStream(
        private val delegate: OutputStream,
        private val maxBytes: Long,
        private val tooLargeError: () -> BackupError
    ) : OutputStream() {
        var bytesWritten: Long = 0L
            private set

        private fun checkAndAdd(count: Int) {
            bytesWritten += count
            if (bytesWritten > maxBytes) {
                throw tooLargeError()
            }
        }

        override fun write(b: Int) {
            checkAndAdd(1)
            delegate.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len <= 0) return
            checkAndAdd(len)
            delegate.write(b, off, len)
        }

        override fun flush() {
            delegate.flush()
        }

        override fun close() {
            delegate.flush()
            delegate.close()
        }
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
        stagedAttachments: Map<String, Pair<Long, String>>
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

        when (manifest.imageStatus) {
            BackupImageStatus.INCLUDED -> {
                if (manifest.attachments.isEmpty()) {
                    throw InvalidBackupArchiveError("imageStatus is 'included' but no attachments are listed.")
                }
            }
            BackupImageStatus.EXCLUDED,
            BackupImageStatus.ABSENT -> {
                if (manifest.attachments.isNotEmpty() || stagedAttachments.isNotEmpty()) {
                    throw InvalidBackupArchiveError("attachments are present when imageStatus is '${manifest.imageStatus}'.")
                }
            }
        }

        val seenIds = mutableSetOf<String>()
        val seenPaths = mutableSetOf<String>()
        for (ref in manifest.attachments) {
            if (!AttachmentPolicy.isValidId(ref.id) || !seenIds.add(ref.id)) {
                throw InvalidBackupArchiveError("duplicate or invalid attachment ID in manifest.")
            }
            if (!ref.path.startsWith("attachments/") || !seenPaths.add(ref.path)) {
                throw InvalidBackupArchiveError("duplicate or invalid attachment path in manifest.")
            }
            val fileName = ref.path.removePrefix("attachments/")
            if (!AttachmentPolicy.isSafeFileName(fileName)) {
                throw InvalidBackupArchiveError("unsafe attachment filename in manifest.")
            }
            val ext = AttachmentPolicy.extensionForMediaType(ref.mediaType)
                ?: throw InvalidBackupArchiveError("unsupported attachment media type in manifest.")
            if (!fileName.endsWith(".$ext", ignoreCase = true)) {
                throw InvalidBackupArchiveError("attachment media type does not match extension.")
            }
            val actual = stagedAttachments[ref.path]
                ?: throw InvalidBackupArchiveError("missing attachment file promised by manifest: ${ref.path}.")
            if (actual.first != ref.byteLength) {
                throw InvalidBackupArchiveError("attachment size mismatch for ${ref.path}.")
            }
            if (!actual.second.equals(ref.sha256, ignoreCase = true)) {
                throw InvalidBackupArchiveError("attachment checksum mismatch for ${ref.path}.")
            }
        }

        if (stagedAttachments.keys != seenPaths) {
            throw InvalidBackupArchiveError("archive contains unreferenced attachment files.")
        }
    }

    private fun validateAttachmentConsistency(
        manifest: BackupArchiveManifest,
        data: BackupData,
        stagedAttachments: Map<String, Pair<Long, String>>
    ) {
        if (manifest.imageStatus == BackupImageStatus.INCLUDED) {
            if (data.attachments.size != manifest.attachments.size) {
                throw InvalidBackupArchiveError("payload attachment count does not match manifest.")
            }
            val byId = manifest.attachments.associateBy { it.id }
            for (item in data.attachments) {
                val ref = byId[item.id]
                    ?: throw InvalidBackupArchiveError("payload references missing manifest attachment ${item.id}.")
                val expectedPath = AttachmentPolicy.archivePathFor(item.fileName)
                if (ref.path != expectedPath ||
                    ref.mediaType != item.mediaType ||
                    ref.byteLength != item.byteLength ||
                    !ref.sha256.equals(item.sha256, ignoreCase = true)
                ) {
                    throw InvalidBackupArchiveError("payload attachment metadata does not match manifest.")
                }
            }
        } else if (data.attachments.isNotEmpty() || stagedAttachments.isNotEmpty()) {
            throw InvalidBackupArchiveError("payload contains attachment references when images are absent/excluded.")
        }
    }

    private fun cleanupDir(dir: File?) {
        if (dir == null) return
        val store = attachmentStore
        if (store != null) store.deleteDirectoryRecursively(dir) else dir.deleteRecursively()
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
