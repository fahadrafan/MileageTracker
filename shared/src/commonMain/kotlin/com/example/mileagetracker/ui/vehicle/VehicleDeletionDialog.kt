package com.example.mileagetracker.ui.vehicle

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.mileagetracker.ui.components.AttachmentDeletionWarning

@Composable
fun VehicleDeletionDialog(
    vehicleName: String,
    attachmentCount: Int?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete Vehicle?") },
        text = {
            Column {
                Text("Vehicle: $vehicleName")
                Spacer(modifier = Modifier.height(12.dp))
                Text("This will permanently delete:")
                Text("• Vehicle")
                Text("• Fuel history")
                Text("• Mileage statistics")
                AttachmentDeletionWarning(attachmentCount, "vehicle")
            }
        },
        confirmButton = {
            TextButton(
                enabled = attachmentCount != null,
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
