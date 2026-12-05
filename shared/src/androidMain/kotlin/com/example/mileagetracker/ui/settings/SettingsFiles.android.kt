package com.example.mileagetracker.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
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

    return remember(context, openDocument, exportJson, exportCsv) {
        object : SettingsFiles {
            override suspend fun pickImport(): ImportDocument? {
                val uri = selection.await { openDocument.launch(arrayOf("application/json", "text/*")) }
                    ?: return null
                return ImportDocument {
                    withContext(Dispatchers.IO) {
                        resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }
                }
            }

            override suspend fun export(name: String, mimeType: String, content: String): ExportDocument? {
                val launcher = if (mimeType == "text/csv") exportCsv else exportJson
                val uri = selection.await { launcher.launch(name) } ?: return null
                withContext(Dispatchers.IO) {
                    checkNotNull(resolver.openOutputStream(uri)) { "The selected file could not be opened." }
                        .bufferedWriter().use { it.write(content) }
                }
                return ExportDocument(share = {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = mimeType
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share export"))
                })
            }
        }
    }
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
