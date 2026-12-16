package com.example.mileagetracker.ui.history

import com.example.mileagetracker.utils.formatLocalDate
import com.example.mileagetracker.data.preferences.AppSettings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.data.repository.FuelEntryGapDeletionChoice
import com.example.mileagetracker.ui.components.dialogs.GapPlacementDialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.utils.formatCurrency
import com.example.mileagetracker.utils.formatDistance
import com.example.mileagetracker.utils.formatFuel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel,
    settings: AppSettings,
    onBack: () -> Unit,
    onEditEntry: (FuelEntry) -> Unit,
    onAddFuel: () -> Unit
) {
    val distanceUnit = settings.distanceUnit
    val fuelUnit = settings.fuelUnit
    val currency = settings.currency

    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val pendingGapDeletion by viewModel.pendingGapDeletion.collectAsStateWithLifecycle()

    val entryNumbers = remember(entries) {
        historyEntryNumbers(entries)
    }

    val groupedEntries = remember(entries) {
        entries.groupBy {
            formatLocalDate(it.dateMillis, "MMMM yyyy")
        }
    }

    var entryToDelete by remember { mutableStateOf<FuelEntry?>(null) }

    var showExtendedFab by remember {
        mutableStateOf(false)
    }

    LaunchedEffect(entries.isEmpty()) {
        if (entries.isEmpty()) {
            // Start as normal FAB
            showExtendedFab = false
            // Wait 1 second
            delay(1000)
            // Expand
            showExtendedFab = true
            // Keep expanded for 5 seconds
            delay(5000)
            // Shrink back
            showExtendedFab = false
        }
    }

    if (entryToDelete != null) {
        AlertDialog(
            onDismissRequest = { entryToDelete = null },
            title = { Text("Delete Fuel Entry?") },
            text = {
                Column {
                    Text(formatLocalDate(entryToDelete!!.dateMillis))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Odometer: ${entryToDelete!!.odometerKm} km")
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("This action cannot be undone.")
                }
            },

            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteEntry(entryToDelete!!.id)
                        entryToDelete = null
                    }
                ) {
                    Text("Delete")
                }
            },

            dismissButton = {
                TextButton(
                    onClick = { entryToDelete = null }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    val prompt = pendingGapDeletion
    val placementReview = prompt?.placementReview
    if (placementReview != null) {
        GapPlacementDialog(
            review = placementReview,
            distanceUnit = distanceUnit,
            onCancel = { viewModel.resolveGapDeletion(FuelEntryGapDeletionChoice.CANCEL) },
            onConfirm = { viewModel.resolveGapDeletion(FuelEntryGapDeletionChoice.KEEP_GAPS, it) }
        )
    } else if (prompt != null) {
        AlertDialog(
            onDismissRequest = {
                viewModel.resolveGapDeletion(FuelEntryGapDeletionChoice.CANCEL)
            },
            title = { Text("Refuelling gaps use this entry") },
            text = {
                Column {
                    Text("Choose what to do with the affected missing-history markers:")
                    Spacer(modifier = Modifier.height(8.dp))
                    prompt.affectedGaps.forEachIndexed { index, gap ->
                        val reason = gap.reason?.name?.lowercase()?.replace('_', ' ')
                            ?.replaceFirstChar { it.uppercase() } ?: "No reason selected"
                        Text("${index + 1}. $reason${gap.notes?.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()}")
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Removing a gap can change verified mileage by including intervals with incomplete history.")
                }
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(
                        onClick = {
                            viewModel.resolveGapDeletion(FuelEntryGapDeletionChoice.KEEP_GAPS)
                        }
                    ) { Text("Delete entry, keep gaps") }
                    TextButton(
                        onClick = {
                            viewModel.resolveGapDeletion(FuelEntryGapDeletionChoice.DELETE_GAPS)
                        }
                    ) { Text("Delete entry and gaps") }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        viewModel.resolveGapDeletion(FuelEntryGapDeletionChoice.CANCEL)
                    }
                ) { Text("Cancel") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text("Fuel History")
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddFuel,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                expanded = entries.isEmpty() && showExtendedFab,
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
        if (entries.isEmpty()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Spacer(
                        modifier = Modifier.height(4.dp)
                    )
                }

                item {
                    Card(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocalGasStation,
                                contentDescription = null,
                                modifier = Modifier.size(56.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )

                            Spacer(
                                modifier = Modifier.height(16.dp)
                            )

                            Text(
                                text = "No fuel entries yet",
                                style = MaterialTheme.typography.titleLarge
                            )

                            Spacer(
                                modifier = Modifier.height(8.dp)
                            )

                            Text(
                                text = "Tap + to log your first fuel fill",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                groupedEntries.forEach { (month, monthEntries) ->

                    stickyHeader {
                        Surface(
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Text(
                                text = month,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = 16.dp,
                                        vertical = 8.dp
                                    )
                            )
                        }
                    }

                    items(monthEntries) { entry ->
                        FuelEntryCard(
                            entryNumber = entryNumbers[entry.id] ?: 0,
                            entry = entry,
                            distanceUnit = distanceUnit,
                            fuelUnit = fuelUnit,
                            currency = currency,
                            onEditClick = { onEditEntry(entry) },
                            onDeleteClick = { entryToDelete = entry }
                        )
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(80.dp))
                }
            }
        }
    }
}

@Composable
private fun FuelEntryCard(
    entryNumber: Int,
    entry: FuelEntry,
    distanceUnit: DistanceUnit,
    fuelUnit: FuelUnit,
    currency: Currency,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    var menuExpanded by remember {
        mutableStateOf(false)
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {

                        Text(
                            text = "Entry #$entryNumber",
                            style = MaterialTheme.typography.labelLarge
                        )

                        if (entry.fullTank) {
                            AssistChip(
                                onClick = {},
                                enabled = false,
                                label = {
                                    Text(
                                        text = "FULL TANK",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                modifier = Modifier.height(28.dp)
                            )
                        }
                    }

                    Text(
                        text = formatLocalDate(entry.dateMillis),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Box {

                    IconButton(
                        onClick = {
                            menuExpanded = true
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "More options"
                        )
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = {
                            menuExpanded = false
                        }
                    ) {

                        DropdownMenuItem(
                            text = { Text("Edit") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onEditClick()
                            }
                        )

                        DropdownMenuItem(
                            text = { Text("Delete") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDeleteClick()
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = formatDistance(
                    entry.odometerKm,
                    distanceUnit
                ),
                style = MaterialTheme.typography.headlineMedium
            )

            Text(
                text = "Odometer",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = formatCurrency(
                    entry.amountPaid,
                    currency
                ),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text =
                    "${formatFuel(entry.fuelQuantity, fuelUnit)} @ " +
                            "${formatCurrency(entry.fuelPrice, currency)}/" +
                            if (fuelUnit == FuelUnit.GALLONS) "gal" else "L",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

        }
    }
}
