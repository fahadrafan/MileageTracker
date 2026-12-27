package com.example.mileagetracker.ui.settings

import androidx.compose.runtime.Composable
import com.example.mileagetracker.backup.BackupArchiveInspection
import com.example.mileagetracker.backup.BackupArchiveService
import com.example.mileagetracker.backup.BackupArchiveUnavailableError

internal interface SettingsFiles {
    suspend fun pickImport(): ImportDocument?
    suspend fun export(name: String, mimeType: String, content: String): ExportDocument?
    suspend fun exportBytes(name: String, mimeType: String, content: ByteArray): ExportDocument? =
        throw BackupArchiveUnavailableError()
    suspend fun exportFile(name: String, mimeType: String, sourcePath: String): ExportDocument? =
        throw BackupArchiveUnavailableError()
}

internal sealed interface BackupInput {
    class Legacy(val json: String) : BackupInput
    class Archive(val inspection: BackupArchiveInspection) : BackupInput
}

internal class ImportDocument(val read: suspend (BackupArchiveService?) -> BackupInput?)

internal class ExportDocument(
    val share: () -> Unit,
    val discard: () -> Unit = {}
)

@Composable
internal expect fun rememberSettingsFiles(): SettingsFiles
