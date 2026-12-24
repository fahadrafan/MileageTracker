package com.example.mileagetracker.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBackClick: () -> Unit
) {

    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()

    val distanceUnit by viewModel.distanceUnit.collectAsStateWithLifecycle()

    val fuelUnit by viewModel.fuelUnit.collectAsStateWithLifecycle()

    val currency by viewModel.currency.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val supportsArchive = viewModel.supportsBackupArchive

    var restorePreview by remember { mutableStateOf<RestorePreview?>(null) }
    var confirmRestoreWithoutImages by remember { mutableStateOf(false) }
    var fileOperationInProgress by remember { mutableStateOf(false) }
    var exportedFile by remember { mutableStateOf<ExportedFile?>(null) }
    var exportError by remember { mutableStateOf<String?>(null) }
    var importResult by remember { mutableStateOf<ImportResult?>(null) }
    var showExportScreen by remember { mutableStateOf(false) }
    var exportFormat by remember { mutableStateOf<ExportFormat?>(null) }
    var showImportInfoDialog by remember { mutableStateOf(false) }

    fun showMessage(message: String) {
        scope.launch {
            snackbarHostState.showSnackbar(message)
        }
    }

    fun applyPreparedBackup() {
        if (fileOperationInProgress) return
        fileOperationInProgress = true
        scope.launch {
            try {
                viewModel.restorePreparedBackup()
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
                fileOperationInProgress = false
            }
        }
    }

    val files = rememberSettingsFiles()
    val exportDocument = exportedFile?.document
    DisposableEffect(exportDocument) {
        onDispose { exportDocument?.discard?.invoke() }
    }

    var showThemeDialog by remember {
        mutableStateOf(false)
    }

    var showDistanceDialog by remember {
        mutableStateOf(false)
    }

    var showFuelDialog by remember {
        mutableStateOf(false)
    }

    var showCurrencyDialog by remember {
        mutableStateOf(false)
    }

    val showingExportScreen = showExportScreen
    BackHandler(enabled = showingExportScreen) {
        showExportScreen = false
    }

    Scaffold(
        snackbarHost = {
            SnackbarHost(snackbarHostState)
        },

        topBar = {

            TopAppBar(

                title = {
                    Text(
                        if (showingExportScreen)
                            "Export Backup"
                        else
                            "Settings"
                    )
                },

                navigationIcon = {

                    IconButton(
                        onClick = {
                            if (showingExportScreen)
                                showExportScreen = false
                            else
                                onBackClick()
                        }
                    ) {

                        Icon(
                            Icons.Default.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }

    ) { paddingValues ->

        LazyColumn(

            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),

            contentPadding = PaddingValues(16.dp),

            verticalArrangement = Arrangement.spacedBy(24.dp)

        ) {

            if (showingExportScreen) {

                item {

                    SettingsSection(
                        title = "Choose Format"
                    ) {

                        if (supportsArchive) {

                            SettingsRow(
                                title = "Export Backup ZIP",
                                value = "Recommended. For restoring app data later",
                                showChevron = false,
                                onClick = {
                                    if (!fileOperationInProgress) exportFormat = ExportFormat.ZIP
                                }
                            )

                        } else {

                            SettingsRow(
                                title = "Export as Backup JSON",
                                value = "For restoring app data later",
                                showChevron = false,
                                onClick = {
                                    if (!fileOperationInProgress) exportFormat = ExportFormat.JSON
                                }
                            )

                        }

                        HorizontalDivider()

                        SettingsRow(
                            title = "Export as CSV File",
                            value = "For spreadsheets and analysis",
                            showChevron = false,
                            onClick = {
                                if (!fileOperationInProgress) exportFormat = ExportFormat.CSV
                            }
                        )
                    }
                }
            } else {

                item {

                    SettingsSection(
                        title = "Appearance"
                    ) {

                        SettingsRow(
                            title = "Theme",
                            value = themeMode.name.lowercase()
                                .replaceFirstChar { it.uppercase() },
                            onClick = {
                                showThemeDialog = true
                            }
                        )
                    }
                }

                item {

                    SettingsSection(
                        title = "Units"
                    ) {

                        SettingsRow(
                            title = "Distance Unit",
                            value =
                                if (distanceUnit == DistanceUnit.KM)
                                    "Kilometers"
                                else
                                    "Miles",

                            onClick = {
                                showDistanceDialog = true
                            }
                        )

                        HorizontalDivider()

                        SettingsRow(
                            title = "Fuel Unit",
                            value =
                                if (fuelUnit == FuelUnit.LITRES)
                                    "Litres"
                                else
                                    "Gallons",

                            onClick = {
                                showFuelDialog = true
                            }
                        )
                    }
                }

                item {

                    SettingsSection(
                        title = "Regional"
                    ) {

                        SettingsRow(
                            title = "Currency",
                            value =
                                "${currency.symbol} ${currency.name}",

                            onClick = {
                                showCurrencyDialog = true
                            }
                        )
                    }
                }

                item {

                    SettingsSection(
                        title = "Backup"
                    ) {

                        SettingsRow(
                            title = "Export Backup",
                            value = if (supportsArchive) "Choose ZIP or CSV" else "Choose JSON or CSV",
                            onClick = {
                                showExportScreen = true
                            }
                        )

                        HorizontalDivider()

                        SettingsRow(
                            title = "Import Backup",
                            value = if (supportsArchive) {
                                "Choose backup ZIP or JSON file"
                            } else {
                                "Choose backup JSON file"
                            },
                            onClick = {
                                if (!fileOperationInProgress) showImportInfoDialog = true
                            }
                        )
                    }
                }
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

    exportFormat?.let { format ->

        AlertDialog(
            onDismissRequest = {
                exportFormat = null
            },
            title = {
                Text(format.title)
            },
            text = {
                Text(format.message)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        exportFormat = null

                        fileOperationInProgress = true
                        scope.launch {
                            try {
                                val document = when (format) {
                                    ExportFormat.ZIP -> {
                                        val archive = viewModel.exportBackupArchive()
                                        files.exportBytes(
                                            archive.fileName,
                                            format.mimeType,
                                            archive.bytes
                                        )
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
                                if (document != null) {
                                    exportedFile = ExportedFile(format, document)
                                }
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                exportError = error.message ?: "Export failed. Please try again."
                            } finally {
                                fileOperationInProgress = false
                            }
                        }
                    }
                ) {
                    Text("Export")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        exportFormat = null
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showImportInfoDialog) {

        AlertDialog(
            onDismissRequest = {
                showImportInfoDialog = false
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
                        showImportInfoDialog = false
                        fileOperationInProgress = true
                        scope.launch {
                            try {
                                val document = files.pickImport() ?: return@launch
                                val bytes = document.bytes()
                                    ?: error(
                                        "The selected file could not be opened. Please choose another backup file."
                                    )
                                confirmRestoreWithoutImages = false
                                restorePreview = viewModel.prepareRestore(bytes)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                viewModel.discardPreparedBackup()
                                importResult = ImportResult(
                                    "Import Failed ❌",
                                    error.message
                                        ?: "Restore failed. Your existing data was not changed."
                                )
                            } finally {
                                fileOperationInProgress = false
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
                        showImportInfoDialog = false
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    restorePreview?.let { preview ->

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
                        "Images were excluded from this backup, so no images will be restored and they cannot be recovered from this backup.\n\nAre you sure you want to continue?"
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmRestoreWithoutImages = false
                            restorePreview = null
                            applyPreparedBackup()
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
                    restorePreview = null
                    confirmRestoreWithoutImages = false
                    viewModel.discardPreparedBackup()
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
                                append("Refuelling gaps: ${preview.gapCount}")
                            }
                        )
                        Text("This will replace your current vehicles, fuel entries, refuelling gaps, and settings.")
                        if (preview.imagesExcluded) {
                            Text(
                                text = "Images were excluded from this backup, so they cannot be recovered.",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (preview.imagesExcluded) {
                                confirmRestoreWithoutImages = true
                            } else {
                                restorePreview = null
                                confirmRestoreWithoutImages = false
                                applyPreparedBackup()
                            }
                        }
                    ) {
                        Text("Restore")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            restorePreview = null
                            confirmRestoreWithoutImages = false
                            viewModel.discardPreparedBackup()
                        }
                    ) {
                        Text("Cancel")
                    }
                }
            )

        }
    }

    if (showThemeDialog) {

        SelectionDialog(

            title = "Choose Theme",

            options = ThemeMode.entries.map {
                it.name.lowercase()
                    .replaceFirstChar { c -> c.uppercase() }
            },

            selectedOption =
                themeMode.name.lowercase()
                    .replaceFirstChar { it.uppercase() },

            onDismiss = {
                showThemeDialog = false
            },

            onOptionSelected = {

                viewModel.setThemeMode(
                    ThemeMode.valueOf(
                        it.uppercase()
                    )
                )

                showThemeDialog = false
            }
        )
    }

    if (showDistanceDialog) {

        SelectionDialog(

            title = "Distance Unit",

            options = listOf(
                "Kilometers",
                "Miles"
            ),

            selectedOption =
                if (distanceUnit == DistanceUnit.KM)
                    "Kilometers"
                else
                    "Miles",

            onDismiss = {
                showDistanceDialog = false
            },

            onOptionSelected = {

                viewModel.setDistanceUnit(

                    if (it == "Miles")
                        DistanceUnit.MILES
                    else
                        DistanceUnit.KM
                )

                showDistanceDialog = false
            }
        )
    }

    if (showFuelDialog) {

        SelectionDialog(

            title = "Fuel Unit",

            options = listOf(
                "Litres",
                "Gallons"
            ),

            selectedOption =
                if (fuelUnit == FuelUnit.LITRES)
                    "Litres"
                else
                    "Gallons",

            onDismiss = {
                showFuelDialog = false
            },

            onOptionSelected = {

                viewModel.setFuelUnit(

                    if (it == "Gallons")
                        FuelUnit.GALLONS
                    else
                        FuelUnit.LITRES
                )

                showFuelDialog = false
            }
        )
    }

    if (showCurrencyDialog) {

        SelectionDialog(

            title = "Currency",

            options = Currency.entries.map {
                "${it.symbol} ${it.name}"
            },

            selectedOption =
                "${currency.symbol} ${currency.name}",

            onDismiss = {
                showCurrencyDialog = false
            },

            onOptionSelected = { selected ->

                val selectedCurrency =
                    Currency.entries.first {

                        "${it.symbol} ${it.name}" == selected
                    }

                viewModel.setCurrency(
                    selectedCurrency
                )

                showCurrencyDialog = false
            }
        )
    }
}

@Composable
fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {

    Column {

        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium
        )

        Spacer(
            modifier = Modifier.height(12.dp)
        )

        Card {

            Column(
                modifier = Modifier.fillMaxWidth()
            ) {

                content()
            }
        }
    }
}

@Composable
fun SettingsRow(
    title: String,
    value: String,
    showChevron: Boolean = true,
    onClick: () -> Unit
) {

    Row(

        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClick = onClick
            )
            .padding(16.dp),

        horizontalArrangement =
            Arrangement.SpaceBetween,

        verticalAlignment =
            Alignment.CenterVertically

    ) {

        Column {

            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge
            )

            Spacer(
                modifier = Modifier.height(4.dp)
            )

            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (showChevron) {
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null
            )
        }
    }
}

private enum class ExportFormat(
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

private data class ImportResult(
    val title: String,
    val message: String
)

@Composable
fun SelectionDialog(
    title: String,
    options: List<String>,
    selectedOption: String,
    onDismiss: () -> Unit,
    onOptionSelected: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var visibleSelection by remember(selectedOption) {
        mutableStateOf(selectedOption)
    }

    fun selectOption(option: String) {
        visibleSelection = option

        scope.launch {
            delay(250)
            onOptionSelected(option)
        }
    }

    AlertDialog(

        onDismissRequest = onDismiss,

        title = {
            Text(title)
        },

        text = {

            Column {

                options.forEachIndexed { index, option ->

                    Row(

                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {

                                selectOption(option)
                            }
                            .padding(vertical = 12.dp),

                        verticalAlignment =
                            Alignment.CenterVertically

                    ) {

                        Text(
                            text = option,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge
                        )

                        if (option == visibleSelection) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (index < options.lastIndex) {
                        HorizontalDivider()
                    }
                }
            }
        },

        confirmButton = {}
    )
}
