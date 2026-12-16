package com.example.mileagetracker.ui.components.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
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
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Where are fuel records missing?") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("This change affects where fuel records are missing. Mileage calculations skip intervals that cross a gap.")
                review.gaps.forEachIndexed { index, gap ->
                    var expanded by remember(review, gap.id) { mutableStateOf(false) }
                    gap.notes?.takeIf { it.isNotBlank() }?.let { Text(it) }
                    FGDropdownField(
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
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selections.size == review.gaps.size,
                onClick = { onConfirm(GapPlacementSelection(review, selections.toMap())) }
            ) { Text(if (multipleGaps) "Keep gaps here" else "Keep gap here") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } }
    )
}
