package com.example.mileagetracker.ui.components.dialogs

import com.example.mileagetracker.ui.components.buttons.FGCancelButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.domain.fuel.GapBounds
import com.example.mileagetracker.domain.model.GapPlacement
import com.example.mileagetracker.domain.model.GapPlacementReview
import com.example.mileagetracker.domain.model.GapPlacementSelection
import com.example.mileagetracker.ui.components.fields.FGDropdownField
import com.example.mileagetracker.utils.formatDistance
import com.example.mileagetracker.utils.formatLocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GapPlacementDialog(
    review: GapPlacementReview,
    distanceUnit: DistanceUnit,
    onCancel: () -> Unit,
    onConfirm: (GapPlacementSelection) -> Unit
) {
    val selections = remember(review) { mutableStateMapOf<Long, GapPlacement>() }
    // Only a pending insert has ID 0. A deletion can also leave a single entry.
    val firstEntryGap = review.gaps.singleOrNull()?.takeIf { review.entries.singleOrNull()?.id == 0L }
    val entriesById = review.entries.associateBy { it.id }
    val readingsById = entriesById.mapValues { (_, entry) -> formatDistance(entry.odometerKm, distanceUnit) }
    val labels = review.placements.associateWith { placement ->
        val left = placement.leftEntryId?.let(readingsById::getValue)
        val right = placement.rightEntryId?.let(readingsById::getValue)
        when {
            left != null && right != null -> "$left – $right"
            right != null -> "Before $right"
            left != null -> "After $left"
            else -> "Keep gap with no recorded fill-ups"
        }
    }
    val multipleGaps = review.gaps.size > 1
    val placementErrors = review.gaps.associate { gap ->
        val error = selections[gap.id]?.let { placement ->
            GapBounds(
                placement.leftEntryId?.let(entriesById::get),
                placement.rightEntryId?.let(entriesById::get)
            ).validate(gap.dateMillis, gap.startOdometerKm, gap.endOdometerKm, unit = distanceUnit).first
        }
        gap.id to error
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(if (firstEntryGap != null) "When did you miss a refuel?" else "Where are fuel records missing?")
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (firstEntryGap != null) {
                    Text("You previously recorded a refuelling gap. Choose where it belongs.")
                    firstEntryGap.notes?.takeIf { it.isNotBlank() }?.let { Text(it) }
                    Column(Modifier.selectableGroup()) {
                        review.placements.forEach { placement ->
                            val selected = selections[firstEntryGap.id] == placement
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .selectable(
                                        selected = selected,
                                        role = Role.RadioButton,
                                        onClick = { selections[firstEntryGap.id] = placement }
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                RadioButton(selected = selected, onClick = null)
                                Text(if (placement.leftEntryId == null) "Before this fuel entry" else "After this fuel entry")
                            }
                        }
                    }
                    placementErrors[firstEntryGap.id]?.let { GapPlacementError(it) }
                    return@Column
                }
                Text("This change affects where fuel records are missing. Mileage calculations skip intervals that cross a gap.")
                review.gaps.forEachIndexed { index, gap ->
                    var expanded by remember(review, gap.id) { mutableStateOf(false) }
                    gap.notes?.takeIf { it.isNotBlank() }?.let { Text(it) }
                    FGDropdownField(
                        resetScrollOnSelection = true,
                        value = selections[gap.id]?.let(labels::getValue).orEmpty(),
                        expanded = expanded,
                        onExpandedChange = { expanded = it },
                        label = { Text(if (multipleGaps) "Missing records ${index + 1}" else "Missing fuel records") }
                    ) {
                        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            labels.forEach { (placement, label) ->
                                val dates = listOfNotNull(placement.leftEntryId, placement.rightEntryId)
                                    .map { formatLocalDate(entriesById.getValue(it).dateMillis) }
                                    .distinct()
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(label)
                                            if (dates.isNotEmpty()) {
                                                Text(
                                                    dates.joinToString(" – "),
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        selections[gap.id] = placement
                                        expanded = false
                                    }
                                )
                            }
                        }
                    }
                    placementErrors[gap.id]?.let { GapPlacementError(it) }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selections.size == review.gaps.size && placementErrors.values.all { it == null },
                onClick = { onConfirm(GapPlacementSelection(review, selections.toMap())) }
            ) {
                Text(when {
                    firstEntryGap != null -> "Confirm"
                    multipleGaps -> "Keep gaps here"
                    else -> "Keep gap here"
                })
            }
        },
        dismissButton = { FGCancelButton(onClick = onCancel) }
    )
}

@Composable
private fun GapPlacementError(message: String) {
    Text(
        text = "This placement conflicts with the gap. $message Choose another placement or edit the gap in History.",
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall
    )
}
