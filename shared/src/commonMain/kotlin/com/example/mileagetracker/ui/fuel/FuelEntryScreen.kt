package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.domain.fuel.FuelInput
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.domain.model.RefuellingGapReason
import com.example.mileagetracker.domain.payment.PaymentAppLauncher
import com.example.mileagetracker.domain.payment.UpiPaymentEligibility
import com.example.mileagetracker.ui.components.fields.RefuelDateField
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
import com.example.mileagetracker.utils.fuelUnitLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FuelEntryScreen(
    viewModel: FuelEntryViewModel,
    settings: AppSettings,
    vehicleId: Long,
    isEditMode: Boolean = false,
    paymentAppLauncher: PaymentAppLauncher? = null,
    onBack: () -> Unit
) {
    val distanceUnit = viewModel.distanceUnit
    val fuelUnit = viewModel.fuelUnit
    val mileageUnit = settings.mileageUnit
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currency = uiState.currency
    val currencySymbol = currency?.symbol ?: "Currency"
    val showUpiAction = UpiPaymentEligibility.isEligible(
        currency = currency,
        isEditMode = isEditMode,
        hasLauncher = paymentAppLauncher != null,
        featureEnabled = settings.upiAppLaunchEnabled
    )

    LaunchedEffect(settings.upiAppLaunchEnabled) {
        viewModel.upiAppLaunchEnabled = settings.upiAppLaunchEnabled
    }

    LaunchedEffect(uiState.saveSuccessful) {
        if (uiState.saveSuccessful) {
            onBack()
        }
    }

    uiState.saveWarning?.let { warning ->
        val removal = warning.kind == FuelEntryWarningKind.REMOVE_GAP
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
                        viewModel.confirmSoftWarningSave(vehicleId, warning, paymentAppLauncher)
                    }
                ) {
                    Text(if (removal) "Remove and Update" else "Save Anyway")
                }
            },

            dismissButton = {
                TextButton(
                    onClick = {
                        viewModel.dismissSoftWarningDialog()
                    }
                ) {
                    Text(if (removal) "Cancel" else "Edit Entry")
                }
            }
        )
    }

    uiState.anomalyReview?.let { review ->
        val first = review.candidates.firstOrNull()
        val message = if (review.candidates.size == 1 && first != null) {
            val actual = com.example.mileagetracker.utils.UnitConverter.mileageToDisplay(
                first.interval.mileageKmPerLitre,
                distanceUnit,
                fuelUnit,
                mileageUnit
            )
            val baseline = com.example.mileagetracker.utils.UnitConverter.mileageToDisplay(
                first.baselineMedianKmPerLitre,
                distanceUnit,
                fuelUnit,
                mileageUnit
            )
            "Calculated mileage (${formatDecimal(actual.value, 1)} ${actual.label}) differs significantly from your typical ${formatDecimal(baseline.value, 1)} ${baseline.label}. If refuelling history is missing before this entry, you can mark a refuelling gap."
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
                    TextButton(onClick = { viewModel.continueSaveAfterAnomaly(vehicleId, paymentAppLauncher) }) {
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
            onConfirm = { viewModel.confirmGapPlacement(vehicleId, it, paymentAppLauncher) }
        )
    }

    if (uiState.showUpiConfirmation && paymentAppLauncher != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissUpiConfirmation,
            title = { Text("Save and Open UPI App?") },
            text = {
                Text(
                    "Your fuel entry will be saved first before opening a UPI app. " +
                        "Fuel Garage opens the app's home screen and cannot prefill the amount, " +
                        "open its scanner directly, or confirm payment."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.confirmSaveAndPayUsingUpi(vehicleId, paymentAppLauncher)
                    }
                ) {
                    Text("Save and Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissUpiConfirmation) {
                    Text("Cancel")
                }
            }
        )
    }

    uiState.upiAppPicker?.let { picker ->
        if (paymentAppLauncher != null) {
            UpiAppPickerDialog(
                apps = picker.apps,
                onSelectApp = { app ->
                    viewModel.selectUpiApp(app, paymentAppLauncher)
                },
                onSkip = viewModel::skipUpiAppPicker
            )
        }
    }

    uiState.upiHandoffOutcome?.let { outcome ->
        AlertDialog(
            onDismissRequest = { },
            title = { Text(outcome.title) },
            text = { Text(outcome.message) },
            confirmButton = {
                TextButton(onClick = viewModel::acknowledgeUpiOutcome) {
                    Text("Done")
                }
            }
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
            RefuelDateField(
                label = "Refill Date",
                value = uiState.refillDateText,
                error = uiState.dateError,
                onValueChange = viewModel::updateDateText,
                onFocusLost = viewModel::onDateFocusLost,
                onPicked = viewModel::setDateMillis
            )

            var isOdometerFocused by remember { mutableStateOf(false) }

            FGOutlinedTextField(
                value = uiState.odometer,
                acceptsInput = FuelInput::odometer,
                onValueChange = { viewModel.updateOdometer(it) },
                isError = uiState.odometerError != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
                val diff = formatDecimal(currentOdometer - lastOdometer, 1)
                val unitStr = if (distanceUnit == DistanceUnit.MILES) "mi" else "km"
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
                acceptsInput = FuelInput::amount,
                onValueChange = { viewModel.updateAmountPaid(it) },
                isError = uiState.amountPaidError != null,
                label = { Text("Amount Paid ($currencySymbol)") },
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
                acceptsInput = FuelInput::price,
                onValueChange = { viewModel.updateFuelPrice(it) },
                isError = uiState.fuelPriceError != null,
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType =
                            KeyboardType.Decimal
                    ),
                label = {
                    Text(
                        "Fuel Price ($currencySymbol/${
                            fuelUnitLabel(fuelUnit)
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
                acceptsInput = FuelInput::quantity,
                onValueChange = { viewModel.updateLitres(it) },
                isError = uiState.fuelQuantityError != null,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal
                ),
                label = {
                    Text(
                        "Fuel Quantity (${
                            when (fuelUnit) {
                                FuelUnit.LITRES -> "Litres"
                                FuelUnit.GALLONS, FuelUnit.US_GALLONS -> "Gallons"
                                FuelUnit.IMPERIAL_GALLONS -> "Imperial Gallons"
                            }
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
                        resetScrollOnSelection = true,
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

            if (showUpiAction) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(FGSpacing.XS)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(FGSpacing.SM)
                    ) {
                        FGSecondaryButton(
                            text = "Save",
                            enabled = !uiState.isSaving,
                            onClick = {
                                viewModel.saveFuel(vehicleId)
                            },
                            modifier = Modifier.weight(1f)
                        )

                        FGPrimaryButton(
                            text = "Save & UPI ↗",
                            enabled = !uiState.isSaving,
                            onClick = {
                                viewModel.requestSaveAndPayUsingUpi(
                                    vehicleId = vehicleId,
                                    hasLauncher = paymentAppLauncher != null
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .semantics {
                                    contentDescription = "Save and Open UPI App"
                                }
                        )
                    }

                    TextButton(
                        onClick = onBack,
                        enabled = !uiState.isSaving,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Cancel")
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FGSecondaryButton(
                        text = if (isEditMode) "Discard" else "Cancel",
                        enabled = !uiState.isSaving,
                        onClick = onBack,
                        modifier = Modifier.weight(1f)
                    )

                    FGPrimaryButton(
                        text = if (isEditMode) "Update" else "Save",
                        enabled = !uiState.isSaving,
                        onClick = {
                            viewModel.saveFuel(vehicleId)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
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
