package com.example.mileagetracker.backup

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.file.Files
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BoundedInputStreamReaderTest {

    private fun readBoundedBytes(input: InputStream, maxBytes: Long): ByteArray =
        ByteArrayOutputStream().also { copyBounded(input, it, maxBytes) }.toByteArray()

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

    @Test
    fun stagingCleansUpAfterSuccessFailureCancellationAndRestart() = runBlocking {
        val cache = Files.createTempDirectory("restore-test").toFile()
        val zip = byteArrayOf(80, 75, 3, 4, 1, 2, 3)
        val limits = BackupArchiveLimits(maxPayloadBytes = 4, maxArchiveBytes = 8)
        try {
            BackupStaging.read(cache, zip.inputStream(), null, limits) { file, isZip ->
                assertTrue(isZip)
                BackupStaging.removeOrphans(cache)
                assertContentEquals(zip, file.readBytes())
            }
            for (error in listOf(InvalidBackupFileError(), CancellationException())) {
                val failed = runCatching {
                    BackupStaging.read(cache, zip.inputStream(), null, limits) { _, _ -> throw error }
                }
                assertEquals(error, failed.exceptionOrNull())
            }
            assertFailsWith<BackupFileTooLargeError> {
                BackupStaging.read(cache, ByteArray(5).inputStream(), null, limits) { _, _ -> error("parsed") }
            }
            val dir = cache.resolve("restore-staging")
            assertTrue(dir.listFiles().orEmpty().isEmpty())
            dir.resolve("import-old.tmp").writeText("old")
            dir.resolve("keep.txt").writeText("keep")
            BackupStaging.removeOrphans(cache)
            assertEquals(listOf("keep.txt"), dir.list().orEmpty().toList())
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun legacyJsonLimitCountsUtf8BytesBeforeParsing() {
        val limit = 20 * 1024 * 1024
        "a".repeat(limit).checkPayloadSize()
        ("a".repeat(8191) + "🚗" + "b".repeat(limit - 8195)).checkPayloadSize()
        assertFailsWith<BackupFileTooLargeError> { "a".repeat(limit + 1).checkPayloadSize() }
        assertFailsWith<BackupFileTooLargeError> { "é".repeat(limit / 2 + 1).checkPayloadSize() }
    }

    @Test
    fun aCancelledCopyOrUnavailableCacheLeavesNoImportBehind() = runBlocking {
        val cache = Files.createTempDirectory("cancel-test").toFile()
        try {
            val transfer = object : java.io.ByteArrayInputStream(ByteArray(20_000)) {
                var reads = 0
                override fun read(buffer: ByteArray, off: Int, len: Int): Int {
                    if (++reads == 2) throw CancellationException()
                    return super.read(buffer, off, len)
                }
            }
            assertFailsWith<CancellationException> {
                BackupStaging.read(cache, transfer, null) { _, _ -> error("parsed") }
            }
            assertTrue(cache.resolve("restore-staging").listFiles().orEmpty().isEmpty())
            val unavailable = cache.resolve("file")
            unavailable.writeText("keep")
            assertFailsWith<BackupError> {
                BackupStaging.read(unavailable, ByteArray(1).inputStream(), 1) { _, _ -> error("parsed") }
            }
            assertEquals("keep", unavailable.readText())
        } finally {
            cache.deleteRecursively()
        }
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
