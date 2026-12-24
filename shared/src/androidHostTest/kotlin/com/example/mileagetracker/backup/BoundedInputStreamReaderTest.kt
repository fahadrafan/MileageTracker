package com.example.mileagetracker.backup

import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BoundedInputStreamReaderTest {

    @Test
    fun readsInputsWithinTheLimit() {
        val bytes = ByteArray(20_000) { index -> (index % 251).toByte() }

        assertContentEquals(bytes, readBoundedBytes(bytes.inputStream(), bytes.size.toLong()))
        assertContentEquals(bytes, readBoundedBytes(bytes.inputStream(), bytes.size.toLong() + 1))
        assertContentEquals(ByteArray(0), readBoundedBytes(ByteArray(0).inputStream(), 0))
    }

    @Test
    fun rejectsOversizeInputWithoutReadingTheRest() {
        val input = TrackingInputStream(totalBytes = 1_000_000)

        assertFailsWith<BackupFileTooLargeError> {
            readBoundedBytes(input, maxBytes = 25_000)
        }
        assertEquals(25_001, input.bytesRead)
    }

    private class TrackingInputStream(private val totalBytes: Int) : InputStream() {
        var bytesRead = 0
            private set
        private var position = 0

        override fun read(): Int {
            if (position >= totalBytes) return -1
            position++
            bytesRead++
            return 0
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (position >= totalBytes) return -1
            val count = minOf(length, totalBytes - position)
            buffer.fill(0, offset, offset + count)
            position += count
            bytesRead += count
            return count
        }
    }
}
