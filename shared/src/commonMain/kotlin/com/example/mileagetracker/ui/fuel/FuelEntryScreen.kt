package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.utils.currentTimeMillis
import com.example.mileagetracker.utils.pickerDateToLocalMillis
import com.example.mileagetracker.data.preferences.AppSettings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SelectableDates
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.domain.model.RefuellingGapReason
import com.example.mileagetracker.ui.components.fields.FGDropdownField
import com.example.mileagetracker.ui.components.fields.FGOutlinedTextField
import com.example.mileagetracker.ui.components.screen.FGScreen
import com.example.mileagetracker.ui.components.topbar.FGTopBar
import com.example.mileagetracker.ui.components.section.AdditionalInputsSection
import com.example.mileagetracker.ui.components.section.FGSectionHeader
import com.example.mileagetracker.ui.components.dialogs.FGDialog
import com.example.mileagetracker.ui.components.dialogs.GapPlacementDialog
import com.example.mileagetracker.ui.components.buttons.FGPrimaryButton
import com.example.mileagetracker.ui.components.buttons.FGSecondaryButton
import com.example.mileagetracker.ui.components.fields.FGSwitch
import com.example.mileagetracker.ui.theme.tokens.FGSpacing
import com.example.mileagetracker.ui.theme.FGSuccess
import com.example.mileagetracker.utils.formatDecimal

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FuelEntryScreen(
    viewModel: FuelEntryViewModel,
    settings: AppSettings,
    vehicleId: Long,
    isEditMode: Boolean = false,
    onBack: () -> Unit
) {
    val distanceUnit = settings.distanceUnit
    val fuelUnit = settings.fuelUnit
    val currency = settings.currency


    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var showDatePicker by remember { mutableStateOf(false) }

    LaunchedEffect(currency) {
        viewModel.setCurrency(currency)
    }
    LaunchedEffect(uiState.saveSuccessful) {
        if (uiState.saveSuccessful) {
            onBack()
        }
    }

    uiState.saveWarning?.let { warning ->
        AlertDialog(
            onDismissRequest = {
                viewModel.dismissSoftWarningDialog()
            },

            title = {
                Text(warning.title)
            },

            text = {
                Text(warning.message)
            },

            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.confirmSoftWarningSave(vehicleId, warning)
                    }
                ) {
                    Text("Save Anyway")
                }
            },

            dismissButton = {
                TextButton(
                    onClick = {
                        viewModel.dismissSoftWarningDialog()
                    }
                ) {
                    Text("Edit Entry")
                }
            }
        )
    }

    uiState.anomalyReview?.let { review ->
        val first = review.candidates.firstOrNull()
        val message = if (review.candidates.size == 1 && first != null) {
            "Calculated mileage (${formatDecimal(first.interval.mileageKmPerLitre, 1)} km/L) differs significantly from your typical ${formatDecimal(first.baselineMedianKmPerLitre, 1)} km/L. If refuelling history is missing before this entry, you can mark a refuelling gap."
        } else {
            "${review.candidates.size} calculated intervals differ significantly from your typical mileage. Review the entry or mark a refuelling gap if refuelling history is missing."
        }
        AlertDialog(
            onDismissRequest = viewModel::dismissAnomalyReview,
            title = { Text("Unusual Mileage") },
            text = { Text(message) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = viewModel::markRefuellingGapFromAnomaly) {
                        Text("Mark refuelling gap")
                    }
                    TextButton(onClick = { viewModel.continueSaveAfterAnomaly(vehicleId) }) {
                        Text("Continue anyway")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissAnomalyReview) {
                    Text("Review entry")
                }
            }
        )
    }

    uiState.gapPlacementReview?.let { review ->
        GapPlacementDialog(
            review = review,
            distanceUnit = distanceUnit,
            onCancel = viewModel::cancelGapPlacement,
            onConfirm = { viewModel.confirmGapPlacement(vehicleId, it) }
        )
    }

    uiState.chronologyError?.let { error ->
        FGDialog(
            onDismissRequest = { },
            title = "Cannot Save",
            message = error,
            confirmText = "OK",
            onConfirm = {
                viewModel.clearChronologyError()
            }
        )
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    val localStart = pickerDateToLocalMillis(utcTimeMillis) ?: return false
                    return localStart <= currentTimeMillis()
                }
            }
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis
                            ?.let(::pickerDateToLocalMillis)
                            ?.let(viewModel::setDateMillis)
                        showDatePicker = false
                    }
                ) {
                    Text("OK")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDatePicker = false
                    }
                ) {
                    Text("Cancel")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    Scaffold(
        topBar = {
            FGTopBar(
                title = if (!isEditMode) "Add Fuel" else "Edit Fuel Entry",
                onBackClick = onBack
            )
        }
    ) { padding ->

        FGScreen(
            contentPadding = padding
        ) {

            FGSectionHeader(
                title = "Refuel Details"
            )
            FGOutlinedTextField(
                value = uiState.refillDateText,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                onValueChange = { viewModel.updateDateText(it) },
                isError = uiState.dateError != null,
                label = { Text("Refill Date") },
                trailingIcon = {
                    IconButton(
                        onClick = {
                            showDatePicker = true
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.DateRange,
                            contentDescription = "Select Date"
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged {
                        if (!it.isFocused) {
                            viewModel.onDateFocusLost()
                        }
                    }
            )
            uiState.dateError?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            var isOdometerFocused by remember { mutableStateOf(false) }

            FGOutlinedTextField(
                value = uiState.odometer,
                onValueChange = { viewModel.updateOdometer(it) },
                isError = uiState.odometerError != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                label = {
                    Text(
                        "Odometer Reading (${
                            if (distanceUnit == DistanceUnit.MILES) "mi"
                            else "km"
                        })"
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged {
                        isOdometerFocused = it.isFocused
                        if (!it.isFocused) {
                            viewModel.onOdometerFocusLost()
                        }
                    }

            )
            uiState.odometerError?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (uiState.odometerError == null && uiState.odometerWarning != null) {
                Text(
                    text = uiState.odometerWarning!!,
                    color = Color(0xFFD97706),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            val currentOdometer = uiState.odometer.toDoubleOrNull()
            val lastOdometer = uiState.lastOdometer.toDoubleOrNull()

            if (uiState.odometerError == null &&
                uiState.odometerWarning == null &&
                !isOdometerFocused &&
                currentOdometer != null &&
                lastOdometer != null &&
                currentOdometer > lastOdometer
            ) {
                val diff = (currentOdometer - lastOdometer).toInt()
                val unitStr = if (distanceUnit == DistanceUnit.MILES) "mi" else "kms"
                Text(
                    text = "+$diff $unitStr drove since last refuel",
                    color = FGSuccess,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (uiState.lastOdometer.isNotBlank()) {
                Text(
                    text =
                        "Last Reading: ${uiState.lastOdometer} ${
                            if (distanceUnit == DistanceUnit.MILES) "mi" else "km"
                        }",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            FGSectionHeader(
                title = "Fuel Details",
                subtitle = "Enter any two values to calculate the third."
            )

            FGOutlinedTextField(
                value = uiState.amountPaid,
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType =
                            KeyboardType.Decimal
                    ),
                onValueChange = { viewModel.updateAmountPaid(it) },
                isError = uiState.amountPaidError != null,
                label = { Text("Amount Paid (${currency.symbol})") },
                modifier = Modifier.fillMaxWidth()
            )
            uiState.amountPaidError?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (uiState.amountPaidError == null && uiState.amountPaidWarning != null) {
                Text(
                    text = uiState.amountPaidWarning!!,
                    color = Color(0xFFD97706),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            FGOutlinedTextField(
                value = uiState.fuelPrice,
                onValueChange = { viewModel.updateFuelPrice(it) },
                isError = uiState.fuelPriceError != null,
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType =
                            KeyboardType.Decimal
                    ),
                label = {
                    Text(
                        "Fuel Price (${currency.symbol}/${
                            if (fuelUnit == FuelUnit.GALLONS) "gal"
                            else "L"
                        })"
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
            uiState.fuelPriceError?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (uiState.fuelPriceError == null && uiState.fuelPriceWarning != null) {
                Text(
                    text = uiState.fuelPriceWarning!!,
                    color = Color(0xFFD97706),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            FGOutlinedTextField(
                value = uiState.fuelQuantity,
                onValueChange = { viewModel.updateLitres(it) },
                isError = uiState.fuelQuantityError != null,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal
                ),
                label = {
                    Text(
                        "Fuel Quantity (${
                            if (fuelUnit == FuelUnit.GALLONS) "Gallons"
                            else "Litres"
                        })"
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
            uiState.fuelQuantityError?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (uiState.fuelQuantityError == null && uiState.fuelQuantityWarning != null) {
                Text(
                    text = uiState.fuelQuantityWarning!!,
                    color = Color(0xFFD97706),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Row(
                modifier = Modifier.clickable {
                    viewModel.updateFullTank(!uiState.fullTank)
                },
                verticalAlignment = Alignment.CenterVertically
            ) {

                FGSwitch(
                    checked = uiState.fullTank,
                    onCheckedChange = {
                        viewModel.updateFullTank(it)
                    }
                )

                Spacer(modifier = Modifier.width(FGSpacing.MD))

                Text(
                    text = "Full Tank",
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            var reasonExpanded by remember { mutableStateOf(false) }
            AdditionalInputsSection(
                expanded = uiState.isAdditionalInputsExpanded,
                onToggle = viewModel::toggleAdditionalInputs,
                hasPopulatedData = uiState.hasRefuellingGap ||
                    uiState.gapReason != null ||
                    uiState.gapNotes.isNotBlank()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            viewModel.updateHasRefuellingGap(!uiState.hasRefuellingGap)
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FGSwitch(
                        checked = uiState.hasRefuellingGap,
                        onCheckedChange = viewModel::updateHasRefuellingGap
                    )
                    Spacer(modifier = Modifier.width(FGSpacing.MD))
                    Column {
                        Text(
                            text = "Refuelling Gap",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = "Missing refuelling occurred before this entry.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (uiState.hasRefuellingGap) {
                    FGDropdownField(
                        value = uiState.gapReason?.label() ?: "No reason selected",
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
                                    viewModel.updateGapReason(null)
                                    reasonExpanded = false
                                }
                            )
                            RefuellingGapReason.entries.forEach { reason ->
                                DropdownMenuItem(
                                    text = { Text(reason.label()) },
                                    onClick = {
                                        viewModel.updateGapReason(reason)
                                        reasonExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    FGOutlinedTextField(
                        value = uiState.gapNotes,
                        onValueChange = viewModel::updateGapNotes,
                        label = { Text("Notes (optional)") },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FGSecondaryButton(
                    text = if (isEditMode) "Discard" else "Cancel",
                    onClick = onBack,
                    modifier = Modifier.weight(1f)
                )

                FGPrimaryButton(
                    text = if (isEditMode) "Update" else "Save",
                    onClick = {
                        viewModel.saveFuel(vehicleId)
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

private fun RefuellingGapReason.label(): String = when (this) {
    RefuellingGapReason.FORGOT_TO_RECORD -> "Forgot to record"
    RefuellingGapReason.VEHICLE_USED_BY_SOMEONE_ELSE -> "Vehicle used by someone else"
    RefuellingGapReason.SERVICING -> "Servicing"
    RefuellingGapReason.OTHER -> "Other"
}
