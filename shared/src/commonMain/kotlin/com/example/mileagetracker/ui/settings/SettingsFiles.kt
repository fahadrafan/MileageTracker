package com.example.mileagetracker.ui.settings

import androidx.compose.runtime.Composable

internal interface SettingsFiles {
    suspend fun pickImport(): ImportDocument?
    suspend fun export(name: String, mimeType: String, content: String): ExportDocument?
}

internal class ImportDocument(val read: suspend () -> String?)

internal class ExportDocument(
    val share: () -> Unit,
    val discard: () -> Unit = {}
)

@Composable
internal expect fun rememberSettingsFiles(): SettingsFiles
