package com.example.mileagetracker.backup

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal fun copyBounded(input: InputStream, output: OutputStream, limit: Long, checkActive: () -> Unit = {}) {
    require(limit >= 0)
    val buffer = ByteArray(8192)
    var remaining = limit
    while (true) {
        checkActive()
        val requested = minOf(remaining, buffer.size - 1L).toInt() + 1
        val read = input.read(buffer, 0, requested)
        if (read < 0) return
        if (read > remaining) throw BackupFileTooLargeError()
        output.write(buffer, 0, read)
        remaining -= read
    }
}

internal object BackupStaging {
    private val active = mutableSetOf<File>()

    private fun directory(cache: File) = File(cache, "restore-staging")

    fun removeOrphans(cache: File) = synchronized(active) {
        directory(cache).listFiles()?.forEach {
            if (it !in active && it.name.startsWith("import-") && it.extension == "tmp") it.delete()
        }
    }

    suspend fun <T> read(
        cache: File,
        input: InputStream,
        declaredSize: Long?,
        limits: BackupArchiveLimits = BackupArchiveLimits(),
        inspect: (File, Boolean) -> T
    ): T {
        val context = currentCoroutineContext()
        context.ensureActive()
        if (declaredSize != null && declaredSize > limits.maxArchiveBytes) throw BackupFileTooLargeError()
        val stream = input.buffered()
        stream.mark(4)
        val header = ByteArray(4)
        for (index in header.indices) {
            val byte = stream.read()
            if (byte < 0) break
            header[index] = byte.toByte()
        }
        stream.reset()
        val zip = BackupArchiveFormat.isZip(header)
        val limit = if (zip) limits.maxArchiveBytes else limits.maxPayloadBytes
        if (declaredSize != null && declaredSize > limit) throw BackupFileTooLargeError()
        val file = try {
            synchronized(active) {
                val dir = directory(cache)
                dir.mkdirs()
                File.createTempFile("import-", ".tmp", dir).also { active.add(it) }
            }
        } catch (error: IOException) {
            throw stagingError(error)
        }
        try {
            try {
                file.outputStream().use { output ->
                    copyBounded(stream, output, limit) { context.ensureActive() }
                }
            } catch (error: IOException) {
                throw stagingError(error)
            }
            context.ensureActive()
            return inspect(file, zip)
        } finally {
            synchronized(active) {
                active.remove(file)
                file.delete()
            }
        }
    }

    private fun stagingError(error: IOException) = BackupError(
        "Unable to stage the backup. Check available storage and access to the selected file.", error
    )
}
