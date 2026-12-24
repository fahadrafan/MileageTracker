package com.example.mileagetracker.ui.settings

import androidx.compose.runtime.Composable
import com.example.mileagetracker.backup.BackupArchiveUnavailableError

internal interface SettingsFiles {
    suspend fun pickImport(): ImportDocument?
    suspend fun export(name: String, mimeType: String, content: String): ExportDocument?
    suspend fun exportBytes(name: String, mimeType: String, content: ByteArray): ExportDocument? =
        throw BackupArchiveUnavailableError()
}

internal class ImportDocument(
    val read: suspend () -> String?,
    val readBytes: (suspend () -> ByteArray?)? = null
) {
    suspend fun bytes(): ByteArray? = readBytes?.invoke() ?: read()?.encodeToByteArray()
}

internal class ExportDocument(
    val share: () -> Unit,
    val discard: () -> Unit = {}
)

@Composable
internal expect fun rememberSettingsFiles(): SettingsFiles
