package com.example.mileagetracker.ui.vehicle

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.example.mileagetracker.ui.components.dialogs.FGDialog

@Composable
fun VehicleValidationDialog(
    error: String?,
    onDismiss: () -> Unit
) {
    error?.let {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("Cannot Save Vehicle") },
            text = { Text(it) },
            confirmButton = {
                TextButton(onClick = onDismiss) {
                    Text("Edit")
                }
            }
        )
    }
}

@Composable
internal fun VehicleDeletionErrorDialog(show: Boolean, onDismiss: () -> Unit) {
    if (show) {
        FGDialog(
            onDismissRequest = onDismiss,
            title = "Cannot Delete Vehicle",
            message = "The vehicle could not be deleted. Please try again.",
            onConfirm = onDismiss
        )
    }
}
