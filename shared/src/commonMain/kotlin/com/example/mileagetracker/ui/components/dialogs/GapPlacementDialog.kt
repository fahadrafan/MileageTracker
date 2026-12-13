package com.example.mileagetracker.ui.components.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.mileagetracker.data.preferences.model.DistanceUnit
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
    val entriesById = review.entries.associateBy { it.id }
    val numberedLabels = review.entries.mapIndexed { index, entry ->
        entry.id to "entry #${index + 1} (${formatDistance(entry.odometerKm, distanceUnit)}, ${formatLocalDate(entry.dateMillis)})"
    }.toMap()
    val labels = review.placements.associateWith { placement ->
        val right = placement.rightEntryId?.let(entriesById::getValue)
        val left = placement.leftEntryId?.let(entriesById::getValue)
        when {
            right != null -> "Before ${numberedLabels.getValue(right.id)}"
            left != null -> "After ${numberedLabels.getValue(left.id)}"
            else -> "Empty history"
        }
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Place refuelling gaps") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Choose where each gap belongs after this change.")
                review.gaps.forEachIndexed { index, gap ->
                    var expanded by remember(review, gap.id) { mutableStateOf(false) }
                    gap.notes?.takeIf { it.isNotBlank() }?.let { Text(it) }
                    FGDropdownField(
                        value = selections[gap.id]?.let(labels::getValue).orEmpty(),
                        expanded = expanded,
                        onExpandedChange = { expanded = it },
                        label = { Text(if (review.gaps.size == 1) "Gap position" else "Gap ${index + 1} position") }
                    ) {
                        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            labels.forEach { (placement, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        selections[gap.id] = placement
                                        expanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selections.size == review.gaps.size,
                onClick = { onConfirm(GapPlacementSelection(review, selections.toMap())) }
            ) { Text("Confirm placement") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } }
    )
}
