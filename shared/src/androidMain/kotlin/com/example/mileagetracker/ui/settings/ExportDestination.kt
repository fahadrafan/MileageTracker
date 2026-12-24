package com.example.mileagetracker.ui.settings

import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

// The picker may return a pre-existing document. Even an empty file is not proof of ownership.
internal fun writeEmptyDocument(
    declaredSize: Long?,
    openWithoutTruncation: () -> FileOutputStream,
    write: (OutputStream) -> Unit
) {
    val message = "Choose a new, empty file in a location that supports safe exports."
    if (declaredSize != 0L) throw IOException(message)
    openWithoutTruncation().use { output ->
        // Check the same seekable descriptor we will write, not just provider metadata.
        val channel = output.channel
        val emptyAtStart = try {
            channel.size() == 0L && channel.position() == 0L
        } catch (error: IOException) {
            throw IOException(message, error)
        }
        if (!emptyAtStart) throw IOException(message)
        try {
            write(output)
            output.flush()
        } catch (error: Exception) {
            // Undo only our partial write. Never delete a picker URI.
            runCatching { channel.truncate(0) }
            throw error
        }
    }
}
