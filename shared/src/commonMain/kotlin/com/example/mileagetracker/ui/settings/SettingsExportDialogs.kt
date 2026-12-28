package com.example.mileagetracker.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.mileagetracker.backup.BackupArchiveTooLargeWithImagesError
import com.example.mileagetracker.ui.components.fields.FGSwitch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal enum class ExportFormat(
    val title: String,
    val message: String,
    val mimeType: String,
    val successTitle: String,
    val successMessage: String,
    val fileName: String? = null
) {
    ZIP(
        title = "Export Backup ZIP?",
        message = "This will create a backup ZIP containing all vehicles, fuel entries, refuelling gaps, and settings, with integrity checks. You can use it later to restore your app data.",
        mimeType = "application/zip",
        successTitle = "Backup ZIP Exported",
        successMessage = "Your backup ZIP file has been saved. Do you want to share it now?"
    ),
    JSON(
        title = "Export Backup JSON?",
        message = "This will export all vehicles, fuel entries, and settings into a legacy backup JSON file. You can use this file later to restore your app data.",
        mimeType = "application/json",
        successTitle = "Backup Exported",
        successMessage = "Your backup JSON file has been saved. Do you want to share it now?",
        fileName = "fuel_garage_backup.json"
    ),
    CSV(
        title = "Export CSV File?",
        message = "This will export your vehicle and fuel entry data as a spreadsheet-friendly CSV file. CSV exports are for viewing or analysis only and cannot restore app data.",
        mimeType = "text/csv",
        successTitle = "CSV Exported",
        successMessage = "Your CSV file has been saved. Do you want to share it now?",
        fileName = "fuel_garage_data.csv"
    )
}

private data class ExportedFile(val format: ExportFormat, val document: ExportDocument)

@Composable
internal fun SettingsExportDialogs(
    viewModel: SettingsViewModel,
    files: SettingsFiles,
    format: ExportFormat?,
    dismiss: () -> Unit,
    snackbarHostState: SnackbarHostState,
    fileOperationInProgress: MutableState<Boolean>
) {
    val scope = rememberCoroutineScope()
    var exportedFile by remember { mutableStateOf<ExportedFile?>(null) }
    var exportError by remember { mutableStateOf<String?>(null) }
    var showOversizedImagesFallback by remember { mutableStateOf<String?>(null) }

    val exportDocument = exportedFile?.document
    DisposableEffect(exportDocument) {
        onDispose { exportDocument?.discard?.invoke() }
    }

    fun showMessage(message: String) {
        scope.launch {
            snackbarHostState.showSnackbar(message)
        }
    }

    fun export(format: ExportFormat, includeImages: Boolean, fallback: Boolean = false) {
        if (fileOperationInProgress.value) return
        fileOperationInProgress.value = true
        scope.launch {
            try {
                val document = writeExport(viewModel, files, format, includeImages)
                if (document != null) exportedFile = ExportedFile(format, document)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (!fallback && error is BackupArchiveTooLargeWithImagesError) {
                    showOversizedImagesFallback = error.message
                } else {
                    exportError = error.message ?: "Export failed. Please try again."
                }
            } finally {
                fileOperationInProgress.value = false
            }
        }
    }

    exportedFile?.let { file ->

        AlertDialog(
            onDismissRequest = {
                exportedFile = null
            },
            title = {
                Text(file.format.successTitle)
            },
            text = {
                Text(file.format.successMessage)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        exportedFile = null
                        try {
                            file.document.share()
                        } catch (error: Exception) {
                            showMessage(error.message ?: "The file could not be shared.")
                        }
                    }
                ) {
                    Text("Share")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        exportedFile = null
                    }
                ) {
                    Text("Not Now")
                }
            }
        )
    }

    exportError?.let { message ->

        AlertDialog(
            onDismissRequest = {
                exportError = null
            },
            title = {
                Text("Export Failed")
            },
            text = {
                Text(message)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        exportError = null
                    }
                ) {
                    Text("OK")
                }
            }
        )
    }

    if (format != null) {
        ConfirmExportDialog(format, dismiss) { includeImages ->
            dismiss()
            export(format, includeImages)
        }
    }

    showOversizedImagesFallback?.let { message ->
        AlertDialog(
            onDismissRequest = {
                showOversizedImagesFallback = null
            },
            title = {
                Text("Backup Exceeds Size Limit")
            },
            text = {
                Text(
                    "$message\n\nYou can cancel, or export a data-only backup without images. " +
                        "Images on this device will stay untouched, but this backup will not be able to recover them."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showOversizedImagesFallback = null
                        export(ExportFormat.ZIP, includeImages = false, fallback = true)
                    }
                ) {
                    Text("Export Without Images")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showOversizedImagesFallback = null
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

private suspend fun writeExport(
    viewModel: SettingsViewModel,
    files: SettingsFiles,
    format: ExportFormat,
    includeImages: Boolean
): ExportDocument? = when (format) {
    ExportFormat.ZIP -> {
        val archive = viewModel.exportBackupArchiveFile(
            includeImages = includeImages
        )
        try {
            files.exportFile(
                archive.fileName,
                format.mimeType,
                archive.filePath
            )
        } finally {
            archive.discard()
        }
    }
    ExportFormat.JSON -> files.export(
        checkNotNull(format.fileName),
        format.mimeType,
        viewModel.exportBackupJson()
    )
    ExportFormat.CSV -> files.export(
        checkNotNull(format.fileName),
        format.mimeType,
        viewModel.exportBackupCsv()
    )
}

@Composable
private fun ConfirmExportDialog(
    format: ExportFormat,
    dismiss: () -> Unit,
    onExport: (Boolean) -> Unit
) {
    var includeImagesInExport by remember(format) { mutableStateOf(true) }
    var showExcludeImagesDialog by remember(format) { mutableStateOf(false) }

    if (showExcludeImagesDialog && format == ExportFormat.ZIP) {
        AlertDialog(
            onDismissRequest = {
                showExcludeImagesDialog = false
            },
            title = {
                Text("Exclude images from this backup?")
            },
            text = {
                Text(
                    "Vehicles, fuel entries, refuelling gaps, and settings will still be included. " +
                        "Images on this device stay untouched, but this backup will not be able to recover them."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        includeImagesInExport = false
                        showExcludeImagesDialog = false
                    }
                ) {
                    Text("Exclude images")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        includeImagesInExport = true
                        showExcludeImagesDialog = false
                    }
                ) {
                    Text("Keep images")
                }
            }
        )
    } else {
        AlertDialog(
            onDismissRequest = dismiss,
            title = {
                Text(format.title)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(format.message)
                    if (format == ExportFormat.ZIP) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (includeImagesInExport) {
                                        showExcludeImagesDialog = true
                                    } else {
                                        includeImagesInExport = true
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Include images",
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Text(
                                    text = "Applies only to this backup.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FGSwitch(
                                checked = includeImagesInExport,
                                onCheckedChange = { checked ->
                                    if (checked) {
                                        includeImagesInExport = true
                                    } else {
                                        showExcludeImagesDialog = true
                                    }
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onExport(includeImagesInExport) }
                ) {
                    Text("Export")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = dismiss
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
