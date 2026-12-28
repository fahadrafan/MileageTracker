package com.example.mileagetracker.ui.settings

import com.example.mileagetracker.ui.components.buttons.FGCancelButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.MileageUnit
import com.example.mileagetracker.utils.UnitConverter
import com.example.mileagetracker.utils.formatDecimal
import kotlinx.coroutines.launch

private data class PendingMeasurementSelection(
    val distanceUnit: DistanceUnit,
    val fuelUnit: FuelUnit,
    val mileageUnit: MileageUnit
)

@Composable
internal fun MeasurementSettingsDialogs(
    viewModel: SettingsViewModel,
    distanceUnit: DistanceUnit,
    fuelUnit: FuelUnit,
    mileageUnit: MileageUnit,
    visible: Boolean,
    dismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var pendingMeasurement by remember { mutableStateOf<PendingMeasurementSelection?>(null) }
    if (visible) {
        MeasurementUnitsDialog(
            distanceUnit = distanceUnit,
            fuelUnit = fuelUnit,
            mileageUnit = mileageUnit,
            onDismiss = { dismiss() },
            onApply = { distance, fuel, mileage ->
                dismiss()
                if (distance != distanceUnit || fuel != fuelUnit || mileage != mileageUnit) {
                    scope.launch {
                        val hasHistory = viewModel.hasRecordedMeasurements()
                        if ((distance != distanceUnit || fuel != fuelUnit) && hasHistory) {
                            pendingMeasurement = PendingMeasurementSelection(distance, fuel, mileage)
                        } else {
                            viewModel.setMeasurementUnits(distance, fuel, mileage)
                        }
                    }
                }
            }
        )
    }

    pendingMeasurement?.let { pending ->
        AlertDialog(
            onDismissRequest = {
                pendingMeasurement = null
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
                }) { Text("Change units") }
            },
            dismissButton = {
                FGCancelButton(onClick = {
                    pendingMeasurement = null
                })
            }
        )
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

internal fun fuelUnitLabelForPreview(unit: FuelUnit): String = when (unit) {
    FuelUnit.LITRES -> "L"
    FuelUnit.GALLONS, FuelUnit.US_GALLONS -> "gal"
    FuelUnit.IMPERIAL_GALLONS -> "Imp gal"
}

internal fun measurementUnitsSummary(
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
            FGCancelButton(onClick = onDismiss)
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
