package com.example.mileagetracker.ui.settings

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.example.mileagetracker.backup.AndroidBackupArchiveService
import com.example.mileagetracker.backup.BackupArchiveUnavailableError
import com.example.mileagetracker.backup.BackupStaging
import com.example.mileagetracker.backup.InvalidBackupFileError
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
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
                return ImportDocument { archive ->
                    withContext(Dispatchers.IO) {
                        resolver.openInputStream(uri)?.use { input ->
                            BackupStaging.read(context.cacheDir, input, resolver.declaredSize(uri)) { file, zip ->
                                if (zip) {
                                    val codec = archive as? AndroidBackupArchiveService
                                        ?: throw BackupArchiveUnavailableError()
                                    BackupInput.Archive(codec.inspectArchive(file))
                                } else {
                                    try {
                                        BackupInput.Legacy(file.readBytes().decodeToString(throwOnInvalidSequence = true))
                                    } catch (error: CharacterCodingException) {
                                        throw InvalidBackupFileError(error)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            override suspend fun export(name: String, mimeType: String, content: String): ExportDocument? {
                val launcher = if (mimeType == "text/csv") exportCsv else exportJson
                val uri = selection.await { launcher.launch(name) } ?: return null
                writeExport(uri) { stream ->
                    val writer = stream.bufferedWriter()
                    writer.write(content)
                    writer.flush()
                }
                return ExportDocument(share = { shareDocument(context, uri, mimeType) })
            }

            override suspend fun exportBytes(name: String, mimeType: String, content: ByteArray): ExportDocument? {
                val uri = selection.await { exportZip.launch(name) } ?: return null
                writeExport(uri) { stream ->
                    stream.write(content)
                }
                return ExportDocument(share = { shareDocument(context, uri, mimeType) })
            }

            override suspend fun exportFile(name: String, mimeType: String, sourcePath: String): ExportDocument? {
                val uri = selection.await { exportZip.launch(name) } ?: return null
                val sourceFile = java.io.File(sourcePath)
                val activeContext = coroutineContext
                writeExport(uri) { stream ->
                    sourceFile.inputStream().buffered().use { input ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count <= 0) break
                            activeContext.ensureActive()
                            stream.write(buffer, 0, count)
                        }
                    }
                }
                return ExportDocument(share = { shareDocument(context, uri, mimeType) })
            }

            private suspend fun writeExport(uri: Uri, write: (java.io.OutputStream) -> Unit) {
                withContext(Dispatchers.IO) {
                    writeEmptyDocument(resolver.declaredSize(uri), openWithoutTruncation = {
                        val descriptor = checkNotNull(resolver.openFileDescriptor(uri, "rw")) {
                            "The selected file could not be opened."
                        }
                        ParcelFileDescriptor.AutoCloseOutputStream(descriptor)
                    }) { output ->
                        ensureActive()
                        write(output)
                        ensureActive()
                    }
                }
            }
        }
    }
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
