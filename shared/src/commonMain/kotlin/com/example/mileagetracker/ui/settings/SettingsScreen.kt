package com.example.mileagetracker.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.ThemeMode
import com.example.mileagetracker.ui.components.fields.FGSwitch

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

    val snackbarHostState = remember { SnackbarHostState() }

    val supportsArchive = viewModel.supportsBackupArchive
    val fileOperationInProgress = remember { mutableStateOf(false) }
    var showExportScreen by remember { mutableStateOf(false) }
    var exportFormat by remember { mutableStateOf<ExportFormat?>(null) }
    var showImportInfoDialog by remember { mutableStateOf(false) }

    val files = rememberSettingsFiles()

    var showThemeDialog by remember { mutableStateOf(false) }

    var showMeasurementDialog by remember { mutableStateOf(false) }

    var showCurrencyDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = showExportScreen) {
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
                        if (showExportScreen)
                            "Export Backup"
                        else
                            "Settings"
                    )
                },

                navigationIcon = {

                    IconButton(
                        onClick = {
                            if (showExportScreen)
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

            if (showExportScreen) {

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
                                    if (!fileOperationInProgress.value) exportFormat = ExportFormat.ZIP
                                }
                            )

                        } else {

                            SettingsRow(
                                title = "Export as Backup JSON",
                                value = "For restoring app data later",
                                showChevron = false,
                                onClick = {
                                    if (!fileOperationInProgress.value) exportFormat = ExportFormat.JSON
                                }
                            )

                        }

                        HorizontalDivider()

                        SettingsRow(
                            title = "Export as CSV File",
                            value = "For spreadsheets and analysis",
                            showChevron = false,
                            onClick = {
                                if (!fileOperationInProgress.value) exportFormat = ExportFormat.CSV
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
                                if (!fileOperationInProgress.value) showImportInfoDialog = true
                            }
                        )
                    }
                }
            }
        }
    }

    SettingsExportDialogs(
        viewModel = viewModel,
        files = files,
        format = exportFormat,
        dismiss = { exportFormat = null },
        snackbarHostState = snackbarHostState,
        fileOperationInProgress = fileOperationInProgress
    )
    SettingsRestoreDialogs(
        viewModel = viewModel,
        files = files,
        showImportInfoDialog = showImportInfoDialog,
        dismiss = { showImportInfoDialog = false },
        fileOperationInProgress = fileOperationInProgress
    )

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

    MeasurementSettingsDialogs(
        viewModel, distanceUnit, fuelUnit, mileageUnit,
        visible = showMeasurementDialog,
        dismiss = { showMeasurementDialog = false }
    )
    CurrencySettingsDialogs(viewModel, currency, showCurrencyDialog) { showCurrencyDialog = false }
}
