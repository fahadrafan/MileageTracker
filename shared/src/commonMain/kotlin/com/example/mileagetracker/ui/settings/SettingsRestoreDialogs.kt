package com.example.mileagetracker.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

private data class ImportResult(
    val title: String,
    val message: String
)

@Composable
internal fun SettingsRestoreDialogs(
    viewModel: SettingsViewModel,
    files: SettingsFiles,
    showImportInfoDialog: Boolean,
    dismiss: () -> Unit,
    fileOperationInProgress: MutableState<Boolean>
) {
    val scope = rememberCoroutineScope()
    val supportsArchive = viewModel.supportsBackupArchive

    var restorePreview by remember { mutableStateOf<RestorePreview?>(null) }
    DisposableEffect(viewModel) {
        onDispose { restorePreview?.let(viewModel::discardPreview) }
    }
    var confirmRestoreWithoutImages by remember { mutableStateOf(false) }
    var importResult by remember { mutableStateOf<ImportResult?>(null) }

    fun applyPreparedBackup(
        preview: RestorePreview,
        legacyDistance: DistanceUnit? = null,
        legacyFuel: FuelUnit? = null
    ) {
        if (fileOperationInProgress.value) return
        fileOperationInProgress.value = true
        // Claim before leaving the dialog, even when the Activity is about to stop.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            restorePreview = null
            try {
                viewModel.restorePreparedBackup(preview, legacyDistance, legacyFuel)
                importResult = ImportResult(
                    title = "Success ✅",
                    message = "Your vehicles, fuel entries, refuelling gaps, and settings were restored successfully."
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                importResult = ImportResult(
                    title = "Import Failed ❌",
                    message = error.message
                        ?: "Restore failed. Your existing data was not changed."
                )
            } finally {
                // Only a failure before claim can still own a pending preview here.
                viewModel.discardPreview(preview)
                fileOperationInProgress.value = false
            }
        }
    }

    importResult?.let { result ->

        AlertDialog(
            onDismissRequest = {
                importResult = null
            },
            title = {
                Text(result.title)
            },
            text = {
                Text(result.message)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        importResult = null
                    }
                ) {
                    Text("OK")
                }
            }
        )
    }

    if (showImportInfoDialog) {

        AlertDialog(
            onDismissRequest = {
                dismiss()
            },
            title = {
                Text("Import Backup")
            },
            text = {
                Text(
                    if (supportsArchive) {
                        "Choose a Fuel Garage backup ZIP or a legacy backup JSON file. CSV files are for viewing only and cannot restore app data.\n\nNote: Any existing vehicle data will be erased before importing.\n\nDo you want to continue?"
                    } else {
                        "Only backup JSON files exported from Fuel Garage can be imported. CSV files are for viewing only and cannot restore app data.\n\nNote: Any existing vehicle data will be erased before importing.\n\nDo you want to continue?"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        dismiss()
                        if (fileOperationInProgress.value) return@TextButton
                        fileOperationInProgress.value = true
                        scope.launch {
                            try {
                                val document = files.pickImport() ?: return@launch
                                confirmRestoreWithoutImages = false
                                restorePreview = viewModel.prepareRestore(document)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                importResult = ImportResult(
                                    "Import Failed ❌",
                                    error.message
                                        ?: "Restore failed. Your existing data was not changed."
                                )
                            } finally {
                                fileOperationInProgress.value = false
                            }
                        }
                    }
                ) {
                    Text("Yes, Choose File")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        dismiss()
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    restorePreview?.let { preview ->
        var legacyDistance by remember(preview) { mutableStateOf(preview.defaultLegacyDistanceUnit) }
        var legacyFuel by remember(preview) { mutableStateOf(preview.defaultLegacyFuelUnit) }

        if (confirmRestoreWithoutImages) {

            AlertDialog(
                onDismissRequest = {
                    confirmRestoreWithoutImages = false
                },
                title = {
                    Text("Restore Without Images?")
                },
                text = {
                    Text(
                        when {
                            preview.imagesExcluded && preview.existingLocalImageCount > 0 ->
                                "Images were excluded from this backup, so they cannot be recovered. " +
                                    "Continuing will remove the ${preview.existingLocalImageCount} receipt image(s) currently saved on this device.\n\nAre you sure you want to continue?"
                            preview.imagesExcluded ->
                                "Images were excluded from this backup, so no images will be restored and they cannot be recovered from this backup.\n\nAre you sure you want to continue?"
                            else ->
                                "This backup has no images. Continuing will remove the ${preview.existingLocalImageCount} receipt image(s) currently saved on this device.\n\nAre you sure you want to continue?"
                        }
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmRestoreWithoutImages = false
                            applyPreparedBackup(
                                preview,
                                legacyDistance = legacyDistance.takeIf { preview.requiresLegacyUnitConfirmation },
                                legacyFuel = legacyFuel.takeIf { preview.requiresLegacyUnitConfirmation }
                            )
                        }
                    ) {
                        Text("Restore Anyway")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            confirmRestoreWithoutImages = false
                        }
                    ) {
                        Text("Cancel")
                    }
                }
            )

        } else {

            AlertDialog(
                onDismissRequest = {
                    viewModel.discardPreview(preview)
                    restorePreview = null
                    confirmRestoreWithoutImages = false
                },
                title = {
                    Text("Restore Backup?")
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            buildString {
                                appendLine("Vehicles: ${preview.vehicleCount}")
                                appendLine("Fuel entries: ${preview.entryCount}")
                                appendLine("Refuelling gaps: ${preview.gapCount}")
                                append("Receipt images: ${preview.incomingImageCount}")
                            }
                        )
                        Text("This will replace your current vehicles, fuel entries, refuelling gaps, receipt images, and settings.")
                        if (preview.imagesExcluded) {
                            Text(
                                text = "Images were excluded from this backup, so they cannot be recovered.",
                                color = MaterialTheme.colorScheme.error
                            )
                        } else if (preview.willLoseExistingImages) {
                            Text(
                                text = "This backup has no images. Restoring it will remove the ${preview.existingLocalImageCount} receipt image(s) on this device.",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        if (preview.requiresLegacyUnitConfirmation) {
                            HorizontalDivider()
                            Text(
                                text = if (preview.hasAmbiguousGallons) {
                                    "This legacy backup uses 'Gallons'. Confirm the original units used when recording these entries:"
                                } else {
                                    "Confirm the original units used in this legacy backup:"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DistanceUnit.entries.forEach { unit ->
                                    FilterChip(
                                        selected = legacyDistance == unit,
                                        onClick = { legacyDistance = unit },
                                        label = { Text(if (unit == DistanceUnit.KM) "km" else "mi") }
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(FuelUnit.LITRES, FuelUnit.US_GALLONS).forEach { unit ->
                                    FilterChip(
                                        selected = legacyFuel == unit,
                                        onClick = { legacyFuel = unit },
                                        label = { Text(fuelUnitLabelForPreview(unit)) }
                                    )
                                }
                            }
                            Text(
                                text = "If this backup mixes units in its history, cancel and import a corrected copy instead.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (preview.requiresImageLossWarning) {
                                confirmRestoreWithoutImages = true
                            } else {
                                confirmRestoreWithoutImages = false
                                applyPreparedBackup(
                                    preview,
                                    legacyDistance = legacyDistance.takeIf { preview.requiresLegacyUnitConfirmation },
                                    legacyFuel = legacyFuel.takeIf { preview.requiresLegacyUnitConfirmation }
                                )
                            }
                        }
                    ) {
                        Text("Restore")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            viewModel.discardPreview(preview)
                            restorePreview = null
                            confirmRestoreWithoutImages = false
                        }
                    ) {
                        Text("Cancel")
                    }
                }
            )

        }
    }
}
