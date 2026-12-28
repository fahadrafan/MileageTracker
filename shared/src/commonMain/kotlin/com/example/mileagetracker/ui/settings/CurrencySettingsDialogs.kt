package com.example.mileagetracker.ui.settings

import com.example.mileagetracker.ui.components.buttons.FGCancelButton
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.example.mileagetracker.data.preferences.model.Currency

@Composable
internal fun CurrencySettingsDialogs(
    viewModel: SettingsViewModel,
    currency: Currency,
    visible: Boolean,
    dismiss: () -> Unit
) {
    var pendingCurrency by remember { mutableStateOf<Currency?>(null) }
    if (visible) {
        fun label(option: Currency) = "${option.symbol} ${option.name}"
        SelectionDialog(
            title = "Currency",
            options = Currency.entries.map(::label),
            selectedOption = label(currency),
            onDismiss = dismiss,
            onOptionSelected = { selected ->
                dismiss()
                pendingCurrency = Currency.entries.first { label(it) == selected }.takeIf { it != currency }
            }
        )
    }

    pendingCurrency?.let { proposed ->
        AlertDialog(
            onDismissRequest = {
                pendingCurrency = null
            },
            title = {
                Text("Change default currency from ${currency.name} to ${proposed.name}?")
            },
            text = {
                Text(
                    "${proposed.name} will be preselected only when you add a new vehicle. " +
                        "Existing vehicles will keep their currencies. No amounts will be converted."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.setCurrency(proposed)
                        pendingCurrency = null
                    }
                ) { Text("Change default") }
            },
            dismissButton = {
                FGCancelButton(
                    onClick = {
                        pendingCurrency = null
                    }
                )
            }
        )
    }
}
