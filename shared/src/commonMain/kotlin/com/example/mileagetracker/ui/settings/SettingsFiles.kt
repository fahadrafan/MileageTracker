package com.example.mileagetracker.ui.settings

import androidx.compose.runtime.Composable

internal interface SettingsFiles {
    fun pickImport()
    fun pickExport(name: String, mimeType: String)
    suspend fun read(location: String): String?
    fun share(location: String, mimeType: String)
}

internal class ExportDestination(val id: String, val write: suspend (String) -> Unit)

@Composable
internal expect fun rememberSettingsFiles(
    onImportSelected: (String?) -> Unit,
    onExportSelected: (ExportDestination?) -> Unit
): SettingsFiles?
