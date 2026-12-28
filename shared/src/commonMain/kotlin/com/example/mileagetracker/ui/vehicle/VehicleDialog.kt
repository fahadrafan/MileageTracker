package com.example.mileagetracker.ui.vehicle

import com.example.mileagetracker.ui.components.buttons.FGCancelButton
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.mileagetracker.domain.model.FuelType
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.data.preferences.model.Currency
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.example.mileagetracker.ui.components.fields.FGOutlinedTextField
import com.example.mileagetracker.ui.components.fields.FGDropdownField

internal fun availableFuelTypes(original: FuelType?): List<FuelType> = buildList {
    add(FuelType.PETROL)
    add(FuelType.DIESEL)
    if (original == FuelType.CNG || original == FuelType.EV) add(original)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VehicleDialog(
    title: String,
    isEditing: Boolean,
    vehicleName: String,
    registrationNumber: String,
    selectedFuelType: FuelType,
    selectedType: VehicleType,
    selectedCurrency: Currency,
    currencyReadOnly: Boolean,
    fuelTypeExpanded: Boolean,
    vehicleTypeExpanded: Boolean,
    onVehicleNameChange: (String) -> Unit,
    onRegistrationChange: (String) -> Unit,
    onFuelTypeChange: (FuelType) -> Unit,
    onVehicleTypeChange: (VehicleType) -> Unit,
    onCurrencyChange: (Currency) -> Unit,
    onFuelExpandedChange: (Boolean) -> Unit,
    onVehicleExpandedChange: (Boolean) -> Unit,
    currencyExpanded: Boolean,
    onCurrencyExpandedChange: (Boolean) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit
) {
    // Keep the original legacy choice available while the user changes the draft.
    val fuelChoices = remember(isEditing) {
        availableFuelTypes(if (isEditing) selectedFuelType else null)
    }
    var vehicleNameFocused by remember {
        mutableStateOf(false)
    }
    var registrationNumberFocused by remember {
        mutableStateOf(false)
    }
    AlertDialog(
        onDismissRequest = onCancel,

        title = { Text(title) },

        text = {
            Column {
                FGOutlinedTextField(
                    value = vehicleName,
                    onValueChange = onVehicleNameChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focusState ->
                            if (
                                vehicleNameFocused &&
                                !focusState.isFocused
                            ) {
                                onVehicleNameChange(
                                    vehicleName
                                        .trim()
                                        .split("\\s+".toRegex())
                                        .joinToString(" ") {
                                            it.lowercase()
                                                .replaceFirstChar { c ->
                                                    c.uppercase()
                                                }
                                        }
                                )
                            }
                            vehicleNameFocused = focusState.isFocused
                        },
                    singleLine = true,
                    label = { Text("Vehicle Name") }
                )

                Spacer(modifier = Modifier.height(12.dp))

                FGOutlinedTextField(
                    value = registrationNumber,
                    onValueChange = onRegistrationChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focusState ->
                            if (
                                registrationNumberFocused &&
                                !focusState.isFocused
                            ) {
                                onRegistrationChange(registrationNumber.uppercase())
                            }
                            registrationNumberFocused = focusState.isFocused
                        },
                    singleLine = true,
                    label = {
                        Text("Registration Number (Optional)")
                    }
                )

                Spacer(modifier = Modifier.height(12.dp))

                FGDropdownField(
                    label = {
                        Text("Fuel Type")
                    },
                    value = selectedFuelType.name
                        .lowercase()
                        .replaceFirstChar { it.uppercase() },
                    expanded = fuelTypeExpanded,
                    onExpandedChange = onFuelExpandedChange
                ) {

                    ExposedDropdownMenu(
                        expanded = fuelTypeExpanded,
                        onDismissRequest = {
                            onFuelExpandedChange(false)
                        }
                    ) {

                        fuelChoices.forEach { fuel ->

                            DropdownMenuItem(
                                text = {
                                    Text(
                                        fuel.name.lowercase()
                                            .replaceFirstChar { it.uppercase() }
                                    )
                                },
                                onClick = {
                                    onFuelTypeChange(fuel)
                                    onFuelExpandedChange(false)
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                FGDropdownField(
                    label = {
                        Text("Vehicle Type")
                    },
                    value = selectedType.name
                        .lowercase()
                        .replaceFirstChar { it.uppercase() },
                    expanded = vehicleTypeExpanded,
                    onExpandedChange = onVehicleExpandedChange
                ) {

                    ExposedDropdownMenu(
                        expanded = vehicleTypeExpanded,
                        onDismissRequest = {
                            onVehicleExpandedChange(false)
                        }
                    ) {

                        VehicleType.entries.forEach { type ->

                            DropdownMenuItem(
                                text = {
                                    Text(
                                        type.name.lowercase()
                                            .replaceFirstChar { it.uppercase() }
                                    )
                                },
                                onClick = {
                                    onVehicleTypeChange(type)
                                    onVehicleExpandedChange(false)
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                FGDropdownField(
                    label = { Text("Currency") },
                    value = "${selectedCurrency.symbol} ${selectedCurrency.name}",
                    expanded = currencyExpanded,
                    enabled = !currencyReadOnly,
                    onExpandedChange = onCurrencyExpandedChange
                ) {
                    ExposedDropdownMenu(
                        expanded = currencyExpanded,
                        onDismissRequest = { onCurrencyExpandedChange(false) }
                    ) {
                        Currency.entries.forEach { currency ->
                            DropdownMenuItem(
                                text = { Text("${currency.symbol} ${currency.name}") },
                                onClick = {
                                    onCurrencyChange(currency)
                                    onCurrencyExpandedChange(false)
                                }
                            )
                        }
                    }
                }

                if (currencyReadOnly) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "This vehicle has fuel records in ${selectedCurrency.name}. Currency cannot be changed while records exist.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },

        confirmButton = {
            TextButton(
                onClick = onSave
            ) {
                Text("Save")
            }
        },

        dismissButton = {
            FGCancelButton(
                onClick = onCancel
            )
        }
    )
}
