package com.example.mileagetracker.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal actual fun rememberSettingsFiles(
    onImportSelected: (String?) -> Unit,
    onExportSelected: (ExportDestination?) -> Unit
): SettingsFiles? {
    val context = LocalContext.current
    val resolver = context.contentResolver

    fun destination(uri: Uri?) = uri?.let {
        ExportDestination(it.toString()) { text ->
            withContext(Dispatchers.IO) {
                checkNotNull(resolver.openOutputStream(it)) { "The selected file could not be opened." }
                    .bufferedWriter().use { writer -> writer.write(text) }
            }
        }
    }

    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        onImportSelected(it?.toString())
    }
    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        onExportSelected(destination(it))
    }
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) {
        onExportSelected(destination(it))
    }

    return remember(context, openDocument, exportJson, exportCsv) {
        object : SettingsFiles {
            override fun pickImport() = openDocument.launch(arrayOf("application/json", "text/*"))

            override fun pickExport(name: String, mimeType: String) {
                val launcher = if (mimeType == "text/csv") exportCsv else exportJson
                launcher.launch(name)
            }

            override suspend fun read(location: String): String? = withContext(Dispatchers.IO) {
                resolver.openInputStream(Uri.parse(location))?.bufferedReader()?.use { it.readText() }
            }

            override fun share(location: String, mimeType: String) {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(Intent.EXTRA_STREAM, Uri.parse(location))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Share export"))
            }
        }
    }
}
