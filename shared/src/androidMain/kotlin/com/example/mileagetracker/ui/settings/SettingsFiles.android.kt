package com.example.mileagetracker.ui.settings

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.example.mileagetracker.backup.BackupArchiveLimits
import com.example.mileagetracker.backup.BackupFileTooLargeError
import com.example.mileagetracker.backup.readBoundedBytes
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

@Composable
internal actual fun rememberSettingsFiles(): SettingsFiles {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val selection = remember { DocumentSelection() }

    val openDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(), selection::complete
    )
    val exportJson = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"), selection::complete
    )
    val exportCsv = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"), selection::complete
    )
    val exportZip = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"), selection::complete
    )

    return remember(context, openDocument, exportJson, exportCsv, exportZip) {
        object : SettingsFiles {
            override suspend fun pickImport(): ImportDocument? {
                val uri = selection.await {
                    openDocument.launch(
                        arrayOf(
                            "application/zip",
                            "application/x-zip-compressed",
                            "application/json",
                            "application/octet-stream",
                            "text/*"
                        )
                    )
                } ?: return null
                return ImportDocument(
                    read = { readBoundedImportText(resolver, uri) },
                    readBytes = { readBoundedImportBytes(resolver, uri) }
                )
            }

            override suspend fun export(name: String, mimeType: String, content: String): ExportDocument? {
                val launcher = if (mimeType == "text/csv") exportCsv else exportJson
                val uri = selection.await { launcher.launch(name) } ?: return null
                writeExport(uri) { stream ->
                    stream.bufferedWriter().use { it.write(content) }
                }
                return ExportDocument(share = { shareDocument(context, uri, mimeType) })
            }

            override suspend fun exportBytes(name: String, mimeType: String, content: ByteArray): ExportDocument? {
                val uri = selection.await { exportZip.launch(name) } ?: return null
                writeExport(uri) { stream ->
                    stream.use { it.write(content) }
                }
                return ExportDocument(share = { shareDocument(context, uri, mimeType) })
            }

            private suspend fun writeExport(uri: Uri, write: (java.io.OutputStream) -> Unit) {
                try {
                    withContext(Dispatchers.IO) {
                        checkNotNull(resolver.openOutputStream(uri)) {
                            "The selected file could not be opened."
                        }.let(write)
                    }
                } catch (error: Exception) {
                    // Remove an incomplete export without touching any previous backup.
                    withContext(NonCancellable + Dispatchers.IO) {
                        runCatching { resolver.delete(uri, null, null) }
                    }
                    throw error
                }
            }
        }
    }
}

private suspend fun readBoundedImportBytes(resolver: ContentResolver, uri: Uri): ByteArray? =
    withContext(Dispatchers.IO) {
        val maxBytes = BackupArchiveLimits().maxArchiveBytes
        val declaredSize = resolver.declaredSize(uri)
        if (declaredSize != null && declaredSize > maxBytes) {
            throw BackupFileTooLargeError()
        }
        resolver.openInputStream(uri)?.use { stream ->
            readBoundedBytes(stream, maxBytes)
        }
    }

private suspend fun readBoundedImportText(resolver: ContentResolver, uri: Uri): String? =
    withContext(Dispatchers.IO) {
        readBoundedImportBytes(resolver, uri)?.decodeToString()
    }

private fun ContentResolver.declaredSize(uri: Uri): Long? = runCatching {
    query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
        if (sizeColumn < 0 || cursor.isNull(sizeColumn)) null else cursor.getLong(sizeColumn)
    }
}.getOrNull()

private fun shareDocument(context: Context, uri: Uri, mimeType: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share export"))
}

private class DocumentSelection {
    private var pending: CancellableContinuation<Uri?>? = null

    suspend fun await(launch: () -> Unit): Uri? {
        check(pending == null) { "A file picker is already open." }
        try {
            return suspendCancellableCoroutine { continuation ->
                pending = continuation
                launch()
            }
        } finally {
            pending = null
        }
    }

    fun complete(uri: Uri?) {
        val continuation = pending ?: return
        pending = null
        continuation.resume(uri)
    }
}
