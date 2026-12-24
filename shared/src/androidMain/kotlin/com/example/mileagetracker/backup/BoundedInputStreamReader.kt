package com.example.mileagetracker.backup

import java.io.ByteArrayOutputStream
import java.io.InputStream

private const val READ_BUFFER_BYTES = 8 * 1024

internal fun readBoundedBytes(input: InputStream, maxBytes: Long): ByteArray {
    require(maxBytes >= 0) { "maxBytes must not be negative." }
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(READ_BUFFER_BYTES)
    var remaining = maxBytes
    while (true) {
        val request = if (remaining == Long.MAX_VALUE) {
            READ_BUFFER_BYTES
        } else {
            minOf(READ_BUFFER_BYTES.toLong(), remaining + 1).toInt()
        }
        val read = input.read(buffer, 0, request)
        if (read < 0) break
        if (read.toLong() > remaining) throw BackupFileTooLargeError()
        output.write(buffer, 0, read)
        remaining -= read
    }
    return output.toByteArray()
}
