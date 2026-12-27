package com.example.mileagetracker.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.mileagetracker.backup.BackupArchiveTooLargeWithImagesError
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.MileageUnit
import com.example.mileagetracker.data.preferences.model.ThemeMode
import com.example.mileagetracker.ui.components.fields.FGSwitch
import com.example.mileagetracker.utils.UnitConverter
import com.example.mileagetracker.utils.formatDecimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class PendingMeasurementSelection(
    val distanceUnit: DistanceUnit,
    val fuelUnit: FuelUnit,
    val mileageUnit: MileageUnit
)

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBackClick: () -> Unit
) {

    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()

    val distanceUnit by viewModel.distanceUnit.collectAsStateWithLifecycle()

    val fuelUnit by viewModel.fuelUnit.collectAsStateWithLifecycle()

    val mileageUnit by viewModel.mileageUnit.collectAsStateWithLifecycle()

    val currency by viewModel.currency.collectAsStateWithLifecycle()

    val loadedCurrency by viewModel.loadedCurrency.collectAsStateWithLifecycle()

    val upiAppLaunchEnabled by viewModel.upiAppLaunchEnabled.collectAsStateWithLifecycle()

    val hasInrVehicle by viewModel.hasInrVehicle.collectAsStateWithLifecycle()

    val showUpiSetting = viewModel.supportsUpiAppLaunch &&
        (loadedCurrency == Currency.INR || hasInrVehicle)

    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val supportsArchive = viewModel.supportsBackupArchive

    var restorePreview by remember { mutableStateOf<RestorePreview?>(null) }
    DisposableEffect(viewModel) {
        onDispose { restorePreview?.let(viewModel::discardPreview) }
    }
    var confirmRestoreWithoutImages by remember { mutableStateOf(false) }
    var fileOperationInProgress by remember { mutableStateOf(false) }
    var exportedFile by remember { mutableStateOf<ExportedFile?>(null) }
    var exportError by remember { mutableStateOf<String?>(null) }
    var importResult by remember { mutableStateOf<ImportResult?>(null) }
    var showExportScreen by remember { mutableStateOf(false) }
    var exportFormat by remember { mutableStateOf<ExportFormat?>(null) }
    var includeImagesInExport by remember { mutableStateOf(true) }
    var showExcludeImagesDialog by remember { mutableStateOf(false) }
    var showOversizedImagesFallback by remember { mutableStateOf<String?>(null) }
    var showImportInfoDialog by remember { mutableStateOf(false) }

    fun showMessage(message: String) {
        scope.launch {
            snackbarHostState.showSnackbar(message)
        }
    }

    fun applyPreparedBackup(
        preview: RestorePreview,
        legacyDistance: DistanceUnit? = null,
        legacyFuel: FuelUnit? = null
    ) {
        if (fileOperationInProgress) return
        fileOperationInProgress = true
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

    var showMeasurementDialog by remember {
        mutableStateOf(false)
    }

    var showCurrencyDialog by remember {
        mutableStateOf(false)
    }
    var pendingCurrency by remember { mutableStateOf<Currency?>(null) }
    var showDefaultCurrencyConfirmation by remember { mutableStateOf(false) }
    var pendingMeasurement by remember { mutableStateOf<PendingMeasurementSelection?>(null) }
    var measurementConfirmationVisible by remember { mutableStateOf(false) }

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
                            title = "Measurement Units",
                            value = measurementUnitsSummary(distanceUnit, fuelUnit, mileageUnit),
                            onClick = {
                                showMeasurementDialog = true
                            }
                        )
                    }
                }

                item {

                    SettingsSection(
                        title = "Regional"
                    ) {

                        SettingsRow(
                            title = "Default Currency",
                            value =
                                "${currency.symbol} ${currency.name}",
                            subtitle = "Used when adding new vehicles. Existing vehicles are unaffected.",

                            onClick = {
                                showCurrencyDialog = true
                            }
                        )

                        if (showUpiSetting) {
                            HorizontalDivider()

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.setUpiAppLaunchEnabled(!upiAppLaunchEnabled)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Save and Open UPI App",
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "Show a shortcut on Add Fuel to open a UPI app after saving for INR vehicles.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                FGSwitch(
                                    checked = upiAppLaunchEnabled,
                                    onCheckedChange = viewModel::setUpiAppLaunchEnabled
                                )
                            }
                        }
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
        LaunchedEffect(format) {
            if (format == ExportFormat.ZIP) {
                includeImagesInExport = true
                showExcludeImagesDialog = false
            }
        }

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
                onDismissRequest = {
                    exportFormat = null
                    showExcludeImagesDialog = false
                    includeImagesInExport = true
                },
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
                                Switch(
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
                        onClick = {
                            val includeImages = includeImagesInExport
                            exportFormat = null
                            includeImagesInExport = true
                            showExcludeImagesDialog = false

                            fileOperationInProgress = true
                            scope.launch {
                                try {
                                    val document = when (format) {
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
                                    if (document != null) {
                                        exportedFile = ExportedFile(format, document)
                                    }
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (tooLarge: BackupArchiveTooLargeWithImagesError) {
                                    showOversizedImagesFallback = tooLarge.message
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
                            showExcludeImagesDialog = false
                            includeImagesInExport = true
                        }
                    ) {
                        Text("Cancel")
                    }
                }
            )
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
                        fileOperationInProgress = true
                        scope.launch {
                            try {
                                val archive = viewModel.exportBackupArchiveFile(includeImages = false)
                                val document = try {
                                    files.exportFile(
                                        archive.fileName,
                                        ExportFormat.ZIP.mimeType,
                                        archive.filePath
                                    )
                                } finally {
                                    archive.discard()
                                }
                                if (document != null) {
                                    exportedFile = ExportedFile(ExportFormat.ZIP, document)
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

    if (showMeasurementDialog) {
        MeasurementUnitsDialog(
            distanceUnit = distanceUnit,
            fuelUnit = fuelUnit,
            mileageUnit = mileageUnit,
            onDismiss = { showMeasurementDialog = false },
            onApply = { distance, fuel, mileage ->
                showMeasurementDialog = false
                if (distance != distanceUnit || fuel != fuelUnit || mileage != mileageUnit) {
                    scope.launch {
                        val hasHistory = viewModel.hasRecordedMeasurements()
                        if ((distance != distanceUnit || fuel != fuelUnit) && hasHistory) {
                            pendingMeasurement = PendingMeasurementSelection(distance, fuel, mileage)
                            measurementConfirmationVisible = true
                        } else {
                            viewModel.setMeasurementUnits(distance, fuel, mileage)
                        }
                    }
                }
            }
        )
    }

    if (measurementConfirmationVisible) {
        val pending = pendingMeasurement
        if (pending != null) {
            AlertDialog(
                onDismissRequest = {
                    pendingMeasurement = null
                    measurementConfirmationVisible = false
                },
                title = { Text("Change measurement units?") },
                text = {
                    Text(
                        measurementPreview(
                            distanceUnit,
                            fuelUnit,
                            mileageUnit,
                            pending.distanceUnit,
                            pending.fuelUnit,
                            pending.mileageUnit
                        ) + " Your saved readings and amounts paid will stay the same."
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.setMeasurementUnits(
                            pending.distanceUnit,
                            pending.fuelUnit,
                            pending.mileageUnit
                        )
                        pendingMeasurement = null
                        measurementConfirmationVisible = false
                    }) { Text("Change units") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        pendingMeasurement = null
                        measurementConfirmationVisible = false
                    }) { Text("Cancel") }
                }
            )
        }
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

                showCurrencyDialog = false
                if (selectedCurrency != currency) {
                    pendingCurrency = selectedCurrency
                    showDefaultCurrencyConfirmation = true
                }
            }
        )
    }

    if (showDefaultCurrencyConfirmation) {
        val proposed = pendingCurrency
        if (proposed != null) {
            AlertDialog(
                onDismissRequest = {
                    pendingCurrency = null
                    showDefaultCurrencyConfirmation = false
                },
                title = {
                    Text("Change default currency from ${currency.name} to ${proposed.name}?")
                },
                text = {
                    Text(
                        "${proposed.name} will be preselected only when you add a new vehicle. " +
                            "Existing vehicles will keep their currencies. No amounts will be converted."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.setCurrency(proposed)
                            pendingCurrency = null
                            showDefaultCurrencyConfirmation = false
                        }
                    ) { Text("Change default") }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            pendingCurrency = null
                            showDefaultCurrencyConfirmation = false
                        }
                    ) { Text("Cancel") }
                }
            )
        }
    }
}

private fun measurementPreview(
    oldDistance: DistanceUnit,
    oldFuel: FuelUnit,
    oldMileage: MileageUnit,
    newDistance: DistanceUnit,
    newFuel: FuelUnit,
    newMileage: MileageUnit
): String {
    val parts = buildList {
        if (oldDistance != newDistance) {
            val distance = UnitConverter.odometerToDisplay(
                UnitConverter.odometerToInternal(10000.0, oldDistance),
                newDistance
            )
            add("10,000 ${distanceLabel(oldDistance)} → ${formatDecimal(distance, 2)} ${distanceLabel(newDistance)}")
        }
        if (oldFuel != newFuel) {
            val fuel = UnitConverter.quantityToDisplay(
                UnitConverter.quantityToInternal(10.0, oldFuel),
                newFuel
            )
            add("10 ${fuelUnitLabelForPreview(oldFuel)} → ${formatDecimal(fuel, 2)} ${fuelUnitLabelForPreview(newFuel)}")
        }
        val oldMileageDisplay = UnitConverter.mileageToDisplay(40.0, oldDistance, oldFuel, oldMileage)
        val newMileageDisplay = UnitConverter.mileageToDisplay(40.0, newDistance, newFuel, newMileage)
        if (oldMileageDisplay != newMileageDisplay) {
            add(
                "${formatDecimal(oldMileageDisplay.value, 2)} ${oldMileageDisplay.label} → " +
                    "${formatDecimal(newMileageDisplay.value, 2)} ${newMileageDisplay.label}"
            )
        }
    }
    return if (parts.isEmpty()) "" else "Example: ${parts.joinToString("; ")}."
}

private fun distanceLabel(unit: DistanceUnit): String =
    if (unit == DistanceUnit.KM) "km" else "mi"

private fun fuelUnitLabelForPreview(unit: FuelUnit): String = when (unit) {
    FuelUnit.LITRES -> "L"
    FuelUnit.GALLONS, FuelUnit.US_GALLONS -> "gal"
    FuelUnit.IMPERIAL_GALLONS -> "Imp gal"
}

private fun measurementUnitsSummary(
    distanceUnit: DistanceUnit,
    fuelUnit: FuelUnit,
    mileageUnit: MileageUnit
): String {
    val distance = if (distanceUnit == DistanceUnit.KM) "Kilometres" else "Miles"
    val fuel = when (fuelUnit) {
        FuelUnit.LITRES -> "Litres"
        FuelUnit.GALLONS, FuelUnit.US_GALLONS, FuelUnit.IMPERIAL_GALLONS -> "Gallons"
    }
    val mileage = when (mileageUnit) {
        MileageUnit.AUTOMATIC -> "Automatic"
        MileageUnit.KM_PER_LITRE -> "km/L"
        MileageUnit.MPG_US, MileageUnit.MPG_UK -> "MPG"
        MileageUnit.LITRES_PER_100_KM -> "L/100 km"
    }
    return distance + " · " + fuel + " · " + mileage
}

@Composable
private fun MeasurementUnitsDialog(
    distanceUnit: DistanceUnit,
    fuelUnit: FuelUnit,
    mileageUnit: MileageUnit,
    onDismiss: () -> Unit,
    onApply: (DistanceUnit, FuelUnit, MileageUnit) -> Unit
) {
    var pendingDistance by remember { mutableStateOf(distanceUnit) }
    var pendingFuel by remember {
        mutableStateOf(
            if (fuelUnit == FuelUnit.LITRES) FuelUnit.LITRES else FuelUnit.US_GALLONS
        )
    }
    var pendingMileage by remember {
        mutableStateOf(
            if (mileageUnit == MileageUnit.MPG_UK) MileageUnit.MPG_US else mileageUnit
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Measurement Units") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("Distance", style = MaterialTheme.typography.labelLarge)
                UnitChoice("Kilometres", pendingDistance == DistanceUnit.KM) {
                    pendingDistance = DistanceUnit.KM
                }
                UnitChoice("Miles", pendingDistance == DistanceUnit.MILES) {
                    pendingDistance = DistanceUnit.MILES
                }
                Spacer(Modifier.height(8.dp))
                Text("Fuel", style = MaterialTheme.typography.labelLarge)
                UnitChoice("Litres", pendingFuel == FuelUnit.LITRES) {
                    pendingFuel = FuelUnit.LITRES
                }
                UnitChoice("Gallons", pendingFuel == FuelUnit.US_GALLONS) {
                    pendingFuel = FuelUnit.US_GALLONS
                }
                Spacer(Modifier.height(8.dp))
                Text("Mileage", style = MaterialTheme.typography.labelLarge)
                listOf(
                    MileageUnit.AUTOMATIC,
                    MileageUnit.KM_PER_LITRE,
                    MileageUnit.MPG_US,
                    MileageUnit.LITRES_PER_100_KM
                ).forEach { option ->
                    val label = when (option) {
                        MileageUnit.AUTOMATIC ->
                            "Automatic (${UnitConverter.automaticMileageLabel(pendingDistance, pendingFuel)})"
                        MileageUnit.KM_PER_LITRE -> "km/L"
                        MileageUnit.MPG_US -> "MPG"
                        MileageUnit.LITRES_PER_100_KM -> "L/100 km"
                        MileageUnit.MPG_UK -> "MPG"
                    }
                    UnitChoice(label, pendingMileage == option) {
                        pendingMileage = option
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onApply(pendingDistance, pendingFuel, pendingMileage)
            }) { Text("Apply") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun UnitChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label)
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
    subtitle: String? = null,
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

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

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
