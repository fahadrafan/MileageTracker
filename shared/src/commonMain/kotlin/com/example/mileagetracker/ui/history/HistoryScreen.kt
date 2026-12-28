package com.example.mileagetracker.ui.history

import com.example.mileagetracker.ui.components.buttons.FGCancelButton
import androidx.compose.foundation.clickable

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
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.data.repository.FuelEntryGapDeletionChoice
import com.example.mileagetracker.ui.components.dialogs.GapPlacementDialog
import com.example.mileagetracker.ui.components.dialogs.HistoryGapDialog
import com.example.mileagetracker.ui.components.dialogs.gapReasonLabel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.ui.components.AttachmentDeletionWarning
import com.example.mileagetracker.ui.components.AttachmentIndicator
import com.example.mileagetracker.ui.theme.successColors
import com.example.mileagetracker.utils.formatCurrency
import com.example.mileagetracker.utils.formatWholeDistance
import com.example.mileagetracker.utils.formatGapReading
import com.example.mileagetracker.utils.formatFuel
import com.example.mileagetracker.utils.formatFuelPrice
import com.example.mileagetracker.utils.fuelUnitLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    onViewEntry: (Long) -> Unit,
    viewModel: HistoryViewModel,
    settings: AppSettings,
    onBack: () -> Unit,
    onEditEntry: (FuelEntry) -> Unit,
    onAddFuel: () -> Unit
) {
    val distanceUnit = settings.distanceUnit
    val fuelUnit = settings.fuelUnit
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val attachmentCounts by viewModel.attachmentCounts.collectAsStateWithLifecycle(initialValue = null)
    val currency by viewModel.vehicleCurrency.collectAsStateWithLifecycle()
    val gaps by viewModel.gaps.collectAsStateWithLifecycle()
    val pendingGapDeletion by viewModel.pendingGapDeletion.collectAsStateWithLifecycle()
    val gapError by viewModel.gapError.collectAsStateWithLifecycle()

    val entriesAscending = remember(entries) {
        entries.sortedWith(compareBy<FuelEntry> { it.odometerKm }.thenBy { it.id })
    }
    val gapsByRowAbove = remember(entriesAscending, gaps) {
        historyGapsByRowAbove(entriesAscending, gaps)
    }

    val entryNumbers = remember(entries) {
        historyEntryNumbers(entries)
    }

    val groupedEntries = remember(entries) {
        entries.groupBy {
            formatLocalDate(it.dateMillis, "MMMM yyyy")
        }
    }

    var entryToDelete by remember { mutableStateOf<FuelEntry?>(null) }
    var showGapDialog by remember { mutableStateOf(false) }
    var gapToEdit by remember { mutableStateOf<RefuellingGap?>(null) }
    var gapToDelete by remember { mutableStateOf<RefuellingGap?>(null) }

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

    entryToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { entryToDelete = null },
            title = { Text("Delete Fuel Entry?") },
            text = {
                Column {
                    Text(formatLocalDate(target.dateMillis))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Odometer: ${formatWholeDistance(target.odometerKm, distanceUnit)}")
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("This action cannot be undone.")
                    AttachmentDeletionWarning(attachmentCounts?.getOrElse(target.id) { 0 }, "entry")
                }
            },

            confirmButton = {
                TextButton(
                    enabled = attachmentCounts != null,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        viewModel.deleteEntry(target.id)
                        entryToDelete = null
                    }
                ) {
                    Text("Delete")
                }
            },

            dismissButton = {
                TextButton(onClick = { entryToDelete = null }) { Text("Cancel") }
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
                FGCancelButton(
                    onClick = {
                        viewModel.resolveGapDeletion(FuelEntryGapDeletionChoice.CANCEL)
                    }
                )
            }
        )
    }

    if (showGapDialog) {
        HistoryGapDialog(
            existingGap = gapToEdit,
            entriesAscending = entriesAscending,
            distanceUnit = distanceUnit,
            onDismiss = {
                showGapDialog = false
                gapToEdit = null
            },
            onSave = { placement, dateMillis, startOdo, endOdo, reason, notes ->
                val editing = gapToEdit
                if (editing == null) {
                    viewModel.addGap(placement, dateMillis, startOdo, endOdo, reason, notes)
                } else {
                    viewModel.updateGap(editing, placement, dateMillis, startOdo, endOdo, reason, notes)
                }
                showGapDialog = false
                gapToEdit = null
            }
        )
    }

    gapToDelete?.let { gap ->
        AlertDialog(
            onDismissRequest = { gapToDelete = null },
            title = { Text("Remove refuelling gap?") },
            text = {
                Text("Remove this gap only if you've added the missing entries or recorded it by mistake. Mileage will update automatically.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteGap(gap.id)
                        gapToDelete = null
                    }
                ) { Text("Remove") }
            },
            dismissButton = {
                FGCancelButton(onClick = { gapToDelete = null })
            }
        )
    }

    gapError?.let { error ->
        AlertDialog(
            onDismissRequest = viewModel::clearGapError,
            title = { Text("Refuelling Gap Error") },
            text = { Text(error) },
            confirmButton = {
                TextButton(onClick = viewModel::clearGapError) {
                    Text("OK")
                }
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
                },
                actions = {
                    TextButton(
                        onClick = {
                            gapToEdit = null
                            showGapDialog = true
                        }
                    ) {
                        Text("Add Gap")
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
                    Text("Tap here to log your first fuel")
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

                items(gaps, key = { "gap-${it.id}" }) { gap ->
                    RefuellingGapCard(
                        gap = gap,
                        distanceUnit = distanceUnit,
                        onEditClick = {
                            gapToEdit = gap
                            showGapDialog = true
                        },
                        onDeleteClick = { gapToDelete = gap }
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(gapsByRowAbove[null].orEmpty(), key = { "gap-after-${it.id}" }) { gap ->
                    RefuellingGapCard(
                        gap = gap,
                        distanceUnit = distanceUnit,
                        onEditClick = {
                            gapToEdit = gap
                            showGapDialog = true
                        },
                        onDeleteClick = { gapToDelete = gap }
                    )
                }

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

                    monthEntries.forEach { entry ->
                        item(key = "entry-${entry.id}") {
                            FuelEntryCard(
                                onViewClick = { onViewEntry(entry.id) },
                                entryNumber = entryNumbers[entry.id] ?: 0,
                                attachmentCount = attachmentCounts?.get(entry.id) ?: 0,
                                entry = entry,
                                distanceUnit = distanceUnit,
                                fuelUnit = fuelUnit,
                                currency = currency,
                                onEditClick = { onEditEntry(entry) },
                                onDeleteClick = { entryToDelete = entry }
                            )
                        }
                        items(
                            items = gapsByRowAbove[entry.id].orEmpty(),
                            key = { gap -> "gap-before-${entry.id}-${gap.id}" }
                        ) { gap ->
                            RefuellingGapCard(
                                gap = gap,
                                distanceUnit = distanceUnit,
                                onEditClick = {
                                    gapToEdit = gap
                                    showGapDialog = true
                                },
                                onDeleteClick = { gapToDelete = gap }
                            )
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(80.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FuelEntryCard(
    onViewClick: () -> Unit,
    entryNumber: Int,
    attachmentCount: Int,
    entry: FuelEntry,
    distanceUnit: DistanceUnit,
    fuelUnit: FuelUnit,
    currency: Currency?,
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
            .clickable(onClickLabel = "View fuel entry", onClick = onViewClick)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Entry #$entryNumber",
                                style = MaterialTheme.typography.labelLarge
                            )
                            AttachmentIndicator(attachmentCount)
                        }

                        if (entry.fullTank) {
                            val success = MaterialTheme.colorScheme.successColors
                            AssistChip(
                                onClick = {},
                                enabled = false,
                                colors = AssistChipDefaults.assistChipColors(
                                    disabledContainerColor = success.container,
                                    disabledLabelColor = success.accent
                                ),
                                border = AssistChipDefaults.assistChipBorder(
                                    enabled = false,
                                    disabledBorderColor = success.border
                                ),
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
                text = formatWholeDistance(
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
                            "${formatFuelPrice(entry.fuelPrice, fuelUnit, currency)}/" +
                            fuelUnitLabel(fuelUnit),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

        }
    }
}

@Composable
private fun RefuellingGapCard(
    gap: RefuellingGap,
    distanceUnit: DistanceUnit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Refuelling Gap Recorded",
                        style = MaterialTheme.typography.titleMedium
                    )
                    gap.reason?.let { reason ->
                        Text(
                            text = reason.gapReasonLabel(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Gap options"
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Edit / Move") },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onEditClick()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Remove") },
                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onDeleteClick()
                            }
                        )
                    }
                }
            }

            gap.dateMillis?.let { date ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Date: ${formatLocalDate(date)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (gap.startOdometerKm != null || gap.endOdometerKm != null) {
                Spacer(modifier = Modifier.height(4.dp))
                val range = listOfNotNull(
                    gap.startOdometerKm?.let { formatGapReading(it, distanceUnit) },
                    gap.endOdometerKm?.let { formatGapReading(it, distanceUnit) }
                ).joinToString(" – ")
                Text(
                    text = "Odometer: $range",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            gap.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = notes,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
