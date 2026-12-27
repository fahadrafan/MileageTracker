package com.example.mileagetracker.attachment

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.StatFs
import com.example.mileagetracker.backup.BackupFuelEntryAttachment
import com.example.mileagetracker.domain.attachment.AttachmentPolicy
import com.example.mileagetracker.domain.attachment.AttachmentStore
import com.example.mileagetracker.domain.attachment.AttachmentTooLargeException
import com.example.mileagetracker.domain.attachment.InsufficientStorageException
import com.example.mileagetracker.domain.attachment.StagedAttachment
import com.example.mileagetracker.domain.attachment.UnsupportedAttachmentFormatException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Android managed storage for fuel-entry attachments under `filesDir/attachments/`.
 * Staging, trash, and restore-backup folders stay on the same filesystem so moves can be atomic.
 */
class AndroidAttachmentStore(
    baseDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val availableBytesProvider: (File) -> Long = { dir ->
        runCatching { StatFs(dir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
    }
) : AttachmentStore {

    constructor(context: Context) : this(context.applicationContext.filesDir)

    val attachmentsDir = File(baseDir, "attachments")
    val stagingDir = File(baseDir, "attachments_staging")
    val trashDir = File(baseDir, "attachments_trash")
    val restoreStagingDir = File(baseDir, "attachments_restore_staging")
    val restoreBackupDir = File(baseDir, "attachments_restore_backup")
    /** Unreferenced files quarantined during recovery; retained for [DEFAULT_QUARANTINE_RETENTION_MILLIS] (7 days). */
    val quarantineDir = File(baseDir, "attachments_quarantine")

    init {
        ensureDirs()
    }

    private fun ensureDirs() {
        attachmentsDir.mkdirs()
        stagingDir.mkdirs()
        trashDir.mkdirs()
        restoreStagingDir.mkdirs()
        restoreBackupDir.mkdirs()
        quarantineDir.mkdirs()
    }

    override fun stageFromBytes(bytes: ByteArray, declaredMediaType: String?): StagedAttachment {
        if (bytes.isEmpty()) throw UnsupportedAttachmentFormatException()
        return stageInternal(bytes.size.toLong(), declaredMediaType) { ByteArrayInputStream(bytes) }
    }

    internal fun stageCapturedPhoto(file: File): StagedAttachment {
        val length = file.length()
        if (length == 0L) throw UnsupportedAttachmentFormatException()
        if (length > MAX_RAW_IMPORT_BYTES) throw AttachmentTooLargeException()
        ensureDirs()
        return stageFromRawFile(file, length, AttachmentPolicy.MEDIA_TYPE_JPEG)
    }

    fun stageFromUri(context: Context, uri: Uri): StagedAttachment {
        val resolver = context.contentResolver
        val declaredType = resolver.getType(uri)
        // Read into a bounded temp file first so we handle ExifInterface + two-pass decoding cleanly.
        ensureDirs()
        val rawTemp = File.createTempFile("raw_", ".tmp", stagingDir)
        var originalBytes = 0L
        return try {
            val input = resolver.openInputStream(uri)
                ?: throw UnsupportedAttachmentFormatException()
            input.use { stream ->
                FileOutputStream(rawTemp).use { out ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        originalBytes += read
                        if (originalBytes > MAX_RAW_IMPORT_BYTES) {
                            throw AttachmentTooLargeException()
                        }
                        out.write(buffer, 0, read)
                    }
                    out.fd.sync()
                }
            }
            if (originalBytes == 0L) throw UnsupportedAttachmentFormatException()
            stageFromRawFile(rawTemp, originalBytes, declaredType)
        } finally {
            rawTemp.delete()
        }
    }

    private fun stageInternal(
        originalByteLength: Long,
        declaredMediaType: String?,
        open: () -> InputStream
    ): StagedAttachment {
        ensureDirs()
        if (originalByteLength > MAX_RAW_IMPORT_BYTES) {
            throw AttachmentTooLargeException()
        }
        val rawTemp = File.createTempFile("raw_", ".tmp", stagingDir)
        return try {
            open().use { input ->
                FileOutputStream(rawTemp).use { out ->
                    input.copyTo(out)
                    out.fd.sync()
                }
            }
            stageFromRawFile(rawTemp, originalByteLength, declaredMediaType)
        } finally {
            rawTemp.delete()
        }
    }

    private fun stageFromRawFile(
        rawFile: File,
        originalByteLength: Long,
        declaredMediaType: String?
    ): StagedAttachment {
        checkFreeSpace(MIN_REQUIRED_FREE_BYTES)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(rawFile.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw UnsupportedAttachmentFormatException()
        }

        val sampleSize = computeInSampleSize(
            bounds.outWidth,
            bounds.outHeight,
            AttachmentPolicy.MAX_EDGE_PX
        )
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(rawFile.absolutePath, decodeOptions)
            ?: throw UnsupportedAttachmentFormatException()

        val orientation = readExifOrientation(rawFile)
        val oriented = applyOrientation(decoded, orientation)
        if (oriented !== decoded) decoded.recycle()

        val scaled = scaleDownIfNeeded(oriented, AttachmentPolicy.MAX_EDGE_PX)
        if (scaled !== oriented) oriented.recycle()

        try {
            val preservePng = shouldPreservePng(bounds.outMimeType, declaredMediaType, scaled)
            val mediaType = if (preservePng) {
                AttachmentPolicy.MEDIA_TYPE_PNG
            } else {
                AttachmentPolicy.MEDIA_TYPE_JPEG
            }
            val format = if (preservePng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            val quality = if (preservePng) 100 else AttachmentPolicy.JPEG_QUALITY

            val encoded = ByteArrayOutputStream().use { out ->
                val ok = scaled.compress(format, quality, out)
                if (!ok) throw UnsupportedAttachmentFormatException()
                out.toByteArray()
            }
            if (encoded.size.toLong() > AttachmentPolicy.MAX_BYTES) {
                throw AttachmentTooLargeException()
            }

            val id = UUID.randomUUID().toString()
            val fileName = AttachmentPolicy.fileNameFor(id, mediaType)
            val sha256 = sha256Hex(encoded)
            val finalFile = File(stagingDir, fileName)
            val tempFile = File(stagingDir, ".$fileName.part")
            try {
                FileOutputStream(tempFile).use { out ->
                    out.write(encoded)
                    out.fd.sync()
                }
                if (tempFile.length() != encoded.size.toLong()) {
                    throw IOException("Staged image size mismatch.")
                }
                atomicMove(tempFile, finalFile)
            } catch (error: Throwable) {
                tempFile.delete()
                finalFile.delete()
                throw error
            }

            return StagedAttachment(
                id = id,
                fileName = fileName,
                mediaType = mediaType,
                byteLength = encoded.size.toLong(),
                originalByteLength = originalByteLength,
                sha256 = sha256,
                createdAtMillis = clock()
            )
        } finally {
            scaled.recycle()
        }
    }

    override fun promoteStaged(fileName: String): Boolean {
        require(AttachmentPolicy.isSafeFileName(fileName)) { "Unsafe attachment filename: $fileName" }
        ensureDirs()
        val source = File(stagingDir, fileName)
        if (!source.isFile) {
            if (File(attachmentsDir, fileName).isFile) return false
            throw IOException("Staged attachment file is missing: $fileName")
        }
        val target = File(attachmentsDir, fileName)
        atomicMove(source, target)
        return true
    }

    override fun restoreToStaged(fileName: String) {
        if (!AttachmentPolicy.isSafeFileName(fileName)) return
        ensureDirs()
        val source = File(attachmentsDir, fileName)
        if (!source.isFile) return
        val target = File(stagingDir, fileName)
        runCatching { atomicMove(source, target) }
    }

    override fun isStagedAttachmentValid(attachment: StagedAttachment): Boolean {
        if (!AttachmentPolicy.isSafeFileName(attachment.fileName)) return false
        val file = File(stagingDir, attachment.fileName)
        return runCatching {
            file.isFile && file.length() == attachment.byteLength && sha256Hex(file) == attachment.sha256
        }.getOrDefault(false)
    }

    override fun discardStaged(fileName: String) {
        if (!AttachmentPolicy.isSafeFileName(fileName)) return
        File(stagingDir, fileName).delete()
    }

    override fun deleteStored(fileName: String): Boolean {
        if (!AttachmentPolicy.isSafeFileName(fileName)) return true
        val file = File(attachmentsDir, fileName)
        val trashed = File(trashDir, fileName)
        if (trashed.exists()) trashed.delete()
        if (!file.exists()) return true
        return if (file.renameTo(trashed)) {
            trashed.delete() || !trashed.exists()
        } else {
            file.delete() || !file.exists()
        }
    }

    override fun exists(fileName: String): Boolean {
        if (!AttachmentPolicy.isSafeFileName(fileName)) return false
        return File(attachmentsDir, fileName).isFile
    }

    override fun readStoredBytes(fileName: String): ByteArray? {
        if (!AttachmentPolicy.isSafeFileName(fileName)) return null
        val file = File(attachmentsDir, fileName)
        return if (file.isFile) file.readBytes() else null
    }

    fun storedFile(fileName: String): File {
        require(AttachmentPolicy.isSafeFileName(fileName)) { "Unsafe attachment filename: $fileName" }
        return File(attachmentsDir, fileName)
    }

    override fun storedPath(fileName: String): String = storedFile(fileName).absolutePath

    override fun stagedPath(fileName: String): String {
        require(AttachmentPolicy.isSafeFileName(fileName)) { "Unsafe attachment filename: $fileName" }
        return File(stagingDir, fileName).absolutePath
    }

    override fun listStoredFileNames(): List<String> =
        attachmentsDir.listFiles()
            ?.filter { it.isFile && AttachmentPolicy.isSafeFileName(it.name) }
            ?.map { it.name }
            ?.sorted()
            .orEmpty()

    override fun cleanupOrphanedStaging() {
        // Application startup precedes restoration of the navigation entry. A picker may
        // still own finished images, but never a raw import or a partially written file.
        val cutoff = clock() - PICKER_RETENTION_MILLIS
        stagingDir.listFiles()?.forEach { file ->
            if (!AttachmentPolicy.isSafeFileName(file.name) || file.lastModified() < cutoff) file.delete()
        }
        trashDir.listFiles()?.forEach { it.delete() }
    }

    // A corrupt journal may have lost the session path. Protect previews created in this
    // process while sweeping abandoned sessions after successful snapshot recovery.
    private val openInspections = mutableSetOf<File>()

    @Synchronized
    internal fun createInspectionDir(): File =
        createRestoreSessionDir().also { openInspections.add(it.absoluteFile) }

    @Synchronized
    internal fun releaseInspection(dir: File) {
        openInspections.remove(dir.absoluteFile)
    }

    internal fun discardRestoreSession(dir: File) {
        if (dir.absoluteFile.parentFile != restoreStagingDir.absoluteFile ||
            dir.name == "." || dir.name == ".." || Files.isSymbolicLink(dir.toPath())
        ) return
        releaseInspection(dir)
        deleteDirectoryRecursively(dir)
    }

    fun createRestoreSessionDir(sessionId: String = UUID.randomUUID().toString()): File {
        ensureDirs()
        val dir = File(restoreStagingDir, sessionId)
        dir.mkdirs()
        return dir
    }

    fun deleteDirectoryRecursively(dir: File) {
        if (!dir.exists()) return
        dir.listFiles()?.forEach { child ->
            if (child.isDirectory) deleteDirectoryRecursively(child) else child.delete()
        }
        dir.delete()
    }

    /**
     * Checks free disk space before writing staging files or snapshots.
     */
    fun checkFreeSpace(requiredBytes: Long) {
        val available = availableBytesProvider(attachmentsDir)
        if (available < requiredBytes) {
            throw InsufficientStorageException()
        }
    }

    /**
     * Checks that a single file exists, is readable, and matches the expected size and SHA-256.
     */
    fun verifyFileMatches(file: File, expected: BackupFuelEntryAttachment): Boolean {
        if (!AttachmentPolicy.isSafeFileName(expected.fileName)) return false
        return runCatching {
            file.isFile &&
                file.canRead() &&
                file.length() == expected.byteLength &&
                sha256Hex(file).equals(expected.sha256, ignoreCase = true)
        }.getOrDefault(false)
    }

    /**
     * Verifies every referenced attachment exists in [dir] with matching size and SHA-256.
     */
    fun verifyReferencedFilesIn(expected: List<BackupFuelEntryAttachment>, dir: File): Boolean {
        if (expected.isEmpty()) return true
        if (!dir.isDirectory || !dir.canRead()) return false
        return expected.all { att -> verifyFileMatches(File(dir, att.fileName), att) }
    }

    /**
     * Copies ONLY referenced managed attachments into [backupDir] and verifies each copy's
     * size and SHA-256 immediately. Returns false if any required file is missing or corrupt.
     */
    fun snapshotReferencedAttachments(
        expected: List<BackupFuelEntryAttachment>,
        backupDir: File
    ): Boolean {
        deleteDirectoryRecursively(backupDir)
        if (!backupDir.mkdirs() && !backupDir.isDirectory) return false
        return runCatching {
            for (att in expected) {
                if (!AttachmentPolicy.isSafeFileName(att.fileName)) return false
                val source = File(attachmentsDir, att.fileName)
                if (!verifyFileMatches(source, att)) return false
                val target = File(backupDir, att.fileName)
                copyFileWithSync(source, target)
                if (!verifyFileMatches(target, att)) return false
            }
            true
        }.getOrDefault(false)
    }

    /**
     * Copies current managed attachments into `backupDir` so a restore can roll back completely.
     */
    fun snapshotCurrentAttachments(backupDir: File) {
        deleteDirectoryRecursively(backupDir)
        backupDir.mkdirs()
        attachmentsDir.listFiles()
            ?.filter { it.isFile && AttachmentPolicy.isSafeFileName(it.name) }
            ?.forEach { file ->
                copyFileWithSync(file, File(backupDir, file.name))
            }
    }

    /**
     * Replaces managed attachments with verified files from [sourceDir].
     * Validates every expected file BEFORE modifying any live file.
     * Unreferenced old files are removed only after all target files are safely in place.
     */
    fun replaceAllAttachmentsFrom(
        sourceDir: File,
        expected: List<BackupFuelEntryAttachment>
    ) {
        ensureDirs()
        if (!verifyReferencedFilesIn(expected, sourceDir)) {
            throw IOException("One or more incoming receipt images failed verification.")
        }
        val expectedNames = expected.map { it.fileName }.toSet()
        for (att in expected) {
            val incoming = File(sourceDir, att.fileName)
            val target = File(attachmentsDir, att.fileName)
            atomicMove(incoming, target)
        }
        attachmentsDir.listFiles()
            ?.filter { it.isFile && it.name !in expectedNames }
            ?.forEach { old -> old.delete() }
    }

    /**
     * Safely restores every referenced attachment from [backupDir], falling back to an intact
     * live copy in [attachmentsDir] when [backupDir] is missing or corrupt.
     * NEVER deletes any live file before verifying all required copies exist and staging them.
     */
    fun restoreReferencedFilesSafely(
        expected: List<BackupFuelEntryAttachment>,
        backupDir: File
    ): Boolean {
        ensureDirs()
        val chosenSources = mutableListOf<Pair<BackupFuelEntryAttachment, File?>>() // null = already valid live
        for (att in expected) {
            if (!AttachmentPolicy.isSafeFileName(att.fileName)) return false
            val backupCandidate = File(backupDir, att.fileName)
            val liveCandidate = File(attachmentsDir, att.fileName)
            when {
                verifyFileMatches(backupCandidate, att) -> chosenSources.add(att to backupCandidate)
                verifyFileMatches(liveCandidate, att) -> chosenSources.add(att to null)
                else -> return false
            }
        }
        val needsCopy = chosenSources.filter { it.second != null }
        if (needsCopy.isEmpty()) return true

        val stageDir = createRestoreSessionDir("recover_${UUID.randomUUID()}")
        return try {
            for ((att, src) in needsCopy) {
                val staged = File(stageDir, att.fileName)
                copyFileWithSync(checkNotNull(src), staged)
                if (!verifyFileMatches(staged, att)) return false
            }
            for ((att, _) in needsCopy) {
                atomicMove(File(stageDir, att.fileName), File(attachmentsDir, att.fileName))
            }
            verifyReferencedFilesIn(expected, attachmentsDir)
        } catch (_: Throwable) {
            false
        } finally {
            deleteDirectoryRecursively(stageDir)
        }
    }

    /**
     * Moves unreferenced files out of `attachmentsDir` into `quarantineDir` instead of
     * blocking recovery or silently deleting potentially recoverable data.
     */
    fun quarantineUnreferencedFiles(
        referencedFileNames: Set<String>,
        protectedFileNames: Set<String> = emptySet()
    ): Int {
        ensureDirs()
        var moved = 0
        attachmentsDir.listFiles()
            ?.filter {
                it.isFile &&
                    AttachmentPolicy.isSafeFileName(it.name) &&
                    it.name !in referencedFileNames &&
                    it.name !in protectedFileNames
            }
            ?.forEach { orphan ->
                val target = File(quarantineDir, orphan.name)
                runCatching {
                    atomicMove(orphan, target)
                    moved++
                }
            }
        return moved
    }

    /**
     * Deletes quarantined orphan files older than [retentionMillis] (default 7 days).
     * Call only when no restore journal is active.
     */
    fun cleanupExpiredQuarantine(
        retentionMillis: Long = DEFAULT_QUARANTINE_RETENTION_MILLIS,
        nowMillis: Long = clock()
    ) {
        if (!quarantineDir.isDirectory) return
        val cutoff = nowMillis - retentionMillis
        quarantineDir.listFiles()
            ?.filter { it.isFile && it.lastModified() < cutoff }
            ?.forEach { it.delete() }
    }

    /** Legacy non-verified helper retained only for backwards compatibility. */
    fun restoreFromSnapshot(backupDir: File) {
        ensureDirs()
        if (!backupDir.isDirectory || !backupDir.canRead()) return
        backupDir.listFiles()
            ?.filter { it.isFile && AttachmentPolicy.isSafeFileName(it.name) }
            ?.forEach { file ->
                copyFileWithSync(file, File(attachmentsDir, file.name))
            }
    }

    private fun copyFileWithSync(source: File, target: File) {
        source.inputStream().use { input ->
            FileOutputStream(target).use { out ->
                input.copyTo(out)
                out.fd.sync()
            }
        }
    }

    @Synchronized
    fun cleanupRestoreStagingSessions() {
        restoreStagingDir.listFiles()?.filterNot { it.absoluteFile in openInspections }
            ?.forEach { discardRestoreSession(it) }
    }

    private fun computeInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        val longest = max(width, height)
        while (longest / (sample * 2) >= maxEdge) {
            sample *= 2
        }
        return sample
    }

    private fun readExifOrientation(file: File): Int = runCatching {
        ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / longest.toFloat()
        val targetW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun shouldPreservePng(
        decodedMimeType: String?,
        declaredMediaType: String?,
        bitmap: Bitmap
    ): Boolean {
        val isPngOrWebp = decodedMimeType == AttachmentPolicy.MEDIA_TYPE_PNG ||
            decodedMimeType == "image/webp" ||
            declaredMediaType == AttachmentPolicy.MEDIA_TYPE_PNG ||
            declaredMediaType == "image/webp"
        if (!isPngOrWebp || !bitmap.hasAlpha()) return false
        return hasActualTransparency(bitmap)
    }

    private fun hasActualTransparency(bitmap: Bitmap): Boolean {
        val stepX = max(1, bitmap.width / 64)
        val stepY = max(1, bitmap.height / 64)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                if ((bitmap.getPixel(x, y) ushr 24) < 255) return true
                x += stepX
            }
            y += stepY
        }
        return false
    }

    private fun atomicMove(source: File, target: File) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        internal const val PICKER_RETENTION_MILLIS = 24L * 60 * 60 * 1000
        private const val MAX_RAW_IMPORT_BYTES = 50L * 1024 * 1024
        private const val MIN_REQUIRED_FREE_BYTES = 20L * 1024 * 1024
        const val DEFAULT_QUARANTINE_RETENTION_MILLIS = 7L * 24 * 60 * 60 * 1000

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) }

        fun sha256Hex(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
