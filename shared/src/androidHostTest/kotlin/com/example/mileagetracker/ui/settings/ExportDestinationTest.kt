package com.example.mileagetracker.ui.settings

import java.io.File
import java.io.IOException
import java.nio.channels.ClosedChannelException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException

class ExportDestinationTest {
    @Test
    fun unknownOrNonemptyDestinationNeverOpensForWriting() {
        for (size in listOf(null, -1L, 12L)) {
            assertFailsWith<IOException> {
                writeEmptyDocument(size, { error("opened") }) { error("wrote") }
            }
        }
    }

    @Test
    fun existingBytesSurviveStaleMetadata() = withDocument { file ->
        file.writeText("original")
        assertFailsWith<IOException> {
            writeEmptyDocument(0L, { file.appendStream() }) { error("wrote") }
        }
        assertEquals("original", file.readText())
    }

    @Test
    fun failedChannelCheckShowsSafeExportGuidanceBeforeWriting() = withDocument { file ->
        file.writeText("original")
        // A closed channel reliably fails the descriptor check on any host OS.
        val failure = assertFailsWith<IOException> {
            writeEmptyDocument(0L, { file.appendStream().apply { channel.close() } }) {
                error("Writing must not start when the channel cannot be checked")
            }
        }
        assertEquals("Choose a new, empty file in a location that supports safe exports.", failure.message)
        assertIs<ClosedChannelException>(failure.cause)
        assertEquals("original", file.readText())
    }

    @Test
    fun failuresAndCancellationLeaveEmptyDocumentInPlace() = withDocument { file ->
        for (failure in listOf(IOException(), CancellationException())) {
            val result = runCatching {
                writeEmptyDocument(0L, { file.appendStream() }) {
                    it.write(1)
                    throw failure
                }
            }
            assertEquals(failure, result.exceptionOrNull())
            assertTrue(file.exists())
            assertEquals(0L, file.length())
        }
        writeEmptyDocument(0L, { file.appendStream() }) { it.write("ok".encodeToByteArray()) }
        assertEquals("ok", file.readText())
    }

    private fun File.appendStream() = java.io.FileOutputStream(this, true)

    private fun withDocument(test: (File) -> Unit) {
        val file = File.createTempFile("export", ".tmp")
        try { test(file) } finally { file.delete() }
    }
}
