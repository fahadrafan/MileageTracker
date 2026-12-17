package com.example.mileagetracker.ui.dashboard

import com.example.mileagetracker.utils.formatLocalDate
import com.example.mileagetracker.data.preferences.AppSettings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import com.example.mileagetracker.ui.theme.FGSuccess
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import kotlinx.coroutines.delay
import com.example.mileagetracker.ui.components.fields.FGOutlinedTextField
import com.example.mileagetracker.ui.components.tooltip.FGInfoTooltipAnchor
import com.example.mileagetracker.ui.components.tooltip.FGInfoTooltipContent
import com.example.mileagetracker.ui.vehicle.VehicleDialog
import com.example.mileagetracker.domain.model.FuelType
import com.example.mileagetracker.domain.model.VehicleType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.utils.formatCurrency
import com.example.mileagetracker.utils.formatDistance
import com.example.mileagetracker.utils.formatFuel
import com.example.mileagetracker.utils.formatMileage
import com.example.mileagetracker.ui.vehicle.VehicleValidationDialog
import com.example.mileagetracker.ui.vehicle.VehicleDeletionErrorDialog
import androidx.compose.runtime.LaunchedEffect

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    settings: AppSettings,
    onAddFuelClick: (initialOdometer: String?) -> Unit,
    onHistoryClick: () -> Unit,
    onBack: () -> Unit
) {
    val distanceUnit = settings.distanceUnit
    val fuelUnit = settings.fuelUnit
    val currency = settings.currency


    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val stats = uiState.statistics
    var showDialog by remember {
        mutableStateOf(false)
    }

    var editingVehicleId by remember {
        mutableStateOf<Long?>(null)
    }

    var vehicleName by remember {
        mutableStateOf("")
    }

    var selectedType by remember {
        mutableStateOf(VehicleType.CAR)
    }

    var registrationNumber by remember {
        mutableStateOf("")
    }

    var selectedFuelType by remember {
        mutableStateOf(FuelType.PETROL)
    }

    var fuelTypeExpanded by remember {
        mutableStateOf(false)
    }

    var vehicleTypeExpanded by remember {
        mutableStateOf(false)
    }

    var isEditVehicle by remember {
        mutableStateOf(true)
    }


    var showDeleteDialog by remember {
        mutableStateOf(false)
    }

    var showExtendedFab by remember {
        mutableStateOf(false)
    }

    var activeTooltipEntryId by remember {
        mutableStateOf<Long?>(null)
    }

    var activeStatTooltip by remember {
        mutableStateOf<DashboardTooltipKey?>(null)
    }

    var statTooltipNonce by remember {
        mutableStateOf(0)
    }

    LaunchedEffect(activeTooltipEntryId) {
        if (activeTooltipEntryId != null) {
            delay(5000)
            activeTooltipEntryId = null
        }
    }

    LaunchedEffect(
        uiState.selectedVehicle?.id,
        stats.mileageRecoveryState,
        stats.hasRefuellingGaps,
        stats.averageVerifiedMileage
    ) {
        activeStatTooltip = null
    }

    var showDriveCalculatorDialog by remember {
        mutableStateOf(false)
    }

    var driveCalcOdometer by remember {
        mutableStateOf("")
    }

    VehicleValidationDialog(
        error = uiState.vehicleValidationError,
        onDismiss = {
            viewModel.clearVehicleValidationError()
        }
    )

    VehicleDeletionErrorDialog(uiState.vehicleDeletionFailed, viewModel::clearVehicleDeletionError)

    if (showDialog) {

        VehicleDialog(
            title = "Edit Vehicle",

            vehicleName = vehicleName,
            registrationNumber = registrationNumber,
            selectedFuelType = selectedFuelType,
            selectedType = selectedType,

            fuelTypeExpanded = fuelTypeExpanded,
            vehicleTypeExpanded = vehicleTypeExpanded,

            onVehicleNameChange = {
                vehicleName = it
            },

            onRegistrationChange = {
                registrationNumber = it
            },

            onFuelTypeChange = {
                selectedFuelType = it
            },

            onVehicleTypeChange = {
                selectedType = it
            },

            onFuelExpandedChange = {
                fuelTypeExpanded = it
            },

            onVehicleExpandedChange = {
                vehicleTypeExpanded = it
            },

            onSave = {
                editingVehicleId?.let { id ->
                    viewModel.updateVehicle(
                        vehicleId = id,
                        name = vehicleName,
                        registrationNumber = registrationNumber,
                        fuelType = selectedFuelType,
                        type = selectedType
                    )
                }
            },

            onCancel = {
                showDialog = false
            }
        )
    }

    if (showDeleteDialog) {

        val vehicle = uiState.selectedVehicle

        AlertDialog(
            onDismissRequest = {
                showDeleteDialog = false
            },
            title = {
                Text("Delete Vehicle?")
            },
            text = {
                Column {
                    Text("Vehicle: ${vehicle?.name ?: ""}")
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("This will permanently delete:")
                    Text("• Vehicle")
                    Text("• Fuel history")
                    Text("• Mileage statistics")
                }
            },

            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        vehicle?.let { viewModel.deleteVehicle(it.id) }
                    }
                ) {
                    Text("Delete")
                }
            },

            dismissButton = {
                TextButton(
                    onClick = { showDeleteDialog = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDriveCalculatorDialog) {
        val lastOdo = stats.lastOdometerKm
        val lastLitres = stats.lastRefuelLitres
        val effectiveMileage = if (stats.averageVerifiedMileage > 0) {
            stats.averageVerifiedMileage
        } else if (stats.estimatedMileage > 0) {
            stats.estimatedMileage
        } else {
            0.0
        }

        val currentOdoInput = driveCalcOdometer.toDoubleOrNull()
        val distDriven = if (currentOdoInput != null && lastOdo > 0 && currentOdoInput >= lastOdo) {
            currentOdoInput - lastOdo
        } else {
            0.0
        }

        val estMaxDistOnLastRefuel = if (effectiveMileage > 0 && lastLitres > 0) {
            lastLitres * effectiveMileage
        } else {
            0.0
        }

        val estRangeRemaining = maxOf(0.0, estMaxDistOnLastRefuel - distDriven)
        val estFuelConsumed = if (effectiveMileage > 0) distDriven / effectiveMileage else 0.0
        val estFuelRemaining = maxOf(0.0, lastLitres - estFuelConsumed)
        val unitLabel = if (distanceUnit == DistanceUnit.MILES) "mi" else "km"

        AlertDialog(
            onDismissRequest = { showDriveCalculatorDialog = false },
            title = {
                Text("How Much Did I Drive?")
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (lastOdo > 0) {
                                Text(
                                    text = "Last Reading: ${lastOdo.toInt()} $unitLabel (${formatDate(stats.lastRefuelDate)})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (lastLitres > 0) {
                                Text(
                                    text = "Last Refill: ${formatFuel(lastLitres, fuelUnit)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (effectiveMileage > 0) {
                                val typeLabel = if (stats.averageVerifiedMileage > 0) "Avg Mileage" else "Current Mileage"
                                Text(
                                    text = "Est. Efficiency: ${formatMileage(effectiveMileage, distanceUnit)} ($typeLabel)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    FGOutlinedTextField(
                        value = driveCalcOdometer,
                        onValueChange = { input ->
                            if (input.matches(Regex("^\\d*$")) && input.length <= 6) {
                                driveCalcOdometer = input
                            }
                        },
                        label = { Text("Current Odometer Reading ($unitLabel)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (currentOdoInput != null && currentOdoInput >= lastOdo && lastOdo > 0) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Distance Driven: +${distDriven.toInt()} $unitLabel",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )

                                if (effectiveMileage > 0 && lastLitres > 0) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(vertical = 4.dp),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.2f)
                                    )

                                    Text(
                                        text = "Estimated Remaining Range: ~${estRangeRemaining.toInt()} $unitLabel",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )

                                    Text(
                                        text = "Estimated Fuel Left: ~${formatFuel(estFuelRemaining, fuelUnit)} of ${formatFuel(lastLitres, fuelUnit)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    )

                                    Spacer(modifier = Modifier.height(2.dp))

                                    if (estFuelRemaining <= (0.25 * lastLitres) || estRangeRemaining < 50) {
                                        Text(
                                            text = "⛽ Refuel recommended soon",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    } else {
                                        Text(
                                            text = "🟢 Adequate fuel remaining",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = FGSuccess
                                        )
                                    }
                                }
                            }
                        }
                    } else if (currentOdoInput != null && currentOdoInput < lastOdo) {
                        Text(
                            text = "Odometer reading must be at least ${lastOdo.toInt()} $unitLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showDriveCalculatorDialog = false }
                ) {
                    Text("Done")
                }
            },
            dismissButton = {
                if (currentOdoInput != null && currentOdoInput > lastOdo) {
                    TextButton(
                        onClick = {
                            val initialOdo = currentOdoInput.toInt().toString()
                            showDriveCalculatorDialog = false
                            onAddFuelClick(initialOdo)
                        }
                    ) {
                        Text("Log Fuel Fill")
                    }
                }
            }
        )
    }

    LaunchedEffect(uiState.recentEntries.isEmpty()) {

        if (uiState.recentEntries.isEmpty()) {

            // Start collapsed
            showExtendedFab = false

            // Wait 1 second
            delay(1000)

            // Expand
            showExtendedFab = true

            // Stay expanded
            delay(5000)

            // Collapse
            showExtendedFab = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        uiState.selectedVehicle?.name ?: "Dashboard"
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            uiState.selectedVehicle?.let { vehicle ->
                                editingVehicleId = vehicle.id
                                vehicleName = vehicle.name
                                registrationNumber = vehicle.registrationNumber
                                selectedFuelType = vehicle.fuelType
                                selectedType = vehicle.type
                                isEditVehicle = true
                                showDialog = true
                            }
                        }
                    ) {
                        Text("Edit")
                    }

                    TextButton(
                        onClick = {
                            showDeleteDialog = true
                        }
                    ) {
                        Text("Delete")
                    }
                }
            )
        },
        floatingActionButton = {

            ExtendedFloatingActionButton(
                onClick = { onAddFuelClick(null) },

                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,

                expanded = uiState.recentEntries.isEmpty() && showExtendedFab,

                icon = {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(28.dp)
                    )
                },

                text = {
                    Text("Tap here to log your first fill")
                }
            )
        }
    ) { padding ->

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {

            item {

                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {

                    Column(
                        modifier = Modifier.padding(24.dp)
                    ) {

                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {

                            Column {

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SuggestionChip(
                                        onClick = {},
                                        label = {
                                            uiState.selectedVehicle?.type?.name
                                                ?.lowercase()
                                                ?.replaceFirstChar { it.uppercase() }
                                                ?.let { Text(it) }
                                        },
                                        colors = SuggestionChipDefaults.suggestionChipColors(
                                            labelColor = MaterialTheme.colorScheme.primary
                                        ),
                                        border = SuggestionChipDefaults.suggestionChipBorder(
                                            enabled = true,
                                            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                                            borderWidth = 1.dp
                                        )
                                    )

                                    SuggestionChip(
                                        onClick = {},
                                        label = {
                                            uiState.selectedVehicle?.fuelType?.name
                                                ?.lowercase()
                                                ?.replaceFirstChar { it.uppercase() }
                                                ?.let { Text(it) }
                                        },
                                        colors = SuggestionChipDefaults.suggestionChipColors(
                                            labelColor = MaterialTheme.colorScheme.primary
                                        ),
                                        border = SuggestionChipDefaults.suggestionChipBorder(
                                            enabled = true,
                                            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                                            borderWidth = 1.dp
                                        )
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))

                                uiState.selectedVehicle?.registrationNumber?.takeIf { it.isNotBlank() }
                                    ?.let {
                                        Spacer(modifier = Modifier.height(4.dp))

                                        Text(
                                            text = it,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "Current Mileage",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Text(
                            text = formatMileage(
                                stats.estimatedMileage,
                                distanceUnit
                            ),
                            style = MaterialTheme.typography.displayMedium,
                            modifier = Modifier.clickable {
                                driveCalcOdometer = ""
                                showDriveCalculatorDialog = true
                            }
                        )

                        heroMileageHelperText(stats)?.let { helperText ->
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = helperText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        val unitStr = if (distanceUnit == DistanceUnit.MILES) "mi" else "km"
                        val odoSuffix = if (stats.lastOdometerKm > 0) " @ ${stats.lastOdometerKm.toInt()} $unitStr" else ""
                        Text(
                            text = "Last refuel • ${formatDate(stats.lastRefuelDate)}$odoSuffix",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable {
                                driveCalcOdometer = ""
                                showDriveCalculatorDialog = true
                            }
                        )
                    }
                }
            }

            item {
                val averageTooltip = averageMileageTooltipContent(stats)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatCard(
                        title = "Average Mileage",
                        value = formatMileage(
                            stats.averageVerifiedMileage,
                            distanceUnit
                        ),
                        tooltipContent = averageTooltip,
                        tooltipExpanded = activeStatTooltip == DashboardTooltipKey.AVERAGE_MILEAGE,
                        tooltipReopenNonce = statTooltipNonce,
                        onTooltipToggle = {
                            if (activeStatTooltip == DashboardTooltipKey.AVERAGE_MILEAGE) {
                                activeStatTooltip = null
                            } else {
                                activeStatTooltip = DashboardTooltipKey.AVERAGE_MILEAGE
                                statTooltipNonce += 1
                            }
                        },
                        onTooltipDismiss = {
                            if (activeStatTooltip == DashboardTooltipKey.AVERAGE_MILEAGE) {
                                activeStatTooltip = null
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    StatCard(
                        title = "Cost/km",
                        value = if (stats.costPerKm > 0.0) {
                            formatCurrency(
                                stats.costPerKm,
                                currency
                            )
                        } else {
                            "—"
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }

            item {
                val incompleteHistoryNote = if (stats.hasRefuellingGaps) "Incomplete history" else null
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatCard(
                        title = "Distance Covered",
                        value = formatDistance(
                            stats.totalDistance,
                            distanceUnit
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    StatCard(
                        title = "Total Fuel",
                        value = formatFuel(
                            stats.fuelConsumed,
                            fuelUnit
                        ),
                        subtitle = incompleteHistoryNote,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }

            item {
                val incompleteHistoryNote = if (stats.hasRefuellingGaps) "Incomplete history" else null
                val lastVerifiedTooltip = lastVerifiedTooltipContent(stats)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatCard(
                        title = "Total Spent",
                        value = formatCurrency(
                            stats.totalSpent,
                            currency
                        ),
                        subtitle = incompleteHistoryNote,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    StatCard(
                        title = "Last Verified",
                        value = formatMileage(
                            stats.lastVerifiedMileage,
                            distanceUnit
                        ),
                        subtitle = stats.lastVerifiedDateMillis?.let { formatLocalDate(it) },
                        tooltipContent = lastVerifiedTooltip,
                        tooltipExpanded = activeStatTooltip == DashboardTooltipKey.LAST_VERIFIED,
                        tooltipReopenNonce = statTooltipNonce,
                        onTooltipToggle = {
                            if (activeStatTooltip == DashboardTooltipKey.LAST_VERIFIED) {
                                activeStatTooltip = null
                            } else {
                                activeStatTooltip = DashboardTooltipKey.LAST_VERIFIED
                                statTooltipNonce += 1
                            }
                        },
                        onTooltipDismiss = {
                            if (activeStatTooltip == DashboardTooltipKey.LAST_VERIFIED) {
                                activeStatTooltip = null
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Recent Fills",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            TextButton(onClick = onHistoryClick) {
                                Text("View All")
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Spacer(modifier = Modifier.height(12.dp))
                        if (uiState.recentEntries.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LocalGasStation,
                                    contentDescription = null,
                                    modifier = Modifier.size(44.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                Text(
                                    text = "No fuel entries yet",
                                    style = MaterialTheme.typography.titleMedium
                                )

                                Spacer(modifier = Modifier.height(6.dp))

                                Text(
                                    text = "Tap + to log your first fill",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            uiState.recentEntries.forEach { entry ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = formatDate(entry.dateMillis),
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = formatCurrency(
                                            entry.amountPaid,
                                            currency
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Box(
                                        modifier = Modifier.width(32.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (entry.fullTank) {
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                contentColor = MaterialTheme.colorScheme.onSurface,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                                modifier = Modifier.clickable {
                                                    activeTooltipEntryId = if (activeTooltipEntryId == entry.id) null else entry.id
                                                }
                                            ) {
                                                Text(
                                                    text = "F",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }

                                            DropdownMenu(
                                                expanded = (activeTooltipEntryId == entry.id),
                                                onDismissRequest = { activeTooltipEntryId = null },
                                                shape = RoundedCornerShape(12.dp),
                                                containerColor = MaterialTheme.colorScheme.inverseSurface,
                                                shadowElevation = 6.dp
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    modifier = Modifier
                                                        .clickable { activeTooltipEntryId = null }
                                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.LocalGasStation,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp),
                                                        tint = MaterialTheme.colorScheme.inverseOnSurface
                                                    )
                                                    Text(
                                                        text = "Full Tank fill",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.Medium,
                                                        color = MaterialTheme.colorScheme.inverseOnSurface
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Text(
                                        text = formatFuel(
                                            entry.fuelQuantity,
                                            fuelUnit
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.width(72.dp)
                                    )
                                }
                                if (entry != uiState.recentEntries.last()) {
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                                }
                            }
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(80.dp))
            }
        }
    }
    LaunchedEffect(uiState.vehicleSaveSuccessful) {

        if (uiState.vehicleSaveSuccessful) {

            showDialog = false

            viewModel.clearVehicleSaveSuccessful()
        }
    }
}

@Composable
private fun StatCard(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    tooltipContent: FGInfoTooltipContent? = null,
    tooltipExpanded: Boolean = false,
    tooltipReopenNonce: Int = 0,
    onTooltipToggle: (() -> Unit)? = null,
    onTooltipDismiss: (() -> Unit)? = null
) {

    Card(modifier = modifier) {

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                if (tooltipContent != null && onTooltipToggle != null && onTooltipDismiss != null) {
                    FGInfoTooltipAnchor(
                        metricLabel = title,
                        content = tooltipContent,
                        expanded = tooltipExpanded,
                        reopenNonce = tooltipReopenNonce,
                        onToggle = onTooltipToggle,
                        onDismiss = onTooltipDismiss
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall
            )

            if (subtitle != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

private fun formatDate(dateMillis: Long): String =
    if (dateMillis == 0L) "-" else formatLocalDate(dateMillis)
