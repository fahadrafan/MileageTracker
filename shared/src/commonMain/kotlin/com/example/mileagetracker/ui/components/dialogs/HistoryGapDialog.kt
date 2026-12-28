package com.example.mileagetracker.ui.components.dialogs

import com.example.mileagetracker.ui.components.buttons.FGCancelButton
import com.example.mileagetracker.domain.fuel.FuelInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.GapPlacement
import com.example.mileagetracker.domain.model.GapPlacementReview
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.domain.model.RefuellingGapReason
import com.example.mileagetracker.ui.components.fields.FGDropdownField
import com.example.mileagetracker.ui.components.fields.FGOutlinedTextField
import com.example.mileagetracker.ui.theme.tokens.FGSpacing
import com.example.mileagetracker.utils.formatDistance
import com.example.mileagetracker.utils.formatLocalDate
import com.example.mileagetracker.utils.UnitConverter
import com.example.mileagetracker.utils.formatDecimal
import com.example.mileagetracker.domain.fuel.GapBounds
import com.example.mileagetracker.domain.fuel.GapNeighbours
import com.example.mileagetracker.domain.fuel.GapErrors
import com.example.mileagetracker.domain.fuel.formatRefuelDateInput
import com.example.mileagetracker.ui.components.fields.RefuelDateField

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryGapDialog(
    existingGap: RefuellingGap?,
    entriesAscending: List<FuelEntry>,
    distanceUnit: DistanceUnit,
    onDismiss: () -> Unit,
    onSave: (
        placement: GapPlacement,
        dateMillis: Long?,
        startOdometerKm: Double?,
        endOdometerKm: Double?,
        reason: RefuellingGapReason?,
        notes: String?
    ) -> Unit
) {
    val entriesById = remember(entriesAscending) { entriesAscending.associateBy(FuelEntry::id) }
    val storedPlacement = existingGap?.let { GapPlacement(it.leftFuelEntryId, it.rightFuelEntryId) }
    val originalPlacement = remember(entriesAscending, existingGap) {
        existingGap?.let { GapNeighbours(entriesAscending).resolve(it) }
            ?.let { GapPlacement(it.leftFuelEntryId, it.rightFuelEntryId) }
    }
    val placements = remember(entriesAscending, originalPlacement) {
        val choices = GapPlacementReview(emptyList(), entriesAscending).placements
        // A retrospective insertion can leave an existing gap spanning non-adjacent anchors.
        if (originalPlacement != null && originalPlacement !in choices &&
            listOfNotNull(originalPlacement.leftEntryId, originalPlacement.rightEntryId)
                .all { it in entriesById }
        ) choices + originalPlacement else choices
    }
    val placementLabels = remember(placements, entriesById, distanceUnit) {
        placements.associateWith { placement ->
            val left = placement.leftEntryId?.let(entriesById::get)
            val right = placement.rightEntryId?.let(entriesById::get)
            when {
                left != null && right != null ->
                    "${formatDistance(left.odometerKm, distanceUnit)} – ${formatDistance(right.odometerKm, distanceUnit)}"
                right != null ->
                    "Before ${formatDistance(right.odometerKm, distanceUnit)} (${formatLocalDate(right.dateMillis)})"
                left != null ->
                    "After ${formatDistance(left.odometerKm, distanceUnit)} (${formatLocalDate(left.dateMillis)})"
                else -> "Standalone (no fuel entries)"
            }
        }
    }

    var selectedPlacement by remember(existingGap, placements) {
        mutableStateOf(originalPlacement?.takeIf { it in placements } ?: placements.last())
    }
    val previous = existingGap?.takeIf { selectedPlacement == originalPlacement }
    val bounds = remember(entriesById, selectedPlacement) {
        GapBounds(
            selectedPlacement.leftEntryId?.let(entriesById::get),
            selectedPlacement.rightEntryId?.let(entriesById::get)
        )
    }
    var placementExpanded by remember { mutableStateOf(false) }
    val originalDate = remember(existingGap) {
        existingGap?.dateMillis?.let(::formatRefuelDateInput).orEmpty()
    }
    var dateText by remember(existingGap) { mutableStateOf(originalDate) }
    var startOdoText by remember(existingGap) {
        mutableStateOf(
            existingGap?.startOdometerKm
                ?.let { UnitConverter.odometerToDisplay(it, distanceUnit) }
                ?.let { formatDecimal(it, 2, forInput = true) }
                .orEmpty()
        )
    }
    var endOdoText by remember(existingGap) {
        mutableStateOf(
            existingGap?.endOdometerKm
                ?.let { UnitConverter.odometerToDisplay(it, distanceUnit) }
                ?.let { formatDecimal(it, 2, forInput = true) }
                .orEmpty()
        )
    }
    var selectedReason by remember(existingGap) { mutableStateOf(existingGap?.reason) }
    var reasonExpanded by remember { mutableStateOf(false) }
    var notesText by remember(existingGap) { mutableStateOf(existingGap?.notes.orEmpty()) }
    var errors by remember(existingGap, selectedPlacement) { mutableStateOf(GapErrors()) }

    fun readInput() = bounds.readInput(dateText, startOdoText, endOdoText, previous, distanceUnit)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (existingGap == null) "Add Refuelling Gap" else "Edit Refuelling Gap")
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(FGSpacing.SM)
            ) {
                FGDropdownField(
                    resetScrollOnSelection = true,
                    value = placementLabels[selectedPlacement].orEmpty(),
                    expanded = placementExpanded,
                    onExpandedChange = { placementExpanded = it },
                    label = { Text("Placement") }
                ) {
                    ExposedDropdownMenu(
                        expanded = placementExpanded,
                        onDismissRequest = { placementExpanded = false }
                    ) {
                        placements.forEach { placement ->
                            DropdownMenuItem(
                                text = { Text(placementLabels.getValue(placement)) },
                                onClick = {
                                    selectedPlacement = placement
                                    placementExpanded = false
                                }
                            )
                        }
                    }
                }

                FGDropdownField(
                    resetScrollOnSelection = true,
                    value = selectedReason?.gapReasonLabel() ?: "No reason selected",
                    expanded = reasonExpanded,
                    onExpandedChange = { reasonExpanded = it },
                    label = { Text("Reason (optional)") }
                ) {
                    ExposedDropdownMenu(
                        expanded = reasonExpanded,
                        onDismissRequest = { reasonExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("No reason selected") },
                            onClick = {
                                selectedReason = null
                                reasonExpanded = false
                            }
                        )
                        RefuellingGapReason.entries.forEach { reason ->
                            DropdownMenuItem(
                                text = { Text(reason.gapReasonLabel()) },
                                onClick = {
                                    selectedReason = reason
                                    reasonExpanded = false
                                }
                            )
                        }
                    }
                }

                RefuelDateField(
                    label = "Date (optional)",
                    value = dateText,
                    error = errors.date,
                    firstDay = bounds.firstDay,
                    lastDay = bounds.lastDay,
                    onValueChange = {
                        dateText = it
                        errors = errors.copy(date = null)
                    },
                    onFocusLost = {
                        dateText = readInput().date.text
                    },
                    onPicked = {
                        dateText = formatRefuelDateInput(it)
                        errors = errors.copy(date = null)
                    }
                )

                FGOutlinedTextField(
                    value = startOdoText,
                    isError = errors.start != null,
                    errorMessage = errors.start,
                    acceptsInput = FuelInput::gapReading,
                    onValueChange = { input ->
                        startOdoText = input
                        errors = errors.copy(start = null, end = null)
                    },
                    label = { Text("Start odometer (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                FGOutlinedTextField(
                    value = endOdoText,
                    isError = errors.end != null,
                    errorMessage = errors.end,
                    acceptsInput = FuelInput::gapReading,
                    onValueChange = { input ->
                        endOdoText = input
                        errors = errors.copy(start = null, end = null)
                    },
                    label = { Text("End odometer (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                FGOutlinedTextField(
                    value = notesText,
                    onValueChange = { notesText = it },
                    label = { Text("Notes (optional)") },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val input = readInput()
                    dateText = input.date.text
                    errors = input.errors
                    if (errors.first == null) {
                        val placement = if (selectedPlacement == originalPlacement && storedPlacement != null) {
                            storedPlacement
                        } else selectedPlacement
                        onSave(placement, input.date.millis, input.start, input.end, selectedReason, notesText)
                    }
                }
            ) {
                Text(if (existingGap == null) "Add Gap" else "Save")
            }
        },
        dismissButton = {
            FGCancelButton(onClick = onDismiss)
        }
    )
}

internal fun RefuellingGapReason.gapReasonLabel(): String = when (this) {
    RefuellingGapReason.FORGOT_TO_RECORD -> "Forgot to record"
    RefuellingGapReason.VEHICLE_USED_BY_SOMEONE_ELSE -> "Vehicle used by someone else"
    RefuellingGapReason.SERVICING -> "Servicing"
    RefuellingGapReason.OTHER -> "Other"
}
