package com.example.mileagetracker.ui.components.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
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
import com.example.mileagetracker.utils.parseLocalDate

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
    val placements = remember(entriesAscending) {
        GapPlacementReview(emptyList(), entriesAscending).placements
    }
    val entriesById = remember(entriesAscending) { entriesAscending.associateBy(FuelEntry::id) }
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

    val initialPlacement = remember(existingGap, placements) {
        existingGap?.let { gap ->
            placements.firstOrNull {
                it.leftEntryId == gap.leftFuelEntryId && it.rightEntryId == gap.rightFuelEntryId
            }
        } ?: placements.lastOrNull() ?: GapPlacement(null, null)
    }

    var selectedPlacement by remember(existingGap, placements) { mutableStateOf(initialPlacement) }
    var placementExpanded by remember { mutableStateOf(false) }

    var dateText by remember(existingGap) {
        mutableStateOf(existingGap?.dateMillis?.let { formatLocalDate(it) }.orEmpty())
    }
    var startOdoText by remember(existingGap) {
        mutableStateOf(existingGap?.startOdometerKm?.let { it.toInt().toString() }.orEmpty())
    }
    var endOdoText by remember(existingGap) {
        mutableStateOf(existingGap?.endOdometerKm?.let { it.toInt().toString() }.orEmpty())
    }
    var selectedReason by remember(existingGap) { mutableStateOf(existingGap?.reason) }
    var reasonExpanded by remember { mutableStateOf(false) }
    var notesText by remember(existingGap) { mutableStateOf(existingGap?.notes.orEmpty()) }
    var validationError by remember { mutableStateOf<String?>(null) }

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

                FGOutlinedTextField(
                    value = dateText,
                    onValueChange = {
                        dateText = it
                        validationError = null
                    },
                    label = { Text("Date (optional, dd-MMM-yy)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                FGOutlinedTextField(
                    value = startOdoText,
                    onValueChange = { input ->
                        if (input.all(Char::isDigit)) {
                            startOdoText = input
                            validationError = null
                        }
                    },
                    label = { Text("Start odometer (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                FGOutlinedTextField(
                    value = endOdoText,
                    onValueChange = { input ->
                        if (input.all(Char::isDigit)) {
                            endOdoText = input
                            validationError = null
                        }
                    },
                    label = { Text("End odometer (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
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

                validationError?.let { error ->
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmedDate = dateText.trim()
                    val parsedDate = if (trimmedDate.isEmpty()) null else {
                        parseLocalDate(trimmedDate) ?: run {
                            validationError = "Enter a valid date (e.g. 15-Jun-24) or leave blank."
                            return@TextButton
                        }
                    }
                    val startOdo = if (startOdoText.isBlank()) null else startOdoText.toDoubleOrNull()
                    val endOdo = if (endOdoText.isBlank()) null else endOdoText.toDoubleOrNull()
                    if (startOdo != null && endOdo != null && startOdo > endOdo) {
                        validationError = "Start odometer cannot exceed end odometer."
                        return@TextButton
                    }
                    onSave(selectedPlacement, parsedDate, startOdo, endOdo, selectedReason, notesText)
                }
            ) {
                Text(if (existingGap == null) "Add Gap" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

internal fun RefuellingGapReason.gapReasonLabel(): String = when (this) {
    RefuellingGapReason.FORGOT_TO_RECORD -> "Forgot to record"
    RefuellingGapReason.VEHICLE_USED_BY_SOMEONE_ELSE -> "Vehicle used by someone else"
    RefuellingGapReason.SERVICING -> "Servicing"
    RefuellingGapReason.OTHER -> "Other"
}
